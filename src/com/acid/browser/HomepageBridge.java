package com.acid.browser;

import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.acid.browser.download.DownloadItem;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Privileged native bridge exposed to trusted local homepages as {@code window.acidHome}
 * (backed by {@code __acid_home_native__}).
 *
 * <p>Gives first-party homepages ({@code file:///android_asset/homepage/index.html} and
 * {@code <workspace>/homepage/**}) direct access to theme state, recent history, top sites,
 * bookmarks CRUD, search engine selection, native browser panels, CORS-free public HTTP fetch,
 * and workspace-persisted KV storage without relaxing global WebView {@code file://} SOP flags.
 */
public class HomepageBridge {

    public static final String JS_INTERFACE_NAME = "__acid_home_native__";
    public static final String API_VERSION = "1.0";
    public static final int MAX_FETCH_BYTES = 2 * 1024 * 1024;
    public static final int MAX_FETCH_TIMEOUT_MS = 20000;
    public static final int MAX_STORAGE_BYTES = 2 * 1024 * 1024;
    public static final String STORAGE_FILE_NAME = "storage.json";

    private static final int MAX_INLINE_ICONS = 36;
    private static final Pattern REQ_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private static final Set<String> ALLOWED_FETCH_METHODS = new HashSet<String>(
        Arrays.asList("GET", "POST", "PUT", "DELETE", "HEAD")
    );
    private static final Set<String> ALLOWED_PANELS = new HashSet<String>(
        Arrays.asList(
            "bookmarks", "history", "downloads", "settings", "agent",
            "tabs", "userscripts", "skills", "adblock", "mcp", "about"
        )
    );
    private static final String[] CAPABILITIES = new String[]{
        "theme", "bookmarks", "history", "topSites", "tabs",
        "downloads", "searchEngine", "panels", "fetch", "storage"
    };

    /** Browser host callbacks consumed by {@link HomepageBridge}. */
    public interface Host {
        boolean isDarkMode();
        int getThemeMode();
        String getLanguageCode();
        BrowserDataStore getDataStore();
        File getWorkspaceDir();
        String getFaviconDataUriFast(String url);
        JSONArray getOpenTabsJson();
        boolean isUrlTrustedHomepage(String url);
        void onThemeManagedChanged(HomepageBridge bridge, boolean managed);
        boolean openPanel(String panelName);
        boolean openTab(String url, boolean background);
        void navigateSearch(HomepageBridge bridge, String query);
    }

    private static final Object STORAGE_LOCK = new Object();
    private static String sStorageCachePath = null;
    private static long sStorageCacheLastModified = -1L;
    private static long sStorageCacheLength = -1L;
    private static JSONObject sStorageCache = null;

    private final Handler mMainHandler;
    private final Host mHost;
    private WeakReference<WebView> mWebViewRef = new WeakReference<WebView>(null);
    private volatile boolean mTrustedHomepageActive = false;
    private final AtomicLong mNavGeneration = new AtomicLong(1L);

    public HomepageBridge(Handler mainHandler, Host host) {
        if (mainHandler != null) {
            mMainHandler = mainHandler;
        } else {
            Handler fallback = null;
            try {
                Looper main = Looper.getMainLooper();
                if (main != null) {
                    fallback = new Handler(main);
                }
            } catch (Throwable ignored) {}
            mMainHandler = fallback;
        }
        mHost = host;
    }

    public void attachWebView(WebView webView) {
        mWebViewRef = new WeakReference<WebView>(webView);
    }

    public void setTrustedHomepageActive(boolean active) {
        mTrustedHomepageActive = active;
    }

    public long bumpNavGeneration() {
        return mNavGeneration.incrementAndGet();
    }

    public static String themeModeCode(int mode) {
        if (mode == AcidSettings.THEME_LIGHT) return "light";
        if (mode == AcidSettings.THEME_DARK) return "dark";
        return "system";
    }

    // =========================================================================
    // JavascriptInterface Entry Points
    // =========================================================================

    @JavascriptInterface
    public String getInfo() {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("version", API_VERSION);
            out.put("lang", safeLang());
            out.put("dark", mHost != null && mHost.isDarkMode());
            out.put("themeMode", themeModeCode(mHost != null ? mHost.getThemeMode() : AcidSettings.THEME_SYSTEM));
            JSONArray caps = new JSONArray();
            for (String c : CAPABILITIES) {
                caps.put(c);
            }
            out.put("capabilities", caps);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getTheme() {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("dark", mHost != null && mHost.isDarkMode());
            out.put("mode", themeModeCode(mHost != null ? mHost.getThemeMode() : AcidSettings.THEME_SYSTEM));
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String setThemeManaged(final boolean managed) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        final long expectedGen = mNavGeneration.get();
        runIfTrustedOnUiThread(expectedGen, new Runnable() {
            @Override
            public void run() {
                if (mHost != null) {
                    mHost.onThemeManagedChanged(HomepageBridge.this, managed);
                }
            }
        });
        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("managed", managed);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getBookmarks() {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        try {
            List<BrowserDataStore.EntryItem> items = store.loadBookmarks();
            JSONArray arr = new JSONArray();
            if (items != null) {
                for (int i = 0; i < items.size(); i++) {
                    BrowserDataStore.EntryItem it = items.get(i);
                    if (it == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("title", it.title);
                    o.put("url", it.url);
                    if (it.folder != null && !it.folder.isEmpty()) {
                        o.put("folder", it.folder);
                    }
                    o.put("time", it.time);
                    if (i < MAX_INLINE_ICONS) {
                        String icon = fastIcon(it.url);
                        if (icon != null) o.put("cachedIcon", icon);
                    }
                    arr.put(o);
                }
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("items", arr);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getRecentHistory(int limit) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        int capped = limit <= 0 ? 20 : Math.min(limit, 200);
        try {
            List<BrowserDataStore.EntryItem> items = store.loadHistoryPage(capped, 0, null);
            JSONArray arr = new JSONArray();
            if (items != null) {
                for (int i = 0; i < items.size(); i++) {
                    BrowserDataStore.EntryItem it = items.get(i);
                    if (it == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("title", it.title);
                    o.put("url", it.url);
                    o.put("time", it.time);
                    if (i < MAX_INLINE_ICONS) {
                        String icon = fastIcon(it.url);
                        if (icon != null) o.put("cachedIcon", icon);
                    }
                    arr.put(o);
                }
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("items", arr);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getTopSites(int limit) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        int capped = limit <= 0 ? 12 : Math.min(limit, 50);
        try {
            List<HistoryStoreBackend.TopSiteEntry> items = store.loadTopSites(capped);
            JSONArray arr = new JSONArray();
            if (items != null) {
                for (int i = 0; i < items.size(); i++) {
                    HistoryStoreBackend.TopSiteEntry it = items.get(i);
                    if (it == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("title", it.title);
                    o.put("url", it.url);
                    o.put("time", it.lastVisitTime);
                    o.put("visits", it.visitCount);
                    if (i < MAX_INLINE_ICONS) {
                        String icon = fastIcon(it.url);
                        if (icon != null) o.put("cachedIcon", icon);
                    }
                    arr.put(o);
                }
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("items", arr);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getTabs() {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        try {
            JSONArray tabs = mHost != null ? mHost.getOpenTabsJson() : null;
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("items", tabs != null ? tabs : new JSONArray());
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getDownloads(int limit) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        int capped = limit <= 0 ? 20 : Math.min(limit, 100);
        try {
            List<DownloadItem> items = store.loadDownloads();
            JSONArray arr = new JSONArray();
            if (items != null) {
                int count = Math.min(items.size(), capped);
                for (int i = 0; i < count; i++) {
                    DownloadItem it = items.get(i);
                    if (it == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("id", it.downloadId);
                    o.put("fileName", it.fileName != null ? it.fileName : "");
                    o.put("url", it.url != null ? it.url : "");
                    o.put("mimeType", it.mimeType != null ? it.mimeType : "");
                    o.put("contentLength", it.contentLength);
                    o.put("downloadedBytes", it.downloadedBytes);
                    o.put("status", it.status);
                    o.put("timestamp", it.timestamp);
                    arr.put(o);
                }
            }
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("items", arr);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String addBookmark(String title, String url, String folder) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        if (!isAllowedWebUrl(url)) {
            return errorJson("INVALID_URL", "Only http:// or https:// bookmark URLs are allowed");
        }
        try {
            String cleanUrl = url.trim();
            String cleanTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : cleanUrl;
            store.addBookmark(cleanTitle, cleanUrl, folder != null ? folder : "");
            JSONObject out = new JSONObject();
            out.put("ok", true);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String removeBookmark(String url) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        if (url == null || url.trim().isEmpty()) {
            return errorJson("INVALID_URL", "Bookmark URL is empty");
        }
        try {
            int removed = store.removeBookmarkByUrl(url);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("removed", removed);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String getSearchEngine() {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        try {
            int idx = store.getSearchEngineIndex();
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("index", idx);
            out.put("code", AcidSettings.SEARCH_ENGINE.indexToCode(idx));
            out.put("name", AcidSettings.SEARCH_ENGINE.indexToLabel(idx));
            out.put("customUrl", store.getCustomSearchEngineUrl());
            JSONArray engines = new JSONArray();
            String[] codes = AcidSettings.SEARCH_ENGINE.codes;
            String[] labels = AcidSettings.SEARCH_ENGINE.displayLabels;
            for (int i = 0; i < codes.length; i++) {
                JSONObject e = new JSONObject();
                e.put("index", i);
                e.put("code", codes[i]);
                e.put("name", i < labels.length ? labels[i] : codes[i]);
                engines.put(e);
            }
            out.put("engines", engines);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String setSearchEngine(String codeOrIndex) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        BrowserDataStore store = mHost != null ? mHost.getDataStore() : null;
        if (store == null) return errorJson("UNAVAILABLE", "DataStore unavailable");
        int resolved = resolveSearchEngineIndex(codeOrIndex);
        if (resolved < 0) {
            return errorJson("INVALID_ARGUMENT", "Unknown search engine: " + codeOrIndex);
        }
        try {
            store.setSearchEngineIndex(resolved);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("index", resolved);
            out.put("code", AcidSettings.SEARCH_ENGINE.indexToCode(resolved));
            out.put("name", AcidSettings.SEARCH_ENGINE.indexToLabel(resolved));
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String search(final String query) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (query == null || query.trim().isEmpty()) {
            return errorJson("INVALID_ARGUMENT", "Search query is empty");
        }
        final String cleanQuery = query.trim();
        final long expectedGen = mNavGeneration.get();
        runIfTrustedOnUiThread(expectedGen, new Runnable() {
            @Override
            public void run() {
                if (mHost != null) {
                    mHost.navigateSearch(HomepageBridge.this, cleanQuery);
                }
            }
        });
        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String openPanel(final String panelName) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (panelName == null) return errorJson("INVALID_PANEL", "Panel name is required");
        final String norm = panelName.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_PANELS.contains(norm)) {
            return errorJson("INVALID_PANEL", "Unsupported panel: " + panelName);
        }
        final long expectedGen = mNavGeneration.get();
        runIfTrustedOnUiThread(expectedGen, new Runnable() {
            @Override
            public void run() {
                if (mHost != null) {
                    mHost.openPanel(norm);
                }
            }
        });
        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("panel", norm);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String openTab(final String url, final boolean background) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (!isAllowedWebUrl(url)) {
            return errorJson("INVALID_URL", "Only http:// or https:// URLs are allowed");
        }
        final String cleanUrl = url.trim();
        final long expectedGen = mNavGeneration.get();
        runIfTrustedOnUiThread(expectedGen, new Runnable() {
            @Override
            public void run() {
                if (mHost != null) {
                    mHost.openTab(cleanUrl, background);
                }
            }
        });
        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    @JavascriptInterface
    public String storageGet(String key) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (key == null || key.isEmpty()) {
            return errorJson("INVALID_KEY", "Storage key must be non-empty");
        }
        synchronized (STORAGE_LOCK) {
            try {
                JSONObject store = loadStorageLocked();
                boolean found = containsKey(store, key);
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("found", found);
                if (found) {
                    Object val = store.opt(key);
                    out.put("value", val == null ? JSONObject.NULL : val);
                }
                return out.toString();
            } catch (Exception e) {
                return errorJson("STORAGE_ERROR", e.getMessage());
            }
        }
    }

    @JavascriptInterface
    public String storageSet(String key, String valueJson) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (key == null || key.isEmpty()) {
            return errorJson("INVALID_KEY", "Storage key must be non-empty");
        }
        Object decodedValue;
        try {
            JSONObject wrapper = new JSONObject(valueJson != null ? valueJson : "{}");
            decodedValue = wrapper.has("v") ? wrapper.opt("v") : JSONObject.NULL;
            if (decodedValue == null) decodedValue = JSONObject.NULL;
        } catch (Exception e) {
            return errorJson("INVALID_JSON", "Malformed storage value payload");
        }
        synchronized (STORAGE_LOCK) {
            try {
                JSONObject store = loadStorageLocked();
                Object prev = store.opt(key);
                boolean hadPrev = containsKey(store, key);
                store.put(key, decodedValue);
                String serialized = store.toString();
                if (serialized.getBytes(StandardCharsets.UTF_8).length > MAX_STORAGE_BYTES) {
                    rollbackStorageKey(store, key, hadPrev, prev);
                    return errorJson("QUOTA_EXCEEDED", "Homepage storage limit (2 MB) exceeded");
                }
                if (!persistStorageLocked(serialized)) {
                    rollbackStorageKey(store, key, hadPrev, prev);
                    return errorJson("STORAGE_ERROR", "Failed to write homepage storage");
                }
                JSONObject out = new JSONObject();
                out.put("ok", true);
                return out.toString();
            } catch (Exception e) {
                return errorJson("STORAGE_ERROR", e.getMessage());
            }
        }
    }

    @JavascriptInterface
    public String storageRemove(String key) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (key == null || key.isEmpty()) {
            return errorJson("INVALID_KEY", "Storage key must be non-empty");
        }
        synchronized (STORAGE_LOCK) {
            try {
                JSONObject store = loadStorageLocked();
                if (containsKey(store, key)) {
                    Object prev = store.opt(key);
                    store.remove(key);
                    if (!persistStorageLocked(store.toString())) {
                        rollbackStorageKey(store, key, true, prev);
                        return errorJson("STORAGE_ERROR", "Failed to write homepage storage");
                    }
                }
                JSONObject out = new JSONObject();
                out.put("ok", true);
                return out.toString();
            } catch (Exception e) {
                return errorJson("STORAGE_ERROR", e.getMessage());
            }
        }
    }

    @JavascriptInterface
    public String storageKeys() {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        synchronized (STORAGE_LOCK) {
            try {
                JSONObject store = loadStorageLocked();
                JSONArray keys = new JSONArray();
                Iterator<String> it = store.keys();
                while (it.hasNext()) {
                    keys.put(it.next());
                }
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("keys", keys);
                return out.toString();
            } catch (Exception e) {
                return errorJson("STORAGE_ERROR", e.getMessage());
            }
        }
    }

    @JavascriptInterface
    public String startFetch(final String reqId, final String url, final String optionsJson) {
        if (!mTrustedHomepageActive) return errorJson("FORBIDDEN", "Untrusted page");
        if (reqId == null || !REQ_ID_PATTERN.matcher(reqId).matches()) {
            return errorJson("INVALID_REQUEST", "Invalid fetch request id");
        }
        if (!isAllowedWebUrl(url)) {
            return errorJson("INVALID_URL", "Only http:// or https:// URLs are allowed");
        }
        final String cleanUrl = url.trim();
        try {
            AcidHttp.REMOTE_FETCH_VALIDATOR.validate(new URL(cleanUrl));
        } catch (Exception e) {
            return errorJson("BLOCKED_URL", e.getMessage() != null ? e.getMessage() : "Blocked fetch URL");
        }

        final String method;
        final Map<String, String> reqHeaders = new HashMap<String, String>();
        final byte[] bodyBytes;
        final int timeoutMs;
        try {
            JSONObject opts = (optionsJson != null && !optionsJson.trim().isEmpty())
                ? new JSONObject(optionsJson)
                : new JSONObject();
            String rawMethod = opts.optString("method", "GET").trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_FETCH_METHODS.contains(rawMethod)) {
                return errorJson("INVALID_METHOD", "Unsupported HTTP method: " + rawMethod);
            }
            method = rawMethod;
            JSONObject hdrObj = opts.optJSONObject("headers");
            if (hdrObj != null) {
                Iterator<String> keys = hdrObj.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    if (k == null || k.trim().isEmpty()) continue;
                    String v = hdrObj.optString(k, "");
                    if (!k.contains("\r") && !k.contains("\n") && !v.contains("\r") && !v.contains("\n")) {
                        reqHeaders.put(k.trim(), v);
                    }
                }
            }
            String bodyStr = opts.has("body") && !opts.isNull("body") ? opts.optString("body", null) : null;
            bodyBytes = (bodyStr != null && ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)))
                ? bodyStr.getBytes(StandardCharsets.UTF_8)
                : null;
            int rawTimeout = opts.optInt("timeoutMs", 15000);
            timeoutMs = Math.max(1000, Math.min(MAX_FETCH_TIMEOUT_MS, rawTimeout));
        } catch (Exception e) {
            return errorJson("INVALID_OPTIONS", "Malformed fetch options JSON");
        }

        final long expectedGen = mNavGeneration.get();
        AcidAsync.run(new Runnable() {
            @Override
            public void run() {
                JSONObject result = executeFetchSync(cleanUrl, method, reqHeaders, bodyBytes, timeoutMs);
                deliverFetchResult(reqId, expectedGen, result);
            }
        });

        try {
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("reqId", reqId);
            return out.toString();
        } catch (Exception e) {
            return errorJson("INTERNAL_ERROR", e.getMessage());
        }
    }

    // =========================================================================
    // Client JS Shim Generator
    // =========================================================================

    public static String buildClientShimJs(boolean dark, String themeModeCode, String lang) {
        String safeTheme = dark ? "dark" : "light";
        String safeMode = ("light".equals(themeModeCode) || "dark".equals(themeModeCode)) ? themeModeCode : "system";
        String safeLang = "en".equals(lang) ? "en" : "zh";
        return "(function(){"
            + "try{"
            + "window.__ACID_THEME=" + JSONObject.quote(safeTheme) + ";"
            + "window.__ACID_THEME_MODE=" + JSONObject.quote(safeMode) + ";"
            + "window.__ACID_LANG=" + JSONObject.quote(safeLang) + ";"
            + "if(document.documentElement){document.documentElement.setAttribute('data-acid-theme',window.__ACID_THEME);}"
            + "if(!window.__acidThemeListeners){window.__acidThemeListeners=[];}"
            + "if(!window.__updateAcidTheme){"
            + "  window.__updateAcidTheme=function(isDark,mode){"
            + "    var t=isDark?'dark':'light';"
            + "    var m=(mode==='light'||mode==='dark'||mode==='system')?mode:(isDark?'dark':'light');"
            + "    window.__ACID_THEME=t;"
            + "    window.__ACID_THEME_MODE=m;"
            + "    if(document.documentElement){document.documentElement.setAttribute('data-acid-theme',t);}"
            + "    var ls=window.__acidThemeListeners||[];"
            + "    for(var i=0;i<ls.length;i++){try{ls[i]({dark:!!isDark,theme:t,mode:m});}catch(e){}}"
            + "    try{window.dispatchEvent(new CustomEvent('acid:themechange',{detail:{dark:!!isDark,theme:t,mode:m}}));}catch(e){}"
            + "  };"
            + "}"
            + "if(window.acidHome&&window.acidHome.__initialized){return;}"
            + "var _pendingFetch={};"
            + "var _fetchSeq=1;"
            + "window.__acidHomeResolveFetch=function(reqId,payload){"
            + "  var cb=_pendingFetch[reqId];"
            + "  if(!cb)return;"
            + "  delete _pendingFetch[reqId];"
            + "  if(payload&&payload.ok){payload.ok=!!payload.okStatus;cb.resolve(payload);}else{cb.reject(new Error((payload&&payload.error)||'Fetch failed'));}"
            + "};"
            + "function _nb(){return window." + JS_INTERFACE_NAME + ";}"
            + "function _call(fn){"
            + "  var b=_nb();"
            + "  if(!b||typeof b[fn]!=='function'){return{ok:false,code:'UNAVAILABLE',error:'Homepage native bridge unavailable'};}"
            + "  var args=[];for(var i=1;i<arguments.length;i++){args.push(arguments[i]);}"
            + "  try{return JSON.parse(b[fn].apply(b,args));}catch(e){return{ok:false,code:'ERROR',error:String(e)};}"
            + "}"
            + "function _unwrapItems(res){return(res&&res.ok&&Array.isArray(res.items))?res.items:[];}"
            + "var api={"
            + "  __initialized:true,"
            + "  version:" + JSONObject.quote(API_VERSION) + ","
            + "  capabilities:" + buildCapabilitiesJsArray() + ","
            + "  getInfo:function(){return _call('getInfo');},"
            + "  getTheme:function(){var r=_call('getTheme');if(r&&r.ok){return{dark:!!r.dark,theme:r.dark?'dark':'light',mode:r.mode||'system'};}return{dark:window.__ACID_THEME==='dark',theme:window.__ACID_THEME||'light',mode:window.__ACID_THEME_MODE||'system'};},"
            + "  getLang:function(){return window.__ACID_LANG||'zh';},"
            + "  setThemeManaged:function(m){var r=_call('setThemeManaged',!!m);if(document.documentElement){document.documentElement.setAttribute('data-acid-theme-managed',m?'true':'false');}return !!(r&&r.ok);},"
            + "  onThemeChange:function(fn){if(typeof fn!=='function')return function(){};window.__acidThemeListeners.push(fn);return function(){var ls=window.__acidThemeListeners;var idx=ls.indexOf(fn);if(idx>=0)ls.splice(idx,1);};},"
            + "  getBookmarks:function(){return _unwrapItems(_call('getBookmarks'));},"
            + "  getRecentHistory:function(limit){return _unwrapItems(_call('getRecentHistory',typeof limit==='number'?limit:20));},"
            + "  getTopSites:function(limit){return _unwrapItems(_call('getTopSites',typeof limit==='number'?limit:12));},"
            + "  getTabs:function(){return _unwrapItems(_call('getTabs'));},"
            + "  getDownloads:function(limit){return _unwrapItems(_call('getDownloads',typeof limit==='number'?limit:20));},"
            + "  addBookmark:function(title,url,folder){var r=_call('addBookmark',title||'',url||'',folder||'');return !!(r&&r.ok);},"
            + "  removeBookmark:function(url){var r=_call('removeBookmark',url||'');return (r&&r.ok)?(r.removed||0):0;},"
            + "  getSearchEngine:function(){return _call('getSearchEngine');},"
            + "  setSearchEngine:function(codeOrIndex){return _call('setSearchEngine',String(codeOrIndex));},"
            + "  search:function(q){var r=_call('search',q||'');return !!(r&&r.ok);},"
            + "  openPanel:function(name){var r=_call('openPanel',name||'');return !!(r&&r.ok);},"
            + "  openTab:function(url,background){var r=_call('openTab',url||'',!!background);return !!(r&&r.ok);},"
            + "  storageGet:function(key,defVal){var r=_call('storageGet',String(key||''));return(r&&r.ok&&r.found)?r.value:defVal;},"
            + "  storageSet:function(key,val){if(typeof val==='undefined'){return api.storageRemove(key);}var payload=JSON.stringify({v:val===undefined?null:val});var r=_call('storageSet',String(key||''),payload);return !!(r&&r.ok);},"
            + "  storageRemove:function(key){var r=_call('storageRemove',String(key||''));return !!(r&&r.ok);},"
            + "  storageKeys:function(){var r=_call('storageKeys');return(r&&r.ok&&Array.isArray(r.keys))?r.keys:[];},"
            + "  fetch:function(url,options){"
            + "    return new Promise(function(resolve,reject){"
            + "      var reqId='hf_'+(_fetchSeq++);"
            + "      _pendingFetch[reqId]={resolve:resolve,reject:reject};"
            + "      var res=_call('startFetch',reqId,String(url||''),JSON.stringify(options||{}));"
            + "      if(!res||!res.ok){delete _pendingFetch[reqId];reject(new Error((res&&res.error)||'Failed to start fetch'));}"
            + "    });"
            + "  },"
            + "  fetchJson:function(url,options){"
            + "    return api.fetch(url,options).then(function(resp){"
            + "      if(!resp.ok){throw new Error('HTTP '+resp.status);}"
            + "      return JSON.parse(resp.text);"
            + "    });"
            + "  }"
            + "};"
            + "try{Object.defineProperty(window,'acidHome',{value:api,writable:false,configurable:false});}catch(e){window.acidHome=api;}"
            + "function _syncThemeMeta(){"
            + "  try{"
            + "    var m=document.querySelector('meta[name=\"acid-theme-aware\"][content=\"true\"]');"
            + "    var attr=document.documentElement&&document.documentElement.getAttribute('data-acid-theme-managed')==='true';"
            + "    if(m||attr){api.setThemeManaged(true);}"
            + "  }catch(e){}"
            + "}"
            + "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',_syncThemeMeta,{once:true});}else{_syncThemeMeta();}"
            + "}catch(e){}"
            + "})();";
    }

    private static String buildCapabilitiesJsArray() {
        JSONArray arr = new JSONArray();
        for (String c : CAPABILITIES) {
            arr.put(c);
        }
        return arr.toString();
    }

    // =========================================================================
    // Internal Helpers
    // =========================================================================

    private String safeLang() {
        String lang = mHost != null ? mHost.getLanguageCode() : null;
        return "en".equals(lang) ? "en" : "zh";
    }

    private String fastIcon(String url) {
        if (mHost == null || url == null || url.isEmpty()) return null;
        return mHost.getFaviconDataUriFast(url);
    }

    private static boolean isAllowedWebUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return false;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            return scheme != null
                && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int resolveSearchEngineIndex(String raw) {
        if (raw == null) return -1;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return -1;
        try {
            int idx = Integer.parseInt(trimmed);
            if (idx >= 0 && idx < AcidSettings.SEARCH_ENGINE.codes.length) {
                return idx;
            }
            return -1;
        } catch (NumberFormatException ignored) {}
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String[] codes = AcidSettings.SEARCH_ENGINE.codes;
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equalsIgnoreCase(lower)) {
                return i;
            }
        }
        if ("ddg".equals(lower)) {
            return AcidSettings.SEARCH_ENGINE.codeToIndex("duckduckgo");
        }
        return -1;
    }

    private void runIfTrustedOnUiThread(final long expectedGen, final Runnable action) {
        Runnable guarded = new Runnable() {
            @Override
            public void run() {
                if (!mTrustedHomepageActive || mNavGeneration.get() != expectedGen) {
                    return;
                }
                WebView wv = mWebViewRef.get();
                if (wv != null && mHost != null && !mHost.isUrlTrustedHomepage(wv.getUrl())) {
                    return;
                }
                action.run();
            }
        };
        if (mMainHandler != null) {
            mMainHandler.post(guarded);
        } else {
            AcidAsync.postToMain(guarded);
        }
    }

    private File getStorageFile() {
        File ws = mHost != null ? mHost.getWorkspaceDir() : null;
        if (ws == null) return null;
        return new File(new File(ws, "homepage"), STORAGE_FILE_NAME);
    }

    private static String canonicalStoragePath(File f) {
        if (f == null) return "";
        try {
            return f.getCanonicalPath();
        } catch (IOException e) {
            return f.getAbsolutePath();
        }
    }

    private static void rollbackStorageKey(JSONObject store, String key, boolean hadPrev, Object prev) {
        if (store == null || key == null) return;
        try {
            if (hadPrev) {
                store.put(key, prev == null ? JSONObject.NULL : prev);
            } else {
                store.remove(key);
            }
        } catch (Exception ignored) {}
    }

    private JSONObject loadStorageLocked() throws Exception {
        File f = getStorageFile();
        if (f == null) throw new IOException("Workspace directory unavailable");
        String pathKey = canonicalStoragePath(f);
        boolean exists = f.exists() && f.isFile();
        long mtime = exists ? f.lastModified() : -1L;
        long len = exists ? f.length() : -1L;
        if (sStorageCache != null && pathKey.equals(sStorageCachePath)
                && mtime == sStorageCacheLastModified && len == sStorageCacheLength) {
            return sStorageCache;
        }
        sStorageCachePath = pathKey;
        sStorageCacheLastModified = mtime;
        sStorageCacheLength = len;
        if (exists && len > 0 && len <= MAX_STORAGE_BYTES) {
            String raw = AcidIo.readFileUtf8OrEmpty(f, MAX_STORAGE_BYTES);
            if (!raw.trim().isEmpty()) {
                sStorageCache = new JSONObject(raw);
                return sStorageCache;
            }
        }
        sStorageCache = new JSONObject();
        return sStorageCache;
    }

    private boolean persistStorageLocked(String serialized) {
        File f = getStorageFile();
        if (f == null) return false;
        if (!AcidIo.writeFileUtf8Safe(f, serialized)) {
            return false;
        }
        sStorageCachePath = canonicalStoragePath(f);
        sStorageCacheLastModified = f.lastModified();
        sStorageCacheLength = f.length();
        return true;
    }

    private static boolean containsKey(JSONObject obj, String key) {
        if (obj == null || key == null) return false;
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            if (key.equals(it.next())) return true;
        }
        return false;
    }

    private JSONObject executeFetchSync(
        String urlStr,
        final String method,
        Map<String, String> headers,
        final byte[] bodyBytes,
        int timeoutMs
    ) {
        HttpURLConnection conn = null;
        try {
            AcidHttp.RedirectListener listener = new AcidHttp.RedirectListener() {
                @Override
                public void onConnectionOpened(HttpURLConnection c, URL u, Map<String, String> activeHeaders) throws IOException {
                    if (bodyBytes != null && ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method))) {
                        c.setDoOutput(true);
                        c.setFixedLengthStreamingMode(bodyBytes.length);
                        OutputStream os = c.getOutputStream();
                        try {
                            os.write(bodyBytes);
                            os.flush();
                        } finally {
                            AcidIo.closeQuietly(os);
                        }
                    }
                }

                @Override
                public void onConnectionClosing(HttpURLConnection c) {
                    // Nothing extra to track
                }
            };
            conn = AcidHttp.openConnectionWithRedirects(
                urlStr,
                method,
                headers,
                timeoutMs,
                timeoutMs,
                AcidHttp.MAX_REDIRECTS,
                AcidHttp.REMOTE_FETCH_VALIDATOR,
                AcidHttp.SAME_ORIGIN_CREDENTIALS,
                listener
            );
            int status = conn.getResponseCode();
            InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            byte[] body = stream != null ? AcidIo.readBytesCapped(stream, MAX_FETCH_BYTES) : new byte[0];
            String text = new String(body, StandardCharsets.UTF_8);

            JSONObject respHeaders = new JSONObject();
            Map<String, List<String>> hdrMap = conn.getHeaderFields();
            if (hdrMap != null) {
                for (Map.Entry<String, List<String>> entry : hdrMap.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) continue;
                    StringBuilder joined = new StringBuilder();
                    for (int i = 0; i < entry.getValue().size(); i++) {
                        if (i > 0) joined.append(", ");
                        joined.append(entry.getValue().get(i));
                    }
                    respHeaders.put(entry.getKey().toLowerCase(Locale.ROOT), joined.toString());
                }
            }

            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("okStatus", status >= 200 && status < 300);
            out.put("status", status);
            out.put("url", conn.getURL() != null ? conn.getURL().toString() : urlStr);
            out.put("text", text);
            out.put("headers", respHeaders);
            return out;
        } catch (Exception e) {
            return parseErrorToJson("FETCH_ERROR", e.getMessage() != null ? e.getMessage() : "Request failed");
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    private void deliverFetchResult(final String reqId, final long expectedGen, final JSONObject payload) {
        final String js = "try{if(window.__acidHomeResolveFetch){window.__acidHomeResolveFetch("
            + JSONObject.quote(reqId) + "," + payload.toString() + ");}}catch(e){}";
        runIfTrustedOnUiThread(expectedGen, new Runnable() {
            @Override
            public void run() {
                WebView wv = mWebViewRef.get();
                if (wv != null) {
                    wv.evaluateJavascript(js, null);
                }
            }
        });
    }

    private static JSONObject parseErrorToJson(String code, String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("code", code != null ? code : "ERROR");
            o.put("error", message != null ? message : "Unknown error");
        } catch (Exception ignored) {}
        return o;
    }

    private static String errorJson(String code, String message) {
        return parseErrorToJson(code, message).toString();
    }
}
