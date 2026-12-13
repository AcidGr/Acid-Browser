package com.acid.browser;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.util.LruCache;
import android.webkit.WebResourceResponse;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * Universal Favicon & Web Brand Icon Subsystem for Acid Browser.
 *
 * <p>Serves as the single authoritative source of truth for website favicons across all
 * consumers (Native Bookmarks/History Sheet, Homepage WebView, and Tab Previews):
 * <ul>
 *   <li>High-speed in-memory {@link LruCache} of decoded {@link Bitmap}s for smooth 120Hz list scrolling.</li>
 *   <li>Persistent disk storage under {@code getCacheDir()/favicons/<safe_host>.bin}.</li>
 *   <li>Automatic live favicon capture during WebView browsing ({@code onReceivedIcon}).</li>
 *   <li>Asynchronous multi-candidate network probing with 15-minute negative failure cooldown.</li>
 *   <li>Zero-copy Base64 Data URI generation for WebView preload injection.</li>
 * </ul>
 */
public final class FaviconManager {

    private static final String TAG = "AcidFaviconManager";
    private static final int MEM_CACHE_MAX_KB = 4 * 1024; // 4 MB in-memory bitmap cache (sizeOf returns KB)
    private static final int RAW_BYTES_MEM_CACHE_MAX_BYTES = 1024 * 1024; // 1 MB raw icon bytes cache
    private static final int RAW_BYTES_MEM_CACHE_MAX_ENTRY_BYTES = 128 * 1024;
    private static final int MAX_INLINE_DATA_URI_BYTES = 65536;
    private static final long NEGATIVE_CACHE_TTL_MS = 15 * 60 * 1000L; // 15 mins
    private static final int MAX_FAVICON_BYTES = 512 * 1024; // 512 KB
    static final long PROBE_TOTAL_DEADLINE_MS = 4000L;
    private static final int PROBE_CANDIDATE_CONNECT_MAX_MS = 2000;
    private static final int PROBE_CANDIDATE_READ_MAX_MS = 2500;
    private static final long PROBE_MIN_REMAINING_MS = 300L;
    private static final Pattern IPV4_PATTERN =
        Pattern.compile("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$");

    static final class ByteLruCache {
        private final int mMaxBytes;
        private final int mMaxEntryBytes;
        private final LinkedHashMap<String, byte[]> mMap =
            new LinkedHashMap<String, byte[]>(64, 0.75f, true);
        private int mCurrentBytes = 0;

        ByteLruCache(int maxBytes, int maxEntryBytes) {
            mMaxBytes = Math.max(0, maxBytes);
            mMaxEntryBytes = Math.max(0, maxEntryBytes);
        }

        synchronized byte[] get(String key) {
            if (key == null) return null;
            return mMap.get(key);
        }

        synchronized void put(String key, byte[] value) {
            if (key == null) return;
            if (value == null || value.length == 0 || value.length > mMaxEntryBytes || value.length > mMaxBytes) {
                remove(key);
                return;
            }
            byte[] prev = mMap.put(key, value);
            if (prev != null) {
                mCurrentBytes -= prev.length;
            }
            mCurrentBytes += value.length;
            trimToSizeLocked();
        }

        synchronized void remove(String key) {
            if (key == null) return;
            byte[] prev = mMap.remove(key);
            if (prev != null) {
                mCurrentBytes -= prev.length;
            }
        }

        synchronized void clear() {
            mMap.clear();
            mCurrentBytes = 0;
        }

        synchronized int totalBytes() {
            return mCurrentBytes;
        }

        synchronized int size() {
            return mMap.size();
        }

        private void trimToSizeLocked() {
            if (mCurrentBytes <= mMaxBytes) return;
            Iterator<Map.Entry<String, byte[]>> it = mMap.entrySet().iterator();
            while (mCurrentBytes > mMaxBytes && it.hasNext()) {
                Map.Entry<String, byte[]> eldest = it.next();
                byte[] val = eldest.getValue();
                it.remove();
                if (val != null) {
                    mCurrentBytes -= val.length;
                }
            }
        }
    }

    static final class ProbeSingleFlight<T> {
        private final ConcurrentHashMap<String, FutureTask<T>> mInFlight =
            new ConcurrentHashMap<String, FutureTask<T>>();

