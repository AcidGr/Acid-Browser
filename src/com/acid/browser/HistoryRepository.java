package com.acid.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Repository managing user browsing history with unlimited SQLite (WAL) retention,
 * seamless one-time idempotent migration from legacy {@link SharedPreferences} / {@code history.json},
 * true SQL pagination & search, and one-way debounced read-only export of recent visits to
 * workspace {@code history.json}.
 */
public class HistoryRepository {

    private static final String TAG = "AcidHistoryRepo";

    /** Legacy SharedPreferences key migrated once into SQLite and then cleaned up. */
    public static final String PREF_HISTORY = "history";
    private static final String LEGACY_PREF_PENDING_SYNC = "history_pending_json_sync";

    /** Max recent entries exported to the read-only workspace {@code history.json} snapshot. */
    public static final int HISTORY_JSON_SNAPSHOT_LIMIT = 1000;
    public static final String PREF_NAME = BrowserDataStore.PREF_NAME;
    private static final long SNAPSHOT_DEBOUNCE_MS = 500L;

    private final Context mContext;
    private final SharedPreferences mPrefsOverride;
    private final HistoryStoreBackend mBackend;
    private volatile File mHistoryJsonFile;

    private final Object mDbLock = new Object();
    private final Object mFileLock = new Object();
    private volatile boolean mMigrated = false;

    private volatile BrowserDataStore.OnHistoryChangedListener mHistoryChangedListener;
    private volatile BrowserDataStore.CallbackDispatcher mDispatcher;

    private final AtomicLong mHistoryRevision = new AtomicLong(0L);
    private final AtomicLong mClearGeneration = new AtomicLong(0L);
    private final Object mDebounceLock = new Object();
    private Handler mDebounceHandler;
    private Runnable mPendingSnapshotRunnable;

    public HistoryRepository(Context context, SharedPreferences prefsOverride, File historyJsonFile) {
        this(
            context,
            context != null
                ? new HistoryStoreBackend.SqliteHistoryBackend(context.getApplicationContext())
                : new HistoryStoreBackend.InMemoryHistoryBackend(),
            prefsOverride,
            historyJsonFile
        );
    }

    /** Package-private factory for unit tests injecting a custom backend. */
    static HistoryRepository createWithBackend(
        HistoryStoreBackend backend,
        SharedPreferences legacyPrefs,
        File historyJsonFile
    ) {
        return new HistoryRepository(
            null,
            backend != null ? backend : new HistoryStoreBackend.InMemoryHistoryBackend(),
            legacyPrefs,
            historyJsonFile
        );
    }

    private HistoryRepository(
        Context context,
        HistoryStoreBackend backend,
        SharedPreferences prefsOverride,
        File historyJsonFile
    ) {
        mContext = context != null ? context.getApplicationContext() : null;
        mPrefsOverride = prefsOverride;
        mHistoryJsonFile = historyJsonFile;
        mBackend = backend;
    }

    private SharedPreferences legacyPrefsOrNull() {
        if (mPrefsOverride != null) return mPrefsOverride;
        if (mContext != null) return mContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return null;
    }

    public void setJsonFile(File jsonFile) {
        synchronized (mFileLock) {
            mHistoryJsonFile = jsonFile;
        }
    }

    public void setOnHistoryChangedListener(BrowserDataStore.OnHistoryChangedListener listener) {
        mHistoryChangedListener = listener;
    }

    public void setCallbackDispatcher(BrowserDataStore.CallbackDispatcher dispatcher) {
        mDispatcher = dispatcher;
    }

    private void dispatchCallback(Runnable action) {
        if (action == null) return;
        BrowserDataStore.CallbackDispatcher dispatcher = mDispatcher;
        if (dispatcher != null) {
            dispatcher.dispatch(action);
        } else {
            action.run();
        }
    }

