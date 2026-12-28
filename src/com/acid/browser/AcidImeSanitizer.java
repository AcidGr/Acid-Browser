package com.acid.browser;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.inputmethod.InputConnection;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Sanitizes multi-line IME {@code setComposingText} / composing-replacement payloads before they
 * reach Chromium Blink's {@code InputMethodController}.
 *
 * <p>AI voice keyboards (such as WeChat Input Method's post-dictation auto-formatting) replace a
 * long single-line composing draft with multi-paragraph text containing {@code '\n'} via
 * {@code setComposingText(..., isComposing=true)} followed shortly by {@code finishComposingText()}.
 * In {@code contenteditable} rich-text editors (Lexical, ProseMirror, TipTap, Quill, Slate), Blink
 * splits that single composing update into multiple {@code <p>} nodes and fires repeated
 * {@code input(insertCompositionText)} events while {@code isComposing=true}, causing the editor's
 * reconciler to discard all preceding paragraphs and leave only the last sentence.
 *
 * <p>When active, this wrapper transparently passes through all single-line input untouched and
 * rewrites multi-line composing updates into a clean two-phase sequence:
 * <ol>
 *   <li>Close and clear the prior composing draft via {@code commitText("", 1)} so the web editor
 *       processes {@code compositionend} cleanly;</li>
 *   <li>Commit the full formatted multi-line text via non-composing {@code commitText(text, pos)}
 *       ({@code beforeinput(insertText, isComposing=false)}) once {@code finishComposingText()}
 *       arrives (with a short post-clear gap and a fallback timer for streaming IMEs).</li>
 * </ol>
 *
 * <p>Implemented via {@link Proxy} on {@link InputConnection} so all Android API 24–37 methods
 * (including {@code getHandler()}, API 33 3-arg {@code setComposingText}/{@code commitText} with
 * {@code TextAttribute}, {@code getSurroundingText()}, and {@code replaceText()}) are intercepted
 * or forwarded seamlessly even when compiled against {@code android-23/android.jar}.
 */
public final class AcidImeSanitizer {

    private static final String TAG = "AcidImeSanitizer";

    static final int MIN_STANDALONE_MULTILINE_LEN = 10;
    static final long MIN_COMMIT_GAP_MS = 24L;
    static final long FALLBACK_FLUSH_DELAY_MS = 350L;

    interface Clock {
        long uptimeMillis();
    }

    interface Scheduler {
        void postDelayed(Runnable action, long delayMs);
        void removeCallbacks(Runnable action);
    }

    private static final Clock SYSTEM_CLOCK = new Clock() {
        @Override
        public long uptimeMillis() {
            return SystemClock.uptimeMillis();
        }
    };

    private AcidImeSanitizer() {}

    /**
     * Wraps {@code target} with a dynamic {@link InputConnection} proxy backed by the SSOT
     * {@code enabledState}. Returns {@code null} if {@code target} is {@code null}.
     */
    public static InputConnection wrap(InputConnection target, StateSource.BoolState enabledState) {
        if (target == null) return null;
        return wrapInternal(target, enabledState, SYSTEM_CLOCK, createAndroidScheduler(target));
    }

    /**
     * Deterministic test seam allowing JVM unit tests to inject a virtual clock and scheduler.
     */
    static InputConnection wrapForTest(
        InputConnection target,
        StateSource.BoolState enabledState,
        Clock clock,
        Scheduler scheduler
    ) {
        if (target == null) return null;
        return wrapInternal(
            target,
            enabledState,
            clock != null ? clock : SYSTEM_CLOCK,
            scheduler
        );
    }

    private static InputConnection wrapInternal(
        InputConnection target,
        StateSource.BoolState enabledState,
        Clock clock,
        Scheduler scheduler
    ) {
        try {
            return (InputConnection) Proxy.newProxyInstance(
                InputConnection.class.getClassLoader(),
                new Class<?>[]{InputConnection.class},
                new SanitizingHandler(target, enabledState, clock, scheduler)
            );
        } catch (Throwable t) {
            Log.w(TAG, "Failed to create InputConnection proxy; falling back to raw target", t);
            return target;
        }
    }

    static boolean containsLineBreak(CharSequence text) {
        if (text == null) return false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                return true;
            }
        }
        return false;
    }

    static String normalizeLineBreaks(CharSequence text) {
        if (text == null) return "";
        String s = text.toString();
        if (s.indexOf('\r') < 0) {
            return s;
        }
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Determines whether an incoming {@code setComposingText} payload should be converted from
     * multi-line composing into a non-composing {@code commitText}.
     */
    static boolean shouldSanitizeComposingText(
        CharSequence text,
        boolean hadPriorComposingText,
        boolean hasUnfinalizedPending
    ) {
        if (text == null || text.length() == 0) return false;
        if (!containsLineBreak(text)) return false;
        return hasUnfinalizedPending
            || hadPriorComposingText
            || text.length() >= MIN_STANDALONE_MULTILINE_LEN;
    }

    private static Scheduler createAndroidScheduler(final InputConnection target) {
        Handler resolved = resolveTargetHandler(target);
        final Handler dispatchHandler = resolved != null ? resolved : new Handler(Looper.getMainLooper());
        return new Scheduler() {
            @Override
            public void postDelayed(Runnable action, long delayMs) {
                if (delayMs <= 0L) {
                    dispatchHandler.post(action);
                } else {
                    dispatchHandler.postDelayed(action, delayMs);
                }
            }

            @Override
            public void removeCallbacks(Runnable action) {
                dispatchHandler.removeCallbacks(action);
            }
        };
    }

    private static Handler resolveTargetHandler(InputConnection target) {
        if (target == null) return null;
        try {
            Method m = target.getClass().getMethod("getHandler");
            Object res = m.invoke(target);
            if (res instanceof Handler) {
                return (Handler) res;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static final class SanitizingHandler implements InvocationHandler {
        private final InputConnection mTarget;
        private final StateSource.BoolState mEnabledState;
        private final Clock mClock;
        private final Scheduler mScheduler;
        private final Object mLock = new Object();

        private boolean mHadComposingText = false;
        private int mBatchDepth = 0;

        private String mPendingText = null;
        private int mPendingCursorPos = 1;
        private boolean mPendingFinalized = false;
        private long mClearedAtUptimeMs = 0L;
        private int mGeneration = 0;
        private Runnable mScheduledFlush = null;

        SanitizingHandler(
            InputConnection target,
            StateSource.BoolState enabledState,
            Clock clock,
            Scheduler scheduler
        ) {
            mTarget = target;
            mEnabledState = enabledState;
            mClock = clock;
            mScheduler = scheduler;
        }

        private boolean isEnabled() {
            return mEnabledState == null || mEnabledState.get();
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();

            if (method.getDeclaringClass() == Object.class) {
                if ("equals".equals(name)) {
                    return Boolean.valueOf(proxy == (args != null && args.length > 0 ? args[0] : null));
                }
                if ("hashCode".equals(name)) {
                    return Integer.valueOf(System.identityHashCode(proxy));
                }
                if ("toString".equals(name)) {
                    return "AcidImeSanitizer(" + mTarget + ")";
                }
            }

            if ("beginBatchEdit".equals(name) && (args == null || args.length == 0)) {
                Object res = invokeTarget(method, args);
                if (Boolean.TRUE.equals(res)) {
                    synchronized (mLock) {
                        mBatchDepth++;
                    }
                }
                return res;
            }

            if ("endBatchEdit".equals(name) && (args == null || args.length == 0)) {
                Object res = invokeTarget(method, args);
                String immediateText = null;
                int immediatePos = 1;
                synchronized (mLock) {
                    if (mBatchDepth > 0) mBatchDepth--;
                    if (mBatchDepth == 0 && mPendingText != null && mPendingFinalized) {
                        if (mScheduler == null) {
                            immediateText = mPendingText;
                            immediatePos = mPendingCursorPos;
                            cancelPendingLocked();
                            mHadComposingText = false;
                        } else {
                            long elapsed = mClock.uptimeMillis() - mClearedAtUptimeMs;
                            long delay = elapsed >= MIN_COMMIT_GAP_MS ? 1L : (MIN_COMMIT_GAP_MS - elapsed);
                            scheduleFlushLocked(delay);
                        }
                    }
                }
                if (immediateText != null) {
                    mTarget.commitText(immediateText, immediatePos);
                }
                return res;
            }

            if ("setComposingText".equals(name)
                    && args != null && args.length >= 2
                    && (args[0] == null || args[0] instanceof CharSequence)
                    && args[1] instanceof Integer) {
                return Boolean.valueOf(handleSetComposingText(
                    method, args, (CharSequence) args[0], ((Integer) args[1]).intValue()
                ));
            }

            if ("commitText".equals(name)
                    && args != null && args.length >= 2
                    && (args[0] == null || args[0] instanceof CharSequence)
                    && args[1] instanceof Integer) {
                return Boolean.valueOf(handleCommitText(
                    method, args, (CharSequence) args[0], ((Integer) args[1]).intValue()
                ));
            }

            if ("finishComposingText".equals(name) && (args == null || args.length == 0)) {
                return Boolean.valueOf(handleFinishComposingText(method, args));
            }

            if ("setComposingRegion".equals(name)
                    && args != null && args.length >= 2
                    && args[0] instanceof Integer && args[1] instanceof Integer) {
                flushPendingSynchronously();
                Object res = invokeTarget(method, args);
                int start = ((Integer) args[0]).intValue();
                int end = ((Integer) args[1]).intValue();
                synchronized (mLock) {
                    mHadComposingText = (start != end);
                }
                return res;
            }

            if ("closeConnection".equals(name) && (args == null || args.length == 0)) {
                flushPendingSynchronously();
                synchronized (mLock) {
                    mHadComposingText = false;
                    mBatchDepth = 0;
                    cancelScheduledLocked();
                }
                return invokeTarget(method, args);
            }

            if (shouldFlushBeforeMethod(name)) {
                flushPendingSynchronously();
            }

            return invokeTarget(method, args);
        }

        private static boolean shouldFlushBeforeMethod(String name) {
            return "deleteSurroundingText".equals(name)
                || "deleteSurroundingTextInCodePoints".equals(name)
                || "replaceText".equals(name)
                || "sendKeyEvent".equals(name)
                || "performEditorAction".equals(name)
                || "performContextMenuAction".equals(name)
                || "setSelection".equals(name)
                || "commitCompletion".equals(name)
                || "commitCorrection".equals(name);
        }

        private boolean handleSetComposingText(
            Method method,
            Object[] args,
            CharSequence text,
            int newCursorPosition
        ) throws Throwable {
            if (!isEnabled()) {
                flushPendingSynchronously();
                Object res = invokeTarget(method, args);
                synchronized (mLock) {
                    mHadComposingText = (text != null && text.length() > 0);
                }
                return Boolean.TRUE.equals(res);
            }

            boolean needFlushFinalizedFirst = false;
            boolean shouldSanitize;
            boolean needClearComposing = false;

            synchronized (mLock) {
                if (mPendingText != null && mPendingFinalized) {
                    needFlushFinalizedFirst = true;
                }
            }
            if (needFlushFinalizedFirst) {
                flushPendingSynchronously();
            }

            synchronized (mLock) {
                boolean hasUnfinalized = (mPendingText != null && !mPendingFinalized);
                shouldSanitize = shouldSanitizeComposingText(text, mHadComposingText, hasUnfinalized);
                if (!shouldSanitize) {
                    if (hasUnfinalized) {
                        // IME replaced its unfinalized multi-line draft with a single-line or empty
                        // composing string: discard stale multi-line buffer and forward normally.
                        cancelPendingLocked();
                    }
                    mHadComposingText = (text != null && text.length() > 0);
                } else {
                    if (!hasUnfinalized) {
                        needClearComposing = true;
                    }
                }
            }

            if (!shouldSanitize) {
                Object res = invokeTarget(method, args);
                return Boolean.TRUE.equals(res);
            }

            if (needClearComposing) {
                mTarget.commitText("", 1);
                Log.d(TAG, "Sanitizing multi-line setComposingText (len=" + text.length() + ")");
            }

            String normalized = normalizeLineBreaks(text);
            String syncFallbackText = null;
            int syncFallbackPos = 1;
            synchronized (mLock) {
                if (needClearComposing) {
                    mHadComposingText = false;
                    mClearedAtUptimeMs = mClock.uptimeMillis();
                }
                if (mScheduler == null) {
                    syncFallbackText = normalized;
                    syncFallbackPos = newCursorPosition;
                    cancelPendingLocked();
                } else {
                    mPendingText = normalized;
                    mPendingCursorPos = newCursorPosition;
                    mPendingFinalized = false;
                    scheduleFlushLocked(FALLBACK_FLUSH_DELAY_MS);
                }
            }
            if (syncFallbackText != null) {
                mTarget.commitText(syncFallbackText, syncFallbackPos);
            }
            return true;
        }

        private boolean handleCommitText(
            Method method,
            Object[] args,
            CharSequence text,
            int newCursorPosition
        ) throws Throwable {
            if (!isEnabled()) {
                flushPendingSynchronously();
                synchronized (mLock) {
                    mHadComposingText = false;
                }
                Object res = invokeTarget(method, args);
                return Boolean.TRUE.equals(res);
            }

            boolean flushFinalizedFirst = false;
            boolean deferBecauseActiveCompose = false;
            boolean deferBecauseRecentClear = false;
            long remainingGap = 0L;

            synchronized (mLock) {
                if (mPendingText != null && mPendingFinalized) {
                    flushFinalizedFirst = true;
                } else if (mPendingText != null && !mPendingFinalized) {
                    // Explicit commitText supersedes unfinalized multi-line composing draft.
                    cancelPendingLocked();
                    if (text != null && text.length() > 0 && containsLineBreak(text)) {
                        long elapsed = mClock.uptimeMillis() - mClearedAtUptimeMs;
                        if (mBatchDepth > 0 || elapsed < MIN_COMMIT_GAP_MS) {
                            deferBecauseRecentClear = true;
                            remainingGap = Math.max(0L, MIN_COMMIT_GAP_MS - elapsed);
                        }
                    }
                } else if (mHadComposingText && text != null && text.length() > 0 && containsLineBreak(text)) {
                    // IME replaced an active composing draft directly with multi-line commitText.
                    deferBecauseActiveCompose = true;
                }
            }

            if (flushFinalizedFirst) {
                flushPendingSynchronously();
            }

            if (deferBecauseActiveCompose) {
                mTarget.commitText("", 1);
                Log.d(TAG, "Sanitizing multi-line commitText over active composition (len=" + text.length() + ")");
                return enqueueFinalizedCommit(normalizeLineBreaks(text), newCursorPosition, MIN_COMMIT_GAP_MS, true);
            }

            if (deferBecauseRecentClear) {
                return enqueueFinalizedCommit(normalizeLineBreaks(text), newCursorPosition, Math.max(1L, remainingGap), false);
            }

            synchronized (mLock) {
                mHadComposingText = false;
            }
            Object res = invokeTarget(method, args);
            return Boolean.TRUE.equals(res);
        }

        private boolean enqueueFinalizedCommit(
            String normalized,
            int newCursorPosition,
            long delayMs,
            boolean resetClearedTimestamp
        ) {
            boolean commitNow = false;
            synchronized (mLock) {
                mHadComposingText = false;
                if (resetClearedTimestamp) {
                    mClearedAtUptimeMs = mClock.uptimeMillis();
                }
                if (mBatchDepth == 0 && mScheduler == null) {
                    cancelPendingLocked();
                    commitNow = true;
                } else {
                    mPendingText = normalized;
                    mPendingCursorPos = newCursorPosition;
                    mPendingFinalized = true;
                    if (mBatchDepth == 0) {
                        scheduleFlushLocked(delayMs);
                    }
                }
            }
            if (commitNow) {
                return mTarget.commitText(normalized, newCursorPosition);
            }
            return true;
        }

        private boolean handleFinishComposingText(Method method, Object[] args) throws Throwable {
            String immediateText = null;
            int immediatePos = 1;
            boolean handledPending = false;

            synchronized (mLock) {
                if (mPendingText != null) {
                    handledPending = true;
                    mPendingFinalized = true;
                    mHadComposingText = false;
                    if (mBatchDepth == 0) {
                        long elapsed = mClock.uptimeMillis() - mClearedAtUptimeMs;
                        if (elapsed >= MIN_COMMIT_GAP_MS || mScheduler == null) {
                            immediateText = mPendingText;
                            immediatePos = mPendingCursorPos;
                            cancelPendingLocked();
                        } else {
                            scheduleFlushLocked(MIN_COMMIT_GAP_MS - elapsed);
                        }
                    } else {
                        cancelScheduledLocked();
                    }
                } else {
                    mHadComposingText = false;
                }
            }

            if (handledPending) {
                if (immediateText != null) {
                    return mTarget.commitText(immediateText, immediatePos);
                }
                return true;
            }

            Object res = invokeTarget(method, args);
            return Boolean.TRUE.equals(res);
        }

        private void scheduleFlushLocked(long delayMs) {
            cancelScheduledLocked();
            if (mScheduler == null) {
                return;
            }
            final int expectedGen = ++mGeneration;
            Runnable task = new Runnable() {
                @Override
                public void run() {
                    String textToCommit = null;
                    int posToCommit = 1;
                    synchronized (mLock) {
                        if (mGeneration != expectedGen || mPendingText == null) {
                            return;
                        }
                        if (mBatchDepth > 0) {
                            mPendingFinalized = true;
                            mScheduledFlush = null;
                            return;
                        }
                        textToCommit = mPendingText;
                        posToCommit = mPendingCursorPos;
                        mPendingText = null;
                        mPendingFinalized = false;
                        mScheduledFlush = null;
                        mHadComposingText = false;
                    }
                    try {
                        mTarget.commitText(textToCommit, posToCommit);
                    } catch (Throwable t) {
                        Log.w(TAG, "Deferred commitText failed", t);
                    }
                }
            };
            mScheduledFlush = task;
            mScheduler.postDelayed(task, delayMs);
        }

        private void flushPendingSynchronously() {
            String textToCommit = null;
            int posToCommit = 1;
            synchronized (mLock) {
                if (mPendingText == null) return;
                textToCommit = mPendingText;
                posToCommit = mPendingCursorPos;
                cancelPendingLocked();
                mHadComposingText = false;
            }
            try {
                mTarget.commitText(textToCommit, posToCommit);
            } catch (Throwable t) {
                Log.w(TAG, "Synchronous pending commitText failed", t);
            }
        }

        private void cancelPendingLocked() {
            mPendingText = null;
            mPendingFinalized = false;
            cancelScheduledLocked();
        }

        private void cancelScheduledLocked() {
            mGeneration++;
            if (mScheduledFlush != null && mScheduler != null) {
                mScheduler.removeCallbacks(mScheduledFlush);
                mScheduledFlush = null;
            }
        }

        private Object invokeTarget(Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(mTarget, args);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }
        }
    }
}