        T getOrRun(String key, Callable<T> action, long waitTimeoutMs) {
            if (key == null || action == null) return null;
            FutureTask<T> created = new FutureTask<T>(action);
            FutureTask<T> existing = mInFlight.putIfAbsent(key, created);
            boolean isOwner = (existing == null);
            FutureTask<T> task = isOwner ? created : existing;
            if (isOwner) {
                try {
                    task.run();
                } finally {
                    mInFlight.remove(key, created);
                }
            }
            try {
                if (!isOwner && waitTimeoutMs > 0L) {
                    return task.get(waitTimeoutMs, TimeUnit.MILLISECONDS);
                }
                return task.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (TimeoutException e) {
                return null;
            } catch (ExecutionException e) {
                return null;
            } catch (Exception e) {
                return null;
            }
        }
    }

    private static final class ProbeOutcome {
        static final ProbeOutcome EMPTY = new ProbeOutcome(null, null);
        final byte[] rawBytes;
        final Bitmap bitmap;

        ProbeOutcome(byte[] rawBytes, Bitmap bitmap) {
            this.rawBytes = rawBytes;
            this.bitmap = bitmap;
        }
    }

    public interface FaviconCallback {
        /**
         * Invoked on the Android main UI thread when a favicon has been resolved or failed.
         *
         * @param host normalized hostname
         * @param bitmap decoded Bitmap, or {@code null} if unavailable
         */
        void onFaviconLoaded(String host, Bitmap bitmap);
    }

    private static FaviconManager sInstance;

    public static synchronized FaviconManager getInstance(Context context) {
        if (sInstance == null) {
            Context appCtx = context.getApplicationContext();
            sInstance = new FaviconManager(appCtx != null ? appCtx : context);
        }
        return sInstance;
    }

    private static final int MAX_NEGATIVE_CACHE_ENTRIES = 1024;
    private static final long MAX_DISK_CACHE_BYTES = 20L * 1024L * 1024L;
    private static final long VISITED_DISK_DEDUP_MS = 5L * 60L * 1000L;

    private final File mCacheDir;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mExecutor = Executors.newFixedThreadPool(4);
    private final java.util.concurrent.atomic.AtomicInteger mDiskWriteCount = new java.util.concurrent.atomic.AtomicInteger(0);
    private final ConcurrentHashMap<String, Long> mVisitedDiskWriteAtMs = new ConcurrentHashMap<String, Long>();

    // Fast in-memory Bitmap cache (indexed by lowercase host, sized in KB)
    private final LruCache<String, Bitmap> mMemCache = new LruCache<String, Bitmap>(MEM_CACHE_MAX_KB) {
        @Override
        protected int sizeOf(String key, Bitmap bitmap) {
            if (bitmap == null) return 1;
            if (Build.VERSION.SDK_INT >= 19) {
                return Math.max(1, bitmap.getAllocationByteCount() / 1024);
            }
            return Math.max(1, bitmap.getByteCount() / 1024);
        }
    };

    // Fast in-memory raw icon bytes cache (single authority for Data URI and WebResourceResponse)
    private final ByteLruCache mRawBytesCache =
        new ByteLruCache(RAW_BYTES_MEM_CACHE_MAX_BYTES, RAW_BYTES_MEM_CACHE_MAX_ENTRY_BYTES);

    // Cooldown tracker for hosts that returned 404 or timed out
    private final ConcurrentHashMap<String, Long> mNegativeCache = new ConcurrentHashMap<String, Long>();

    // Cooldown tracker for hosts whose cached/downloaded bytes (e.g. SVG) cannot be decoded into a Bitmap
    private final ConcurrentHashMap<String, Long> mUndecodableBitmapCache = new ConcurrentHashMap<String, Long>();

    // Generation counter incremented on clearAllCaches() so in-flight loads do not re-populate cleared state
    private final java.util.concurrent.atomic.AtomicInteger mCacheGeneration = new java.util.concurrent.atomic.AtomicInteger(0);

    // Deduplicates concurrent network probes across async callers and WebView IO intercept requests
    private final ProbeSingleFlight<ProbeOutcome> mProbeSingleFlight = new ProbeSingleFlight<ProbeOutcome>();

    // In-flight task queue to deduplicate simultaneous requests for the same host
    private final Map<String, List<FaviconCallback>> mInFlightCallbacks = new HashMap<String, List<FaviconCallback>>();

    private FaviconManager(Context context) {
        mCacheDir = new File(context.getCacheDir(), "favicons");
        if (!mCacheDir.exists()) {
            mCacheDir.mkdirs();
        }
    }

