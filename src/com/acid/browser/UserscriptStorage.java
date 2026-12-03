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

    private final File mStorageFile;
    private final ConcurrentHashMap<String, JSONObject> mStores = new ConcurrentHashMap<String, JSONObject>();
    private final Object mLock = new Object();
    private boolean mLoadFailedReadOnly = false;
    private java.util.concurrent.ScheduledFuture<?> mPendingSaveFuture;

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
            mStores.clear();
            mLoadFailedReadOnly = false;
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
        return root.toString(2);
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
                String serialized = serializeStoresLocked();
                int byteLen = serialized.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                if (byteLen > MAX_PERSIST_BYTES) {
                    Log.w(TAG, "Refusing to persist userscript storage: serialized size " + byteLen
                        + " exceeds quota " + MAX_PERSIST_BYTES);
                    return;
                }
                AcidIo.writeFileUtf8Safe(mStorageFile, serialized);
            } catch (Exception e) {
                Log.w(TAG, "Failed to persist userscript storage", e);
            }
        }
    }

    /** Alias for immediate flush before activity destroy or tests. */
    public void flushSync() {
        save();
    }

    public void setValue(String scriptId, String key, Object value) {
        setValue(scriptId, key, value, false);
    }

    public void setValue(String scriptId, String key, Object value, boolean debounce) {
        if (scriptId == null || key == null) return;
        synchronized (mLock) {
            if (mLoadFailedReadOnly) {
                Log.w(TAG, "Ignoring setValue because userscript storage is in read-only recovery guard");
                return;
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
                store.put(key, value == null ? JSONObject.NULL : value);
                String serialized = serializeStoresLocked();
                int byteLen = serialized.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                if (byteLen > MAX_PERSIST_BYTES) {
                    // Roll back mutation so in-memory state stays strictly within persistable quota
                    if (hadKey) {
                        store.put(key, previous);
                    } else {
                        store.remove(key);
                        if (!hadStore && store.length() == 0) {
                            mStores.remove(scriptId);
                        }
                    }
                    Log.w(TAG, "Rejected setValue for " + scriptId + "/" + key + ": quota exceeded ("
                        + byteLen + " > " + MAX_PERSIST_BYTES + ")");
                    return;
                }
                if (debounce) {
                    scheduleDebounceSave();
                } else {
                    if (mPendingSaveFuture != null && !mPendingSaveFuture.isDone()) {
                        mPendingSaveFuture.cancel(false);
                    }
                    AcidIo.writeFileUtf8Safe(mStorageFile, serialized);
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to set value for script " + scriptId + ", key " + key, e);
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
            mStores.remove(scriptId);
            save();
        }
    }
}
