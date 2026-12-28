package com.acid.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.FileObserver;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import com.acid.browser.download.DownloadItem;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Data repository for browser bookmarks, browsing history, and global user preferences.
 *
 * Parsing policy: one corrupt record must never invalidate the whole collection. Every
 * element is decoded inside its own try/catch and skipped (with a log line) when it is
 * unreadable, so a single bad entry cannot silently wipe or freeze user data.
 */
public class BrowserDataStore {

    private static final String TAG = "AcidDataStore";

    public static final String PREF_NAME = "acid_browser_data";
    public static final String PREF_BOOKMARKS = BookmarkRepository.PREF_BOOKMARKS;
    public static final String PREF_HISTORY = HistoryRepository.PREF_HISTORY;
    public static final String PREF_DOWNLOADS = "downloads";
    public static final String PREF_SAVED_TABS = TabSessionRepository.PREF_SAVED_TABS;
    private static final String PREF_SETTINGS_PENDING_SYNC = "settings_pending_json_sync";
    private static final String LEGACY_PREF_ACTIVITY = "acid_browser_prefs";

    public static final int SEARCH_BING = 2;
    public static final int SEARCH_CUSTOM = 4;

    public static final String[] SEARCH_ENGINE_URLS = new String[] {
        "https://www.google.com/search?q=%s",
        "https://www.baidu.com/s?wd=%s",
        "https://www.bing.com/search?q=%s",
        "https://duckduckgo.com/?q=%s",
        ""
    };

    public static final int HOME_ACID = 0;
    public static final int HOME_BLANK = 1;
    public static final int HOME_CUSTOM = 2;

    public static class EntryItem {
        public final String title;
        public final String url;
        public final long time;
        public final String folder;

        public EntryItem(String title, String url) {
            this(title, url, 0L, "");
        }

        public EntryItem(String title, String url, long time) {
            this(title, url, time, "");
        }

        public EntryItem(String title, String url, String folder) {
            this(title, url, 0L, folder);
        }

        public EntryItem(String title, String url, long time, String folder) {
            this.title = title != null ? title : "";
            this.url = url != null ? url : "";
            this.time = time;
            this.folder = NetscapeBookmarkCodec.normalizeFolderPath(folder);
        }
    }

    public interface OnSettingsChangedListener {
        void onSettingsChanged();
    }

    public interface OnBookmarksChangedListener {
        void onBookmarksChanged();
    }

    public interface OnHistoryChangedListener {
        void onHistoryChanged();
    }

    public interface CallbackDispatcher {
        void dispatch(Runnable action);
    }

    private final Context mContext;
    private final SharedPreferences mPrimaryPrefsOverride;
    private final SharedPreferences mLegacyPrefsOverride;
    private final Map<AcidSettings.SettingKey<?>, CopyOnWriteArrayList<AcidSettings.KeyObserver<?>>> mKeyObservers =
        new ConcurrentHashMap<AcidSettings.SettingKey<?>, CopyOnWriteArrayList<AcidSettings.KeyObserver<?>>>();
    private final Map<AcidSettings.BoolKey, StateSource.BoolState> mBoolStateCache =
        new ConcurrentHashMap<AcidSettings.BoolKey, StateSource.BoolState>();
    private File mSettingsJsonFile = null;
    private File mBookmarksJsonFile = null;
    private File mHistoryJsonFile = null;
    private File mWorkspaceDir = null;
    private final BookmarkRepository mBookmarkRepo;
    private final HistoryRepository mHistoryRepo;
    private final TabSessionRepository mTabSessionRepo;
    private OnSettingsChangedListener mSettingsChangedListener = null;
    private CallbackDispatcher mDispatcher = null;
    private FileObserver mFileObserver = null;
    private volatile String mLastSyncedSettingsJson = null;
    private final AtomicLong mSettingsRevision = new AtomicLong(0);
    private final Object mSettingsFileLock = new Object();
    private final Object mSettingsStateLock = new Object();
    private final Object mDownloadsLock = new Object();

    public BrowserDataStore(Context context) {
        mContext = context.getApplicationContext();
        mPrimaryPrefsOverride = null;
        mLegacyPrefsOverride = null;
        mBookmarkRepo = new BookmarkRepository(mContext, null, null);
        mHistoryRepo = new HistoryRepository(mContext, null, null);
        mTabSessionRepo = new TabSessionRepository(mContext, null);
    }

    BrowserDataStore(SharedPreferences primary, SharedPreferences legacy, File settingsJsonFile) {
        this(primary, legacy, settingsJsonFile, null, null);
    }

    BrowserDataStore(SharedPreferences primary, SharedPreferences legacy, File settingsJsonFile, File bookmarksJsonFile) {
        this(primary, legacy, settingsJsonFile, bookmarksJsonFile, null);
    }

    BrowserDataStore(SharedPreferences primary, SharedPreferences legacy, File settingsJsonFile, File bookmarksJsonFile, File historyJsonFile) {
        mContext = null;
        mPrimaryPrefsOverride = primary;
        mLegacyPrefsOverride = legacy;
        mSettingsJsonFile = settingsJsonFile;
        mBookmarksJsonFile = bookmarksJsonFile;
        mHistoryJsonFile = historyJsonFile;
        mBookmarkRepo = new BookmarkRepository(null, primary, bookmarksJsonFile);
        mHistoryRepo = new HistoryRepository(null, primary, historyJsonFile);
        mTabSessionRepo = new TabSessionRepository(null, primary);
    }

