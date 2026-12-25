package com.acid.browser;

import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Isolated persistent key-value storage engine for Tampermonkey / GreaseMonkey userscripts.
 *
 * <p>Each userscript maintains its own sandboxed key-value store identified by {@code scriptId}
 * (typically script's sanitized fileName). Values support primitive types, strings, and JSON objects.
 *
 * <p>Data is persisted inside {@code <workspace>/userscript_storage.json} using safe atomic writes.
 */
public class UserscriptStorage {

    private static final String TAG = "AcidUserscriptStorage";
    private static final String STORAGE_FILE = "userscript_storage.json";
    private static final long DEBOUNCE_DELAY_MS = 350L;
    public static final int MAX_STORAGE_BYTES = 10 * 1024 * 1024;
    public static final int MAX_PERSIST_BYTES = 8 * 1024 * 1024;

    private static final java.util.concurrent.ScheduledExecutorService sDebounceScheduler =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor(new java.util.concurrent.ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "AcidStorageFlusher");
                t.setDaemon(true);
                return t;
            }
        });

    private static final class SerializedSnapshot {
        final String json;
        final int byteLen;

        SerializedSnapshot(String json, int byteLen) {
            this.json = json;
            this.byteLen = byteLen;
        }
    }

    private final File mStorageFile;
    private final ConcurrentHashMap<String, JSONObject> mStores = new ConcurrentHashMap<String, JSONObject>();
    private final Object mLock = new Object();
    private boolean mLoadFailedReadOnly = false;
    private java.util.concurrent.ScheduledFuture<?> mPendingSaveFuture;
    // -1L means loaded non-empty from disk and not yet serialized/measured in this process.
    private long mLastVerifiedBytes = 2L;
    private long mUnverifiedAddedBytes = 0L;
    private int mExactSerializeCount = 0;

    public UserscriptStorage(File workspaceDir) {
        mStorageFile = new File(workspaceDir, STORAGE_FILE);
        load();
    }

    public boolean isLoadFailedReadOnly() {
        synchronized (mLock) {
            return mLoadFailedReadOnly;
        }
    }

    public void load() {
        synchronized (mLock) {
            AcidIo.cleanupStaleTempFiles(mStorageFile.getParentFile(), STORAGE_FILE, 60_000L);
            mStores.clear();
            mLoadFailedReadOnly = false;
            mLastVerifiedBytes = 2L;
            mUnverifiedAddedBytes = 0L;
            if (!mStorageFile.exists()) {
                return;
            }
            long fileLen = mStorageFile.length();
            if (fileLen > MAX_STORAGE_BYTES) {
                Log.e(TAG, "Userscript storage file exceeds max read limit (" + fileLen + " bytes > "
                    + MAX_STORAGE_BYTES + "); entering read-only guard to prevent data wipe");
                mLoadFailedReadOnly = true;
                return;
            }
            try {
                String content = AcidIo.readFileUtf8OrEmpty(mStorageFile, MAX_STORAGE_BYTES);
                if (fileLen > 0L && content.isEmpty()) {
                    Log.e(TAG, "Userscript storage file was unreadable despite non-zero size (" + fileLen
                        + " bytes); entering read-only guard to prevent data wipe");
                    mLoadFailedReadOnly = true;
                    return;
                }
                if (!content.isEmpty()) {
                    JSONObject root = new JSONObject(content);
                    Iterator<?> keys = root.keys();
                    while (keys.hasNext()) {
                        String k = (String) keys.next();
                        JSONObject store = root.optJSONObject(k);
                        if (store != null) {
                            mStores.put(k, store);
                        }
                    }
                    if (!mStores.isEmpty()) {
                        mLastVerifiedBytes = -1L;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to load userscript storage file; preserving disk file read-only", e);
                mLoadFailedReadOnly = true;
            }
        }
    }

    private void scheduleDebounceSave() {
        synchronized (mLock) {
            if (mPendingSaveFuture != null && !mPendingSaveFuture.isDone()) {
                mPendingSaveFuture.cancel(false);
            }
            mPendingSaveFuture = sDebounceScheduler.schedule(new Runnable() {
                @Override
                public void run() {
                    save();
                }
            }, DEBOUNCE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    private String serializeStoresLocked() throws Exception {
        JSONObject root = new JSONObject();
        for (String k : mStores.keySet()) {
            JSONObject s = mStores.get(k);
            if (s != null) {
                root.put(k, s);
            }
        }
        return root.toString();
    }

    static long estimateEntryUpperBoundBytes(String scriptId, String key, Object value) {
        long overhead = ((long) scriptId.length() + (long) key.length()) * 6L + 32L;
        long valBytes;
        if (value == null || value == JSONObject.NULL
                || value instanceof Boolean || value instanceof Number) {
            valBytes = 32L;
        } else if (value instanceof CharSequence) {
            valBytes = ((CharSequence) value).length() * 6L + 8L;
        } else if (value instanceof JSONObject || value instanceof org.json.JSONArray) {
            valBytes = value.toString().length() * 3L + 16L;
        } else {
            valBytes = String.valueOf(value).length() * 6L + 16L;
        }
        return overhead + valBytes;
    }

    int getExactSerializeCountForTest() {
        synchronized (mLock) {
            return mExactSerializeCount;
        }
    }

    private SerializedSnapshot verifyAndSerializeLocked() throws Exception {
        String serialized = serializeStoresLocked();
        mExactSerializeCount++;
        int byteLen = serialized.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        return new SerializedSnapshot(serialized, byteLen);
    }

    private boolean persistSnapshotLocked(SerializedSnapshot snap) {
        if (mPendingSaveFuture != null && !mPendingSaveFuture.isDone()) {
            mPendingSaveFuture.cancel(false);
        }
        if (snap.byteLen > MAX_PERSIST_BYTES) {
            Log.w(TAG, "Refusing to persist userscript storage: serialized size " + snap.byteLen
                + " exceeds quota " + MAX_PERSIST_BYTES);
            return false;
        }
        boolean written = AcidIo.writeFileUtf8Safe(mStorageFile, snap.json);
        if (!written) {
            Log.w(TAG, "Failed to persist userscript storage snapshot to " + mStorageFile);
            return false;
        }
        mLastVerifiedBytes = snap.byteLen;
        mUnverifiedAddedBytes = 0L;
        return true;
    }

    /**
     * Persists storage state immediately to disk. Cancels any pending debounced flushes.
     */
    public void save() {
        synchronized (mLock) {
            if (mPendingSaveFuture != null && !mPendingSaveFuture.isDone()) {
                mPendingSaveFuture.cancel(false);
            }
            if (mLoadFailedReadOnly) {
                Log.w(TAG, "Skipping userscript storage overwrite because initial load failed/exceeded cap");
                return;
            }
            try {
                SerializedSnapshot snap = verifyAndSerializeLocked();
                persistSnapshotLocked(snap);
            } catch (Exception e) {
                Log.w(TAG, "Failed to persist userscript storage", e);
            }
        }
    }

    /** Alias for immediate flush before activity destroy or tests. */
    public void flushSync() {
        save();
    }

    private void rollbackMutationLocked(
        String scriptId,
        JSONObject store,
        boolean hadStore,
        String key,
        boolean hadKey,
        Object previous
    ) {
        try {
            if (hadKey) {
                store.put(key, previous);
            } else {
                store.remove(key);
                if (!hadStore && store.length() == 0) {
                    mStores.remove(scriptId);
                }
            }
        } catch (Exception rollbackErr) {
            Log.w(TAG, "Failed to roll back mutation for " + scriptId + "/" + key, rollbackErr);
        }
    }

    public boolean setValue(String scriptId, String key, Object value) {
        return setValue(scriptId, key, value, false);
    }

    public boolean setValue(String scriptId, String key, Object value, boolean debounce) {
        if (scriptId == null || key == null) return false;
        synchronized (mLock) {
            if (mLoadFailedReadOnly) {
                Log.w(TAG, "Ignoring setValue because userscript storage is in read-only recovery guard");
                return false;
            }
            boolean hadStore = mStores.containsKey(scriptId);
            JSONObject store = mStores.get(scriptId);
            if (store == null) {
                store = new JSONObject();
                mStores.put(scriptId, store);
            }
            boolean hadKey = store.has(key);
            Object previous = hadKey ? store.opt(key) : null;
            try {
                Object normalizedVal = value == null ? JSONObject.NULL : value;
                store.put(key, normalizedVal);
                long addedUpperBound = estimateEntryUpperBoundBytes(scriptId, key, normalizedVal);
                boolean needsExactCheck = !debounce
                    || mLastVerifiedBytes < 0L
                    || (mLastVerifiedBytes + mUnverifiedAddedBytes + addedUpperBound) > MAX_PERSIST_BYTES;
                if (needsExactCheck) {
                    SerializedSnapshot snap = verifyAndSerializeLocked();
                    if (snap.byteLen > MAX_PERSIST_BYTES) {
                        // Roll back mutation so in-memory state stays strictly within persistable quota
                        rollbackMutationLocked(scriptId, store, hadStore, key, hadKey, previous);
                        Log.w(TAG, "Rejected setValue for " + scriptId + "/" + key + ": quota exceeded ("
                            + snap.byteLen + " > " + MAX_PERSIST_BYTES + ")");
                        return false;
                    }
                    if (debounce) {
                        mLastVerifiedBytes = snap.byteLen;
                        mUnverifiedAddedBytes = 0L;
                        scheduleDebounceSave();
                    } else if (!persistSnapshotLocked(snap)) {
                        rollbackMutationLocked(scriptId, store, hadStore, key, hadKey, previous);
                        return false;
                    }
                } else {
                    mUnverifiedAddedBytes += addedUpperBound;
                    scheduleDebounceSave();
                }
                return true;
            } catch (Exception e) {
                rollbackMutationLocked(scriptId, store, hadStore, key, hadKey, previous);
                Log.w(TAG, "Failed to set value for script " + scriptId + ", key " + key, e);
                return false;
            }
        }
    }

    public Object getValue(String scriptId, String key, Object defaultValue) {
        if (scriptId == null || key == null) return defaultValue;
        synchronized (mLock) {
            JSONObject store = mStores.get(scriptId);
            if (store == null || !store.has(key)) {
                return defaultValue;
            }
            Object val = store.opt(key);
            if (val == JSONObject.NULL) {
                return null;
            }
            return val;
        }
    }

    public boolean deleteValue(String scriptId, String key) {
        return deleteValue(scriptId, key, false);
    }

    public boolean deleteValue(String scriptId, String key, boolean debounce) {
        if (scriptId == null || key == null) return false;
        synchronized (mLock) {
            if (mLoadFailedReadOnly) {
                Log.w(TAG, "Ignoring deleteValue because userscript storage is in read-only recovery guard");
                return false;
            }
            JSONObject store = mStores.get(scriptId);
            if (store != null && store.has(key)) {
                store.remove(key);
                if (debounce) {
                    scheduleDebounceSave();
                } else {
                    save();
                }
                return true;
            }
            return false;
        }
    }

    public List<String> listValues(String scriptId) {
        List<String> list = new ArrayList<String>();
        if (scriptId == null) return list;
        synchronized (mLock) {
            JSONObject store = mStores.get(scriptId);
            if (store != null) {
                Iterator<?> keys = store.keys();
                while (keys.hasNext()) {
                    list.add((String) keys.next());
                }
            }
        }
        return list;
    }

    public void clear(String scriptId) {
        if (scriptId == null) return;
        synchronized (mLock) {
            if (mLoadFailedReadOnly) {
                Log.w(TAG, "Ignoring clear because userscript storage is in read-only recovery guard");
                return;
            }
            mStores.remove(scriptId);
            save();
        }
    }
}
