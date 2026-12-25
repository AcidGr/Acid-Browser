package com.acid.browser;

import android.content.Context;
import android.util.Log;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Manages the embedded agent_bridge.js runtime and the userscript filesystem/injection.
 *
 * <p>Scripts are real userscripts: the {@code ==UserScript==} header is parsed and honoured,
 * so {@code @match} decides which sites a script runs on and {@code @run-at} decides when.
 * Before this the header was decorative — every script ran everywhere, at one fixed moment.
 *
 * <p>Write policy: every write reports success honestly. A failed write returns false and
 * logs, instead of being swallowed and reported as success to the caller.
 */
public class UserscriptManager {

    private static final String TAG = "AcidUserscripts";

    /**
     * Hard ceiling of 20 MB so complex web-app userscripts (like Immersive Translate ~5.6MB)
     * install smoothly, while guarding against Android Dalvik/ART OutOfMemory crashes.
     */
    public static final int MAX_SCRIPT_BYTES = 20 * 1024 * 1024; // 20 MB

    /** Built-in default userscript file shipped in {@code assets/userscripts/}. */
    public static final String BUILTIN_DEFAULT_SCRIPT_FILE = "anti_app_hijack.user.js";

    private final Context mContext;
    private final File mWorkspaceDir;
    private final File mUserscriptsDir;
    private final UserscriptStorage mStorage;
    private final UserscriptHttpHandler mHttpHandler;
    /** One bridge per WebView so HTTP callbacks return to the tab that asked. */
    private final java.util.Map<WebView, UserscriptNativeBridge> mBridges =
        java.util.Collections.synchronizedMap(new java.util.WeakHashMap<WebView, UserscriptNativeBridge>());
    /**
     * Per-process seed used to derive per-navigation, per-script bridge tokens.
     *
     * <p>Combined with each {@link UserscriptNativeBridge}'s per-navigation nonce and the target
     * {@code scriptId} via SHA-256, so a bridge token is scoped to one script on one navigation
     * and never carries over across navigations or authorizes other scripts.
     */
    private final String mSecretSeed = UserscriptNativeBridge.generateRandomHex(16);
    private UserscriptNativeBridge.Host mHost;
    private final UserscriptDependencyResolver mDepResolver;
    private String mBridgeJs = "";

    /**
     * Parsed scripts, refreshed from disk when the directory changes. Guarded by itself
     * because injection happens on the UI thread while saves may arrive from the agent.
     */
    private final List<UserscriptMeta> mScripts = new ArrayList<UserscriptMeta>();
    private boolean mCacheLoaded = false;
    private String mCacheDirFingerprint = "";
    private long mCacheMutationGen = 0L;

    private static final class DiskSnapshot {
        final List<UserscriptMeta> scripts;
        final String fingerprint;

        DiskSnapshot(List<UserscriptMeta> scripts, String fingerprint) {
            this.scripts = scripts;
            this.fingerprint = fingerprint;
        }
    }

    public UserscriptManager(Context context) {
        mContext = context.getApplicationContext();
        UserscriptShaper.init(mContext);
        mWorkspaceDir = new File(mContext.getFilesDir(), "acid_workspace");
        if (!mWorkspaceDir.exists()) {
            mWorkspaceDir.mkdirs();
        }
        mUserscriptsDir = new File(mWorkspaceDir, "userscripts");
        if (!mUserscriptsDir.exists()) {
            mUserscriptsDir.mkdirs();
        }
        mStorage = new UserscriptStorage(mWorkspaceDir);
        mHttpHandler = new UserscriptHttpHandler();
        mDepResolver = new UserscriptDependencyResolver(mUserscriptsDir);
        loadBridgeAndDefaultUserscripts();
    }

    /** Headless package-private constructor for isolated backup/sync unit tests. */
    UserscriptManager(File workspaceDir) {
        mContext = null;
        mWorkspaceDir = workspaceDir;
        if (mWorkspaceDir != null && !mWorkspaceDir.exists()) {
            mWorkspaceDir.mkdirs();
        }
        mUserscriptsDir = new File(mWorkspaceDir, "userscripts");
        if (!mUserscriptsDir.exists()) {
            mUserscriptsDir.mkdirs();
        }
        mStorage = new UserscriptStorage(mWorkspaceDir);
        mHttpHandler = new UserscriptHttpHandler();
        mDepResolver = new UserscriptDependencyResolver(mUserscriptsDir);
    }

    public File getWorkspaceDir() {
        return mWorkspaceDir;
    }

    public File getUserscriptsDir() {
        return mUserscriptsDir;
    }

    public UserscriptStorage getStorage() {
        return mStorage;
    }

    /** Hosts that get the {@code window.external.Tampermonkey} facade (same list as Via). */
    private static final String[] SCRIPT_SITES = {
        "greasyfork.org", "userscript.zone", "openuserjs.org", "sleazyfork.org"
    };