    SharedPreferences prefs() {
        return mPrimaryPrefsOverride != null
            ? mPrimaryPrefsOverride
            : mContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    SharedPreferences legacyPrefs() {
        return mLegacyPrefsOverride != null
            ? mLegacyPrefsOverride
            : mContext.getSharedPreferences(LEGACY_PREF_ACTIVITY, Context.MODE_PRIVATE);
    }

    public void setWorkspaceDir(File workspaceDir) {
        if (workspaceDir != null) {
            mWorkspaceDir = workspaceDir;
            if (!workspaceDir.exists()) {
                workspaceDir.mkdirs();
            }
            mSettingsJsonFile = new File(workspaceDir, "settings.json");
            mBookmarksJsonFile = new File(workspaceDir, "bookmarks.json");
            mHistoryJsonFile = new File(workspaceDir, "history.json");
            mBookmarkRepo.setJsonFile(mBookmarksJsonFile);
            mHistoryRepo.setJsonFile(mHistoryJsonFile);
            syncSettingsJsonFile();
            syncBookmarksJsonFile();
            syncHistoryJsonFile();
            syncDefaultHomepage();
            startWatchingSettingsFile();
        }
    }

    public File getWorkspaceDir() {
        return mWorkspaceDir;
    }

    public static final String DEFAULT_HOMEPAGE_MARKER = "<!-- ACID_DEFAULT_HOMEPAGE -->";
    private static final int MAX_OFFICIAL_HOMEPAGE_BYTES = 512 * 1024;

    public void syncDefaultHomepage() {
        if (mWorkspaceDir == null || mContext == null) return;
        File homepageDir = new File(mWorkspaceDir, "homepage");
        File targetIndex = new File(homepageDir, "index.html");
        if (!needsDefaultHomepageSync(targetIndex)) return;
        String bundledHtml = AcidIo.readAssetUtf8OrEmpty(mContext, "homepage/index.html");
        syncDefaultHomepageFile(targetIndex, bundledHtml);
    }

    static boolean needsDefaultHomepageSync(File targetIndex) {
        if (targetIndex == null) return false;
        if (!targetIndex.exists() || targetIndex.length() == 0) {
            return true;
        }
        if (targetIndex.length() > MAX_OFFICIAL_HOMEPAGE_BYTES) {
            return false;
        }
        String existing = AcidIo.readFileUtf8OrEmpty(targetIndex, MAX_OFFICIAL_HOMEPAGE_BYTES);
        return !existing.isEmpty() && existing.contains(DEFAULT_HOMEPAGE_MARKER);
    }

    static boolean syncDefaultHomepageFile(File targetIndex, String bundledHtml) {
        if (targetIndex == null || bundledHtml == null || bundledHtml.isEmpty()) return false;
        if (!targetIndex.exists() || targetIndex.length() == 0) {
            return AcidIo.writeFileUtf8Safe(targetIndex, bundledHtml);
        }
        if (targetIndex.length() > MAX_OFFICIAL_HOMEPAGE_BYTES) {
            return false;
        }
        String existing = AcidIo.readFileUtf8OrEmpty(targetIndex, MAX_OFFICIAL_HOMEPAGE_BYTES);
        if (existing.isEmpty()) {
            return false;
        }
        if (existing.contains(DEFAULT_HOMEPAGE_MARKER) && !bundledHtml.equals(existing)) {
            return AcidIo.writeFileUtf8Safe(targetIndex, bundledHtml);
        }
        return false;
    }

    public synchronized void startWatchingSettingsFile() {
        if (mSettingsJsonFile == null && mBookmarksJsonFile == null) return;
        if (mFileObserver != null) {
            try { mFileObserver.stopWatching(); } catch (Exception e) {}
            mFileObserver = null;
        }
        try {
            File targetFile = mSettingsJsonFile != null ? mSettingsJsonFile : mBookmarksJsonFile;
            File parent = targetFile.getParentFile();
            if (parent != null && parent.exists()) {
                mFileObserver = new FileObserver(parent.getAbsolutePath(), FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO) {
                    @Override
                    public void onEvent(int event, String path) {
                        if (path == null) return;
                        String fileName = new File(path).getName();
                        if ("settings.json".equals(fileName)) {
                            reloadSettingsFromObserver();
                        } else if ("bookmarks.json".equals(fileName)) {
                            mBookmarkRepo.reloadBookmarksFromObserver();
                        }
                    }
                };
                mFileObserver.startWatching();
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not start FileObserver on workspace directory", e);
        }
    }

    /**
     * Stops the inotify FileObserver and releases OS watch descriptors.
     */
    public synchronized void stopWatchingSettingsFile() {
        if (mFileObserver != null) {
            try {
                mFileObserver.stopWatching();
            } catch (Exception ignored) {}
            mFileObserver = null;
        }
    }

    public void setOnSettingsChangedListener(OnSettingsChangedListener l) {
        mSettingsChangedListener = l;
    }

    public boolean hasSettingsChangedListener() {
        return mSettingsChangedListener != null;
    }

    public void setOnBookmarksChangedListener(OnBookmarksChangedListener l) {
        mBookmarkRepo.setOnBookmarksChangedListener(l);
    }

    public void setOnBookmarksMutatedListener(Runnable l) {
        mBookmarkRepo.setOnBookmarksMutatedListener(l);
    }

    public void setOnHistoryChangedListener(OnHistoryChangedListener l) {
        mHistoryRepo.setOnHistoryChangedListener(l);
    }

    public void setCallbackDispatcher(CallbackDispatcher dispatcher) {
        mDispatcher = dispatcher;
        mBookmarkRepo.setCallbackDispatcher(dispatcher);
        mHistoryRepo.setCallbackDispatcher(dispatcher);
    }

    private void dispatchCallback(Runnable action) {
        if (mDispatcher != null) {
            mDispatcher.dispatch(action);
        } else {
            action.run();
        }
    }

    public File getSettingsJsonFile() {
        return mSettingsJsonFile;
    }

    public File getHistoryJsonFile() {
        return mHistoryJsonFile;
    }

    public void syncSettingsJsonFile() {
        synchronized (mSettingsFileLock) {
            if (mSettingsJsonFile == null) return;
            boolean pending;
            synchronized (mSettingsStateLock) {
                pending = prefs().getBoolean(PREF_SETTINGS_PENDING_SYNC, false);
            }
            if (!pending && mSettingsJsonFile.exists()) {
                reloadFromJsonFile(false);
                // Upgrade legacy settings.json files (e.g. dark_mode -> theme_mode) to canonical schema.
                if (needsCanonicalThemeModeUpgrade(mLastSyncedSettingsJson)) {
                    saveToJsonFile();
                }
            } else {
                saveToJsonFile();
            }
        }
    }

    private static boolean needsCanonicalThemeModeUpgrade(String rawJson) {
        if (rawJson == null || rawJson.isEmpty()) return false;
        try {
            return !new JSONObject(rawJson).has(AcidSettings.THEME_MODE.jsonKey);
        } catch (Exception ignored) {
            return false;
        }
    }

    public void syncBookmarksJsonFile() {
        mBookmarkRepo.syncJsonFile();
    }

    public void syncHistoryJsonFile() {
        mHistoryRepo.syncJsonFile();
    }

    // =========================================================================
    // Generic Declarative Settings Accessors & Reactive State Bindings
    // =========================================================================

    public <T> T get(AcidSettings.SettingKey<T> key) {
        return key.read(prefs(), legacyPrefs());
    }

    public <T> boolean set(final AcidSettings.SettingKey<T> key, T value) {
        final T sanitized = key.sanitize(value);
        final boolean changed;
        final long rev;
        synchronized (mSettingsStateLock) {
            T previous = get(key);
            changed = (previous == null) ? (sanitized != null) : !previous.equals(sanitized);

            SharedPreferences.Editor ed = prefs().edit();
            key.write(ed, sanitized);
            if (key.exportToJson) {
                ed.putBoolean(PREF_SETTINGS_PENDING_SYNC, true);
            }
            ed.apply();
            rev = key.exportToJson ? mSettingsRevision.incrementAndGet() : 0L;
        }

        if (key.exportToJson) {
            if (AcidAsync.isMainThread()) {
                AcidAsync.runSerialized(new Runnable() {
                    @Override
                    public void run() {
                        saveToJsonFileForRevision(rev);
                    }
                });
            } else {
                saveToJsonFileForRevision(rev);
            }
        }
        if (changed) {
            notifyKeyObservers(key, sanitized);
        }
        return changed;
    }

    public <T> void observe(AcidSettings.SettingKey<T> key, AcidSettings.KeyObserver<T> observer) {
        if (key == null || observer == null) return;
        CopyOnWriteArrayList<AcidSettings.KeyObserver<?>> list = mKeyObservers.get(key);
        if (list == null) {
            CopyOnWriteArrayList<AcidSettings.KeyObserver<?>> created =
                new CopyOnWriteArrayList<AcidSettings.KeyObserver<?>>();
            CopyOnWriteArrayList<AcidSettings.KeyObserver<?>> existing = mKeyObservers.putIfAbsent(key, created);
            list = existing != null ? existing : created;
        }
        if (!list.contains(observer)) {
            list.add(observer);
        }
    }

    public <T> void unobserve(AcidSettings.SettingKey<T> key, AcidSettings.KeyObserver<T> observer) {
        if (key == null || observer == null) return;
        CopyOnWriteArrayList<AcidSettings.KeyObserver<?>> list = mKeyObservers.get(key);
        if (list != null) {
            list.remove(observer);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> void notifyKeyObservers(final AcidSettings.SettingKey<T> key, final T newVal) {
        final CopyOnWriteArrayList<AcidSettings.KeyObserver<?>> list = mKeyObservers.get(key);
        if (list == null || list.isEmpty()) return;
        dispatchCallback(new Runnable() {
            @Override
            public void run() {
                for (AcidSettings.KeyObserver<?> raw : list) {
                    ((AcidSettings.KeyObserver<T>) raw).onSettingChanged(newVal);
                }
            }
        });
    }

    /**
     * Returns a cached {@link StateSource.BoolState} view over a persisted {@link AcidSettings.BoolKey}
     * so UI switches and menu tiles bind directly to settings without manual listener glue.
     */
    public StateSource.BoolState boolState(final AcidSettings.BoolKey key) {
        StateSource.BoolState cached = mBoolStateCache.get(key);
        if (cached != null) return cached;

        final CopyOnWriteArrayList<StateSource.Observer> stateObservers =
            new CopyOnWriteArrayList<StateSource.Observer>();

        observe(key, new AcidSettings.KeyObserver<Boolean>() {
            @Override
            public void onSettingChanged(Boolean newValue) {
                boolean b = newValue != null && newValue.booleanValue();
                for (StateSource.Observer obs : stateObservers) {
                    obs.onChanged(b);
                }
            }
        });

        StateSource.BoolState created = new StateSource.BoolState() {
            @Override
            public boolean get() {
                return BrowserDataStore.this.get(key).booleanValue();
            }

            @Override
            public void set(boolean value) {
                BrowserDataStore.this.set(key, Boolean.valueOf(value));
            }

            @Override
            public void observe(StateSource.Observer observer) {
                if (observer != null && !stateObservers.contains(observer)) {
                    stateObservers.add(observer);
                }
            }

            @Override
            public void unobserve(StateSource.Observer observer) {
                if (observer != null) {
                    stateObservers.remove(observer);
                }
            }
        };
        StateSource.BoolState race = mBoolStateCache.putIfAbsent(key, created);
        return race != null ? race : created;
    }

    @SuppressWarnings("unchecked")
    private <T> void exportSingleKey(JSONObject out, AcidSettings.SettingKey<T> key) throws Exception {
        key.writeToJson(out, get(key));
    }

    public JSONObject exportToJson() {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < AcidSettings.ALL_KEYS.size(); i++) {
                AcidSettings.SettingKey<?> k = AcidSettings.ALL_KEYS.get(i);
                if (k.exportToJson) {
                    exportSingleKey(o, k);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to export settings to JSON", e);
        }
        return o;
    }

    public void saveToJsonFile() {
        saveToJsonFileForRevision(0);
    }

    private void saveToJsonFileForRevision(long expectedRevision) {
        synchronized (mSettingsFileLock) {
            if (mSettingsJsonFile == null) return;
            if (expectedRevision > 0 && expectedRevision < mSettingsRevision.get()) {
                return;
            }
            try {
                final JSONObject o;
                synchronized (mSettingsStateLock) {
                    o = exportToJson();
                }
                String jsonText = o.toString(2);
                AcidIo.writeFileUtf8(mSettingsJsonFile, jsonText);
                mLastSyncedSettingsJson = jsonText;
                synchronized (mSettingsStateLock) {
                    if (expectedRevision <= 0 || expectedRevision == mSettingsRevision.get()) {
                        prefs().edit().putBoolean(PREF_SETTINGS_PENDING_SYNC, false).apply();
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to save settings.json", e);
            }
        }
    }

    private void reloadSettingsFromObserver() {
        reloadSettingsInternal(false, true);
    }

    private static final class ChangedKeyEntry<T> {
        final AcidSettings.SettingKey<T> key;
        final T newValue;

        ChangedKeyEntry(AcidSettings.SettingKey<T> key, T newValue) {
            this.key = key;
            this.newValue = newValue;
        }

        void notifyOn(BrowserDataStore store) {
            store.notifyKeyObservers(key, newValue);
        }
    }

    private <T> ChangedKeyEntry<T> stageKeyFromJson(
        JSONObject json,
        SharedPreferences.Editor ed,
        AcidSettings.SettingKey<T> key
    ) throws Exception {
        if (!key.exportToJson || !key.hasValueInJson(json)) return null;
        T oldVal = get(key);
        T nextVal = key.parseFromJsonObject(json);
        key.write(ed, nextVal);
        boolean changed = (oldVal == null) ? (nextVal != null) : !oldVal.equals(nextVal);
        return changed ? new ChangedKeyEntry<T>(key, nextVal) : null;
    }

    public boolean reloadFromJsonFile(boolean forceOverwritePending) {
        return reloadSettingsInternal(forceOverwritePending, false);
    }

    /**
     * Applies restored backup settings directly under {@link #mSettingsFileLock} and persists
     * the resulting normalized {@code settings.json} without triggering redundant reloads.
     */
    public void applyRestoredSettingsJson(JSONObject backupSettings, boolean overwriteMode) throws IOException {
        final List<ChangedKeyEntry<?>> changedEntries = new ArrayList<ChangedKeyEntry<?>>();
        synchronized (mSettingsFileLock) {
            try {
                synchronized (mSettingsStateLock) {
                    SharedPreferences.Editor ed = prefs().edit();
                    for (int i = 0; i < AcidSettings.ALL_KEYS.size(); i++) {
                        ChangedKeyEntry<?> diff = applyRestoredSingleKey(
                            backupSettings, overwriteMode, ed, AcidSettings.ALL_KEYS.get(i)
                        );
                        if (diff != null) {
                            changedEntries.add(diff);
                        }
                    }
                    ed.putBoolean(PREF_SETTINGS_PENDING_SYNC, false);
                    ed.apply();
                    mSettingsRevision.incrementAndGet();
                }
                if (mSettingsJsonFile != null) {
                        final JSONObject o;
                    synchronized (mSettingsStateLock) {
                        o = exportToJson();
                    }
                    String jsonText = o.toString(2);
                    AcidIo.writeFileUtf8(mSettingsJsonFile, jsonText);
                    mLastSyncedSettingsJson = jsonText;
                }
            } catch (IOException ioe) {
                throw ioe;
            } catch (Exception e) {
                throw new IOException("恢复浏览器设置失败: " + e.getMessage(), e);
            }
        }
        notifySettingsChangedEntries(changedEntries);
    }

    private <T> ChangedKeyEntry<T> applyRestoredSingleKey(
        JSONObject backupSettings,
        boolean overwriteMode,
        SharedPreferences.Editor ed,
        AcidSettings.SettingKey<T> key
    ) throws Exception {
        if (!key.exportToJson) return null;
        T oldVal = get(key);
        final T nextVal;
        if (key.hasValueInJson(backupSettings)) {
            nextVal = key.parseFromJsonObject(backupSettings);
        } else if (overwriteMode) {
            nextVal = key.defaultValue;
        } else {
            nextVal = oldVal;
        }
        key.write(ed, nextVal);
        boolean changed = (oldVal == null) ? (nextVal != null) : !oldVal.equals(nextVal);
        return changed ? new ChangedKeyEntry<T>(key, nextVal) : null;
    }

    private void notifySettingsChangedEntries(List<ChangedKeyEntry<?>> changedEntries) {
        for (int i = 0; i < changedEntries.size(); i++) {
            changedEntries.get(i).notifyOn(this);
        }
        if (mSettingsChangedListener != null) {
            dispatchCallback(new Runnable() {
                @Override
                public void run() {
                    if (mSettingsChangedListener != null) {
                        mSettingsChangedListener.onSettingsChanged();
                    }
                }
            });
        }
    }

    private boolean reloadSettingsInternal(boolean forceOverwritePending, boolean checkObserverBaseline) {
        final List<ChangedKeyEntry<?>> changedEntries = new ArrayList<ChangedKeyEntry<?>>();
        synchronized (mSettingsFileLock) {
            if (mSettingsJsonFile == null || !mSettingsJsonFile.exists()) return false;
            if (!forceOverwritePending) {
                synchronized (mSettingsStateLock) {
                    if (prefs().getBoolean(PREF_SETTINGS_PENDING_SYNC, false)) {
                        return false;
                    }
                }
            }
            try {
                String content = AcidIo.readFileUtf8(mSettingsJsonFile);
                if (checkObserverBaseline && content.equals(mLastSyncedSettingsJson)) {
                    return false;
                }
                JSONObject o = new JSONObject(content);
                mLastSyncedSettingsJson = content;

                synchronized (mSettingsStateLock) {
                    SharedPreferences.Editor ed = prefs().edit();
                    for (int i = 0; i < AcidSettings.ALL_KEYS.size(); i++) {
                        ChangedKeyEntry<?> diff = stageKeyFromJson(o, ed, AcidSettings.ALL_KEYS.get(i));
                        if (diff != null) {
                            changedEntries.add(diff);
                        }
                    }
                    ed.putBoolean(PREF_SETTINGS_PENDING_SYNC, false);
                    ed.apply();
                    mSettingsRevision.incrementAndGet();
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to reload settings from " + mSettingsJsonFile, e);
                return false;
            }
        }
        for (int i = 0; i < changedEntries.size(); i++) {
            changedEntries.get(i).notifyOn(this);
        }
        if (mSettingsChangedListener != null) {
            dispatchCallback(new Runnable() {
                @Override
                public void run() {
                    if (mSettingsChangedListener != null) {
                        mSettingsChangedListener.onSettingsChanged();
                    }
                }
            });
        }
        return true;
    }

    // Convenience typed delegates (backed by AcidSettings registry)
    public int getThemeMode() { return get(AcidSettings.THEME_MODE).intValue(); }
    public void setThemeMode(int mode) { set(AcidSettings.THEME_MODE, Integer.valueOf(mode)); }
    public boolean isDarkMode() { return AcidTheme.resolveDarkMode(mContext, getThemeMode()); }
    public boolean isDarkMode(android.content.res.Configuration config) {
        return AcidTheme.resolveDarkMode(config, getThemeMode());
    }
    public void setDarkMode(boolean dark) {
        setThemeMode(dark ? AcidSettings.THEME_DARK : AcidSettings.THEME_LIGHT);
    }

    public boolean isFullscreenEnabled() { return get(AcidSettings.FULLSCREEN_ENABLED).booleanValue(); }
    public void setFullscreenEnabled(boolean enabled) { set(AcidSettings.FULLSCREEN_ENABLED, Boolean.valueOf(enabled)); }

    public boolean isAdBlockEnabled() { return get(AcidSettings.ADBLOCK_ENABLED).booleanValue(); }
    public void setAdBlockEnabled(boolean enabled) { set(AcidSettings.ADBLOCK_ENABLED, Boolean.valueOf(enabled)); }

    public int getAppLaunchPolicy() { return get(AcidSettings.APP_LAUNCH_POLICY).intValue(); }
    public void setAppLaunchPolicy(int policy) { set(AcidSettings.APP_LAUNCH_POLICY, Integer.valueOf(policy)); }

    public int getAdBlockBlockedCount() { return get(AcidSettings.ADBLOCK_BLOCKED_COUNT).intValue(); }
    public void setAdBlockBlockedCount(int count) { set(AcidSettings.ADBLOCK_BLOCKED_COUNT, Integer.valueOf(count)); }

    public String getAdBlockSubscriptionUrl() { return get(AcidSettings.ADBLOCK_SUBSCRIPTION_URL); }
    public void setAdBlockSubscriptionUrl(String url) { set(AcidSettings.ADBLOCK_SUBSCRIPTION_URL, url); }

    public int getSearchEngineIndex() { return get(AcidSettings.SEARCH_ENGINE).intValue(); }
    public void setSearchEngineIndex(int index) { set(AcidSettings.SEARCH_ENGINE, Integer.valueOf(index)); }

    public String getCustomSearchEngineUrl() { return get(AcidSettings.SEARCH_ENGINE_CUSTOM_URL); }
    public void setCustomSearchEngineUrl(String url) { set(AcidSettings.SEARCH_ENGINE_CUSTOM_URL, url); }

    private static boolean isValidSearchTemplate(String template) {
        if (template == null) return false;
        String trimmed = template.trim();
        if (trimmed.isEmpty()) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7F) return false;
        }
        return AcidHttp.isAllowedHttpUrl(trimmed.replace("%s", "q"));
    }

    public String buildSearchUrl(String query) {
        if (query == null) query = "";
        int idx = getSearchEngineIndex();
        String template = null;
        if (idx >= 0 && idx < SEARCH_ENGINE_URLS.length - 1) {
            template = SEARCH_ENGINE_URLS[idx];
        } else if (idx == SEARCH_CUSTOM) {
            String custom = getCustomSearchEngineUrl();
            if (isValidSearchTemplate(custom)) {
                template = custom.trim();
            }
        }
        if (TextUtils.isEmpty(template)) {
            template = SEARCH_ENGINE_URLS[SEARCH_BING];
        }

        try {
            String encoded = java.net.URLEncoder.encode(query, "UTF-8");
            String result = template.contains("%s")
                ? template.replace("%s", encoded)
                : (template + encoded);
            if (AcidHttp.isAllowedHttpUrl(result)) {
                return result;
            }
            return "https://www.google.com/search?q=" + encoded;
        } catch (Exception e) {
            return SEARCH_ENGINE_URLS[SEARCH_BING].replace("%s", "");
        }
    }

    public int getHomeType() { return get(AcidSettings.HOME_TYPE).intValue(); }
    public void setHomeType(int type) { set(AcidSettings.HOME_TYPE, Integer.valueOf(type)); }

    public int getDownloaderEngine() { return get(AcidSettings.DOWNLOADER_ENGINE).intValue(); }
    public void setDownloaderEngine(int engine) { set(AcidSettings.DOWNLOADER_ENGINE, Integer.valueOf(engine)); }

    public int getLanguageIndex() { return get(AcidSettings.LANGUAGE).intValue(); }
    public void setLanguageIndex(int langIndex) { set(AcidSettings.LANGUAGE, Integer.valueOf(langIndex)); }

    public int getWebTextZoom() { return get(AcidSettings.WEB_TEXT_ZOOM).intValue(); }
    public void setWebTextZoom(int zoom) { set(AcidSettings.WEB_TEXT_ZOOM, Integer.valueOf(zoom)); }

    public String getCustomHomeUrl() { return get(AcidSettings.HOME_CUSTOM_URL); }
    public void setCustomHomeUrl(String url) { set(AcidSettings.HOME_CUSTOM_URL, url); }

    private String sanitizeCustomHomeUrl(String raw) {
        if (TextUtils.isEmpty(raw)) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7F) return null;
        }
        if ("about:blank".equalsIgnoreCase(trimmed)) {
            return "about:blank";
        }
        if (BrowserController.isTrustedLocalHomepageFileUrl(trimmed, mWorkspaceDir)) {
            return trimmed;
        }
        if (AcidHttp.isAllowedHttpUrl(trimmed)) {
            return trimmed;
        }
        if (trimmed.indexOf(' ') >= 0 || trimmed.contains("://")) {
            return null;
        }
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("javascript:")
            || lower.startsWith("vbscript:")
            || lower.startsWith("data:")
            || lower.startsWith("blob:")
            || lower.startsWith("content:")
            || lower.startsWith("intent:")
            || lower.startsWith("file:")
            || lower.startsWith("about:")) {
            return null;
        }
        String candidate = "https://" + trimmed;
        return AcidHttp.isAllowedHttpUrl(candidate) ? candidate : null;
    }

    public String getEffectiveHomeUrl() {
        int type = getHomeType();
        if (type == HOME_BLANK) {
            return "about:blank";
        }
        if (type == HOME_CUSTOM) {
            String safeCustom = sanitizeCustomHomeUrl(getCustomHomeUrl());
            if (safeCustom != null) {
                return safeCustom;
            }
        }
        if (mWorkspaceDir != null) {
            File customHome = new File(new File(mWorkspaceDir, "homepage"), "index.html");
            if (customHome.exists() && customHome.isFile() && customHome.length() > 0) {
                return "file://" + customHome.getAbsolutePath();
            }
        }
        return BrowserController.HOME_URL;
    }

    public boolean isClearOnExit() { return get(AcidSettings.CLEAR_ON_EXIT).booleanValue(); }

    public boolean isRestoreTabsOnStartup() { return get(AcidSettings.RESTORE_TABS_ON_STARTUP).booleanValue(); }
    public void setRestoreTabsOnStartup(boolean val) { set(AcidSettings.RESTORE_TABS_ON_STARTUP, Boolean.valueOf(val)); }

    public boolean isWebDebuggingEnabled() { return get(AcidSettings.WEB_DEBUGGING).booleanValue(); }
    public void setWebDebuggingEnabled(boolean enabled) { set(AcidSettings.WEB_DEBUGGING, Boolean.valueOf(enabled)); }

    public boolean isBashToolEnabled() { return get(AcidSettings.BASH_TOOL_ENABLED).booleanValue(); }
    public void setBashToolEnabled(boolean enabled) { set(AcidSettings.BASH_TOOL_ENABLED, Boolean.valueOf(enabled)); }

    public boolean isSiteMediaCaptureEnabled() { return get(AcidSettings.SITE_MEDIA_CAPTURE_ENABLED).booleanValue(); }
    public void setSiteMediaCaptureEnabled(boolean enabled) { set(AcidSettings.SITE_MEDIA_CAPTURE_ENABLED, Boolean.valueOf(enabled)); }

    public boolean isDoNotTrackEnabled() { return get(AcidSettings.DO_NOT_TRACK).booleanValue(); }
    public void setDoNotTrackEnabled(boolean enabled) { set(AcidSettings.DO_NOT_TRACK, Boolean.valueOf(enabled)); }

    public boolean isBlockImagesEnabled() { return get(AcidSettings.BLOCK_IMAGES).booleanValue(); }
    public void setBlockImagesEnabled(boolean enabled) { set(AcidSettings.BLOCK_IMAGES, Boolean.valueOf(enabled)); }

    public boolean isImeMultilineComposingFixEnabled() { return get(AcidSettings.IME_MULTILINE_COMPOSING_FIX).booleanValue(); }
    public void setImeMultilineComposingFixEnabled(boolean enabled) { set(AcidSettings.IME_MULTILINE_COMPOSING_FIX, Boolean.valueOf(enabled)); }

    public boolean isMcpServerEnabled() { return get(AcidSettings.MCP_ENABLED).booleanValue(); }
    public void setMcpServerEnabled(boolean enabled) { set(AcidSettings.MCP_ENABLED, Boolean.valueOf(enabled)); }

    public boolean isMcpAuthEnabled() { return get(AcidSettings.MCP_AUTH_ENABLED).booleanValue(); }
    public void setMcpAuthEnabled(boolean enabled) { set(AcidSettings.MCP_AUTH_ENABLED, Boolean.valueOf(enabled)); }

    public boolean isMcpLanEnabled() { return get(AcidSettings.MCP_LAN_ENABLED).booleanValue(); }
    public void setMcpLanEnabled(boolean enabled) { set(AcidSettings.MCP_LAN_ENABLED, Boolean.valueOf(enabled)); }

    public boolean isMcpBrowserOnly() { return get(AcidSettings.MCP_BROWSER_ONLY).booleanValue(); }
    public void setMcpBrowserOnly(boolean browserOnly) { set(AcidSettings.MCP_BROWSER_ONLY, Boolean.valueOf(browserOnly)); }

    public synchronized String getOrCreateMcpToken() {
        String token = get(AcidSettings.MCP_AUTH_TOKEN);
        if (token == null || token.trim().isEmpty()) {
            String raw = prefs().getString(AcidSettings.MCP_AUTH_TOKEN.prefKey, "");
            if (AcidSecretCipher.isEncrypted(raw)) {
                Log.w(TAG, "Stored MCP auth token could not be decrypted; refusing to overwrite existing ciphertext");
                return "";
            }
            token = generateNewMcpToken();
        }
        return token;
    }

    public synchronized String generateNewMcpToken() {
        String token = java.util.UUID.randomUUID().toString().replace("-", "")
            + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        set(AcidSettings.MCP_AUTH_TOKEN, token);
        return token;
    }

    // =========================================================================
    // Workspace & Browsing Data Cleanup Service
    // =========================================================================

    /**
     * Removes temporary workspace files while strictly preserving user configuration,
     * userscripts, adblock rules, and bundled skills.
     */
    public int clearWorkspaceTempFiles(File workspaceDir) {
        if (workspaceDir == null || !workspaceDir.exists()) return 0;
        File[] files = workspaceDir.listFiles();
        if (files == null) return 0;

        int deletedCount = 0;
        for (File f : files) {
            String name = f.getName();
            if (AgentUploadManager.isProtectedWorkspaceName(name)) {
                continue;
            }
            if (f.isDirectory()) {
                AcidIo.deleteRecursively(f);
                deletedCount++;
            } else if (f.delete()) {
                deletedCount++;
            }
        }
        return deletedCount;
    }

    /**
     * Clears selected browser persistence categories and returns the number of categories purged.
     */
    public int clearBrowsingData(
        BrowserController controller,
        boolean clearCache,
        boolean clearCookies,
        boolean clearHistory,
        boolean clearStorage,
        boolean clearWorkspace
    ) {
        int count = 0;
        if (clearCache) {
            if (controller != null) {
                controller.clearAllCache();
            }
            try {
                FaviconManager.getInstance(mContext).clearAllCaches();
            } catch (Exception e) {
                Log.w(TAG, "Failed to clear favicon cache", e);
            }
            try {
                AcidIo.deleteChildrenRecursively(mContext.getCacheDir());
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                    File codeCache = mContext.getCodeCacheDir();
                    if (codeCache != null) AcidIo.deleteChildrenRecursively(codeCache);
                }
                android.webkit.WebViewDatabase.getInstance(mContext).clearFormData();
                android.webkit.WebViewDatabase.getInstance(mContext).clearHttpAuthUsernamePassword();
            } catch (Exception e) {
                Log.w(TAG, "Failed to clear disk cache", e);
            }
            count++;
        }
        if (clearCookies) {
            try {
                android.webkit.CookieManager.getInstance().removeAllCookies(null);
                android.webkit.CookieManager.getInstance().flush();
                count++;
            } catch (Exception e) {
                Log.w(TAG, "Failed to clear cookies", e);
            }
        }
        if (clearHistory) {
            clearHistory();
            if (controller != null) {
                controller.clearAllHistory();
            }
            count++;
        }
        if (clearStorage) {
            try {
                android.webkit.WebStorage.getInstance().deleteAllData();
                android.webkit.GeolocationPermissions.getInstance().clearAll();
                count++;
            } catch (Exception e) {
                Log.w(TAG, "Failed to clear web storage", e);
            }
        }
        if (clearWorkspace && controller != null) {
            clearWorkspaceTempFiles(controller.getWorkspaceDir());
            count++;
        }
        return count;
    }

    // =========================================================================
    // Bookmarks Repository Facade
    // =========================================================================

    public List<EntryItem> loadBookmarks() {
        return mBookmarkRepo.loadBookmarks();
    }

    public void saveBookmarks(List<EntryItem> list) {
        mBookmarkRepo.saveBookmarks(list);
    }

    public boolean reloadBookmarksFromJsonFile() {
        return mBookmarkRepo.reloadBookmarksFromJsonFile();
    }

    public boolean reloadBookmarksFromJsonFile(boolean forceOverwritePending) {
        return mBookmarkRepo.reloadBookmarksFromJsonFile(forceOverwritePending);
    }

    public static final int HISTORY_JSON_SNAPSHOT_LIMIT = HistoryRepository.HISTORY_JSON_SNAPSHOT_LIMIT;

    public void addBookmark(String title, String url) {
        mBookmarkRepo.addBookmark(title, url);
    }

    public void addBookmark(String title, String url, String folder) {
        mBookmarkRepo.addBookmark(title, url, folder);
    }

    public void removeBookmark(int index) {
        mBookmarkRepo.removeBookmark(index);
    }

    public int removeBookmarks(Set<Integer> indices) {
        return mBookmarkRepo.removeBookmarksByIndices(indices);
    }

    public int removeBookmarkByUrl(String url) {
        return mBookmarkRepo.removeBookmarkByUrl(url);
    }

    public int moveBookmarksToFolder(Set<Integer> indices, String targetFolder) {
        return mBookmarkRepo.moveBookmarksToFolder(indices, targetFolder);
    }

    public boolean updateBookmark(int index, String title, String url, String folder) {
        return mBookmarkRepo.updateBookmark(index, title, url, folder);
    }

    public BookmarkRepository.ImportSummary importBookmarks(List<EntryItem> incoming) {
        return mBookmarkRepo.importBookmarks(incoming);
    }

    public List<String> listBookmarkFolders() {
        return mBookmarkRepo.listFolders();
    }

    public int renameBookmarkFolder(String oldFolder, String newFolder) {
        return mBookmarkRepo.renameFolder(oldFolder, newFolder);
    }

    public int dissolveBookmarkFolder(String targetFolder) {
        return mBookmarkRepo.dissolveFolder(targetFolder);
    }

    public int deleteBookmarkFolder(String targetFolder) {
        return mBookmarkRepo.deleteFolderBookmarks(targetFolder);
    }

    // =========================================================================
    // History Repository Facade
    // =========================================================================

    public List<EntryItem> loadHistory() {
        return mHistoryRepo.loadHistory();
    }

    public List<EntryItem> loadHistoryPage(int limit, int offset, String searchQuery) {
        return mHistoryRepo.loadHistoryPage(limit, offset, searchQuery);
    }

    public List<HistoryStoreBackend.TopSiteEntry> loadTopSites(int limit) {
        return mHistoryRepo.loadTopSites(limit);
    }

    public int getHistoryCount(String searchQuery) {
        return mHistoryRepo.getHistoryCount(searchQuery);
    }

    public Set<String> findExistingHistoryUrls(Set<String> candidateUrls) {
        return mHistoryRepo.findExistingUrls(candidateUrls);
    }

    public void clearHistory() {
        mHistoryRepo.clearHistory();
        clearTabSession();
    }

    public boolean removeHistoryItem(String url) {
        return mHistoryRepo.removeHistoryItem(url);
    }

    public int removeHistoryItems(Set<String> urls) {
        return mHistoryRepo.removeHistoryByUrls(urls);
    }

    public void close() {
        stopWatchingSettingsFile();
        mHistoryRepo.close();
    }

    public void recordHistory(String url, String title, boolean incognitoMode) {
        mHistoryRepo.recordHistory(url, title, incognitoMode);
    }

    public List<DownloadItem> loadDownloads() {
        synchronized (mDownloadsLock) {
            SharedPreferences prefs = prefs();
            String raw = prefs.getString(PREF_DOWNLOADS, null);
            List<DownloadItem> list = new ArrayList<DownloadItem>();
            if (raw == null) return list;
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) {
                        Log.w(TAG, "download[" + i + "] is not a JSON object; skipped");
                        continue;
                    }
                    DownloadItem item = new DownloadItem(
                        o.optLong("downloadId", 0),
                        o.optString("fileName", "file"),
                        o.optString("url", ""),
                        o.optString("mimeType", ""),
                        o.optLong("contentLength", 0),
                        o.optLong("downloadedBytes", 0),
                        o.optInt("status", 0),
                        o.optLong("timestamp", System.currentTimeMillis())
                    );
                    item.isSystemDownload = o.optBoolean("isSystemDownload", false);
                    list.add(item);
                }
            } catch (Exception e) {
                Log.w(TAG, "Download store is unreadable; returning what could be recovered", e);
            }
            return list;
        }
    }

    public void saveDownloads(List<DownloadItem> list) {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (DownloadItem item : list) {
                if (item == null) continue;
                JSONObject o = new JSONObject();
                try {
                    o.put("downloadId", item.downloadId);
                    o.put("fileName", item.fileName);
                    o.put("url", item.url);
                    o.put("mimeType", item.mimeType);
                    o.put("contentLength", item.contentLength);
                    o.put("downloadedBytes", item.downloadedBytes);
                    o.put("status", item.status);
                    o.put("timestamp", item.timestamp);
                    o.put("isSystemDownload", item.isSystemDownload);
                } catch (Exception e) {
                    Log.w(TAG, "Failed to encode download record: " + item.fileName, e);
                    continue;
                }
                arr.put(o);
            }
        }
        synchronized (mDownloadsLock) {
            prefs()
                .edit()
                .putString(PREF_DOWNLOADS, arr.toString())
                .apply();
        }
    }

    // =========================================================================
    // Tab Session Repository Facade (Isolated from settings.json & Backups)
    // =========================================================================

    public void saveTabSession(List<TabSessionRepository.SavedTabEntry> entries, int activeIndex) {
        mTabSessionRepo.saveTabSession(
            entries, activeIndex, mWorkspaceDir, getHomeType() == HOME_BLANK, getEffectiveHomeUrl()
        );
    }

    public TabSessionRepository.SavedTabSession loadTabSession() {
        return mTabSessionRepo.loadTabSession(
            mWorkspaceDir, getHomeType() == HOME_BLANK, getEffectiveHomeUrl()
        );
    }

    public void clearTabSession() {
        mTabSessionRepo.clearTabSession();
    }
}