    private void notifyHistoryChanged() {
        dispatchCallback(new Runnable() {
            @Override
            public void run() {
                BrowserDataStore.OnHistoryChangedListener listener = mHistoryChangedListener;
                if (listener != null) {
                    listener.onHistoryChanged();
                }
            }
        });
    }

    /**
     * Performs a safe, idempotent one-time migration from legacy {@link SharedPreferences}
     * (falling back to an existing {@code history.json} only if legacy prefs are empty).
     *
     * <p>If a transient storage error occurs before {@code markMigrated()} succeeds, legacy prefs
     * are preserved untouched so the next launch retries cleanly with zero data loss.
     */
    private void ensureMigratedLocked() {
        if (mMigrated) return;
        if (mBackend.isMigrated()) {
            mMigrated = true;
            return;
        }

        SharedPreferences prefs = legacyPrefsOrNull();
        String legacyRaw = prefs != null ? prefs.getString(PREF_HISTORY, null) : null;
        List<BrowserDataStore.EntryItem> legacyEntries = Collections.emptyList();

        if (!TextUtils.isEmpty(legacyRaw)) {
            legacyEntries = decodeLegacyHistoryJson(legacyRaw, "SharedPreferences");
        } else {
            File jsonFile = mHistoryJsonFile;
            if (jsonFile != null && jsonFile.exists() && jsonFile.length() > 0) {
                try {
                    String fileJson = AcidIo.readFileUtf8(jsonFile);
                    if (!TextUtils.isEmpty(fileJson)) {
                        legacyEntries = decodeLegacyHistoryJson(fileJson.trim(), jsonFile.getName());
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Failed to read legacy history.json during migration; skipping fallback", e);
                }
            }
        }

        if (!legacyEntries.isEmpty()) {
            mBackend.upsertBatchIfAbsent(legacyEntries);
        }
        mBackend.markMigrated();
        mMigrated = true;

        // Clean up legacy SharedPreferences keys only after SQLite migration is durably committed.
        if (prefs != null) {
            try {
                prefs.edit()
                    .remove(PREF_HISTORY)
                    .remove(LEGACY_PREF_PENDING_SYNC)
                    .apply();
            } catch (Exception e) {
                Log.w(TAG, "Failed to remove migrated legacy history prefs", e);
            }
        }
    }

    /**
     * Ensures migration has completed and writes a fresh one-way read-only snapshot of recent
     * history (up to {@link #HISTORY_JSON_SNAPSHOT_LIMIT} entries) to workspace {@code history.json}.
     */
    public void syncJsonFile() {
        if (AcidAsync.isMainThread()) {
            AcidAsync.runSerialized(new Runnable() {
                @Override
                public void run() {
                    long rev;
                    synchronized (mDbLock) {
                        ensureMigratedLocked();
                        rev = mHistoryRevision.get();
                    }
                    exportSnapshotToJsonFile(rev);
                }
            });
        } else {
            long rev;
            synchronized (mDbLock) {
                ensureMigratedLocked();
                rev = mHistoryRevision.get();
            }
            exportSnapshotToJsonFile(rev);
        }
    }

    public List<BrowserDataStore.EntryItem> loadHistory() {
        synchronized (mDbLock) {
            ensureMigratedLocked();
            return mBackend.queryAll();
        }
    }

    public List<BrowserDataStore.EntryItem> loadHistoryPage(int limit, int offset, String searchQuery) {
        synchronized (mDbLock) {
            ensureMigratedLocked();
            return mBackend.queryPage(limit, offset, searchQuery);
        }
    }

    public List<HistoryStoreBackend.TopSiteEntry> loadTopSites(int limit) {
        if (limit <= 0) return Collections.emptyList();
        int capped = Math.min(limit, 100);
        synchronized (mDbLock) {
            ensureMigratedLocked();
            return mBackend.queryTopSites(capped);
        }
    }

    public int getHistoryCount(String searchQuery) {
        synchronized (mDbLock) {
            ensureMigratedLocked();
            return mBackend.count(searchQuery);
        }
    }

    public Set<String> findExistingUrls(Set<String> candidateUrls) {
        if (candidateUrls == null || candidateUrls.isEmpty()) {
            return Collections.emptySet();
        }
        synchronized (mDbLock) {
            ensureMigratedLocked();
            return mBackend.findExistingUrls(candidateUrls);
        }
    }

    public void clearHistory() {
        cancelPendingDebouncedSnapshot();
        final long rev;
        synchronized (mDbLock) {
            ensureMigratedLocked();
            mClearGeneration.incrementAndGet();
            mBackend.clear();
            rev = mHistoryRevision.incrementAndGet();
        }
        dispatchSnapshotExport(rev, false);
        notifyHistoryChanged();
    }

    public boolean removeHistoryItem(String url) {
        if (TextUtils.isEmpty(url)) return false;
        return removeHistoryByUrls(Collections.singleton(url)) > 0;
    }

    /**
     * Removes all history entries whose URL appears in {@code urls} in one atomic transaction.
     */
    public int removeHistoryByUrls(Set<String> urls) {
        if (urls == null || urls.isEmpty()) return 0;
        final int removed;
        final long rev;
        synchronized (mDbLock) {
            ensureMigratedLocked();
            removed = mBackend.deleteByUrls(urls);
            if (removed == 0) return 0;
            rev = mHistoryRevision.incrementAndGet();
        }
        dispatchSnapshotExport(rev, false);
        notifyHistoryChanged();
        return removed;
    }

    public void recordHistory(final String url, final String title, boolean incognitoMode) {
        if (incognitoMode) return;
        if (url == null || url.isEmpty() || url.equals(BrowserController.HOME_URL)
            || url.contains("/acid_workspace/homepage/index.html")
            || "acid://home".equalsIgnoreCase(url) || "about:home".equalsIgnoreCase(url)) {
            return;
        }
        final String cleanTitle = TextUtils.isEmpty(title) ? url : title;
        final long now = System.currentTimeMillis();
        final long clearGen = mClearGeneration.get();

        final Runnable persistTask = new Runnable() {
            @Override
            public void run() {
                final long rev;
                synchronized (mDbLock) {
                    ensureMigratedLocked();
                    if (clearGen != mClearGeneration.get()) {
                        return;
                    }
                    mBackend.upsert(url, cleanTitle, now);
                    rev = mHistoryRevision.incrementAndGet();
                }
                scheduleDebouncedSnapshotExport(rev);
                notifyHistoryChanged();
            }
        };

        if (AcidAsync.isMainThread()) {
            AcidAsync.runSerialized(persistTask);
        } else {
            persistTask.run();
        }
    }

    /**
     * Writes the most recent {@link #HISTORY_JSON_SNAPSHOT_LIMIT} entries as a read-only
     * JSON snapshot to {@code history.json}. Never reads back external edits.
     */
    public boolean exportSnapshotToJsonFile() {
        return exportSnapshotToJsonFile(0L);
    }

    boolean exportSnapshotToJsonFile(long expectedRevision) {
        File file = mHistoryJsonFile;
        if (file == null) return false;

        List<BrowserDataStore.EntryItem> snapshotItems;
        synchronized (mDbLock) {
            ensureMigratedLocked();
            if (expectedRevision > 0L && expectedRevision < mHistoryRevision.get()) {
                return false;
            }
            snapshotItems = mBackend.queryPage(HISTORY_JSON_SNAPSHOT_LIMIT, 0, null);
        }

        JSONArray arr = new JSONArray();
        for (int i = 0; i < snapshotItems.size(); i++) {
            BrowserDataStore.EntryItem item = snapshotItems.get(i);
            if (item == null || TextUtils.isEmpty(item.url)) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("title", item.title);
                o.put("url", item.url);
                o.put("time", item.time);
                arr.put(o);
            } catch (Exception ignored) {}
        }

        synchronized (mFileLock) {
            file = mHistoryJsonFile;
            if (file == null) return false;
            if (expectedRevision > 0L && expectedRevision < mHistoryRevision.get()) {
                return false;
            }
            try {
                String formatted;
                try {
                    formatted = arr.toString(2);
                } catch (Exception e) {
                    formatted = arr.toString();
                }
                AcidIo.writeFileUtf8(file, formatted);
                return true;
            } catch (Exception e) {
                Log.w(TAG, "Failed to export history snapshot to " + file, e);
                return false;
            }
        }
    }