    public static boolean isScriptSite(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            java.net.URI uri = new java.net.URI(url.trim());
            String scheme = uri.getScheme();
            if (scheme == null) return false;
            String lowerScheme = scheme.toLowerCase(java.util.Locale.ROOT);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return false;
            }
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            host = host.toLowerCase(java.util.Locale.ROOT);
            while (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
            if (host.isEmpty()) return false;
            for (String site : SCRIPT_SITES) {
                if (host.equals(site) || host.endsWith("." + site)) return true;
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    public static boolean isHttpOrHttpsUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /**
     * Rotates the per-navigation bridge nonce and value-change keys, then installs the phase
     * bootstrap at the start of a real navigation.
     */
    public void onPageStarted(WebView wv, String url) {
        if (wv == null) return;
        UserscriptNativeBridge existing = mBridges.get(wv);
        if (existing != null) {
            existing.onNewNavigation();
        }
        injectBootstrap(wv, url);
    }

    /**
     * Installs the phase bootstrap (and the Tampermonkey facade on script sites) as early as
     * the WebView allows. Safe to call more than once per navigation; the JS is guarded.
     */
    public void injectBootstrap(WebView wv, String url) {
        if (wv == null || url == null || url.isEmpty()) return;
        boolean scriptSite = isScriptSite(url);
        UserscriptNativeBridge existing = mBridges.get(wv);
        if (existing != null) {
            existing.setAllowIsInstalledProbe(scriptSite);
        }
        if (!isHttpOrHttpsUrl(url)) return;
        attachToWebView(wv);
        UserscriptNativeBridge bridge = mBridges.get(wv);
        if (bridge != null) {
            bridge.setAllowIsInstalledProbe(scriptSite);
        }
        try {
            wv.evaluateJavascript(UserscriptShaper.bootstrap(), null);
            if (scriptSite) {
                wv.evaluateJavascript(UserscriptShaper.tampermonkeyFacade(), null);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to inject bootstrap", e);
        }
    }

    /** Finds an installed, enabled script by {@code @name} + {@code @namespace}. */
    public UserscriptMeta findInstalled(String name, String namespace) {
        if (name == null || name.isEmpty()) return null;
        for (UserscriptMeta m : loadedScripts()) {
            if (!m.enabled) continue;
            if (!m.name.equals(name)) continue;
            if (namespace == null || namespace.isEmpty() || m.namespace.equals(namespace)) return m;
        }
        return null;
    }

    /** Runs every script scheduled for one bootstrap phase (1 start, 2 end, 4 idle). */
    public void injectPhase(WebView wv, String url, int phase) {
        String runAt = phase == 1 ? UserscriptMeta.RUN_AT_START
            : phase == 2 ? UserscriptMeta.RUN_AT_END
            : UserscriptMeta.RUN_AT_IDLE;
        injectRuntimeAndUserscripts(wv, url, runAt);
    }

    /** Browser-side actions (open tab, download, notify) a script may trigger. */
    public void setHost(UserscriptNativeBridge.Host host) {
        mHost = host;
        synchronized (mBridges) {
            for (UserscriptNativeBridge b : mBridges.values()) configureBridge(b);
        }
    }

    private String secretFor(UserscriptNativeBridge bridge, String scriptId) {
        String nonce = bridge != null ? bridge.getNavNonce() : "";
        return deriveScriptSecret(mSecretSeed, nonce, scriptId);
    }

    /**
     * Derives a per-navigation, per-script bridge token from the process seed and navigation nonce.
     *
     * <p>The {@code 0x00} separator prevents ambiguity between concatenated parts.
     */
    public static String deriveScriptSecret(String seed, String navNonce, String scriptId) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            String[] parts = { seed, navNonce, scriptId };
            for (int p = 0; p < parts.length; p++) {
                if (p > 0) md.update((byte) 0);
                String part = parts[p] != null ? parts[p] : "";
                md.update(part.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", digest[i] & 0xff));
            return sb.toString();
        } catch (Exception e) {
            Log.w(TAG, "Failed to derive a bridge token", e);
            return "";
        }
    }

    private UserscriptNativeBridge.ScriptResolver resolver() {
        return new UserscriptNativeBridge.ScriptResolver() {
            @Override
            public UserscriptMeta findScript(String scriptId) {
                for (UserscriptMeta m : loadedScripts()) {
                    if (m.fileName.equals(scriptId)) return m;
                }
                return null;
            }
        };
    }

    private void configureBridge(UserscriptNativeBridge bridge) {
        bridge.configure(resolver(), mDepResolver, mHost, new UserscriptNativeBridge.ValueChangeSink() {
            @Override
            public void onValueChanged(UserscriptNativeBridge origin, String scriptId, String name,
                                       Object oldValue, Object newValue) {
                broadcastValueChange(origin, scriptId, name, oldValue, newValue);
            }
        });
    }

    private UserscriptMeta findScriptByFileName(String fileName) {
        if (fileName == null || fileName.isEmpty()) return null;
        for (UserscriptMeta m : loadedScripts()) {
            if (fileName.equals(m.fileName)) return m;
        }
        return null;
    }

    /** Tells every tab's listeners about a write; the writing tab sees remote=false. */
    private void broadcastValueChange(final UserscriptNativeBridge origin, final String scriptId,
                                      final String name, final Object oldValue, final Object newValue) {
        final java.util.List<UserscriptNativeBridge> all;
        synchronized (mBridges) {
            all = new ArrayList<UserscriptNativeBridge>(mBridges.values());
        }
        final UserscriptMeta targetMeta = findScriptByFileName(scriptId);
        if (targetMeta == null) return;
        final String oldJs = jsLiteral(oldValue);
        final String newJs = jsLiteral(newValue);
        AcidAsync.postToMain(new Runnable() {
            @Override
            public void run() {
                for (UserscriptNativeBridge b : all) {
                    String vcKey = b.getValueChangeKey(scriptId);
                    if (!UserscriptShaper.isValidValueChangeKey(vcKey)) continue;
                    WebView wv = b.getWebView();
                    if (wv == null) continue;
                    String wvUrl = null;
                    try {
                        wvUrl = wv.getUrl();
                    } catch (Exception ignored) {}
                    if (!isHttpOrHttpsUrl(wvUrl) || !targetMeta.appliesTo(wvUrl)) {
                        continue;
                    }
                    String js = UserscriptShaper.buildValueChangeDispatchJs(vcKey, name, oldJs, newJs, b != origin);
                    if (js.isEmpty()) continue;
                    try {
                        wv.evaluateJavascript(js, null);
                    } catch (Exception ignored) {}
                }
            }
        });
    }

    private static String jsLiteral(Object v) {
        if (v == null || v == JSONObject.NULL) return "undefined";
        if (v instanceof String) return JSONObject.quote((String) v);
        return String.valueOf(v);
    }

    public void attachToWebView(WebView wv) {
        if (wv == null) return;
        try {
            UserscriptNativeBridge bridge = mBridges.get(wv);
            if (bridge == null) {
                bridge = new UserscriptNativeBridge(mContext, mStorage, mHttpHandler, null);
                final UserscriptNativeBridge finalBridge = bridge;
                bridge.setTokenProvider(new UserscriptNativeBridge.TokenProvider() {
                    @Override
                    public String tokenFor(String scriptId) {
                        return secretFor(finalBridge, scriptId);
                    }
                });
                configureBridge(bridge);
                mBridges.put(wv, bridge);
                bridge.attachWebView(wv);
                wv.addJavascriptInterface(bridge, UserscriptNativeBridge.JS_INTERFACE_NAME);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to attach UserscriptNativeBridge to WebView", e);
        }
    }

    private void loadBridgeAndDefaultUserscripts() {
        mBridgeJs = AcidIo.readAssetUtf8OrEmpty(mContext, "agent_bridge.js");
        if (mBridgeJs.isEmpty()) {
            Log.e(TAG, "agent_bridge.js asset is missing or empty; page automation will be unavailable");
        }

        File defaultScript = new File(mUserscriptsDir, BUILTIN_DEFAULT_SCRIPT_FILE);
        if (!defaultScript.exists()) {
            String src = AcidIo.readAssetUtf8OrEmpty(mContext, "userscripts/" + BUILTIN_DEFAULT_SCRIPT_FILE);
            if (src.isEmpty()) {
                Log.w(TAG, "Bundled userscript asset missing; skipping default install");
            } else if (!AcidIo.writeFileUtf8Safe(defaultScript, src)) {
                Log.w(TAG, "Could not install default userscript to " + defaultScript.getAbsolutePath());
            }
        } else {
            String existing = AcidIo.readFileUtf8OrEmpty(defaultScript, 64 * 1024);
            if (existing.contains("https://acid.browser/userscripts") && !existing.contains("@grant")) {
                String src = AcidIo.readAssetUtf8OrEmpty(mContext, "userscripts/" + BUILTIN_DEFAULT_SCRIPT_FILE);
                if (!src.isEmpty()) {
                    AcidIo.writeFileUtf8Safe(defaultScript, src);
                }
            }
        }
    }

    public String getBridgeJs() {
        return mBridgeJs;
    }

    // =========================================================================
    // Script discovery
    // =========================================================================

    /** Drops the parsed cache so the next injection re-reads the directory. */
    public void invalidateCache() {
        synchronized (mScripts) {
            mCacheMutationGen++;
            mCacheLoaded = false;
        }
    }

    /**
     * Reloads persistent {@code GM_*} storage and drops the parsed script cache so backup/sync
     * restorations take effect immediately without restarting the browser, pre-warming off-thread.
     */
    public void reloadFromDisk() {
        if (mStorage != null) {
            mStorage.load();
        }
        invalidateCache();
        syncFromDiskIfChangedAsync(null);
    }

    private void upsertCachedScript(UserscriptMeta savedMeta) {
        if (savedMeta == null) {
            invalidateCache();
            return;
        }
        mutateWarmCache(savedMeta.fileName, savedMeta);
    }

    private void removeCachedScript(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            invalidateCache();
            return;
        }
        mutateWarmCache(fileName, null);
    }

    private void mutateWarmCache(String fileName, UserscriptMeta replacement) {
        // Compute directory fingerprint before acquiring mScripts so no disk I/O runs under the monitor.
        String updatedFp = computeDirFingerprint();
        boolean warmNeeded;
        synchronized (mScripts) {
            mCacheMutationGen++;
            if (mCacheLoaded) {
                for (int i = mScripts.size() - 1; i >= 0; i--) {
                    if (fileName.equals(mScripts.get(i).fileName)) {
                        mScripts.remove(i);
                    }
                }
                if (replacement != null) {
                    mScripts.add(replacement);
                    sortScripts(mScripts);
                }
                mCacheDirFingerprint = updatedFp;
                warmNeeded = false;
            } else {
                warmNeeded = true;
            }
        }
        if (warmNeeded) {
            syncFromDiskIfChangedAsync(null);
        }
    }

    private void applySnapshotLocked(DiskSnapshot snap) {
        mScripts.clear();
        mScripts.addAll(snap.scripts);
        mCacheDirFingerprint = snap.fingerprint;
        mCacheLoaded = true;
    }

    private static void sortScripts(List<UserscriptMeta> list) {
        Collections.sort(list, new Comparator<UserscriptMeta>() {
            @Override
            public int compare(UserscriptMeta a, UserscriptMeta b) {
                return a.fileName.compareTo(b.fileName);
            }
        });
    }

    private DiskSnapshot readScriptsFromDisk() {
        List<UserscriptMeta> parsed = new ArrayList<UserscriptMeta>();
        File[] files = mUserscriptsDir != null ? mUserscriptsDir.listFiles() : null;
        if (files != null) {
            for (File f : files) {
                if (!f.isFile() || !f.getName().endsWith(".js")) continue;
                String code = AcidIo.readFileUtf8OrEmpty(f, MAX_SCRIPT_BYTES);
                if (code.isEmpty()) continue;
                parsed.add(UserscriptMeta.parse(f.getName(), code));
            }
        }
        sortScripts(parsed);
        return new DiskSnapshot(parsed, buildDirFingerprint(files));
    }

    private static String buildDirFingerprint(File[] files) {
        if (files == null || files.length == 0) return "";
        List<File> jsFiles = new ArrayList<File>(files.length);
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f != null && f.isFile() && f.getName().endsWith(".js")) {
                jsFiles.add(f);
            }
        }
        if (jsFiles.isEmpty()) return "";
        Collections.sort(jsFiles, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        StringBuilder sb = new StringBuilder(jsFiles.size() * 40);
        for (int i = 0; i < jsFiles.size(); i++) {
            File f = jsFiles.get(i);
            sb.append(f.getName()).append(':').append(f.length()).append(':').append(f.lastModified()).append(';');
        }
        return sb.toString();
    }

    private String computeDirFingerprint() {
        return buildDirFingerprint(mUserscriptsDir != null ? mUserscriptsDir.listFiles() : null);
    }

    /**
     * Checks the userscripts directory off the UI thread and reloads the parsed script cache only
     * when files on disk were added, removed, or modified externally.
     */
    public AcidAsync.Handle syncFromDiskIfChangedAsync(final Runnable onChangedOnMain) {
        return AcidAsync.run(
            new AcidAsync.Task<Boolean>() {
                @Override
                public Boolean execute() {
                    for (int attempt = 0; attempt < 2; attempt++) {
                        String currentFp = computeDirFingerprint();
                        long startGen;
                        synchronized (mScripts) {
                            if (attempt == 0 && mCacheLoaded && currentFp.equals(mCacheDirFingerprint)) {
                                return Boolean.FALSE;
                            }
                            startGen = mCacheMutationGen;
                        }
                        DiskSnapshot snap = readScriptsFromDisk();
                        synchronized (mScripts) {
                            if (mCacheMutationGen == startGen) {
                                applySnapshotLocked(snap);
                                return Boolean.TRUE;
                            }
                            if (mCacheLoaded) {
                                return Boolean.FALSE;
                            }
                        }
                    }
                    return Boolean.FALSE;
                }
            },
            new AcidAsync.Callback<Boolean>() {
                @Override
                public void onSuccess(Boolean changed) {
                    if (Boolean.TRUE.equals(changed) && onChangedOnMain != null) {
                        onChangedOnMain.run();
                    }
                }

                @Override
                public void onError(Exception error) {
                    Log.w(TAG, "Async userscript disk sync failed", error);
                }
            }
        );
    }

    private List<UserscriptMeta> loadedScripts() {
        int attempt = 0;
        while (true) {
            long startGen;
            synchronized (mScripts) {
                if (mCacheLoaded) {
                    return new ArrayList<UserscriptMeta>(mScripts);
                }
                startGen = mCacheMutationGen;
            }
            DiskSnapshot snap = readScriptsFromDisk();
            synchronized (mScripts) {
                if (mCacheLoaded) {
                    return new ArrayList<UserscriptMeta>(mScripts);
                }
                if (mCacheMutationGen == startGen || ++attempt >= 2) {
                    applySnapshotLocked(snap);
                    return new ArrayList<UserscriptMeta>(mScripts);
                }
            }
        }
    }

    /** Every parsed script, for the management sheet and the agent. */
    public List<UserscriptMeta> getScripts() {
        return loadedScripts();
    }

    // =========================================================================
    // Injection
    // =========================================================================

    /**
     * Injects the bridge plus every script scheduled for this phase.
     *
     * @param runAt one of the {@link UserscriptMeta#RUN_AT_START} / {@code END} / {@code IDLE}
     *              constants. Scripts declared for other phases are skipped.
     */
    public void injectRuntimeAndUserscripts(WebView wv, String url, String runAt) {
        if (wv == null || !isHttpOrHttpsUrl(url)) return;
        try {
            for (UserscriptMeta meta : loadedScripts()) {
                if (!meta.enabled) continue;
                if (!runAt.equals(meta.runAt)) continue;
                if (!meta.appliesTo(url)) continue;
                injectOne(wv, meta);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to inject userscripts at " + runAt, e);
        }
    }

    /**
     * Runs a single script on demand, ignoring its {@code @run-at} phase but still honouring
     * its {@code @match}. Used by the menu buttons and by the agent's preview action.
     */
    public boolean runScriptNow(WebView wv, UserscriptMeta meta) {
        if (wv == null || meta == null) return false;
        String url = null;
        try {
            url = wv.getUrl();
        } catch (Exception e) {
            Log.w(TAG, "Could not read the current URL before running " + meta.fileName, e);
        }
        if (!isHttpOrHttpsUrl(url) || !meta.appliesTo(url)) {
            Log.i(TAG, "Script " + meta.fileName + " does not apply to " + url);
            return false;
        }
        injectOne(wv, meta);
        return true;
    }

    /**
     * Wraps the script body in an IIFE with a per-file guard so repeated injections on the
     * same page do not run the body twice.
     *
     * <p>The body is passed through {@code evaluateJavascript} rather than appended as a
     * {@code <script>} element, which keeps working on pages with a strict CSP.
     */
    private void injectOne(final WebView wv, final UserscriptMeta meta) {
        if (wv == null || meta == null || meta.body == null || meta.body.trim().isEmpty()) return;
        attachToWebView(wv);

        List<String> cached = mDepResolver.loadRequiresCachedOnly(meta);
        if (cached != null) {
            evaluate(wv, meta, cached);
            return;
        }

        String urlBeforeFetch = null;
        try {
            urlBeforeFetch = wv.getUrl();
        } catch (Exception ignored) {}
        final String originUrl = urlBeforeFetch;

        // Some @require is not on disk yet: fetch off the UI thread, then inject.
        AcidAsync.run(new AcidAsync.Task<List<String>>() {
            @Override
            public List<String> execute() {
                return mDepResolver.loadRequiresForScript(meta);
            }
        }, new AcidAsync.Callback<List<String>>() {
            @Override
            public void onSuccess(List<String> requires) {
                if (!isPageStillValid(wv, meta, originUrl)) return;
                evaluate(wv, meta, requires);
            }

            @Override
            public void onError(Exception error) {
                Log.w(TAG, "Dependency fetch failed for " + meta.fileName, error);
                if (!isPageStillValid(wv, meta, originUrl)) return;
                evaluate(wv, meta, new ArrayList<String>());
            }
        });
    }

    private boolean isPageStillValid(WebView wv, UserscriptMeta meta, String originUrl) {
        if (wv == null) return false;
        String currentUrl = null;
        try {
            currentUrl = wv.getUrl();
        } catch (Exception ignored) {}
        if (currentUrl == null || currentUrl.isEmpty()) return false;
        if (!samePageIgnoringFragment(originUrl, currentUrl)) {
            Log.i(TAG, "Aborted async userscript injection for " + meta.fileName
                + ": page navigated from " + originUrl + " to " + currentUrl);
            return false;
        }
        if (!meta.appliesTo(currentUrl)) {
            Log.i(TAG, "Aborted async userscript injection for " + meta.fileName
                + ": page drifted from " + originUrl + " to " + currentUrl);
            return false;
        }
        return true;
    }

    private static boolean samePageIgnoringFragment(String a, String b) {
        if (a == null || b == null) return false;
        return stripUrlFragment(a).equals(stripUrlFragment(b));
    }

    private static String stripUrlFragment(String url) {
        int hash = url.indexOf('#');
        return hash >= 0 ? url.substring(0, hash) : url;
    }

    private void evaluate(WebView wv, UserscriptMeta meta, List<String> requires) {
        UserscriptNativeBridge bridge = mBridges.get(wv);
        if (bridge == null) return;
        String secret = secretFor(bridge, meta.fileName);
        String vcKey = "";
        if (meta.isGranted("GM_addValueChangeListener")) {
            vcKey = bridge.getValueChangeKey(meta.fileName);
            if (vcKey == null) {
                vcKey = bridge.putValueChangeKeyIfAbsent(
                    meta.fileName, UserscriptShaper.generateValueChangeCallbackKey());
            }
        }
        String shapedJs = UserscriptShaper.shape(meta, requires, secret, vcKey);
        try {
            wv.evaluateJavascript(shapedJs, null);
        } catch (Exception e) {
            Log.w(TAG, "Failed to inject " + meta.fileName, e);
        }
    }

    // =========================================================================
    // GM_registerMenuCommand surface
    // =========================================================================

    /** One command a script registered on the current page. */
    public static final class MenuCommand {
        public final String scriptId;
        public final String scriptName;
        public final String title;

        MenuCommand(String scriptId, String scriptName, String title) {
            this.scriptId = scriptId;
            this.scriptName = scriptName;
            this.title = title;
        }
    }

    public interface MenuCommandsCallback {
        void onCommands(List<MenuCommand> commands);
    }

    /** Asks the page which commands its scripts registered. Callback runs on the UI thread. */
    public void queryMenuCommands(WebView wv, final MenuCommandsCallback cb) {
        if (cb == null) return;
        if (wv == null) {
            cb.onCommands(new ArrayList<MenuCommand>());
            return;
        }
        String js = "(function(){try{var r={},m=window.__acid_gm_menus||{};"
            + "for(var k in m){r[k]=Object.keys(m[k]);}return JSON.stringify(r);}catch(e){return '{}';}})()";
        try {
            wv.evaluateJavascript(js, new android.webkit.ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    cb.onCommands(parseMenuCommands(value));
                }
            });
        } catch (Exception e) {
            cb.onCommands(new ArrayList<MenuCommand>());
        }
    }

    private List<MenuCommand> parseMenuCommands(String raw) {
        List<MenuCommand> out = new ArrayList<MenuCommand>();
        if (raw == null || raw.isEmpty() || "null".equals(raw)) return out;
        try {
            // evaluateJavascript returns the JSON string itself JSON-encoded.
            String json = raw;
            if (json.startsWith("\"")) {
                json = (String) new org.json.JSONTokener(json).nextValue();
            }
            JSONObject root = new JSONObject(json);
            java.util.Iterator<?> keys = root.keys();
            while (keys.hasNext()) {
                String sid = (String) keys.next();
                org.json.JSONArray names = root.optJSONArray(sid);
                if (names == null) continue;
                String label = sid;
                for (UserscriptMeta m : loadedScripts()) {
                    if (m.fileName.equals(sid)) {
                        label = m.name;
                        if (!m.enabled) label = null;
                        break;
                    }
                }
                if (label == null) continue;
                for (int i = 0; i < names.length(); i++) {
                    out.add(new MenuCommand(sid, label, names.optString(i)));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not parse menu commands: " + raw, e);
        }
        return out;
    }

    /** Invokes a registered command inside the page. */
    public void runMenuCommand(WebView wv, MenuCommand cmd) {
        if (wv == null || cmd == null) return;
        String js = "try{var f=window.__acid_gm_menus[" + JSONObject.quote(cmd.scriptId) + "]["
            + JSONObject.quote(cmd.title) + "];if(typeof f==='function')f();}catch(e){console.error(e);}";
        try {
            wv.evaluateJavascript(js, null);
        } catch (Exception e) {
            Log.w(TAG, "Failed to run menu command " + cmd.title, e);
        }
    }

    // =========================================================================
    // Management
    // =========================================================================

    /**
     * Installs a script after validating it.
     *
     * @return null on success, or a human-readable error explaining why it was rejected.
     */
    public String installUserscript(String fileName, String content) {
        if (content == null || content.trim().isEmpty()) {
            return "脚本内容为空";
        }
        if (content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_SCRIPT_BYTES) {
            return "脚本超过 " + (MAX_SCRIPT_BYTES / (1024 * 1024)) + " MB 上限";
        }

        UserscriptMeta meta = UserscriptMeta.parse(fileName, content);
        if (!meta.hasMetadata) {
            return "缺少 ==UserScript== 元数据块，无法确定生效范围";
        }
        if (meta.matches.isEmpty() && meta.includes.isEmpty()) {
            return "缺少 @match 或 @include，无法确定生效范围";
        }
        if (meta.body.trim().isEmpty()) {
            return "脚本正文为空";
        }

        File existing = resolveScriptFile(fileName);
        String targetName;
        File f;
        if (existing != null && existing.isFile() && existing.getName().endsWith(".js")) {
            f = existing;
            targetName = existing.getName();
        } else {
            targetName = safeFileName(fileName);
            f = new File(mUserscriptsDir, targetName);
        }
        if (!AcidIo.writeFileUtf8Safe(f, content)) {
            return "写入文件失败: " + f.getAbsolutePath();
        }
        mDepResolver.prefetchDependenciesAsync(meta, null);
        UserscriptMeta cachedMeta = targetName.equals(meta.fileName)
            ? meta
            : UserscriptMeta.parse(targetName, content);
        upsertCachedScript(cachedMeta);
        Log.i(TAG, "Installed " + targetName + " (" + meta.describeScope() + ")");
        return null;
    }

    /** Outcome of checking one script against its {@code @updateURL}. */
    public static final class UpdateInfo {
        public final String remoteVersion;
        public final String remoteContent;
        public final boolean newer;

        UpdateInfo(String v, String c, boolean n) {
            remoteVersion = v; remoteContent = c; newer = n;
        }
    }

    /** URL a script should be re-fetched from, or empty when it declares none. */
    public static String updateUrlOf(UserscriptMeta meta) {
        if (meta == null) return "";
        if (!meta.updateUrl.isEmpty()) return meta.updateUrl;
        return meta.downloadUrl;
    }

    /** Numeric-aware version compare: true when {@code remote} is newer than {@code local}. */
    public static boolean isNewerVersion(String remote, String local) {
        if (remote == null || remote.trim().isEmpty()) return false;
        if (local == null || local.trim().isEmpty()) return true;
        String[] a = remote.trim().split("[.\\-+]");
        String[] b = local.trim().split("[.\\-+]");
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? leadingInt(a[i]) : 0;
            int y = i < b.length ? leadingInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int leadingInt(String s) {
        int end = 0;
        while (end < s.length() && Character.isDigit(s.charAt(end))) end++;
        if (end == 0) return 0;
        try {
            return Integer.parseInt(s.substring(0, end));
        } catch (Exception e) {
            return 0;
        }
    }

    interface UpdateContentFetcher {
        String fetch(String url) throws Exception;
    }

    /**
     * Fetches a script's {@code @updateURL} and parses its version; if a newer version exists
     * and {@code @downloadURL} differs, fetches the full source from {@code @downloadURL}.
     * Blocking: call off the UI thread. Returns null when no update source is declared or fetch fails.
     */
    public UpdateInfo checkForUpdate(UserscriptMeta meta) {
        return checkForUpdate(meta, new UpdateContentFetcher() {
            @Override
            public String fetch(String url) throws Exception {
                byte[] bytes = AcidHttp.fetchBytes(url, 8000, 15000, MAX_SCRIPT_BYTES, false);
                return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            }
        });
    }

    UpdateInfo checkForUpdate(UserscriptMeta meta, UpdateContentFetcher fetcher) {
        String url = updateUrlOf(meta);
        if (url.isEmpty() || fetcher == null) return null;
        try {
            String content = fetcher.fetch(url);
            if (content == null || content.trim().isEmpty()) return null;
            UserscriptMeta remote = UserscriptMeta.parse(meta.fileName, content);
            if (!remote.hasMetadata) return null;
            boolean newer = isNewerVersion(remote.version, meta.version);
            String remoteContent = content;
            String remoteVersion = remote.version;
            if (newer) {
                String dlUrl = meta.downloadUrl != null ? meta.downloadUrl.trim() : "";
                if (!dlUrl.isEmpty() && !dlUrl.equals(url)) {
                    String downloaded = fetcher.fetch(dlUrl);
                    if (downloaded == null || downloaded.trim().isEmpty()) return null;
                    UserscriptMeta dlMeta = UserscriptMeta.parse(meta.fileName, downloaded);
                    if (!dlMeta.hasMetadata || dlMeta.body.trim().isEmpty()) return null;
                    remoteContent = downloaded;
                    if (dlMeta.version != null && !dlMeta.version.isEmpty()) {
                        remoteVersion = dlMeta.version;
                    }
                } else if (remote.body.trim().isEmpty()) {
                    return null;
                }
            }
            return new UpdateInfo(remoteVersion, remoteContent, newer);
        } catch (Exception e) {
            Log.w(TAG, "Update check failed for " + (meta != null ? meta.fileName : ""), e);
            return null;
        }
    }

    /** Overwrites a script with new source, keeping the user's enabled state. */
    public String applyUpdate(UserscriptMeta meta, String content) {
        if (meta == null || content == null || content.trim().isEmpty()) return "更新内容为空";
        boolean wasEnabled = meta.enabled;
        UserscriptMeta fresh = UserscriptMeta.parse(meta.fileName, content);
        if (!fresh.hasMetadata) return "更新内容缺少元数据块";
        if (fresh.body.trim().isEmpty()) return "更新内容缺少脚本主体";
        String finalContent = (!wasEnabled || !fresh.enabled)
            ? setAcidEnabledDirective(content, wasEnabled)
            : content;
        return installUserscript(meta.fileName, finalContent);
    }

    /**
     * Returns whether {@code meta} corresponds to a bundled preset script shipped with the app.
     */
    public static boolean isBuiltinScript(UserscriptMeta meta) {
        return meta != null && BUILTIN_DEFAULT_SCRIPT_FILE.equalsIgnoreCase(meta.fileName);
    }

    /**
     * Reads a script's full UTF-8 source through boundary-checked path resolution, or returns
     * {@code null} when missing, invalid, or exceeding {@link #MAX_SCRIPT_BYTES}.
     */
    public String readScriptSource(String fileName) {
        File f = resolveScriptFile(fileName);
        if (f == null || !f.exists() || !f.isFile()) return null;
        String src = AcidIo.readFileUtf8OrEmpty(f, MAX_SCRIPT_BYTES);
        return src.isEmpty() ? null : src;
    }

    private File resolveScriptFile(String name) {
        return resolveScriptFile(mUserscriptsDir, name);
    }

    static File resolveScriptFile(File userscriptsDir, String name) {
        if (userscriptsDir == null || name == null || name.trim().isEmpty()) return null;
        try {
            File dirCanon = userscriptsDir.getCanonicalFile();
            File f = new File(userscriptsDir, name).getCanonicalFile();
            File parent = f.getParentFile();
            if (parent != null && parent.equals(dirCanon)) {
                return f;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public boolean deleteUserscript(String name) {
        File f = resolveScriptFile(name);
        if (f != null && f.exists() && f.isFile()) {
            boolean ok = f.delete();
            if (ok) {
                mStorage.clear(f.getName());
                synchronized (mScripts) {
                    mLatestToggleSeq.remove(f.getName());
                }
                removeCachedScript(f.getName());
            }
            return ok;
        }
        return false;
    }

    private final java.util.Map<String, Long> mLatestToggleSeq = new java.util.HashMap<String, Long>();

    private UserscriptMeta writeScriptEnabledState(String fileName, boolean enabled) {
        File f = resolveScriptFile(fileName);
        if (f == null || !f.exists() || !f.isFile()) return null;
        String content = AcidIo.readFileUtf8OrEmpty(f, MAX_SCRIPT_BYTES);
        if (content.isEmpty()) return null;

        String newContent = setAcidEnabledDirective(content, enabled);
        if (!AcidIo.writeFileUtf8Safe(f, newContent)) {
            return null;
        }
        return UserscriptMeta.parse(f.getName(), newContent);
    }

    public boolean setScriptEnabled(String fileName, boolean enabled) {
        UserscriptMeta updated = writeScriptEnabledState(fileName, enabled);
        if (updated == null) return false;
        upsertCachedScript(updated);
        return true;
    }

    public void setScriptEnabledAsync(
        final String fileName,
        final boolean enabled,
        final AcidAsync.Callback<Boolean> callback
    ) {
        if (fileName == null || fileName.isEmpty()) {
            if (callback != null) {
                AcidAsync.postToMain(new Runnable() {
                    @Override
                    public void run() {
                        callback.onSuccess(Boolean.FALSE);
                    }
                });
            }
            return;
        }
        final long toggleSeq;
        synchronized (mScripts) {
            Long prev = mLatestToggleSeq.get(fileName);
            toggleSeq = (prev != null ? prev.longValue() : 0L) + 1L;
            mLatestToggleSeq.put(fileName, Long.valueOf(toggleSeq));
            if (mCacheLoaded) {
                for (int i = 0; i < mScripts.size(); i++) {
                    UserscriptMeta m = mScripts.get(i);
                    if (m != null && fileName.equals(m.fileName)) {
                        m.enabled = enabled;
                        break;
                    }
                }
            }
            mCacheMutationGen++;
        }
        AcidAsync.runSerialized(new Runnable() {
            @Override
            public void run() {
                UserscriptMeta updated = null;
                try {
                    updated = writeScriptEnabledState(fileName, enabled);
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to persist script enabled state: " + fileName, t);
                }
                final boolean ok = (updated != null);
                boolean isLatest;
                synchronized (mScripts) {
                    Long latest = mLatestToggleSeq.get(fileName);
                    isLatest = (latest != null && latest.longValue() == toggleSeq);
                    if (isLatest) {
                        mLatestToggleSeq.remove(fileName);
                    }
                }
                if (isLatest) {
                    if (ok) {
                        upsertCachedScript(updated);
                    } else {
                        invalidateCache();
                        syncFromDiskIfChangedAsync(null);
                    }
                }
                if (callback != null) {
                    AcidAsync.postToMain(new Runnable() {
                        @Override
                        public void run() {
                            callback.onSuccess(Boolean.valueOf(ok));
                        }
                    });
                }
            }
        });
    }

    static String setAcidEnabledDirective(String content, boolean enabled) {
        if (content == null) return "";
        String directive = "// @acid-enabled  " + enabled;
        int metaStart = content.indexOf("==UserScript==");
        int metaEnd = content.indexOf("==/UserScript==");
        if (metaStart >= 0 && metaEnd > metaStart) {
            String before = content.substring(0, metaStart);
            String header = content.substring(metaStart, metaEnd);
            String after = content.substring(metaEnd);
            Pattern directivePattern = Pattern.compile(
                "(?i)^[ \\t]*(?://+[ \\t]*)*@(?:acid-enabled|enabled)(?:[ \\t]+.*)?$"
            );
            StringBuilder rebuiltHeader = new StringBuilder(header.length() + directive.length() + 4);
            boolean replaced = false;
            int pos = 0;
            int len = header.length();
            while (pos < len) {
                int nl = header.indexOf('\n', pos);
                int lineEnd = nl >= 0 ? nl : len;
                String rawLine = header.substring(pos, lineEnd);
                String lineNoCr = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
                String lineBreak = nl >= 0 ? (rawLine.endsWith("\r") ? "\r\n" : "\n") : "";
                if (directivePattern.matcher(lineNoCr).matches()) {
                    if (!replaced) {
                        rebuiltHeader.append(directive).append(lineBreak);
                        replaced = true;
                    }
                } else {
                    rebuiltHeader.append(rawLine);
                    if (nl >= 0) rebuiltHeader.append('\n');
                }
                pos = nl >= 0 ? nl + 1 : len;
            }
            if (replaced) {
                return before + rebuiltHeader.toString() + after;
            }
            int lineStart = content.lastIndexOf('\n', metaEnd);
            if (lineStart >= metaStart) {
                return content.substring(0, lineStart + 1) + directive + "\n" + content.substring(lineStart + 1);
            }
            return before + header + "\n" + directive + "\n" + after;
        }
        return directive + "\n" + content;
    }

    public static String safeFileName(String name) {
        String base = name != null ? name.trim() : "";
        if (base.isEmpty()) base = "script";
        base = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!base.endsWith(".js")) base += ".user.js";
        return base;
    }

    /**
     * Infers a candidate {@code .user.js} filename from an HTTP(S) URL path, or returns empty
     * when the URL has no meaningful script filename segment.
     */
    public static String inferFileNameFromUrl(String urlStr) {
        if (urlStr == null || urlStr.trim().isEmpty()) return "";
        try {
            String path = new java.net.URI(urlStr.trim()).getPath();
            if (path == null || path.isEmpty()) return "";
            while (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            int slash = path.lastIndexOf('/');
            String seg = (slash >= 0) ? path.substring(slash + 1) : path;
            seg = seg.trim();
            if (seg.isEmpty()) return "";
            String lower = seg.toLowerCase(java.util.Locale.ROOT);
            if ("script.user.js".equals(lower) || "script.js".equals(lower)
                    || "index.js".equals(lower) || "code.user.js".equals(lower)
                    || "raw".equals(lower)) {
                return "";
            }
            if (lower.endsWith(".user.js") || lower.endsWith(".js")) {
                return safeFileName(seg);
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Resolves a unique, collision-safe filename for a newly imported userscript.
     *
     * <p>Priority: non-generic {@code suggestedFileName} -> filename inferred from {@code url}
     * -> slug derived from {@code @name} metadata -> content-hash fallback. If a file with the
     * chosen name already exists on disk for a <em>different</em> script ({@code @name}/{@code @namespace}
     * differ), appends a numeric suffix ({@code _2.user.js}, {@code _3.user.js}, ...) so importing
     * another URL never silently overwrites an unrelated script.
     */
    public String resolveImportFileName(String url, String suggestedFileName, String content) {
        return resolveImportFileName(url, suggestedFileName, content, mUserscriptsDir);
    }

    public static String resolveImportFileName(
        String url,
        String suggestedFileName,
        String content,
        File userscriptsDir
    ) {
        UserscriptMeta incomingMeta = UserscriptMeta.parse("script.user.js", content != null ? content : "");

        String candidate = "";
        if (suggestedFileName != null && !suggestedFileName.trim().isEmpty()) {
            String trimmed = suggestedFileName.trim();
            String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
            if (!"script.user.js".equals(lower) && !"script.js".equals(lower)) {
                candidate = safeFileName(trimmed);
            }
        }
        if (candidate.isEmpty()) {
            candidate = inferFileNameFromUrl(url);
        }
        if (candidate.isEmpty() && incomingMeta != null && incomingMeta.name != null) {
            String metaName = incomingMeta.name.trim();
            if (!metaName.isEmpty() && !"script.user.js".equalsIgnoreCase(metaName)
                    && !"Unnamed Script".equalsIgnoreCase(metaName)) {
                String slug = metaName.replaceAll("[^a-zA-Z0-9._-]+", "_")
                    .replaceAll("^_+|_+$", "");
                if (slug.length() > 64) {
                    slug = slug.substring(0, 64);
                }
                if (!slug.isEmpty() && !"script".equalsIgnoreCase(slug)) {
                    candidate = safeFileName(slug);
                }
            }
        }
        if (candidate.isEmpty()) {
            int hash = ((url != null ? url : "") + "\n" + (incomingMeta != null && incomingMeta.name != null ? incomingMeta.name : "")).hashCode();
            candidate = "script_" + Integer.toHexString(hash & 0x7FFFFFFF) + ".user.js";
        }

        if (userscriptsDir == null || !userscriptsDir.exists()) {
            return candidate;
        }

        String stem;
        String ext;
        if (candidate.toLowerCase(java.util.Locale.ROOT).endsWith(".user.js")) {
            stem = candidate.substring(0, candidate.length() - 8);
            ext = ".user.js";
        } else if (candidate.toLowerCase(java.util.Locale.ROOT).endsWith(".js")) {
            stem = candidate.substring(0, candidate.length() - 3);
            ext = ".js";
        } else {
            stem = candidate;
            ext = ".user.js";
        }

        String chosen = candidate;
        for (int n = 2; n <= 999; n++) {
            File existing = new File(userscriptsDir, chosen);
            if (!existing.exists()) {
                return chosen;
            }
            // Allow intentional overwrite/update only if it represents the same script identity
            String existingContent = AcidIo.readFileUtf8OrEmpty(existing, MAX_SCRIPT_BYTES);
            if (!existingContent.isEmpty() && incomingMeta != null && incomingMeta.hasMetadata) {
                UserscriptMeta existingMeta = UserscriptMeta.parse(chosen, existingContent);
                boolean sameName = existingMeta.name != null && incomingMeta.name != null
                    && existingMeta.name.trim().equalsIgnoreCase(incomingMeta.name.trim());
                boolean sameNs = (existingMeta.namespace == null || existingMeta.namespace.trim().isEmpty())
                    || (incomingMeta.namespace == null || incomingMeta.namespace.trim().isEmpty())
                    || existingMeta.namespace.trim().equalsIgnoreCase(incomingMeta.namespace.trim());
                if (sameName && sameNs) {
                    return chosen;
                }
            }
            chosen = stem + "_" + n + ext;
        }
        return stem + "_" + System.currentTimeMillis() + ext;
    }
}