    private boolean isWithinCooldown(ConcurrentHashMap<String, Long> cache, String host) {
        if (host == null || host.isEmpty()) return false;
        Long ts = cache.get(host);
        return ts != null && (System.currentTimeMillis() - ts.longValue()) < NEGATIVE_CACHE_TTL_MS;
    }

    private void recordCooldown(ConcurrentHashMap<String, Long> cache, String host) {
        if (host == null || host.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (cache.size() >= MAX_NEGATIVE_CACHE_ENTRIES) {
            for (Map.Entry<String, Long> e : cache.entrySet()) {
                Long ts = e.getValue();
                if (ts == null || (now - ts.longValue()) >= NEGATIVE_CACHE_TTL_MS) {
                    cache.remove(e.getKey());
                }
            }
            if (cache.size() >= MAX_NEGATIVE_CACHE_ENTRIES) {
                cache.clear();
            }
        }
        cache.put(host, Long.valueOf(now));
    }

    private void recordNegativeLookup(String host) {
        recordCooldown(mNegativeCache, host);
    }

    private void recordUndecodableBitmap(String host) {
        recordCooldown(mUndecodableBitmapCache, host);
    }

    /**
     * Clears in-memory bitmaps, negative-lookup cooldowns, and disk-cached favicons.
     */
    public void clearAllCaches() {
        mCacheGeneration.incrementAndGet();
        synchronized (mMemCache) {
            mMemCache.evictAll();
        }
        mRawBytesCache.clear();
        mNegativeCache.clear();
        mUndecodableBitmapCache.clear();
        mVisitedDiskWriteAtMs.clear();
        if (mCacheDir != null && mCacheDir.isDirectory()) {
            File[] files = mCacheDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f != null && f.isFile()) {
                        f.delete();
                    }
                }
            }
        }
    }

    // =========================================================================
    // Hostname Normalization & File Mapping
    // =========================================================================

    /**
     * Extracts and normalizes the lowercase hostname from any full URL or bare host string.
     */
    public static String extractHost(String urlOrHost) {
        if (urlOrHost == null) return "";
        String trimmed = urlOrHost.trim();
        if (trimmed.isEmpty()) return "";
        try {
            int schemeIdx = trimmed.indexOf("://");
            if (schemeIdx >= 0) {
                trimmed = trimmed.substring(schemeIdx + 3);
            }
            int slash = trimmed.indexOf('/');
            if (slash >= 0) {
                trimmed = trimmed.substring(0, slash);
            }
            int at = trimmed.indexOf('@');
            if (at >= 0) {
                trimmed = trimmed.substring(at + 1);
            }
            int q = trimmed.indexOf('?');
            if (q >= 0) {
                trimmed = trimmed.substring(0, q);
            }
            int h = trimmed.indexOf('#');
            if (h >= 0) {
                trimmed = trimmed.substring(0, h);
            }
            trimmed = trimmed.toLowerCase(Locale.US);
            // If port is specified, strip default standard ports (:80, :443), preserving non-standard ports and IPv6 brackets
            if (trimmed.startsWith("[")) {
                int closeBracket = trimmed.indexOf(']');
                if (closeBracket > 0) {
                    int colon = trimmed.indexOf(':', closeBracket + 1);
                    if (colon >= 0) {
                        String port = trimmed.substring(colon + 1);
                        if ("80".equals(port) || "443".equals(port)) {
                            trimmed = trimmed.substring(0, closeBracket + 1);
                        }
                    }
                    return trimmed;
                }
            }
            int firstColon = trimmed.indexOf(':');
            if (firstColon >= 0 && firstColon == trimmed.lastIndexOf(':')) {
                String port = trimmed.substring(firstColon + 1);
                if ("80".equals(port) || "443".equals(port)) {
                    trimmed = trimmed.substring(0, firstColon);
                }
            }
            return trimmed;
        } catch (Exception ignored) {
            return "";
        }
    }

    static String sanitizeHostForFileName(String host) {
        if (host == null || host.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(host.length());
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.toString();
    }

    private File getCacheFileForHost(String host) {
        String safe = sanitizeHostForFileName(host);
        if (safe.isEmpty()) return null;
        return new File(mCacheDir, safe + ".bin");
    }

    // =========================================================================
    // Synchronous Fast Queries (Memory Only, Non-Blocking)
    // =========================================================================

    /**
     * Synchronously checks the in-memory LruCache only (zero disk or network I/O).
     *
     * @return Cached {@link Bitmap} or {@code null} if not currently in memory.
     */
    public Bitmap getFaviconInMemory(String urlOrHost) {
        final String host = extractHost(urlOrHost);
        if (host.isEmpty()) return null;
        return getFaviconFromMemCache(host);
    }

    private Bitmap getFaviconFromMemCache(String host) {
        synchronized (mMemCache) {
            Bitmap mem = mMemCache.get(host);
            if (mem != null && !mem.isRecycled()) {
                return mem;
            }
        }
        return null;
    }

    private Bitmap decodeAndCacheBitmap(String host, byte[] bytes, int expectedGen) {
        if (bytes == null || !isValidFaviconBytes(bytes)) {
            return null;
        }
        Bitmap bmp = decodeFaviconBitmap(bytes);
        if (bmp != null) {
            synchronized (mMemCache) {
                if (expectedGen < 0 || mCacheGeneration.get() == expectedGen) {
                    mMemCache.put(host, bmp);
                }
            }
            mUndecodableBitmapCache.remove(host);
            return bmp;
        }
        if (expectedGen < 0 || mCacheGeneration.get() == expectedGen) {
            recordUndecodableBitmap(host);
        }
        return null;
    }

    private Bitmap getFaviconFromDisk(String host, int expectedGen) {
        byte[] bytes = getFaviconBytesFastInternal(host, expectedGen);
        return decodeAndCacheBitmap(host, bytes, expectedGen);
    }

    /**
     * Returns the cached Base64 Data URI (e.g. {@code "data:image/png;base64,..."}) from memory
     * or disk cache, or {@code null} if not cached.
     */
    public String getFaviconDataUriFast(String urlOrHost) {
        byte[] bytes = getFaviconBytesFast(urlOrHost);
        if (bytes != null && bytes.length < MAX_INLINE_DATA_URI_BYTES) {
            String mime = detectFaviconMime(bytes);
            String b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);
            return "data:" + mime + ";base64," + b64;
        }
        return null;
    }

    /**
     * Returns raw cached bytes from in-memory LRU or disk, or {@code null} if not cached.
     */
    public byte[] getFaviconBytesFast(String urlOrHost) {
        final String host = extractHost(urlOrHost);
        if (host.isEmpty()) return null;
        return getFaviconBytesFastInternal(host, mCacheGeneration.get());
    }

    private byte[] getFaviconBytesFastInternal(String host, int expectedGen) {
        if (host == null || host.isEmpty()) return null;
        byte[] mem = mRawBytesCache.get(host);
        if (mem != null && isValidFaviconBytes(mem)) {
            return mem;
        }
        File file = getCacheFileForHost(host);
        if (file != null && file.exists() && file.length() > 32) {
            byte[] bytes = readFileBytes(file);
            if (bytes != null && isValidFaviconBytes(bytes)) {
                if (expectedGen < 0 || mCacheGeneration.get() == expectedGen) {
                    mRawBytesCache.put(host, bytes);
                }
                return bytes;
            }
        }
        return null;
    }

    // =========================================================================
    // Asynchronous Fetch & Smooth Notification
    // =========================================================================

    /**
     * Asynchronously loads a locally cached favicon from memory or disk without issuing network requests.
     */
    public void loadCachedFaviconAsync(String urlOrHost, final FaviconCallback callback) {
        loadFaviconAsyncInternal(urlOrHost, false, callback);
    }

    /**
     * Asynchronously loads the favicon for a URL or hostname (memory -> disk -> network probe).
     */
    public void loadFaviconAsync(String urlOrHost, final FaviconCallback callback) {
        loadFaviconAsyncInternal(urlOrHost, true, callback);
    }

    private void loadFaviconAsyncInternal(
        String urlOrHost,
        final boolean allowNetworkProbe,
        final FaviconCallback callback
    ) {
        final String host = extractHost(urlOrHost);
        if (host.isEmpty()) {
            if (callback != null) callback.onFaviconLoaded("", null);
            return;
        }

        Bitmap fast = getFaviconFromMemCache(host);
        if (fast != null) {
            if (callback != null) {
                callback.onFaviconLoaded(host, fast);
            }
            return;
        }

        if (isWithinCooldown(mUndecodableBitmapCache, host)) {
            if (callback != null) {
                callback.onFaviconLoaded(host, null);
            }
            return;
        }

        if (allowNetworkProbe && isWithinCooldown(mNegativeCache, host)) {
            if (callback != null) {
                callback.onFaviconLoaded(host, null);
            }
            return;
        }

        // Deduplicate in-flight requests for the same host + network capability
        final String inflightKey = allowNetworkProbe ? host : ("disk:" + host);
        boolean isFirstRequester = false;
        synchronized (mInFlightCallbacks) {
            List<FaviconCallback> list = mInFlightCallbacks.get(inflightKey);
            if (list == null) {
                list = new ArrayList<FaviconCallback>();
                mInFlightCallbacks.put(inflightKey, list);
                isFirstRequester = true;
            }
            if (callback != null) {
                list.add(callback);
            }
        }

        if (!isFirstRequester) {
            return;
        }

        final int startGen = mCacheGeneration.get();
        try {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    Bitmap resultBmp = null;
                    try {
                        resultBmp = getFaviconFromDisk(host, startGen);
                        if (allowNetworkProbe && resultBmp == null
                                && !isWithinCooldown(mUndecodableBitmapCache, host)
                                && mCacheGeneration.get() == startGen) {
                            ProbeOutcome outcome = probeAndCacheFavicon(host, startGen);
                            if (mCacheGeneration.get() == startGen && outcome != null) {
                                resultBmp = outcome.bitmap;
                            }
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Favicon load failed for " + host, t);
                    } finally {
                        final Bitmap finalBmp = (mCacheGeneration.get() == startGen) ? resultBmp : null;
                        dispatchInFlightCallbacks(host, inflightKey, finalBmp);
                    }
                }
            });
        } catch (Throwable submitErr) {
            Log.w(TAG, "Failed to schedule favicon load for " + host, submitErr);
            dispatchInFlightCallbacks(host, inflightKey, null);
        }
    }

    private void dispatchInFlightCallbacks(final String host, final String inflightKey, final Bitmap finalBmp) {
        final List<FaviconCallback> waiting;
        synchronized (mInFlightCallbacks) {
            waiting = mInFlightCallbacks.remove(inflightKey);
        }

        if (waiting != null && !waiting.isEmpty()) {
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    for (FaviconCallback cb : waiting) {
                        try {
                            cb.onFaviconLoaded(host, finalBmp);
                        } catch (Exception e) {
                            Log.w(TAG, "Callback error for " + host, e);
                        }
                    }
                }
            });
        }
    }

    /**
     * Caches a favicon captured natively by WebView during browsing (e.g. {@code onReceivedIcon}).
     */
    public void cacheVisitedFavicon(String pageUrl, final Bitmap icon) {
        if (pageUrl == null || icon == null || icon.isRecycled()) return;
        final String host = extractHost(pageUrl);
        if (host.isEmpty()) return;

        final int startGen = mCacheGeneration.get();
        int[] dims = computeScaledFaviconDims(icon.getWidth(), icon.getHeight(), MAX_FAVICON_DIM);
        if (dims[0] <= 0 || dims[1] <= 0) return;

        Bitmap copy = null;
        try {
            if (dims[0] < icon.getWidth() || dims[1] < icon.getHeight()) {
                copy = Bitmap.createScaledBitmap(icon, dims[0], dims[1], true);
            } else {
                Bitmap.Config cfg = icon.getConfig() != null ? icon.getConfig() : Bitmap.Config.ARGB_8888;
                copy = icon.copy(cfg, false);
            }
        } catch (Throwable ignored) {}
        if (copy == null || copy.isRecycled()) {
            return;
        }
        final Bitmap cachedIcon = copy;

        synchronized (mMemCache) {
            if (mCacheGeneration.get() != startGen) {
                return;
            }
            mMemCache.put(host, cachedIcon);
        }
        mNegativeCache.remove(host);
        mUndecodableBitmapCache.remove(host);

        long now = System.currentTimeMillis();
        Long lastPersist = mVisitedDiskWriteAtMs.get(host);
        if (lastPersist != null && (now - lastPersist.longValue()) < VISITED_DISK_DEDUP_MS) {
            return;
        }
        if (mVisitedDiskWriteAtMs.size() >= MAX_NEGATIVE_CACHE_ENTRIES) {
            mVisitedDiskWriteAtMs.clear();
        }
        mVisitedDiskWriteAtMs.put(host, Long.valueOf(now));

        mExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (mCacheGeneration.get() != startGen || cachedIcon.isRecycled()) return;
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    cachedIcon.compress(Bitmap.CompressFormat.PNG, 95, bos);
                    byte[] bytes = bos.toByteArray();
                    if (bytes.length > 32 && mCacheGeneration.get() == startGen) {
                        saveToDiskInternal(host, bytes, startGen);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    /**
     * Saves raw favicon bytes to disk under {@code cache/favicons/<host>.bin}.
     */
    public boolean saveToDisk(String host, byte[] bytes) {
        return saveToDiskInternal(host, bytes, -1);
    }

    private boolean saveToDiskInternal(String host, byte[] bytes, int expectedGen) {
        File file = getCacheFileForHost(host);
        if (file == null || bytes == null || bytes.length == 0) return false;
        boolean ok = AcidIo.writeBytesSafe(file, bytes);
        if (ok) {
            if (isValidFaviconBytes(bytes) && (expectedGen < 0 || mCacheGeneration.get() == expectedGen)) {
                mRawBytesCache.put(host, bytes);
            }
            if ((mDiskWriteCount.incrementAndGet() % 32) == 0) {
                trimDiskCacheIfNeeded();
            }
        }
        return ok;
    }

    private void trimDiskCacheIfNeeded() {
        try {
            File[] files = mCacheDir.listFiles();
            if (files == null || files.length == 0) return;
            long total = 0L;
            for (File f : files) {
                if (f != null && f.isFile()) {
                    total += f.length();
                }
            }
            if (total <= MAX_DISK_CACHE_BYTES) return;
            java.util.Arrays.sort(files, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    long la = a != null ? a.lastModified() : 0L;
                    long lb = b != null ? b.lastModified() : 0L;
                    return Long.compare(la, lb);
                }
            });
            long target = (MAX_DISK_CACHE_BYTES * 3L) / 4L;
            for (File f : files) {
                if (total <= target) break;
                if (f != null && f.isFile()) {
                    long len = f.length();
                    if (f.delete()) {
                        total -= len;
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    // =========================================================================
    // Network Probing & Decoding Internals
    // =========================================================================

    public static boolean isLocalOrIpHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.trim();
        if (h.startsWith("[")) {
            int close = h.indexOf(']');
            if (close > 0) {
                h = h.substring(1, close);
            }
        } else {
            int firstColon = h.indexOf(':');
            if (firstColon >= 0 && firstColon == h.lastIndexOf(':')) {
                h = h.substring(0, firstColon);
            }
        }
        if (h.contains(":")) {
            return true; // IPv6 literal (e.g. ::1, fe80::1, 2001:db8::1)
        }
        if ("localhost".equalsIgnoreCase(h) || h.startsWith("127.") || h.startsWith("192.168.")
                || h.startsWith("10.") || h.endsWith(".local") || h.endsWith(".lan")) {
            return true;
        }
        return IPV4_PATTERN.matcher(h).matches();
    }

    static int[] computeCandidateTimeouts(long remainingMs) {
        if (remainingMs < PROBE_MIN_REMAINING_MS) {
            return null;
        }
        int connectMs = (int) Math.min(PROBE_CANDIDATE_CONNECT_MAX_MS, remainingMs);
        int readMs = (int) Math.min(PROBE_CANDIDATE_READ_MAX_MS, remainingMs);
        return new int[] { connectMs, readMs };
    }

    private ProbeOutcome probeAndCacheFavicon(final String host, final int startGen) {
        if (host == null || host.isEmpty()) return ProbeOutcome.EMPTY;
        String sfKey = startGen + ":" + host;
        ProbeOutcome outcome = mProbeSingleFlight.getOrRun(sfKey, new Callable<ProbeOutcome>() {
            @Override
            public ProbeOutcome call() {
                byte[] existing = getFaviconBytesFastInternal(host, startGen);
                if (existing != null) {
                    Bitmap bmp = getFaviconFromMemCache(host);
                    if (bmp == null && !isWithinCooldown(mUndecodableBitmapCache, host)) {
                        bmp = decodeAndCacheBitmap(host, existing, startGen);
                    }
                    return new ProbeOutcome(existing, bmp);
                }
                byte[] downloaded = probeAndDownloadFaviconBytes(host);
                if (downloaded != null && isValidFaviconBytes(downloaded)) {
                    Bitmap bmp = decodeFaviconBitmap(downloaded);
                    if (mCacheGeneration.get() == startGen) {
                        saveToDiskInternal(host, downloaded, startGen);
                        mNegativeCache.remove(host);
                        if (bmp != null) {
                            synchronized (mMemCache) {
                                if (mCacheGeneration.get() == startGen) {
                                    mMemCache.put(host, bmp);
                                }
                            }
                            mUndecodableBitmapCache.remove(host);
                        } else {
                            recordUndecodableBitmap(host);
                        }
                    }
                    return new ProbeOutcome(downloaded, bmp);
                }
                if (mCacheGeneration.get() == startGen) {
                    recordNegativeLookup(host);
                }
                return ProbeOutcome.EMPTY;
            }
        }, PROBE_TOTAL_DEADLINE_MS + 500L);
        return outcome != null ? outcome : ProbeOutcome.EMPTY;
    }

    private byte[] probeAndDownloadFaviconBytes(String host) {
        List<String> candidates = new ArrayList<String>();
        boolean isLocalOrIp = isLocalOrIpHost(host);

        if (isLocalOrIp) {
            candidates.add("http://" + host + "/favicon.ico");
            candidates.add("http://" + host + "/apple-touch-icon.png");
            candidates.add("https://" + host + "/favicon.ico");
        } else {
            candidates.add("https://" + host + "/favicon.ico");
            candidates.add("https://" + host + "/apple-touch-icon.png");
            candidates.add("http://" + host + "/favicon.ico");
            if (!host.contains(":")) {
                candidates.add("https://icons.duckduckgo.com/ip3/" + host + ".ico");
            }
        }

        long deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROBE_TOTAL_DEADLINE_MS);
        for (String cand : candidates) {
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime());
            int[] timeouts = computeCandidateTimeouts(remainingMs);
            if (timeouts == null) {
                break;
            }
            AcidHttp.UrlValidator validator = isLocalOrIp
                ? AcidHttp.createDownloadValidator(cand)
                : AcidHttp.REMOTE_FETCH_VALIDATOR;
            byte[] b = fetchUrlBytes(cand, validator, timeouts[0], timeouts[1]);
            if (b != null && isValidFaviconBytes(b)) {
                return b;
            }
        }
        return null;
    }

    public static byte[] fetchUrlBytes(String urlStr) {
        return fetchUrlBytes(urlStr, AcidHttp.REMOTE_FETCH_VALIDATOR);
    }

    public static byte[] fetchUrlBytes(String urlStr, AcidHttp.UrlValidator validator) {
        return fetchUrlBytes(urlStr, validator, 2500, 3000);
    }

    static byte[] fetchUrlBytes(
        String urlStr,
        AcidHttp.UrlValidator validator,
        int connectTimeoutMs,
        int readTimeoutMs
    ) {
        HttpURLConnection conn = null;
        InputStream is = null;
        try {
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("User-Agent", BrowserController.UA_MOBILE);
            headers.put("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
            conn = AcidHttp.openConnectionWithRedirects(
                urlStr, "GET", headers, connectTimeoutMs, readTimeoutMs, 3,
                validator != null ? validator : AcidHttp.REMOTE_FETCH_VALIDATOR,
                AcidHttp.SAME_ORIGIN_CREDENTIALS, null
            );
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                return null;
            }
            is = new BufferedInputStream(conn.getInputStream());
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > MAX_FAVICON_BYTES) {
                    return null;
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Exception ignored) {
            return null;
        } finally {
            AcidIo.closeQuietly(is);
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored2) {}
            }
        }
    }

    static final int MAX_FAVICON_DIM = 192;

    static int[] computeScaledFaviconDims(int width, int height, int maxEdge) {
        if (width <= 0 || height <= 0 || maxEdge <= 0) {
            return new int[]{0, 0};
        }
        int largest = Math.max(width, height);
        if (largest <= maxEdge) {
            return new int[]{width, height};
        }
        float scale = (float) maxEdge / (float) largest;
        return new int[]{
            Math.max(1, Math.round(width * scale)),
            Math.max(1, Math.round(height * scale))
        };
    }

    public static Bitmap decodeFaviconBitmap(byte[] b) {
        if (b == null || b.length < 32 || isSvgFaviconBytes(b)) return null;
        try {
            BitmapFactory.Options boundsOpts = new BitmapFactory.Options();
            boundsOpts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, boundsOpts);
            if (boundsOpts.outWidth <= 1 || boundsOpts.outHeight <= 1
                || boundsOpts.outWidth > 4096 || boundsOpts.outHeight > 4096) {
                return null; // Guard against invalid icons and PNG decompression bombs
            }
            int sampleSize = 1;
            int maxEdge = Math.max(boundsOpts.outWidth, boundsOpts.outHeight);
            while (maxEdge / sampleSize > MAX_FAVICON_DIM) {
                sampleSize *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeByteArray(b, 0, b.length, opts);
            if (bmp != null && bmp.getWidth() > 1 && bmp.getHeight() > 1) {
                return bmp;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean isValidFaviconBytes(byte[] b) {
        if (b == null || b.length < 32) return false;
        // PNG: 89 50 4E 47
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return true;
        // ICO: 00 00 01 00 or 00 00 02 00
        if (b[0] == 0 && b[1] == 0 && (b[2] == 1 || b[2] == 2) && b[3] == 0) return true;
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return true;
        // GIF: GIF8
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return true;
        // WebP: RIFF....WEBP
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return true;
        // BMP: BM
        if (b[0] == 'B' && b[1] == 'M') return true;
        // SVG
        return isSvgFaviconBytes(b);
    }

    private static boolean isSvgFaviconBytes(byte[] b) {
        if (b == null || b.length < 32) return false;
        String head = new String(b, 0, Math.min(b.length, 160), StandardCharsets.UTF_8).toLowerCase(Locale.US);
        return head.contains("<svg") && !head.contains("<html");
    }

    public static String detectFaviconMime(byte[] b) {
        if (b != null && b.length >= 4) {
            if ((b[0] & 0xFF) == 0x89 && b[1] == 'P') return "image/png";
            if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return "image/jpeg";
            if (b[0] == 'G' && b[1] == 'I') return "image/gif";
            if (b[0] == 'R' && b[1] == 'I') return "image/webp";
            String head = new String(b, 0, Math.min(b.length, 120), StandardCharsets.UTF_8).toLowerCase(Locale.US);
            if (head.contains("<svg")) return "image/svg+xml";
        }
        return "image/x-icon";
    }

    public WebResourceResponse interceptFaviconWebRequest(Uri reqUri) {
        try {
            String rawHost = reqUri.getQueryParameter("host");
            String targetUrl = reqUri.getQueryParameter("url");
            String host = (rawHost != null && !rawHost.isEmpty()) ? extractHost(rawHost) : null;
            if ((host == null || host.isEmpty()) && targetUrl != null) {
                host = extractHost(targetUrl);
            }
            if (host == null || host.trim().isEmpty()) {
                return buildEmpty404Response();
            }
            host = host.trim().toLowerCase(Locale.US);

            byte[] cached = getFaviconBytesFast(host);
            if (cached != null) {
                return buildFaviconResponse(cached);
            }

            Long lastFail = mNegativeCache.get(host);
            if (lastFail != null && (System.currentTimeMillis() - lastFail.longValue()) < NEGATIVE_CACHE_TTL_MS) {
                return buildEmpty404Response();
            }

            final int startGen = mCacheGeneration.get();
            ProbeOutcome outcome = probeAndCacheFavicon(host, startGen);
            if (outcome != null && outcome.rawBytes != null && isValidFaviconBytes(outcome.rawBytes)) {
                return buildFaviconResponse(outcome.rawBytes);
            }
        } catch (Exception ignored) {}
        return buildEmpty404Response();
    }

    public static WebResourceResponse buildFaviconResponse(byte[] bytes) {
        String mime = detectFaviconMime(bytes);
        WebResourceResponse resp = new WebResourceResponse(mime, null, new ByteArrayInputStream(bytes));
        if (Build.VERSION.SDK_INT >= 21) {
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Cache-Control", "public, max-age=31536000, immutable");
            headers.put("Content-Security-Policy", "default-src 'none'; sandbox");
            headers.put("X-Content-Type-Options", "nosniff");
            resp.setResponseHeaders(headers);
        }
        return resp;
    }

    public static WebResourceResponse buildEmpty404Response() {
        WebResourceResponse resp = new WebResourceResponse(
            "text/plain", "UTF-8", new ByteArrayInputStream(new byte[0])
        );
        if (Build.VERSION.SDK_INT >= 21) {
            resp.setStatusCodeAndReasonPhrase(404, "Not Found");
        }
        return resp;
    }

    private static byte[] readFileBytes(File f) {
        if (f == null || !f.exists() || f.length() > MAX_FAVICON_BYTES) return null;
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            return AcidIo.readBytesCapped(fis, MAX_FAVICON_BYTES);
        } catch (Exception e) {
            return null;
        } finally {
            AcidIo.closeQuietly(fis);
        }
    }
}
