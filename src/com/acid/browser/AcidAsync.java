package com.acid.browser;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Managed background task executor with main-thread result delivery and cancellation.
 *
 * <p>Replaces unmanaged {@code new Thread(...).start()} calls in UI sheets and managers so
 * tasks cancelled when a sheet closes never touch detached views.
 */
public final class AcidAsync {

    public interface Task<T> {
        T execute() throws Exception;
    }

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(Exception error);
    }

    public static final class Handle {
        private final AtomicBoolean mCancelled = new AtomicBoolean(false);
        private volatile Future<?> mFuture;

        void attach(Future<?> future) {
            mFuture = future;
            if (mCancelled.get() && future != null) {
                future.cancel(true);
            }
        }

        public void cancel() {
            if (mCancelled.compareAndSet(false, true)) {
                Future<?> f = mFuture;
                if (f != null) {
                    f.cancel(true);
                }
            }
        }

        public boolean isCancelled() {
            return mCancelled.get();
        }
    }

    private static final String TAG = "AcidAsync";

    private static final int POOL_THREADS = 8;

    private static final ExecutorService POOL = createBoundedPool();

    private static ExecutorService createBoundedPool() {
        java.util.concurrent.ThreadPoolExecutor exec = new java.util.concurrent.ThreadPoolExecutor(
            POOL_THREADS,
            POOL_THREADS,
            60L,
            java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.LinkedBlockingQueue<Runnable>(),
            new ThreadFactory() {
                private final AtomicInteger mCount = new AtomicInteger(1);
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "AcidAsync-" + mCount.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            }
        );
        exec.allowCoreThreadTimeOut(true);
        return exec;
    }

    private static final ExecutorService SERIAL_IO = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "AcidAsync-SerialIO");
            t.setDaemon(true);
            return t;
        }
    });

    private static final Object MAIN_HANDLER_LOCK = new Object();
    private static volatile Handler sMainHandler;
    private static volatile Looper sMainHandlerLooper;

    private static Handler getMainHandler(Looper main) {
        Handler h = sMainHandler;
        if (h == null || sMainHandlerLooper != main) {
            synchronized (MAIN_HANDLER_LOCK) {
                h = sMainHandler;
                if (h == null || sMainHandlerLooper != main) {
                    h = new Handler(main);
                    sMainHandlerLooper = main;
                    sMainHandler = h;
                }
            }
        }
        return h;
    }

    private AcidAsync() {}

    private static Runnable guardRunnable(final Runnable action) {
        return new Runnable() {
            @Override
            public void run() {
                try {
                    action.run();
                } catch (Throwable t) {
                    android.util.Log.e(TAG, "Uncaught async task error", t);
                }
            }
        };
    }

    public static Future<?> run(Runnable action) {
        if (action == null) return null;
        return POOL.submit(guardRunnable(action));
    }

    public static Future<?> runSerialized(Runnable action) {
        if (action == null) return null;
        return SERIAL_IO.submit(guardRunnable(action));
    }

    public static boolean isMainThread() {
        try {
            Looper main = Looper.getMainLooper();
            return main != null && Looper.myLooper() == main;
        } catch (Throwable ignored) {
            // JVM unit test environment where Looper is stubbed
            return false;
        }
    }

    public static <T> Handle run(final Task<T> task, final Callback<T> callback) {
        final Handle handle = new Handle();
        Future<?> future = POOL.submit(new Runnable() {
            @Override
            public void run() {
                if (handle.isCancelled()) return;
                try {
                    final T res = task.execute();
                    if (handle.isCancelled()) return;
                    postToMain(new Runnable() {
                        @Override
                        public void run() {
                            if (!handle.isCancelled() && callback != null) {
                                callback.onSuccess(res);
                            }
                        }
                    });
                } catch (final Throwable t) {
                    if (handle.isCancelled()) return;
                    final Exception wrapped = (t instanceof Exception)
                        ? (Exception) t
                        : new RuntimeException(t);
                    postToMain(new Runnable() {
                        @Override
                        public void run() {
                            if (!handle.isCancelled() && callback != null) {
                                callback.onError(wrapped);
                            }
                        }
                    });
                }
            }
        });
        handle.attach(future);
        return handle;
    }

    public static void postToMain(Runnable action) {
        if (action == null) return;
        Looper main = null;
        Looper current = null;
        Handler handler = null;
        try {
            main = Looper.getMainLooper();
            if (main != null) {
                current = Looper.myLooper();
                if (current != main) {
                    handler = getMainHandler(main);
                }
            }
        } catch (Throwable ignored) {
            // JVM unit test environment where Looper/Handler is stubbed
            main = null;
            handler = null;
        }
        if (main != null) {
            if (current == main) {
                action.run();
            } else if (handler != null) {
                handler.post(action);
            } else {
                action.run();
            }
            return;
        }
        action.run();
    }
}