    private void dispatchSnapshotExport(final long rev, boolean debounce) {
        if (mHistoryJsonFile == null) return;
        if (debounce) {
            scheduleDebouncedSnapshotExport(rev);
            return;
        }
        if (AcidAsync.isMainThread()) {
            AcidAsync.runSerialized(new Runnable() {
                @Override
                public void run() {
                    exportSnapshotToJsonFile(rev);
                }
            });
        } else {
            exportSnapshotToJsonFile(rev);
        }
    }

    private void scheduleDebouncedSnapshotExport(final long rev) {
        if (mHistoryJsonFile == null) return;
        try {
            Looper main = Looper.getMainLooper();
            if (main != null) {
                synchronized (mDebounceLock) {
                    if (mDebounceHandler == null || mDebounceHandler.getLooper() != main) {
                        mDebounceHandler = new Handler(main);
                    }
                    if (mPendingSnapshotRunnable != null) {
                        mDebounceHandler.removeCallbacks(mPendingSnapshotRunnable);
                    }
                    mPendingSnapshotRunnable = new Runnable() {
                        @Override
                        public void run() {
                            AcidAsync.runSerialized(new Runnable() {
                                @Override
                                public void run() {
                                    exportSnapshotToJsonFile(rev);
                                }
                            });
                        }
                    };
                    mDebounceHandler.postDelayed(mPendingSnapshotRunnable, SNAPSHOT_DEBOUNCE_MS);
                }
                return;
            }
        } catch (Throwable ignored) {
            // Headless JVM environment where Looper is stubbed
        }
        exportSnapshotToJsonFile(rev);
    }

    private void cancelPendingDebouncedSnapshot() {
        synchronized (mDebounceLock) {
            if (mDebounceHandler != null && mPendingSnapshotRunnable != null) {
                try {
                    mDebounceHandler.removeCallbacks(mPendingSnapshotRunnable);
                } catch (Throwable ignored) {}
                mPendingSnapshotRunnable = null;
            }
        }
    }

    public void close() {
        cancelPendingDebouncedSnapshot();
        synchronized (mDbLock) {
            mBackend.close();
        }
    }

    private static List<BrowserDataStore.EntryItem> decodeLegacyHistoryJson(String raw, String sourceLabel) {
        List<BrowserDataStore.EntryItem> out = new ArrayList<BrowserDataStore.EntryItem>();
        Set<String> seenUrls = new HashSet<String>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                BrowserDataStore.EntryItem item = decodeHistoryEntry(arr.optJSONObject(i), i);
                if (item != null && seenUrls.add(item.url)) {
                    out.add(item);
                }
            }
        } catch (JSONException e) {
            Log.w(TAG, "Legacy history from " + sourceLabel + " is malformed; migrating recovered entries", e);
        } catch (Exception e) {
            Log.w(TAG, "Unexpected error decoding legacy history from " + sourceLabel, e);
        }
        return out;
    }

    private static BrowserDataStore.EntryItem decodeHistoryEntry(JSONObject o, int index) {
        if (o == null) {
            Log.w(TAG, "history[" + index + "] is not a JSON object; skipped");
            return null;
        }
        String url = o.optString("url", "");
        if (TextUtils.isEmpty(url)) {
            Log.w(TAG, "history[" + index + "] has no usable url; skipped");
            return null;
        }
        long time = o.optLong("time", 0L);
        return new BrowserDataStore.EntryItem(o.optString("title", url), url, time);
    }
}
