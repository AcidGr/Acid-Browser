package com.acid.browser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Autonomous In-App Agent Loop Engine for Acid Browser (Multi-Session Edition).
 * - Persists every session's UI bubbles (User, Thinking, Tool Call with full args & result, Assistant Markdown)
 *   and pruned OpenAI API message history via AcidSessionStore.
 * - Connects directly to any OpenAI-compatible Chat Completions endpoint.
 * - Supports DeepSeek R1 / Reasoner `reasoning_content` and inline `<think>` blocks.
 */
public class AcidAgentLoop {

    private static final String TAG = "AcidAgentLoop";

    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com/v1";
    public static final String DEFAULT_MODEL = "deepseek-flash";

    public interface AgentLoopListener {
        void onLoopStateChanged(boolean running, boolean pausedForTakeover, int step);
        void onSessionLoaded(AcidSessionStore.AgentSession session);
        void onUiItemAdded(AcidSessionStore.UiMessageItem item);
        void onUiItemUpdated(AcidSessionStore.UiMessageItem item);
        void onContextUsageUpdated(int totalTokens, int promptTokens, int cachedTokens);
    }

    public static final int DEFAULT_MAX_LOOP_STEPS = 200;
    public static final int MAX_RETAINED_IMAGES = 30;
    public static final long MAX_RETAINED_IMAGE_BASE64_BYTES = 16L * 1024L * 1024L;
    public static final int IMAGE_OFFLOAD_COUNT_QUANTUM = 10;
    public static final long IMAGE_OFFLOAD_BYTES_QUANTUM = 8L * 1024L * 1024L;

    private final BrowserController mController;
    private final AcidSandboxTools mSandboxTools;
    private final AcidSessionStore mSessionStore;
    private final AcidModelStore mModelStore;
    private final AgentLoopListener mListener;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final JSONArray mToolsSchema;

    private volatile boolean mRunning = false;
    private volatile boolean mStopRequested = false;
    private volatile boolean mPausedForTakeover = false;
    private volatile Thread mWorkerThread = null;
    private final Object mWorkerLock = new Object();
    private final java.util.Set<Thread> mActiveWorkers = new java.util.HashSet<Thread>();
    private volatile HttpURLConnection mActiveConnection = null;
    private final java.util.concurrent.atomic.AtomicInteger mRunGeneration = new java.util.concurrent.atomic.AtomicInteger(0);

    public AcidAgentLoop(Context context, BrowserController controller, AgentLoopListener listener) {
        mController = controller;
        mSandboxTools = new AcidSandboxTools(controller);
        mSessionStore = new AcidSessionStore(context);
        mModelStore = new AcidModelStore(context);
        mListener = listener;
        mToolsSchema = AcidSandboxTools.buildToolsSchema();
    }

    public AcidSessionStore getSessionStore() {
        return mSessionStore;
    }

    public AcidModelStore getModelStore() {
        return mModelStore;
    }

    public AcidSessionStore.AgentSession getActiveSession() {
        return mSessionStore.getActiveSession();
    }

    public java.io.File getWorkspaceDir() {
        return mSandboxTools.getWorkspaceDir();
    }

    // =========================================================================
    // Model Configuration & Selection Queries
    // =========================================================================

    public String getBaseUrl() {
        AcidModelStore.ConfiguredProvider p = mModelStore.getActiveProvider();
        return (p != null && !p.baseUrl.isEmpty()) ? p.baseUrl : DEFAULT_BASE_URL;
    }

    public String getApiKey() {
        AcidModelStore.ConfiguredProvider p = mModelStore.getActiveProvider();
        return (p != null && p.apiKey != null) ? p.apiKey : "";
    }

    public String getModelName() {
        AcidModelStore.ModelEntry m = mModelStore.getActiveModel();
        return (m != null && !m.id.isEmpty()) ? m.id : DEFAULT_MODEL;
    }

    public String getModelStatusDisplay() {
        return mModelStore.getStatusDisplayText();
    }

    public boolean isRunning() {
        return mRunning;
    }

    public boolean isPausedForTakeover() {
        return mPausedForTakeover;
    }

    public boolean isStopRequested() {
        return mStopRequested;
    }

    // =========================================================================
    // Multi-Session Management Operations
    // =========================================================================

    public void startNewSession() {
        stopLoop();
        final AcidSessionStore.AgentSession s = mSessionStore.createNewSession();
        if (mListener != null) {
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    mListener.onSessionLoaded(s);
                }
            });
        }
    }

    public void switchSession(String sessionId) {
        stopLoop();
        final AcidSessionStore.AgentSession s = mSessionStore.switchToSession(sessionId);
        if (mListener != null && s != null) {
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    mListener.onSessionLoaded(s);
                }
            });
        }
    }

    public void deleteSession(String sessionId) {
        if ((mRunning || mPausedForTakeover) && getActiveSession() != null && getActiveSession().id.equals(sessionId)) {
            stopLoop();
        }
        mSessionStore.deleteSession(sessionId);
        final AcidSessionStore.AgentSession active = mSessionStore.getActiveSession();
        if (mListener != null) {
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    mListener.onSessionLoaded(active);
                }
            });
        }
    }

    private boolean isRunCancelled(int runGen) {
        return mStopRequested || mPausedForTakeover || mRunGeneration.get() != runGen;
    }

    private void runOrPostOnMain(Runnable action) {
        if (action == null) return;
        if (AcidAsync.isMainThread()) {
            action.run();
        } else {
            mMainHandler.post(action);
        }
    }

    private void resetControlModeIfOwned() {
        if (mController == null) return;
        int mode = mController.getControlMode();
        if (mode == AgentOverlayView.MODE_AGENT || mode == AgentOverlayView.MODE_TAKEOVER_REQUESTED) {
            mController.setControlMode(AgentOverlayView.MODE_HUMAN, "");
        }
    }

    private static void disconnectQuietly(final HttpURLConnection conn) {
        if (conn == null) return;
        AcidAsync.run(new Runnable() {
            @Override
            public void run() {
                try {
                    conn.disconnect();
                } catch (Exception ignored) {}
            }
        });
    }

    public void stopLoop() {
        mStopRequested = true;
        mPausedForTakeover = false;
        mRunning = false;
        final int stopGen = mRunGeneration.incrementAndGet();

        final HttpURLConnection conn = mActiveConnection;
        mActiveConnection = null;
        disconnectQuietly(conn);

        if (mWorkerThread != null) {
            try {
                mWorkerThread.interrupt();
            } catch (Exception e) {
                Log.w(TAG, "Failed to interrupt the agent worker thread", e);
            }
        }

        AcidSessionStore.AgentSession active = mSessionStore != null ? mSessionStore.getActiveSession() : null;
        if (active != null) {
            closePendingRunningUiItems(active, "[任务已由用户手动停止]");
            sanitizeAndAlignApiMessages(active, mSessionStore);
        }

        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (mRunGeneration.get() != stopGen || mRunning) {
                    return;
                }
                mController.setAgentBoundTabId(-1);
                resetControlModeIfOwned();
                if (mListener != null) {
                    mListener.onLoopStateChanged(false, false, 0);
                }
            }
        });
    }

    /**
     * Pauses the active Agent loop immediately for user takeover (symmetric with AI-requested takeover).
     * Brakes active network/worker threads, preserves tab binding, aligns tool messages, and flips
     * the system state into MODE_TAKEOVER_REQUESTED so the user can freely interact with the page
     * and tap "交还AI" to resume seamlessly.
     */
    public void pauseForTakeover(final String reason) {
        if (!mRunning) return;
        mStopRequested = false;
        mPausedForTakeover = true;
        mRunning = false;
        final int pauseGen = mRunGeneration.incrementAndGet();

        final HttpURLConnection conn = mActiveConnection;
        mActiveConnection = null;
        disconnectQuietly(conn);

        if (mWorkerThread != null) {
            try {
                mWorkerThread.interrupt();
            } catch (Exception e) {
                Log.w(TAG, "Failed to interrupt the agent worker thread on takeover pause", e);
            }
        }

        AcidSessionStore.AgentSession active = mSessionStore != null ? mSessionStore.getActiveSession() : null;
        if (active != null) {
            closePendingRunningUiItems(active, "[用户接管，任务等待]");
            sanitizeAndAlignApiMessages(active, mSessionStore);
        }

        final String finalReason = (reason != null && !reason.trim().isEmpty()) ? reason.trim() : "用户主动接管";
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (mRunGeneration.get() != pauseGen || mRunning || !mPausedForTakeover) {
                    return;
                }
                mController.setControlMode(AgentOverlayView.MODE_TAKEOVER_REQUESTED, finalReason);
                if (mListener != null) {
                    mListener.onLoopStateChanged(false, true, 0);
                }
            }
        });
    }

    /**
     * Resolves and transitions any dangling transient UI bubbles (e.g. isRunning == true) into a
     * definitive closed state upon user stoppage, takeover, or unexpected abort.
     */
    public void closePendingRunningUiItems(AcidSessionStore.AgentSession session, String stopNotice) {
        if (session == null) return;
        List<AcidSessionStore.UiMessageItem> runningItemsToNotify = new ArrayList<AcidSessionStore.UiMessageItem>();
        Object lock = mSessionStore != null ? (Object) mSessionStore : (Object) session;
        synchronized (lock) {
            for (AcidSessionStore.UiMessageItem item : session.uiItems) {
                if (item != null && item.isRunning) {
                    item.isRunning = false;
                    if (AcidSessionStore.TYPE_TOOL.equals(item.type)) {
                        if (item.toolResult == null
                                || item.toolResult.contains("正在执行")
                                || item.toolResult.contains("正在生成调用参数")) {
                            item.toolResult = stopNotice != null ? stopNotice : "[执行结束]";
                        }
                    } else if (AcidSessionStore.TYPE_THINKING.equals(item.type)) {
                        if (item.text == null || item.text.trim().isEmpty()) {
                            item.text = stopNotice != null ? stopNotice : "[思考结束]";
                        }
                    } else if (AcidSessionStore.TYPE_ASSISTANT.equals(item.type)) {
                        if (item.text == null || item.text.trim().isEmpty()) {
                            item.text = stopNotice != null ? stopNotice : "[回答结束]";
                        }
                    }
                    runningItemsToNotify.add(item);
                }
            }
            if (mSessionStore != null && !runningItemsToNotify.isEmpty()) {
                mSessionStore.saveSession(session);
            }
        }
        for (AcidSessionStore.UiMessageItem item : runningItemsToNotify) {
            notifyItemUpdated(item);
        }
    }

    private void closeAbortedStreamingItems(
        AcidSessionStore.AgentSession session,
        AcidSessionStore.UiMessageItem thinkItem,
        AcidSessionStore.UiMessageItem replyItem,
        java.util.Collection<StreamingToolCall> streamingCalls
    ) {
        List<AcidSessionStore.UiMessageItem> updated = new ArrayList<AcidSessionStore.UiMessageItem>(4);
        Object lock = mSessionStore != null ? (Object) mSessionStore : (Object) session;
        if (lock != null) {
            synchronized (lock) {
                collectClosedStreamingItemsLocked(thinkItem, replyItem, streamingCalls, updated);
            }
        } else {
            collectClosedStreamingItemsLocked(thinkItem, replyItem, streamingCalls, updated);
        }
        for (int i = 0; i < updated.size(); i++) {
            notifyItemUpdated(updated.get(i));
        }
    }

    private static void collectClosedStreamingItemsLocked(
        AcidSessionStore.UiMessageItem thinkItem,
        AcidSessionStore.UiMessageItem replyItem,
        java.util.Collection<StreamingToolCall> streamingCalls,
        List<AcidSessionStore.UiMessageItem> updated
    ) {
        if (thinkItem != null && thinkItem.isRunning) {
            thinkItem.isRunning = false;
            updated.add(thinkItem);
        }
        if (replyItem != null && replyItem.isRunning) {
            replyItem.isRunning = false;
            updated.add(replyItem);
        }
        if (streamingCalls != null) {
            for (StreamingToolCall call : streamingCalls) {
                if (call != null && call.uiItem != null && call.uiItem.isRunning) {
                    call.uiItem.isRunning = false;
                    if (call.uiItem.toolResult == null
                            || "正在生成调用参数...".equals(call.uiItem.toolResult)) {
                        call.uiItem.toolResult = "[流式传输中断]";
                    }
                    updated.add(call.uiItem);
                }
            }
        }
    }

    /**
     * Returns true only when {@code baseUrl} parses to a loopback or local literal host
     * (rejecting substring lookalikes such as {@code https://evil.com/?localhost}).
     */
    public static boolean isLoopbackBaseUrl(String baseUrl) {
        if (baseUrl == null) return false;
        String trimmed = baseUrl.trim();
        if (trimmed.isEmpty()) return false;
        try {
            URI uri = URI.create(trimmed.contains("://") ? trimmed : ("http://" + trimmed));
            return HttpControlServer.isLoopbackOrLocalLiteralHost(uri.getHost());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Resolves the user prompt sent when resuming after a human takeover pause.
     * Custom user text always takes precedence; only an empty input (with no attachments)
     * falls back to the default continuation prompt.
     */
    public static String resolveTakeoverResumePrompt(
        String customPrompt,
        boolean hasAttachments,
        String fallbackPrompt
    ) {
        String trimmed = customPrompt != null ? customPrompt.trim() : "";
        if (!trimmed.isEmpty()) {
            return trimmed;
        }
        if (hasAttachments) {
            return "";
        }
        return fallbackPrompt != null ? fallbackPrompt : "";
    }

    /**
     * Resolves which tab ID should own the Agent binding on task submit / steer / takeover resume.
     * Preserves an existing valid bound tab when steering a running loop or resuming from takeover
     * so background Agent tasks never hijack the tab the human is currently viewing.
     */
    public static int resolveSubmitBindTabId(
        int existingBoundTabId,
        boolean existingBoundTabExists,
        boolean preserveExistingBinding,
        int activeTabId
    ) {
        if (preserveExistingBinding && existingBoundTabId > 0 && existingBoundTabExists) {
            return existingBoundTabId;
        }
        return activeTabId;
    }

    /**
     * Starts a new user task turn, rejecting if a loop is already running.
     */
    public void submitUserTask(
        final String rawUserPrompt,
        final List<AgentAttachmentHelper.AttachmentItem> rawAttachments
    ) {
        submitUserTaskInternal(rawUserPrompt, rawAttachments, false);
    }

    /**
     * Starts a user task turn, or interrupts an actively running loop to steer it with the
     * user's new follow-up instruction.
     */
    public void steerOrSubmitUserTask(
        final String rawUserPrompt,
        final List<AgentAttachmentHelper.AttachmentItem> rawAttachments
    ) {
        submitUserTaskInternal(rawUserPrompt, rawAttachments, true);
    }

    private void submitUserTaskInternal(
        final String rawUserPrompt,
        final List<AgentAttachmentHelper.AttachmentItem> rawAttachments,
        final boolean interruptIfRunning
    ) {
        final boolean wasRunning = mRunning;
        final boolean wasPausedForTakeover = mPausedForTakeover;
        if (wasRunning && !interruptIfRunning) {
            addErrorItem("Agent 正在运行中，请先点击停止按钮中断当前任务。");
            return;
        }

        final List<AgentAttachmentHelper.AttachmentItem> attachments =
            (rawAttachments != null && !rawAttachments.isEmpty())
                ? new ArrayList<AgentAttachmentHelper.AttachmentItem>(rawAttachments)
                : java.util.Collections.<AgentAttachmentHelper.AttachmentItem>emptyList();
        final String trimmedPrompt = rawUserPrompt != null ? rawUserPrompt.trim() : "";
        final String effectivePrompt = !trimmedPrompt.isEmpty()
            ? trimmedPrompt
            : (!attachments.isEmpty() ? "请查看并分析我上传的附件内容。" : "");
        if (effectivePrompt.isEmpty() && attachments.isEmpty()) {
            return;
        }
        final String titleSeed = !trimmedPrompt.isEmpty()
            ? trimmedPrompt
            : ("附件: " + attachments.get(0).displayName);

        AcidModelStore.ConfiguredProvider activeProvider = mModelStore.getActiveProvider();
        AcidModelStore.ModelEntry activeModel = mModelStore.getActiveModel();
        if (activeProvider == null || activeModel == null) {
            addErrorItem("尚未装载任何可用模型！请点击浏览器右下角 [功能 -> 模型配置] 添加供应商与模型。");
            return;
        }
        String apiKey = getApiKey();
        String baseUrl = getBaseUrl();
        if (apiKey.isEmpty() && !isLoopbackBaseUrl(baseUrl)) {
            addErrorItem("当前供应商 [" + activeProvider.displayName + "] 尚未配置 API Key！请点击浏览器右下角 [功能 -> 模型配置] 填入 API Key，或点击面板右上角切换其他已配置模型。");
            return;
        }

        final AcidSessionStore.AgentSession session = mSessionStore.getActiveSession();
        if (session == null) {
            addErrorItem("当前会话不可用，请重试。");
            return;
        }
        final BrowserController.TabSession activeTab = mController.getActiveTab();
        final int activeTabId = activeTab != null ? activeTab.id : -1;
        final int existingBoundId = mController.getAgentBoundTabId();
        final boolean existingBoundExists = existingBoundId > 0 && mController.getTabById(existingBoundId) != null;
        final int bindTabId = resolveSubmitBindTabId(
            existingBoundId,
            existingBoundExists,
            wasRunning || wasPausedForTakeover,
            activeTabId
        );

        final Thread prevWorker = mWorkerThread;
        mStopRequested = false;
        mPausedForTakeover = false;
        mRunning = true;
        final int runGen = mRunGeneration.incrementAndGet();

        runOrPostOnMain(new Runnable() {
            @Override
            public void run() {
                if (mRunGeneration.get() != runGen || !mRunning) {
                    return;
                }
                if (mController != null) {
                    if ((prevWorker == null || !prevWorker.isAlive())
                            && bindTabId > 0 && mController.getAgentBoundTabId() != bindTabId) {
                        mController.setAgentBoundTabId(bindTabId);
                    }
                    if (mController.getControlMode() == AgentOverlayView.MODE_TAKEOVER_REQUESTED) {
                        mController.setControlMode(AgentOverlayView.MODE_AGENT, "");
                    }
                }
                if (mListener != null) {
                    mListener.onLoopStateChanged(true, false, 1);
                }
            }
        });

        if (wasRunning) {
            final HttpURLConnection conn = mActiveConnection;
            mActiveConnection = null;
            disconnectQuietly(conn);
            if (prevWorker != null) {
                try {
                    prevWorker.interrupt();
                } catch (Exception e) {
                    Log.w(TAG, "Failed to interrupt the agent worker thread for steering", e);
                }
            }
        }

        final Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean timedOutWaitingPrev = false;
                try {
                    if (prevWorker != null && prevWorker.isAlive() && Thread.currentThread() != prevWorker) {
                        long waitDeadline = System.currentTimeMillis() + 12000L;
                        while (prevWorker.isAlive() && !isRunCancelled(runGen) && System.currentTimeMillis() < waitDeadline) {
                            disconnectQuietly(mActiveConnection);
                            try {
                                prevWorker.interrupt();
                            } catch (Exception ignored) {}
                            try {
                                prevWorker.join(250);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                        }
                        if (prevWorker.isAlive()) {
                            timedOutWaitingPrev = true;
                            final boolean cancelled;
                            final boolean shouldReleaseNow;
                            synchronized (mWorkerLock) {
                                boolean prevStillActive = mActiveWorkers.contains(prevWorker);
                                if (mWorkerThread == Thread.currentThread()) {
                                    mWorkerThread = prevStillActive ? prevWorker : null;
                                }
                                mActiveWorkers.remove(Thread.currentThread());
                                cancelled = isRunCancelled(runGen);
                                if (!cancelled) {
                                    mRunning = false;
                                }
                                shouldReleaseNow = !prevStillActive && mActiveWorkers.isEmpty();
                            }
                            if (!cancelled) {
                                String preview = effectivePrompt.length() > 80
                                    ? effectivePrompt.substring(0, 80) + "..."
                                    : effectivePrompt;
                                addErrorItem(session, "上一轮请求仍在清理连接，以下指令暂未执行，请稍后重试：\n" + preview);
                                final boolean paused = mPausedForTakeover;
                                mMainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (mRunGeneration.get() == runGen) {
                                            // Do not unbind the tab or reset control mode while prevWorker is still active;
                                            // if prevWorker already exited, release now, otherwise prevWorker's finally will release.
                                            if (!paused && shouldReleaseNow) {
                                                if (mController != null) {
                                                    mController.setAgentBoundTabId(-1);
                                                }
                                                resetControlModeIfOwned();
                                            }
                                            if (mListener != null) {
                                                mListener.onLoopStateChanged(false, paused, 0);
                                            }
                                        }
                                    }
                                });
                            }
                            return;
                        }
                    }
                    if (isRunCancelled(runGen)) {
                        return;
                    }

                    if (wasRunning) {
                        closePendingRunningUiItems(session, "[已收到新指令]");
                    }

                    if (bindTabId > 0 && mController.getAgentBoundTabId() != bindTabId) {
                        mController.setAgentBoundTabId(bindTabId);
                    }

                    // Create and display User UI bubble after previous worker has unwound cleanly
                    AcidSessionStore.UiMessageItem userItem = new AcidSessionStore.UiMessageItem();
                    userItem.type = AcidSessionStore.TYPE_USER;
                    userItem.text = trimmedPrompt;
                    if (!attachments.isEmpty()) {
                        userItem.attachments.addAll(attachments);
                    }
                    userItem.timestamp = System.currentTimeMillis();
                    synchronized (mSessionStore) {
                        if (isRunCancelled(runGen)) {
                            return;
                        }
                        if (mSessionStore.getActiveSession() == session) {
                            mSessionStore.updateTitleIfDefault(titleSeed);
                        }
                        session.uiItems.add(userItem);
                        mSessionStore.saveSession(session);
                    }
                    notifyItemAdded(userItem);

                    // Run history alignment after previous worker unwinds so turns never overlap on apiMessages.
                    sanitizeAndAlignApiMessages(session, mSessionStore);
                    if (isRunCancelled(runGen)) {
                        return;
                    }
                    runAgentLoopInternal(session, effectivePrompt, attachments, runGen);
                } finally {
                    if (!timedOutWaitingPrev) {
                        final boolean shouldClosePendingItems;
                        final boolean shouldReleaseOrphanedBinding;
                        final int observedGen;
                        synchronized (mWorkerLock) {
                            mActiveWorkers.remove(Thread.currentThread());
                            if (mWorkerThread == Thread.currentThread()) {
                                mWorkerThread = null;
                            }
                            observedGen = mRunGeneration.get();
                            shouldClosePendingItems = (observedGen != runGen)
                                && !mRunning
                                && mActiveWorkers.isEmpty();
                            shouldReleaseOrphanedBinding = shouldClosePendingItems && !mPausedForTakeover;
                        }
                        if (shouldClosePendingItems) {
                            closePendingRunningUiItems(
                                session,
                                mStopRequested
                                    ? "[任务已由用户手动停止]"
                                    : (mPausedForTakeover ? "[用户接管，任务等待]" : null)
                            );
                        }
                        if (shouldReleaseOrphanedBinding) {
                            mMainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (mRunGeneration.get() == observedGen && !mRunning && !mPausedForTakeover) {
                                        if (mController != null) {
                                            mController.setAgentBoundTabId(-1);
                                        }
                                        resetControlModeIfOwned();
                                    }
                                }
                            });
                        }
                    }
                }
            }
        }, "AcidAgentLoopThread");
        synchronized (mWorkerLock) {
            mWorkerThread = worker;
            mActiveWorkers.add(worker);
        }
        try {
            worker.start();
        } catch (Throwable t) {
            synchronized (mWorkerLock) {
                mActiveWorkers.remove(worker);
                if (mWorkerThread == worker) {
                    mWorkerThread = prevWorker;
                }
            }
            throw t;
        }
    }

    public void resumeFromTakeover() {
        resumeFromTakeover(null, null);
    }

    public void resumeFromTakeover(
        final String customPrompt,
        final List<AgentAttachmentHelper.AttachmentItem> attachments
    ) {
        if (!mPausedForTakeover || mRunning) return;
        if (mController.getAgentBoundTabId() <= 0) {
            BrowserController.TabSession activeTab = mController.getActiveTab();
            if (activeTab != null) {
                mController.setAgentBoundTabId(activeTab.id);
            }
        }
        String fallback = AcidLocale.getString(
            R.string.takeover_resume_prompt,
            "我已完成手动操作，请观察当前最新页面并继续完成任务。",
            "I have completed the manual action. Please observe the current page and continue the task."
        );
        boolean hasAttachments = attachments != null && !attachments.isEmpty();
        String effectivePrompt = resolveTakeoverResumePrompt(customPrompt, hasAttachments, fallback);
        submitUserTaskInternal(effectivePrompt, attachments, false);
    }

    private String buildSystemPrompt() {
        String wsPath = mSandboxTools.getWorkspaceDir().getAbsolutePath();
        String skillsCatalog = "";
        if (mController != null && mController.getSkillManager() != null) {
            skillsCatalog = mController.getSkillManager().buildSystemPromptCatalog();
        }
        if (skillsCatalog.isEmpty()) {
            skillsCatalog = "## On-Demand Skills\n" +
                "- When asked to develop, create, or tweak a userscript or browser feature, FIRST call `read(file_path='skills/userscript_dev.md')`.\n" +
                "- When asked to design, customize, or style the browser homepage, FIRST call `read(file_path='skills/homepage_dev.md')`.\n" +
                "- When asked to download files from cloud drives (Baidu Netdisk, UC Drive, Quark, 123Pan, 115, Xunlei, Lanzou) without an app, FIRST call `read(file_path='skills/cloud_drive_download.md')`.\n\n";
        }
        return "You are Acid Agent, an autonomous AI agent living natively inside the Acid Android Browser.\n" +
            "You have full access to 5 core tools inside the app:\n" +
            "1. `browser`: Inspect and control the live WebView (`observe`, `screenshot`, `navigate`, `click`, `fill`, `select`, `scroll`, `wait`, `eval`, `upload`, `download`, `set_mode`, `tabs`, `back`, `reload`, `request_takeover`).\n" +
            "2. `read`: Read UTF-8 text files or inspect local raster image files (`.jpg`, `.png`, `.webp`, `.gif`, `.bmp`) visually in your private sandbox workspace (`" + wsPath + "`).\n" +
            "3. `write`: Create or overwrite files in the sandbox (including HTML reports, scraped data, or `userscripts/<name>.user.js` persistent browser features).\n" +
            "4. `edit`: Perform exact string replacements in sandbox files.\n" +
            "5. `bash`: Execute shell commands (`/system/bin/sh`) inside the sandbox workspace.\n\n" +
            skillsCatalog +
            "## Operational Rules\n" +
            "- **Closed-Loop Web Navigation**: Every `browser` action (`navigate`, `click`, `fill`, `select`, `scroll`, `wait`, `upload`, `set_mode`) automatically returns the updated page observation (`[e1..eN]` interactive element handles and text excerpt). Always inspect the returned `[eN]` handles before issuing your next click or fill.\n" +
            "- **Visual Screenshot Observation**: Call `browser(action='screenshot', som=true/false, save_path='...')` whenever you need to see the rendered page visually (charts, canvas, layout checks, image/CAPTCHA inspection, visual icons). Pass `som=true` to draw `[e1..eN]` labels strictly onto the returned screenshot image (without modifying the webpage). Pass optional `save_path` (`.png`/`.jpg`/`.jpeg` inside `acid_workspace/`) to save the exact same-resolution screenshot image to disk (for post-processing via `bash` and uploading via `browser(action='upload')`). After a screenshot, `browser(action='click', x=..., y=...)` automatically accepts pixel coordinates directly in the screenshot's dimensions (`coord_space='auto'`/`'screenshot'`) in both Mobile and Desktop modes.\n" +
            "- **Uploading Workspace Files**: To upload attachments onto a webpage, NEVER call `fill` on `input(file)`. Call `browser(action='upload', ref='e...', file_path='report.pdf')` (or `file_paths=['a.png', 'b.png']` for multi-file upload) targeting the `input(file)`, `label(file-trigger)`, or upload button. Only regular non-protected files inside `acid_workspace/` may be uploaded (protected config/state/homepage/userscripts/adblock/skills entries are denied).\n" +
            "- **User Phone Attachments & Local Images (`uploads/` / workspace)**: Files uploaded by the user in chat are copied into `uploads/` inside `acid_workspace/` (images also appear visually in multimodal prompts when present). Inspect text/code files OR local workspace image files directly via `read` (do NOT create temporary HTML files and screenshot them just to view local images), inspect or manipulate media/archives via `bash`, and upload any attached or saved file onto a webpage via `browser(action='upload', file_path='...')`.\n" +
            "- **Deterministic Waiting**: When interacting with dynamic SPAs, waiting for AJAX requests, or waiting for a confirmation message/selector, use `browser(action='wait', condition='stable'|'selector'|'text'|'gone'|'ms', ...)` instead of busy looping.\n" +
            "- **Desktop vs Mobile Identity**: If a mobile webpage blocks content, hides buttons, or forces app download banners, immediately call `browser(action='set_mode', mode='desktop')` to switch to 1280px PC mode.\n" +
            "- **Sandbox & Local Reports**: You can save scraped data, write local HTML pages into the workspace via `write`, and display them directly in the browser via `browser(action='navigate', url='workspace://report.html')`.\n" +
            "- **Custom Homepage Authoring & Styling**: The active browser homepage is stored at `homepage/index.html` in your workspace (`" + wsPath + "/homepage/index.html`). When asked to design, customize, or modify the homepage, you MUST FIRST call `read(file_path='skills/homepage_dev.md')` to load the interactive discovery SOP (strictly ask clarifying preference questions before coding!), the privileged `window.acidHome` APIs (theme sync, recent history, top sites, bookmarks CRUD, CORS-free fetch, persistent storage), and recommended zero-key APIs.\n" +
            "- **Persistent Features & Userscripts**: When the user requests a reusable feature (e.g. reading mode, layout tweaks, automation), use `write(file_path='userscripts/<name>.user.js', content='...')` rather than one-off `eval`. Consult `skills/userscript_dev.md` for header metadata.\n" +
            "- **Ad & Nuisance Blocking**: When the user asks you to block ads, popups, or nuisance overlays on the current site, inspect the element via `browser(action='observe')`, derive the standard ABP syntax rule (e.g. `domain.com##.ad-class` or `||ad-domain.com^`), and append it to `adblock/custom_rules.txt` using `edit` or `write` for permanent hot-reloaded blocking. You can also run `browser(action='eval', code='document.querySelector(\"...\").remove()')` to make it disappear instantly.\n" +
            "- **Browser Settings Configuration & Hot-Reload**: The full browser settings are stored in `settings.json` in your workspace (`" + wsPath + "/settings.json`). You can read it via `read(file_path='settings.json')` and modify settings (" + AcidSettings.describeJsonSchemaForPrompt() + ") via `write` or `edit`. Any change to `settings.json` automatically live-reloads into the active browser instance without restarting.\n" +
            "- **Bookmarks Management & Hot-Reload**: User bookmarks are stored in `bookmarks.json` in your workspace (`" + wsPath + "/bookmarks.json`, array of `{title, url, folder?, time?}`). You can read them (`read`), add new bookmarks, or categorize them with optional `folder` paths (e.g. `\"开发/开源\"`) via `write` or `edit`. Any change to `bookmarks.json` automatically live-reloads into the browser.\n" +
            "- **Browsing History & Audit**: A read-only snapshot of recent browsing history (up to " + HistoryRepository.HISTORY_JSON_SNAPSHOT_LIMIT + " most recent visits, exported from the unlimited SQLite history store) is available in `history.json` in your workspace (`" + wsPath + "/history.json`) with timestamps. You can read it (`read`) to help users search, recall, or organize past visits; do not edit `history.json` directly.\n" +
            "- **Human-in-the-Loop Takeover**: When encountering login passwords, SMS codes, CAPTCHAs, or payment confirmations, call `browser(action='request_takeover', reason='...')` and stop so the user can take over.\n" +
            "- **Response Language**: " + (AcidLocale.isEn()
                ? "Respond to the user in English unless the user explicitly asks in another language.\n"
                : "Respond to the user in Simplified Chinese (简体中文) unless the user explicitly asks in another language.\n") +
            "- Format your final explanations clearly using Markdown (headings, bold, lists, code blocks).";
    }

    public static JSONObject buildUserApiMessage(
        String userPrompt,
        String initSnapshot,
        java.io.File workspaceDir,
        List<AgentAttachmentHelper.AttachmentItem> attachments
    ) throws Exception {
        String attachContext = AgentAttachmentHelper.buildAttachmentPromptContext(workspaceDir, attachments);
        String fullText = (userPrompt != null ? userPrompt : "")
            + attachContext
            + (initSnapshot != null && !initSnapshot.isEmpty() ? "\n\n[Current Browser State]\n" + initSnapshot : "");

        boolean hasVisionImages = false;
        if (attachments != null) {
            for (AgentAttachmentHelper.AttachmentItem att : attachments) {
                if (att != null && att.isImage && att.imageBase64 != null && !att.imageBase64.isEmpty()) {
                    hasVisionImages = true;
                    break;
                }
            }
        }

        JSONObject userMsg = new JSONObject();
        userMsg.put("role", "user");
        if (!hasVisionImages) {
            userMsg.put("content", fullText);
            return userMsg;
        }

        JSONArray parts = new JSONArray();
        JSONObject textPart = new JSONObject();
        textPart.put("type", "text");
        textPart.put("text", fullText);
        parts.put(textPart);
        for (AgentAttachmentHelper.AttachmentItem att : attachments) {
            if (att != null && att.isImage && att.imageBase64 != null && !att.imageBase64.isEmpty()) {
                JSONObject urlObj = new JSONObject();
                urlObj.put("url", "data:" + ScreenshotCaptureHelper.DEFAULT_MIME_TYPE + ";base64," + att.imageBase64);
                urlObj.put("detail", "high");
                JSONObject imgPart = new JSONObject();
                imgPart.put("type", "image_url");
                imgPart.put("image_url", urlObj);
                parts.put(imgPart);
            }
        }
        userMsg.put("content", parts);
        return userMsg;
    }

    private void runAgentLoopInternal(
        AcidSessionStore.AgentSession session,
        String userPrompt,
        List<AgentAttachmentHelper.AttachmentItem> attachments,
        final int runGen
    ) {
        boolean hasAttachedVisionImages = false;
        if (attachments != null) {
            for (AgentAttachmentHelper.AttachmentItem att : attachments) {
                if (att != null && att.isImage && att.imageBase64 != null && !att.imageBase64.isEmpty()) {
                    hasAttachedVisionImages = true;
                    break;
                }
            }
        }
        try {
            if (isRunCancelled(runGen)) return;
            JSONObject initObs = mController.getAutomationDriver().observeSync(mController.isSomEnabled(), true, false);
            String initSnapshot = initObs != null ? initObs.optString("compactText", "") : "";

            synchronized (mSessionStore) {
                if (isRunCancelled(runGen)) return;
                JSONObject userMsg = buildUserApiMessage(
                    userPrompt,
                    initSnapshot,
                    mSandboxTools.getWorkspaceDir(),
                    attachments
                );
                session.apiMessages.add(userMsg);
                mSessionStore.saveSession(session);
            }
            notifyContextUsage(session);

            // Guarded ReAct autonomous loop: continues until task completed, stopped by user, takeover requested, or max steps reached
            for (int step = 1; ; step++) {
                if (isRunCancelled(runGen)) break;
                if (step > DEFAULT_MAX_LOOP_STEPS) {
                    addErrorItem(session, "已达到单次任务最大自主执行步数上限 (" + DEFAULT_MAX_LOOP_STEPS + " 步)，智能体已暂停以防止死循环。如需继续，请发送新指令。");
                    break;
                }
                notifyState(true, false, step, runGen);

                JSONArray payloadMessages = buildPrunedMessagesForRequest(session);
                JSONObject responseMsg = callChatCompletionsStream(session, payloadMessages, step, runGen);

                if (isRunCancelled(runGen) || responseMsg == null) break;

                String reasoning = responseMsg.optString("reasoning_content", "");
                String content = responseMsg.isNull("content") ? "" : responseMsg.optString("content", "");
                JSONArray toolCalls = responseMsg.optJSONArray("tool_calls");

                // Save assistant API message (guarded inside session lock so stop/takeover cannot interleave)
                JSONObject assistantEntry = new JSONObject();
                assistantEntry.put("role", "assistant");
                if (!content.isEmpty()) {
                    assistantEntry.put("content", content);
                } else {
                    assistantEntry.put("content", JSONObject.NULL);
                }
                if (reasoning != null && !reasoning.isEmpty()) {
                    assistantEntry.put("reasoning_content", reasoning);
                }
                if (toolCalls != null && toolCalls.length() > 0) {
                    assistantEntry.put("tool_calls", toolCalls);
                }
                synchronized (mSessionStore) {
                    if (isRunCancelled(runGen)) break;
                    session.apiMessages.add(assistantEntry);
                    mSessionStore.saveSession(session);
                }
                notifyContextUsage(session);

                if (toolCalls == null || toolCalls.length() == 0) {
                    break;
                }

                // Activate anti-touch lock on-demand only when the agent calls browser manipulation tool
                boolean hasBrowserTool = false;
                for (int i = 0; i < toolCalls.length(); i++) {
                    JSONObject tc = toolCalls.optJSONObject(i);
                    if (tc != null) {
                        JSONObject fn = tc.optJSONObject("function");
                        if (fn != null && "browser".equals(fn.optString("name"))) {
                            hasBrowserTool = true;
                            break;
                        }
                    }
                }
                if (hasBrowserTool && mController.getControlMode() != AgentOverlayView.MODE_AGENT) {
                    mMainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mRunGeneration.get() == runGen && mRunning && !mStopRequested
                                && mController.getControlMode() != AgentOverlayView.MODE_AGENT) {
                                mController.setControlMode(AgentOverlayView.MODE_AGENT, "");
                            }
                        }
                    });
                }

                boolean takeoverTriggered = false;
                int executedToolCount = 0;
                List<JSONObject> turnImages = new ArrayList<JSONObject>();
                try {
                    for (int i = 0; i < toolCalls.length(); i++) {
                        if (isRunCancelled(runGen)) break;
                        JSONObject tc = toolCalls.getJSONObject(i);
                        String callId = tc.optString("id", "call_" + step + "_" + i);
                        JSONObject fn = tc.optJSONObject("function");
                        String toolName = fn != null ? fn.optString("name", "") : "";
                        String rawArgs = (fn != null && !fn.isNull("arguments")) ? fn.optString("arguments", "{}") : "{}";

                        JSONObject parsedArgs = null;
                        String prettyArgs;
                        String argsParseError = null;
                        try {
                            parsedArgs = parseToolArgumentsStrict(rawArgs);
                            prettyArgs = parsedArgs.toString(2);
                        } catch (Exception e) {
                            argsParseError = e.getMessage() != null ? e.getMessage() : "Malformed JSON";
                            prettyArgs = rawArgs;
                        }

                        // Reuse pre-created streaming Tool Call UI bubble when available, otherwise create one
                        String resolvedSummary = parsedArgs != null
                            ? summarizeToolArgs(toolName, parsedArgs)
                            : (toolName + " · [invalid JSON args]");
                        final AcidSessionStore.UiMessageItem toolUiItem;
                        final boolean createdNewItem;
                        Object sessionLock = mSessionStore != null ? (Object) mSessionStore : (Object) session;
                        synchronized (sessionLock) {
                            if (isRunCancelled(runGen)) {
                                break;
                            }
                            AcidSessionStore.UiMessageItem existingItem = findRunningToolUiItem(session, callId);
                            if (existingItem != null) {
                                existingItem.toolName = toolName;
                                existingItem.toolSummary = resolvedSummary;
                                existingItem.toolArgsJson = prettyArgs;
                                existingItem.toolResult = "正在执行...";
                                existingItem.isRunning = true;
                                toolUiItem = existingItem;
                                createdNewItem = false;
                            } else {
                                AcidSessionStore.UiMessageItem fresh = new AcidSessionStore.UiMessageItem();
                                fresh.type = AcidSessionStore.TYPE_TOOL;
                                fresh.toolCallId = callId;
                                fresh.toolName = toolName;
                                fresh.toolSummary = resolvedSummary;
                                fresh.toolArgsJson = prettyArgs;
                                fresh.toolResult = "正在执行...";
                                fresh.isRunning = true;
                                fresh.timestamp = System.currentTimeMillis();
                                session.uiItems.add(fresh);
                                toolUiItem = fresh;
                                createdNewItem = true;
                            }
                        }
                        if (createdNewItem) {
                            notifyItemAdded(toolUiItem);
                        } else {
                            notifyItemUpdated(toolUiItem);
                        }

                        // Execute tool (or reject immediately on malformed JSON arguments instead of running with {})
                        AcidSandboxTools.ToolExecResult execRes = (parsedArgs != null)
                            ? mSandboxTools.executeTool(toolName, parsedArgs)
                            : new AcidSandboxTools.ToolExecResult(
                                "Error: Invalid JSON arguments for tool '" + toolName + "' (" + argsParseError
                                    + "). Please re-issue the tool call with valid JSON.",
                                false
                            );

                        boolean cancelledAfterExec = isRunCancelled(runGen);
                        synchronized (sessionLock) {
                            if (!cancelledAfterExec || toolUiItem.isRunning
                                    || (toolUiItem.toolResult != null && toolUiItem.toolResult.contains("正在执行"))) {
                                toolUiItem.isRunning = false;
                                toolUiItem.toolResult = execRes.outputText;
                                toolUiItem.isError = execRes.outputText != null && execRes.outputText.startsWith("Error:");
                            }
                        }
                        notifyItemUpdated(toolUiItem);
                        if (cancelledAfterExec) {
                            break;
                        }

                        JSONObject toolMsg = new JSONObject();
                        toolMsg.put("role", "tool");
                        toolMsg.put("tool_call_id", callId);
                        toolMsg.put("name", toolName);
                        toolMsg.put("content", execRes.outputText);
                        synchronized (mSessionStore) {
                            if (mStopRequested || mRunGeneration.get() != runGen) {
                                break;
                            }
                            session.apiMessages.add(toolMsg);
                            mSessionStore.saveSession(session);
                        }
                        if (execRes.imageBase64 != null && !execRes.imageBase64.isEmpty()) {
                            JSONObject imgMeta = new JSONObject();
                            imgMeta.put("base64", execRes.imageBase64);
                            imgMeta.put("mimeType", execRes.imageMimeType != null ? execRes.imageMimeType : ScreenshotCaptureHelper.DEFAULT_MIME_TYPE);
                            imgMeta.put("width", execRes.imageWidth);
                            imgMeta.put("height", execRes.imageHeight);
                            imgMeta.put("source", execRes.imageSource != null ? execRes.imageSource : "screenshot");
                            if (execRes.imageLabel != null && !execRes.imageLabel.isEmpty()) {
                                imgMeta.put("label", execRes.imageLabel);
                            }
                            turnImages.add(imgMeta);
                        }
                        executedToolCount = i + 1;

                        if (execRes.requestedTakeover) {
                            takeoverTriggered = true;
                            mPausedForTakeover = true;
                            break;
                        }
                    }
                } finally {
                    if (executedToolCount < toolCalls.length()) {
                        if (mRunGeneration.get() == runGen) {
                            String skipReason = takeoverTriggered
                                ? "[Execution paused: previous tool requested user takeover]"
                                : (mStopRequested ? "[Execution stopped: task stopped by user]" : "[Execution skipped]");
                            ensureToolCallsAlignment(session, toolCalls, executedToolCount, skipReason, mSessionStore);
                        } else {
                            // stopLoop()/pauseForTakeover() may have run concurrently before/after assistantEntry
                            sanitizeAndAlignApiMessages(session, mSessionStore);
                        }
                    }
                }

                if (!takeoverTriggered && !mStopRequested && mRunGeneration.get() == runGen
                    && executedToolCount == toolCalls.length() && !turnImages.isEmpty()) {
                    hasAttachedVisionImages = true;
                    appendTurnScreenshotMessages(session, turnImages, mSessionStore);
                }

                if (takeoverTriggered) {
                    break;
                }
            }
        } catch (final Exception e) {
            if (!mStopRequested && mRunGeneration.get() == runGen) {
                String msg = e.getMessage() != null ? e.getMessage() : "Unknown error";
                String lower = msg.toLowerCase(java.util.Locale.US);
                if (hasAttachedVisionImages && (lower.contains("image_url") || lower.contains("vision")
                    || lower.contains("multimodal") || lower.contains("unknown variant")
                    || lower.contains("expected a string"))) {
                    msg = msg + "\n\n[提示] 当前选中模型可能不支持图片视觉输入，请切换支持视觉的模型（如 GPT-4o / Gemini / Claude / Qwen-VL 等），或改为上传文本/代码文件。";
                }
                addErrorItem(session, "请求异常: " + msg);
            }
        } finally {
            String finalCloseNotice = mStopRequested
                ? "[任务已由用户手动停止]"
                : (mPausedForTakeover ? "[用户接管，任务等待]" : null);
            if (mRunGeneration.get() == runGen) {
                mRunning = false;
                closePendingRunningUiItems(session, finalCloseNotice);
                final boolean paused = mPausedForTakeover;
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mRunGeneration.get() != runGen) {
                            return;
                        }
                        if (!paused) {
                            mController.setAgentBoundTabId(-1);
                            resetControlModeIfOwned();
                        }
                        if (mListener != null) {
                            mListener.onLoopStateChanged(false, paused, 0);
                        }
                    }
                });
            } else {
                boolean noNewRunActive;
                synchronized (mWorkerLock) {
                    noNewRunActive = !mRunning;
                }
                if (noNewRunActive) {
                    closePendingRunningUiItems(session, finalCloseNotice);
                }
            }
        }
    }

    private void addErrorItem(String errorMsg) {
        addErrorItem(null, errorMsg);
    }

    private void addErrorItem(AcidSessionStore.AgentSession targetSession, String errorMsg) {
        AcidSessionStore.AgentSession session = targetSession != null ? targetSession : mSessionStore.getActiveSession();
        if (session == null) return;
        AcidSessionStore.UiMessageItem errItem = new AcidSessionStore.UiMessageItem();
        errItem.type = AcidSessionStore.TYPE_ERROR;
        errItem.text = errorMsg;
        errItem.isError = true;
        errItem.timestamp = System.currentTimeMillis();
        synchronized (mSessionStore) {
            session.uiItems.add(errItem);
            mSessionStore.saveSession(session);
        }
        notifyItemAdded(errItem);
    }

    /**
     * Enforces strict OpenAI/ReAct protocol alignment: every tool call declared in an assistant message
     * MUST be paired with a corresponding role="tool" response before the next turn, even when execution
     * is prematurely paused by user takeover, stopped by user, or aborted due to an error.
     */
    public static void ensureToolCallsAlignment(
        AcidSessionStore.AgentSession session,
        JSONArray toolCalls,
        int executedCount,
        String skipReason,
        AcidSessionStore sessionStore
    ) {
        if (session == null || toolCalls == null || executedCount >= toolCalls.length()) return;
        for (int j = executedCount; j < toolCalls.length(); j++) {
            JSONObject tc = toolCalls.optJSONObject(j);
            if (tc == null) continue;
            String remCallId = tc.optString("id", "call_" + j);
            JSONObject remFn = tc.optJSONObject("function");
            String remName = remFn != null ? remFn.optString("name", "") : "tool";
            JSONObject placeholderMsg = new JSONObject();
            try {
                placeholderMsg.put("role", "tool");
                placeholderMsg.put("tool_call_id", remCallId);
                placeholderMsg.put("name", remName);
                placeholderMsg.put("content", skipReason != null ? skipReason : "[Tool execution skipped]");
            } catch (Exception ignored) {}
            if (sessionStore != null) {
                synchronized (sessionStore) {
                    session.apiMessages.add(placeholderMsg);
                }
            } else {
                session.apiMessages.add(placeholderMsg);
            }
        }
        if (sessionStore != null) {
            synchronized (sessionStore) {
                sessionStore.saveSession(session);
            }
        }
    }

    /**
     * Enforces strict OpenAI/ReAct protocol alignment across the entire conversation history:
     * - Every 'assistant' message that declares 'tool_calls' MUST be followed by corresponding
     *   role='tool' responses for each declared tool call before any subsequent user or assistant message.
     * - Orphaned or out-of-order 'tool' responses (not preceded by assistant with matching tool_call_id)
     *   are pruned to avoid 400 rejection.
     * - Any dangling or unclosed 'tool_calls' interrupted by user stoppage or task abort are automatically
     *   healed and closed with synthetic tool messages before the next user prompt is dispatched.
     */
    public static void sanitizeAndAlignApiMessages(
        AcidSessionStore.AgentSession session,
        AcidSessionStore sessionStore
    ) {
        if (session == null) return;
        Object lock = sessionStore != null ? sessionStore : session;
        synchronized (lock) {
            if (session.apiMessages == null || session.apiMessages.isEmpty()) return;
            List<JSONObject> cleaned = new ArrayList<JSONObject>();
            boolean dirty = false;
            int i = 0;
            int n = session.apiMessages.size();
            while (i < n) {
                JSONObject msg = session.apiMessages.get(i);
                if (msg == null) {
                    dirty = true;
                    i++;
                    continue;
                }
                String role = msg.optString("role", "");
                if ("assistant".equals(role) && msg.has("tool_calls") && !msg.isNull("tool_calls")) {
                    JSONArray toolCalls = msg.optJSONArray("tool_calls");
                    cleaned.add(msg);
                    i++;
                    if (toolCalls != null && toolCalls.length() > 0) {
                        Map<String, JSONObject> expectedCalls = new LinkedHashMap<String, JSONObject>();
                        for (int tcIdx = 0; tcIdx < toolCalls.length(); tcIdx++) {
                            JSONObject tc = toolCalls.optJSONObject(tcIdx);
                            if (tc != null) {
                                String callId = tc.optString("id", "call_" + tcIdx);
                                expectedCalls.put(callId, tc);
                            }
                        }

                        Map<String, JSONObject> receivedResponses = new LinkedHashMap<String, JSONObject>();
                        while (i < n) {
                            JSONObject nextMsg = session.apiMessages.get(i);
                            if (nextMsg == null) {
                                dirty = true;
                                i++;
                                continue;
                            }
                            if ("tool".equals(nextMsg.optString("role", ""))) {
                                String tcId = nextMsg.optString("tool_call_id", "");
                                if (expectedCalls.containsKey(tcId)) {
                                    receivedResponses.put(tcId, nextMsg);
                                    i++;
                                } else {
                                    // Orphaned or unknown tool response; discard
                                    dirty = true;
                                    i++;
                                }
                            } else {
                                // Hit a non-tool message (user, assistant, system) before all tool_calls fulfilled!
                                break;
                            }
                        }

                        for (Map.Entry<String, JSONObject> entry : expectedCalls.entrySet()) {
                            String tcId = entry.getKey();
                            JSONObject tc = entry.getValue();
                            JSONObject existingResp = receivedResponses.get(tcId);
                            if (existingResp != null) {
                                cleaned.add(existingResp);
                            } else {
                                dirty = true;
                                JSONObject fn = tc != null ? tc.optJSONObject("function") : null;
                                String fnName = fn != null ? fn.optString("name", "tool") : "tool";
                                JSONObject placeholder = new JSONObject();
                                try {
                                    placeholder.put("role", "tool");
                                    placeholder.put("tool_call_id", tcId);
                                    placeholder.put("name", fnName);
                                    placeholder.put("content", "[任务已中断或停止]");
                                } catch (Exception ignored) {}
                                cleaned.add(placeholder);
                            }
                        }
                    }
                } else if ("tool".equals(role)) {
                    // Stray tool message without preceding assistant tool_calls; discard
                    dirty = true;
                    i++;
                } else {
                    cleaned.add(msg);
                    i++;
                }
            }

            if (dirty) {
                session.apiMessages.clear();
                session.apiMessages.addAll(cleaned);
                if (sessionStore != null) {
                    sessionStore.saveSession(session);
                }
            }
        }
    }

    public static void appendTurnScreenshotMessages(
        AcidSessionStore.AgentSession session,
        List<JSONObject> turnImages,
        AcidSessionStore sessionStore
    ) {
        if (session == null || turnImages == null || turnImages.isEmpty()) return;
        JSONObject imgMsg = buildMultimodalImageMessage(turnImages);
        if (imgMsg == null) return;

        Object lock = sessionStore != null ? sessionStore : session;
        synchronized (lock) {
            // Retain all multimodal images during normal sessions so KV-cache prefixes stay intact
            // and multiple workspace/viewport images can be compared directly; only offload oldest
            // batches in chunks if extreme limits (30 images / 16 MiB Base64) are exceeded.
            session.apiMessages.add(imgMsg);
            offloadExcessImagesInPlace(session.apiMessages);
            if (sessionStore != null) {
                sessionStore.saveSession(session);
            }
        }
    }

    public static JSONObject buildMultimodalImageMessage(List<JSONObject> images) {
        if (images == null || images.isEmpty()) return null;
        try {
            JSONArray parts = new JSONArray();
            boolean allLocalFiles = true;
            JSONObject firstScreenshot = null;
            List<String> localLabels = new ArrayList<String>();
            for (JSONObject img : images) {
                if (img == null) continue;
                String src = img.optString("source", "screenshot");
                if (!"local_file".equals(src)) {
                    allLocalFiles = false;
                    if (firstScreenshot == null) {
                        firstScreenshot = img;
                    }
                } else {
                    String lbl = img.optString("label", "");
                    int iw = img.optInt("width", 0);
                    int ih = img.optInt("height", 0);
                    if (!lbl.isEmpty()) {
                        localLabels.add(iw > 0 && ih > 0 ? (lbl + " (" + iw + "x" + ih + " px)") : lbl);
                    } else if (iw > 0 && ih > 0) {
                        localLabels.add(iw + "x" + ih + " px");
                    }
                }
            }

            JSONObject refShot = firstScreenshot != null ? firstScreenshot : images.get(0);
            int w = refShot != null ? refShot.optInt("width", 0) : 0;
            int h = refShot != null ? refShot.optInt("height", 0) : 0;
            JSONObject intro = new JSONObject();
            intro.put("type", "text");
            if (allLocalFiles) {
                StringBuilder lb = new StringBuilder("[Tool Image] Inspect the attached workspace image(s) visually.");
                if (!localLabels.isEmpty()) {
                    lb.append("\n");
                    for (int i = 0; i < localLabels.size(); i++) {
                        lb.append(i + 1).append(". ").append(localLabels.get(i)).append("\n");
                    }
                }
                intro.put("text", lb.toString().trim());
            } else {
                String baseText = w > 0 && h > 0
                    ? "[Attached Screenshot] Image resolution is " + w + "x" + h
                        + " px. Use ref='eN' when SoM marks are drawn, or pass click(x, y) in this image's [0.."
                        + w + ", 0.." + h + "] pixel coordinates."
                    : "[Attached Screenshot] Inspect this viewport image for visual context.";
                if (!localLabels.isEmpty()) {
                    baseText += "\nAlso attached workspace image(s): " + String.join(", ", localLabels);
                }
                intro.put("text", baseText);
            }
            parts.put(intro);

            for (JSONObject img : images) {
                if (img == null) continue;
                String b64 = img.optString("base64", "");
                if (b64.isEmpty()) continue;
                String mime = img.optString("mimeType", ScreenshotCaptureHelper.DEFAULT_MIME_TYPE);
                JSONObject urlObj = new JSONObject();
                urlObj.put("url", "data:" + mime + ";base64," + b64);
                urlObj.put("detail", "high");
                JSONObject imgPart = new JSONObject();
                imgPart.put("type", "image_url");
                imgPart.put("image_url", urlObj);
                parts.put(imgPart);
            }
            JSONObject msg = new JSONObject();
            msg.put("role", "user");
            msg.put("content", parts);
            return msg;
        } catch (Exception e) {
            Log.w(TAG, "Failed to build multimodal screenshot message", e);
            return null;
        }
    }

    public static boolean isBrowserScreenshotMessage(JSONObject msg) {
        if (!isMultimodalImageMessage(msg)) return false;
        return extractMessageText(msg).startsWith("[Attached Screenshot]");
    }

    public static boolean isToolImageMessage(JSONObject msg) {
        if (!isMultimodalImageMessage(msg)) return false;
        return extractMessageText(msg).startsWith("[Tool Image]");
    }

    private static final class RetainedImageEntry {
        final int index;
        final int imageCount;
        final long bytes;

        RetainedImageEntry(int index, int imageCount, long bytes) {
            this.index = index;
            this.imageCount = imageCount;
            this.bytes = bytes;
        }
    }

    private static int countImageParts(JSONObject msg) {
        if (msg == null) return 0;
        Object raw = msg.opt("content");
        if (!(raw instanceof JSONArray)) return 0;
        JSONArray arr = (JSONArray) raw;
        int count = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject part = arr.optJSONObject(i);
            if (part != null && "image_url".equals(part.optString("type"))) {
                count++;
            }
        }
        return count;
    }

    private static long measureImageBase64Bytes(JSONObject msg) {
        if (msg == null) return 0L;
        Object raw = msg.opt("content");
        if (!(raw instanceof JSONArray)) return 0L;
        JSONArray arr = (JSONArray) raw;
        long total = 0L;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject part = arr.optJSONObject(i);
            if (part != null && "image_url".equals(part.optString("type"))) {
                JSONObject imgObj = part.optJSONObject("image_url");
                if (imgObj != null) {
                    total += imgObj.optString("url", "").length();
                }
            }
        }
        return total;
    }

    public static String buildOffloadedImagePlaceholder(JSONObject msg) {
        if (isToolImageMessage(msg)) {
            String text = extractMessageText(msg);
            int nl = text.indexOf('\n');
            if (nl >= 0) {
                String labelLines = text.substring(nl + 1).trim();
                if (!labelLines.isEmpty()) {
                    return "[Earlier workspace image omitted to fit request image limits:\n" + labelLines + "]";
                }
            }
            return "[Earlier workspace image omitted to fit request image limits]";
        }
        if (isBrowserScreenshotMessage(msg)) {
            return "[Earlier browser screenshot omitted to fit request image limits]";
        }
        String userText = extractMessageText(msg);
        String note = "[Earlier attached user image omitted to fit request image limits; original file remains in workspace uploads/]";
        return userText.isEmpty() ? note : (userText + "\n\n" + note);
    }

    public static Set<Integer> computeImageOffloadIndices(
        List<JSONObject> messages,
        int maxImages,
        long maxBytes,
        int countQuantum,
        long bytesQuantum
    ) {
        if (messages == null || messages.isEmpty()) {
            return Collections.emptySet();
        }
        List<RetainedImageEntry> entries = new ArrayList<RetainedImageEntry>();
        int totalImages = 0;
        long totalBytes = 0L;
        for (int i = 0; i < messages.size(); i++) {
            JSONObject m = messages.get(i);
            if (!isMultimodalImageMessage(m)) continue;
            int count = countImageParts(m);
            long bytes = measureImageBase64Bytes(m);
            entries.add(new RetainedImageEntry(i, count, bytes));
            totalImages += count;
            totalBytes += bytes;
        }
        if (entries.size() <= 1 || (totalImages <= maxImages && totalBytes <= maxBytes)) {
            return Collections.emptySet();
        }

        int safeCountQuantum = Math.max(1, countQuantum);
        long safeBytesQuantum = Math.max(1L, bytesQuantum);
        int excessImages = Math.max(0, totalImages - maxImages);
        long excessBytes = Math.max(0L, totalBytes - maxBytes);
        int targetRemoveImages = excessImages == 0 ? 0
            : ((excessImages + safeCountQuantum - 1) / safeCountQuantum) * safeCountQuantum;
        long targetRemoveBytes = excessBytes == 0L ? 0L
            : ((excessBytes + safeBytesQuantum - 1L) / safeBytesQuantum) * safeBytesQuantum;

        Set<Integer> offloadSet = new HashSet<Integer>();
        int removedImages = 0;
        long removedBytes = 0L;
        // Always spare the latest multimodal image message (entries.size() - 1).
        for (int k = 0; k < entries.size() - 1; k++) {
            if (removedImages >= targetRemoveImages && removedBytes >= targetRemoveBytes) {
                break;
            }
            RetainedImageEntry entry = entries.get(k);
            offloadSet.add(entry.index);
            removedImages += entry.imageCount;
            removedBytes += entry.bytes;
        }
        return offloadSet;
    }

    public static int offloadExcessImagesInPlace(List<JSONObject> messages) {
        Set<Integer> offloadSet = computeImageOffloadIndices(
            messages,
            MAX_RETAINED_IMAGES,
            MAX_RETAINED_IMAGE_BASE64_BYTES,
            IMAGE_OFFLOAD_COUNT_QUANTUM,
            IMAGE_OFFLOAD_BYTES_QUANTUM
        );
        if (offloadSet.isEmpty()) return 0;
        int offloaded = 0;
        for (Integer idx : offloadSet) {
            if (idx == null || idx < 0 || idx >= messages.size()) continue;
            JSONObject msg = messages.get(idx);
            if (msg == null) continue;
            try {
                msg.put("content", buildOffloadedImagePlaceholder(msg));
                offloaded++;
            } catch (Exception ignored) {}
        }
        return offloaded;
    }

    public static boolean isMultimodalImageMessage(JSONObject msg) {
        if (msg == null) return false;
        Object raw = msg.opt("content");
        if (!(raw instanceof JSONArray)) return false;
        JSONArray arr = (JSONArray) raw;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject part = arr.optJSONObject(i);
            if (part != null && "image_url".equals(part.optString("type"))) {
                return true;
            }
        }
        return false;
    }

    private static String extractMessageText(JSONObject msg) {
        if (msg == null) return "";
        Object raw = msg.opt("content");
        if (raw instanceof String) {
            return (String) raw;
        }
        if (raw instanceof JSONArray) {
            JSONArray arr = (JSONArray) raw;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject part = arr.optJSONObject(i);
                if (part != null && "text".equals(part.optString("type"))) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(part.optString("text", ""));
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static JSONObject copyMessageWithContent(JSONObject orig, Object newContent) throws Exception {
        JSONObject copy = new JSONObject();
        java.util.Iterator<?> keys = orig.keys();
        while (keys.hasNext()) {
            String k = (String) keys.next();
            if ("content".equals(k)) continue;
            copy.put(k, orig.opt(k));
        }
        copy.put("content", newContent);
        return copy;
    }

    public static List<JSONObject> pruneHistoryForRequest(List<JSONObject> apiMessages) {
        if (apiMessages == null || apiMessages.isEmpty()) {
            return new ArrayList<JSONObject>();
        }

        // 1. Identify DOM observations (with Interactive Elements), oversized (>8192 chars) non-DOM tool outputs,
        //    and overflow image messages when high-watermark budgets are exceeded.
        List<Integer> domObsIndices = new ArrayList<Integer>();
        List<Integer> nonDomGiantIndices = new ArrayList<Integer>();
        for (int i = 0; i < apiMessages.size(); i++) {
            JSONObject m = apiMessages.get(i);
            if (m == null) continue;
            if (isMultimodalImageMessage(m)) {
                continue;
            }
            String role = m.optString("role");
            String content = extractMessageText(m);
            if ("tool".equals(role)) {
                if (content.contains("Interactive Elements (")) {
                    domObsIndices.add(i);
                } else if (content.length() > 8192) {
                    nonDomGiantIndices.add(i);
                }
            } else if ("user".equals(role) && content.contains("[Current Browser State]") && content.contains("Interactive Elements (")) {
                domObsIndices.add(i);
            }
        }

        // 2. Ironclad Rules:
        // - The latest DOM observation (last in domObsIndices) MUST NEVER be pruned under any circumstances!
        // - Keep at least the last 3 DOM observations intact so pagination slices (offset=0, offset=180, offset=360) co-exist.
        // - Keep at least the last 2 oversized non-DOM tool outputs intact; compact older >8192 non-DOM outputs via DSH head/tail trimming.
        // - Retain all multimodal images under normal budgets (30 images / 16 MiB Base64); when exceeded, offload the oldest chunk
        //   via quantum offload while sparing the latest image message.
        int domKeepThreshold = domObsIndices.size() > 3
            ? domObsIndices.get(domObsIndices.size() - 3)
            : -1;
        int nonDomKeepThreshold = nonDomGiantIndices.size() > 2
            ? nonDomGiantIndices.get(nonDomGiantIndices.size() - 2)
            : -1;
        Set<Integer> imageOffloadSet = computeImageOffloadIndices(
            apiMessages,
            MAX_RETAINED_IMAGES,
            MAX_RETAINED_IMAGE_BASE64_BYTES,
            IMAGE_OFFLOAD_COUNT_QUANTUM,
            IMAGE_OFFLOAD_BYTES_QUANTUM
        );

        Set<Integer> domIndicesSet = new HashSet<Integer>(domObsIndices);
        Set<Integer> nonDomGiantSet = new HashSet<Integer>(nonDomGiantIndices);
        int latestDomIndex = !domObsIndices.isEmpty() ? domObsIndices.get(domObsIndices.size() - 1) : -1;

        List<JSONObject> result = new ArrayList<JSONObject>(apiMessages.size());
        for (int i = 0; i < apiMessages.size(); i++) {
            JSONObject orig = apiMessages.get(i);
            if (orig == null) continue;
            if (imageOffloadSet.contains(i)) {
                try {
                    result.add(copyMessageWithContent(orig, buildOffloadedImagePlaceholder(orig)));
                } catch (Exception e) {
                    result.add(orig);
                }
                continue;
            }
            if (isMultimodalImageMessage(orig)) {
                result.add(orig);
                continue;
            }
            boolean shouldCompactDom = domKeepThreshold >= 0 && i < domKeepThreshold && domIndicesSet.contains(i) && i != latestDomIndex;
            int distanceFromTail = apiMessages.size() - 1 - i;
            boolean shouldCompactGiantNonDom = nonDomGiantSet.contains(i)
                && i != apiMessages.size() - 1
                && ((nonDomKeepThreshold >= 0 && i < nonDomKeepThreshold) || distanceFromTail > 12);
            if (shouldCompactDom || shouldCompactGiantNonDom) {
                try {
                    String full = extractMessageText(orig);
                    Object nextContent = orig.opt("content");
                    if ("user".equals(orig.optString("role"))) {
                        int marker = full.indexOf("[Current Browser State]");
                        if (marker >= 0) {
                            String prefix = full.substring(0, marker);
                            String compactedSnapshot = compactOldObservation(full.substring(marker));
                            nextContent = prefix + compactedSnapshot;
                        }
                    } else {
                        nextContent = compactOldObservation(full);
                    }
                    result.add(copyMessageWithContent(orig, nextContent));
                } catch (Exception e) {
                    result.add(orig);
                }
            } else {
                result.add(orig);
            }
        }
        return result;
    }

    private JSONArray buildPrunedMessagesForRequest(AcidSessionStore.AgentSession session) throws Exception {
        sanitizeAndAlignApiMessages(session, mSessionStore);

        JSONArray arr = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", buildSystemPrompt());
        arr.put(sys);

        synchronized (mSessionStore) {
            List<JSONObject> prunedList = pruneHistoryForRequest(session.apiMessages);
            for (JSONObject m : prunedList) {
                arr.put(m);
            }
        }
        return arr;
    }

    public static String compactLongUrl(String url, int maxLen) {
        if (url == null || maxLen <= 24 || url.length() <= maxLen) return url;
        int qIdx = url.indexOf('?');
        if (qIdx >= 0 && qIdx + 16 < maxLen) {
            int keepQuery = Math.max(24, maxLen - qIdx - 22);
            int cut = Math.min(url.length(), qIdx + 1 + keepQuery);
            int omitted = url.length() - cut;
            if (omitted > 16) {
                return url.substring(0, cut) + "...[+" + omitted + " chars]";
            }
        }
        int cut = Math.max(16, maxLen - 20);
        int omitted = url.length() - cut;
        if (omitted <= 16) return url;
        return url.substring(0, cut) + "...[+" + omitted + " chars]";
    }

    public static String compactOldObservation(String full) {
        if (full == null || full.length() < 100) return full;

        // 1. If it is an eval result, tabs list, or general text/error, DO NOT treat it as a DOM snapshot
        if (!full.contains("Interactive Elements (")) {
            // If it is extraordinarily huge (>8192 chars), apply DSH-style head/tail retention
            if (full.length() > 8192) {
                return full.substring(0, 4096) +
                    "\n\n[... historical output middle pruned (" + (full.length() - 5120) + " chars) ...]\n\n" +
                    full.substring(full.length() - 1024);
            }
            return full;
        }

        // 2. It is a DOM snapshot. Preserve headers, receipt, page title/URL/mode metadata,
        // but replace the obsolete interactive element handle table [e1..eN] with a clear notice.
        final int MAX_OLD_EXCERPT_CHARS = 400;
        String[] lines = full.split("\n");
        StringBuilder sb = new StringBuilder();
        boolean insideElements = false;
        int elementCount = 0;
        boolean inExcerpt = false;
        int excerptChars = 0;
        boolean excerptTruncated = false;

        for (String line : lines) {
            if (line.startsWith("URL: ")) {
                sb.append("URL: ").append(compactLongUrl(line.substring(5), 180)).append("\n");
                continue;
            }
            if (line.startsWith("Receipt: ") && line.length() > 400) {
                try {
                    JSONObject rec = new JSONObject(line.substring("Receipt: ".length()));
                    if (rec.has("url")) {
                        rec.put("url", compactLongUrl(rec.optString("url", ""), 140));
                    }
                    String recStr = rec.toString();
                    if (recStr.length() > 400) {
                        recStr = recStr.substring(0, 360) + "...[truncated]";
                    }
                    sb.append("Receipt: ").append(recStr).append("\n");
                } catch (Exception ignored) {
                    sb.append(line.substring(0, 360)).append("...[truncated]\n");
                }
                continue;
            }
            if (line.startsWith("Interactive Elements (")) {
                insideElements = true;
                try {
                    int p1 = line.indexOf('(');
                    int p2 = line.indexOf(')');
                    if (p1 >= 0 && p2 > p1) {
                        String rawInner = line.substring(p1 + 1, p2).trim();
                        int pipeIdx = rawInner.indexOf('|');
                        if (pipeIdx >= 0) {
                            rawInner = rawInner.substring(0, pipeIdx).trim();
                        }
                        elementCount = Integer.parseInt(rawInner);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Could not parse expired element count from history line", e);
                }
                sb.append("Interactive Elements: [").append(elementCount > 0 ? elementCount : "historical")
                  .append(" elements superseded by later step; see latest observation below]\n");
                continue;
            }
            if (insideElements) {
                if (line.startsWith("  [e") || line.startsWith("  *[e") || line.startsWith("  [#")) {
                    continue; // Skip individual stale element lines
                } else {
                    insideElements = false;
                }
            }

            if (line.startsWith("Page Text Excerpt")) {
                sb.append(line).append("\n");
                inExcerpt = true;
                continue;
            }

            // Cap cumulative body text excerpt across multi-line blocks in stale snapshots
            if (inExcerpt && !insideElements) {
                if (excerptTruncated) {
                    continue;
                }
                int remaining = MAX_OLD_EXCERPT_CHARS - excerptChars;
                if (line.length() <= remaining) {
                    sb.append(line).append("\n");
                    excerptChars += line.length() + 1;
                } else {
                    if (remaining > 40) {
                        sb.append(line.substring(0, remaining - 40)).append("... [excerpt truncated]\n");
                    } else {
                        sb.append("  ... [excerpt truncated]\n");
                    }
                    excerptTruncated = true;
                }
                continue;
            }

            sb.append(line).append("\n");
        }
        return sb.toString().trim();
    }

    public static class StreamingToolCall {
        public int index;
        public String id = "";
        public String type = "function";
        public String name = "";
        public final StringBuilder arguments = new StringBuilder();
        public AcidSessionStore.UiMessageItem uiItem = null;
    }

    /**
     * Stateful streaming parser for inline {@code <think>...</think>} blocks that safely
     * handles tags split across arbitrary SSE token/chunk boundaries.
     */
    public static class ThinkStreamParser {
        private static final String OPEN_TAG = "<think>";
        private static final String CLOSE_TAG = "</think>";

        public final StringBuilder reasoningSb = new StringBuilder();
        public final StringBuilder contentSb = new StringBuilder();
        private final StringBuilder mPending = new StringBuilder();
        public boolean insideThinkTag = false;
        public boolean thinkUpdated = false;
        public boolean thinkClosed = false;
        public boolean contentUpdated = false;

        public void feedReasoningDelta(String rChunk) {
            if (rChunk == null || rChunk.isEmpty()) return;
            reasoningSb.append(rChunk);
            thinkUpdated = true;
        }

        public void feedContentDelta(String cChunk) {
            if (cChunk == null || cChunk.isEmpty()) return;
            mPending.append(cChunk);
            drainPending(false);
        }

        public void finish() {
            drainPending(true);
        }

        public void flushPendingBeforeToolCalls() {
            if (mPending.length() > 0) {
                drainPending(true);
            }
        }

        private void drainPending(boolean flushAll) {
            while (mPending.length() > 0) {
                if (!insideThinkTag) {
                    int openIdx = mPending.indexOf(OPEN_TAG);
                    if (openIdx >= 0) {
                        if (openIdx > 0) {
                            contentSb.append(mPending, 0, openIdx);
                            contentUpdated = true;
                        }
                        mPending.delete(0, openIdx + OPEN_TAG.length());
                        insideThinkTag = true;
                        continue;
                    }
                    int hold = flushAll ? 0 : partialTagSuffixLength(mPending, OPEN_TAG);
                    int flushLen = mPending.length() - hold;
                    if (flushLen > 0) {
                        contentSb.append(mPending, 0, flushLen);
                        mPending.delete(0, flushLen);
                        contentUpdated = true;
                    }
                    break;
                } else {
                    int closeIdx = mPending.indexOf(CLOSE_TAG);
                    if (closeIdx >= 0) {
                        if (closeIdx > 0) {
                            reasoningSb.append(mPending, 0, closeIdx);
                            thinkUpdated = true;
                        }
                        mPending.delete(0, closeIdx + CLOSE_TAG.length());
                        insideThinkTag = false;
                        thinkClosed = true;
                        continue;
                    }
                    int hold = flushAll ? 0 : partialTagSuffixLength(mPending, CLOSE_TAG);
                    int flushLen = mPending.length() - hold;
                    if (flushLen > 0) {
                        reasoningSb.append(mPending, 0, flushLen);
                        mPending.delete(0, flushLen);
                        thinkUpdated = true;
                    }
                    break;
                }
            }
        }

        private static int partialTagSuffixLength(StringBuilder sb, String tag) {
            int maxCheck = Math.min(sb.length(), tag.length() - 1);
            for (int len = maxCheck; len >= 1; len--) {
                boolean match = true;
                int start = sb.length() - len;
                for (int i = 0; i < len; i++) {
                    if (sb.charAt(start + i) != tag.charAt(i)) {
                        match = false;
                        break;
                    }
                }
                if (match) return len;
            }
            return 0;
        }
    }

    public static void accumulateToolCallsDelta(
        Map<Integer, StreamingToolCall> toolCallsMap,
        JSONArray toolCallsDelta
    ) {
        if (toolCallsMap == null || toolCallsDelta == null) return;
        for (int i = 0; i < toolCallsDelta.length(); i++) {
            JSONObject tc = toolCallsDelta.optJSONObject(i);
            if (tc == null) continue;
            int idx;
            if (!tc.isNull("index") && tc.has("index")) {
                idx = tc.optInt("index", 0);
            } else {
                String tid = (!tc.isNull("id") && tc.has("id")) ? tc.optString("id", "") : "";
                int matched = -1;
                if (!tid.isEmpty() && !"null".equals(tid)) {
                    for (Map.Entry<Integer, StreamingToolCall> entry : toolCallsMap.entrySet()) {
                        if (tid.equals(entry.getValue().id)) {
                            matched = entry.getKey();
                            break;
                        }
                    }
                }
                if (matched >= 0) {
                    idx = matched;
                } else if (!tid.isEmpty() && !"null".equals(tid)) {
                    int nextIdx = 0;
                    while (toolCallsMap.containsKey(nextIdx)) {
                        nextIdx++;
                    }
                    idx = nextIdx;
                } else {
                    idx = i;
                }
            }
            StreamingToolCall call = toolCallsMap.get(idx);
            if (call == null) {
                call = new StreamingToolCall();
                call.index = idx;
                toolCallsMap.put(idx, call);
            }
            if (tc.has("id") && !tc.isNull("id")) {
                String tid = tc.optString("id", "");
                if (!tid.isEmpty() && !"null".equals(tid)) call.id = tid;
            }
            if (tc.has("type") && !tc.isNull("type")) {
                String tType = tc.optString("type", "");
                if (!tType.isEmpty() && !"null".equals(tType)) call.type = tType;
            }
            JSONObject fn = tc.optJSONObject("function");
            if (fn != null) {
                if (fn.has("name") && !fn.isNull("name")) {
                    String name = fn.optString("name", "");
                    if (!name.isEmpty() && !"null".equals(name)) {
                        if (call.name == null || call.name.isEmpty()) {
                            call.name = name;
                        } else if (!call.name.equals(name)) {
                            call.name += name;
                        }
                    }
                }
                if (fn.has("arguments") && !fn.isNull("arguments")) {
                    String args = fn.optString("arguments", "");
                    if (!args.isEmpty()) call.arguments.append(args);
                }
            }
        }
    }

    /**
     * Parses OpenAI tool call arguments strictly: empty/whitespace strings represent zero-arg calls
     * ({@code {}}), whereas non-empty malformed JSON throws instead of silently becoming {@code {}}.
     */
    public static JSONObject parseToolArgumentsStrict(String rawArgs) throws Exception {
        if (rawArgs == null || rawArgs.trim().isEmpty()) {
            return new JSONObject();
        }
        return new JSONObject(rawArgs);
    }

    /**
     * Extracts a human-readable error message from a streaming SSE JSON chunk when an
     * OpenAI-compatible gateway emits an HTTP 200 inline {@code {"error": ...}} event.
     */
    public static String extractSseErrorMessage(JSONObject chunk) {
        if (chunk == null || !chunk.has("error") || chunk.isNull("error")) {
            return null;
        }
        Object errVal = chunk.opt("error");
        if (errVal instanceof JSONObject) {
            JSONObject eo = (JSONObject) errVal;
            String msg = eo.optString("message", "").trim();
            if (msg.isEmpty()) msg = eo.optString("detail", "").trim();
            if (msg.isEmpty()) msg = eo.optString("error", "").trim();
            String code = eo.isNull("code") ? "" : eo.optString("code", "").trim();
            String type = eo.isNull("type") ? "" : eo.optString("type", "").trim();
            if (msg.isEmpty()) msg = eo.toString();
            if (!code.isEmpty() && !"null".equals(code)) {
                return msg + " (code: " + code + ")";
            }
            if (!type.isEmpty() && !"null".equals(type)) {
                return msg + " (" + type + ")";
            }
            return msg;
        }
        String raw = String.valueOf(errVal).trim();
        return raw.isEmpty() || "null".equals(raw) ? "Unknown stream error" : raw;
    }

    /**
     * Parses a non-streaming OpenAI Chat Completions JSON 200 response (from gateways that ignore
     * {@code stream:true}) into {@code streamParser} and {@code toolCallsMap}.
     *
     * @return {@code true} if any reasoning, content, or tool calls were extracted.
     */
    public static boolean applyNonStreamingJsonResponse(
        JSONObject body,
        ThinkStreamParser streamParser,
        Map<Integer, StreamingToolCall> toolCallsMap
    ) throws IOException {
        if (body == null || streamParser == null) return false;
        String err = extractSseErrorMessage(body);
        if (err != null) {
            throw new IOException(err);
        }
        JSONArray choices = body.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return false;
        JSONObject choice0 = choices.optJSONObject(0);
        if (choice0 == null) return false;
        JSONObject msg = choice0.optJSONObject("message");
        if (msg == null) msg = choice0.optJSONObject("delta");
        if (msg == null) return false;

        boolean extracted = false;
        String rChunk = msg.isNull("reasoning_content") ? "" : msg.optString("reasoning_content", "");
        if (!rChunk.isEmpty()) {
            streamParser.feedReasoningDelta(rChunk);
            extracted = true;
        }
        String cChunk = msg.isNull("content") ? "" : msg.optString("content", "");
        if (!cChunk.isEmpty()) {
            streamParser.feedContentDelta(cChunk);
            extracted = true;
        }
        JSONArray toolCalls = msg.optJSONArray("tool_calls");
        if (toolCalls != null && toolCalls.length() > 0 && toolCallsMap != null) {
            streamParser.flushPendingBeforeToolCalls();
            accumulateToolCallsDelta(toolCallsMap, toolCalls);
            extracted = true;
        }
        return extracted;
    }

    private void recordUsageFromJson(AcidSessionStore.AgentSession session, JSONObject chunk) {
        if (session == null || chunk == null || !chunk.has("usage") || chunk.isNull("usage")) {
            return;
        }
        JSONObject u = chunk.optJSONObject("usage");
        if (u == null) return;
        int pt = u.optInt("prompt_tokens", 0);
        int ct = u.optInt("completion_tokens", 0);
        int tt = u.optInt("total_tokens", pt + ct);
        int cached = 0;
        JSONObject ptd = u.optJSONObject("prompt_tokens_details");
        if (ptd != null) {
            cached = ptd.optInt("cached_tokens", 0);
        }
        if (cached == 0) {
            cached = u.optInt("prompt_cache_hit_tokens", 0);
        }
        synchronized (mSessionStore) {
            session.lastPromptTokens = pt;
            session.lastCompletionTokens = ct;
            session.lastTotalTokens = tt;
            session.lastCachedTokens = cached;
        }
        notifyContextUsage(session);
    }

    private JSONObject callChatCompletionsStream(
        AcidSessionStore.AgentSession session,
        JSONArray messages,
        int step,
        int runGen
    ) throws Exception {
        if (mStopRequested || mPausedForTakeover || mRunGeneration.get() != runGen) {
            return null;
        }
        String base = getBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String endpoint = base.endsWith("/chat/completions") ? base : (base + "/chat/completions");

        JSONObject reqBody = new JSONObject();
        reqBody.put("model", getModelName());
        reqBody.put("messages", messages);
        reqBody.put("tools", mToolsSchema);
        reqBody.put("temperature", 0.2);
        reqBody.put("stream", true);

        try {
            JSONObject streamOpts = new JSONObject();
            streamOpts.put("include_usage", true);
            reqBody.put("stream_options", streamOpts);
        } catch (Exception ignored) {}

        String effort = mModelStore.getSelectedReasoningEffort();
        if (effort != null && !AcidModelStore.EFFORT_OFF.equals(effort) && !AcidModelStore.EFFORT_DEFAULT.equals(effort)) {
            if (AcidModelStore.EFFORT_LOW.equals(effort) ||
                AcidModelStore.EFFORT_MEDIUM.equals(effort) ||
                AcidModelStore.EFFORT_HIGH.equals(effort)) {
                reqBody.put("reasoning_effort", effort);
            } else if (AcidModelStore.EFFORT_MAX.equals(effort)) {
                reqBody.put("reasoning_effort", "high");
            }
        }

        byte[] payload = reqBody.toString().getBytes(StandardCharsets.UTF_8);

        URL currentUrl = new URL(endpoint);
        AcidHttp.UrlValidator validator = AcidHttp.createDownloadValidator(endpoint);
        validator.validate(currentUrl);

        ThinkStreamParser streamParser = new ThinkStreamParser();
        StringBuilder reasoningSb = streamParser.reasoningSb;
        StringBuilder contentSb = streamParser.contentSb;
        Map<Integer, StreamingToolCall> toolCallsMap = new TreeMap<Integer, StreamingToolCall>();

        AcidSessionStore.UiMessageItem currentThinkItem = null;
        AcidSessionStore.UiMessageItem currentReplyItem = null;

        long lastUiUpdate = 0;
        final long THROTTLE_MS = 60;

        HttpURLConnection conn = null;
        OutputStream os = null;
        InputStream is = null;
        BufferedReader reader = null;
        try {
            String key = getApiKey();
            boolean sendAuth = !key.isEmpty();
            int code = -1;
            for (int redirects = 0; redirects <= AcidHttp.MAX_REDIRECTS; redirects++) {
                if (isRunCancelled(runGen)) {
                    return null;
                }
                HttpURLConnection hop = (HttpURLConnection) currentUrl.openConnection();
                hop.setInstanceFollowRedirects(false);
                hop.setRequestMethod("POST");
                hop.setConnectTimeout(15000);
                hop.setReadTimeout(90000);
                hop.setDoOutput(true);
                hop.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                hop.setRequestProperty("Accept", "text/event-stream, application/json");
                if (sendAuth) {
                    hop.setRequestProperty("Authorization", "Bearer " + key);
                }
                conn = hop;
                mActiveConnection = hop;

                os = hop.getOutputStream();
                os.write(payload);
                os.flush();
                os.close();
                os = null;

                code = hop.getResponseCode();
                if (code == 301 || code == 302 || code == 307 || code == 308) {
                    String loc = hop.getHeaderField("Location");
                    disconnectQuietly(hop);
                    if (mActiveConnection == hop) {
                        mActiveConnection = null;
                    }
                    conn = null;
                    if (loc == null || loc.trim().isEmpty()) {
                        throw new IOException("HTTP " + code + " redirect without Location header");
                    }
                    if (redirects >= AcidHttp.MAX_REDIRECTS) {
                        throw new IOException("Too many redirects (exceeded " + AcidHttp.MAX_REDIRECTS + ")");
                    }
                    URL nextUrl = new URL(currentUrl, loc.trim());
                    String proto = nextUrl.getProtocol() != null ? nextUrl.getProtocol().toLowerCase(java.util.Locale.ROOT) : "";
                    if (!"http".equals(proto) && !"https".equals(proto)) {
                        throw new IOException("Blocked redirect to unsupported protocol: " + proto);
                    }
                    validator.validate(nextUrl);
                    if (sendAuth && !AcidHttp.SAME_ORIGIN_CREDENTIALS.shouldRetainCredentials(currentUrl, nextUrl)) {
                        sendAuth = false;
                    }
                    currentUrl = nextUrl;
                    continue;
                }
                break;
            }

            if (code < 200 || code >= 300) {
                String errStr = AcidIo.readStreamUtf8(conn.getErrorStream());
                throw new Exception("HTTP " + code + ": " + (errStr.length() > 300 ? errStr.substring(0, 300) : errStr));
            }

            is = conn.getInputStream();
            String contentType = conn.getContentType();
            boolean isJsonContentType = contentType != null
                && contentType.toLowerCase(java.util.Locale.ROOT).contains("application/json");

            if (isJsonContentType) {
                byte[] rawJsonBytes = AcidIo.readBytesCapped(is, 16 * 1024 * 1024);
                String rawJson = new String(rawJsonBytes, StandardCharsets.UTF_8).trim();
                if (!rawJson.isEmpty() && !isRunCancelled(runGen)) {
                    JSONObject body = new JSONObject(rawJson);
                    recordUsageFromJson(session, body);
                    applyNonStreamingJsonResponse(body, streamParser, toolCallsMap);
                }
            } else {
                reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                boolean sawSseDataLine = false;
                StringBuilder nonSseFallback = new StringBuilder();
                final int MAX_NON_SSE_FALLBACK_CHARS = 4 * 1024 * 1024;

                String line;
                while ((line = reader.readLine()) != null) {
                    if (isRunCancelled(runGen)) {
                        disconnectQuietly(conn);
                        break;
                    }
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                        continue;
                    }
                    if (!trimmed.startsWith("data:")) {
                        if (!sawSseDataLine && nonSseFallback.length() < MAX_NON_SSE_FALLBACK_CHARS) {
                            nonSseFallback.append(line).append('\n');
                        }
                        continue;
                    }
                    sawSseDataLine = true;
                    String data = trimmed.substring(5).trim();
                    if ("[DONE]".equals(data)) {
                        break;
                    }

                    JSONObject chunk;
                    try {
                        chunk = new JSONObject(data);
                    } catch (Exception e) {
                        continue;
                    }

                    String streamErr = extractSseErrorMessage(chunk);
                    if (streamErr != null) {
                        disconnectQuietly(conn);
                        throw new IOException(streamErr);
                    }

                    recordUsageFromJson(session, chunk);

                    JSONArray choices = chunk.optJSONArray("choices");
                    if (choices == null || choices.length() == 0) continue;
                    JSONObject choice0 = choices.optJSONObject(0);
                    if (choice0 == null) continue;
                    JSONObject delta = choice0.optJSONObject("delta");
                    if (delta == null) delta = choice0.optJSONObject("message");
                    if (delta == null) continue;

                    streamParser.thinkUpdated = false;
                    streamParser.thinkClosed = false;
                    streamParser.contentUpdated = false;

                    // 1. Process reasoning_content (DeepSeek R1 / Reasoner native)
                    String rChunk = delta.isNull("reasoning_content") ? "" : delta.optString("reasoning_content", "");
                    streamParser.feedReasoningDelta(rChunk);

                    // 2. Process content (including cross-chunk <think>...</think> state machine)
                    String cChunk = delta.isNull("content") ? "" : delta.optString("content", "");
                    streamParser.feedContentDelta(cChunk);

                    if (streamParser.thinkUpdated) {
                        String currentReasoning = reasoningSb.toString();
                        if (!currentReasoning.trim().isEmpty()) {
                            if (currentThinkItem == null) {
                                currentThinkItem = new AcidSessionStore.UiMessageItem();
                                currentThinkItem.type = AcidSessionStore.TYPE_THINKING;
                                currentThinkItem.isRunning = true;
                                currentThinkItem.text = currentReasoning;
                                currentThinkItem.timestamp = System.currentTimeMillis();
                                synchronized (mSessionStore) {
                                    session.uiItems.add(currentThinkItem);
                                }
                                lastUiUpdate = currentThinkItem.timestamp;
                                notifyItemAdded(currentThinkItem);
                            } else {
                                long now = System.currentTimeMillis();
                                if (now - lastUiUpdate >= THROTTLE_MS) {
                                    lastUiUpdate = now;
                                    currentThinkItem.text = currentReasoning;
                                    notifyItemUpdated(currentThinkItem);
                                }
                            }
                        }
                    }

                    if (streamParser.thinkClosed) {
                        finishStreamingThinkItemIfNeeded(session, currentThinkItem, reasoningSb, false);
                    }

                    if (streamParser.contentUpdated && contentSb.length() > 0) {
                        finishStreamingThinkItemIfNeeded(session, currentThinkItem, reasoningSb, false);

                        if (currentReplyItem == null) {
                            currentReplyItem = new AcidSessionStore.UiMessageItem();
                            currentReplyItem.type = AcidSessionStore.TYPE_ASSISTANT;
                            currentReplyItem.isRunning = true;
                            currentReplyItem.text = contentSb.toString();
                            currentReplyItem.timestamp = System.currentTimeMillis();
                            synchronized (mSessionStore) {
                                session.uiItems.add(currentReplyItem);
                            }
                            lastUiUpdate = currentReplyItem.timestamp;
                            notifyItemAdded(currentReplyItem);
                        } else {
                            long now = System.currentTimeMillis();
                            if (now - lastUiUpdate >= THROTTLE_MS) {
                                lastUiUpdate = now;
                                currentReplyItem.text = contentSb.toString();
                                notifyItemUpdated(currentReplyItem);
                            }
                        }
                    }

                    // 3. Process tool_calls delta chunks
                    JSONArray toolCallsDelta = delta.optJSONArray("tool_calls");
                    if (toolCallsDelta != null && toolCallsDelta.length() > 0) {
                        streamParser.flushPendingBeforeToolCalls();
                        finishStreamingThinkItemIfNeeded(session, currentThinkItem, reasoningSb, false);
                        currentReplyItem = finishStreamingReplyItemIfNeeded(session, currentReplyItem, contentSb);
                        accumulateToolCallsDelta(toolCallsMap, toolCallsDelta);

                        long now = System.currentTimeMillis();
                        boolean allowThrottledUpdate = (now - lastUiUpdate >= THROTTLE_MS);
                        boolean didThrottledUpdate = false;
                        for (StreamingToolCall call : toolCallsMap.values()) {
                            if (call.name == null || call.name.isEmpty()) continue;
                            String resolvedId = (call.id != null && !call.id.isEmpty())
                                ? call.id
                                : ("call_" + step + "_" + call.index);
                            if (call.uiItem == null) {
                                AcidSessionStore.UiMessageItem tItem = new AcidSessionStore.UiMessageItem();
                                tItem.type = AcidSessionStore.TYPE_TOOL;
                                tItem.toolCallId = resolvedId;
                                tItem.toolName = call.name;
                                tItem.toolSummary = formatStreamingToolSummary(call.arguments.length());
                                tItem.toolArgsJson = call.arguments.length() > 0 ? call.arguments.toString() : "{}";
                                tItem.toolResult = "正在生成调用参数...";
                                tItem.isRunning = true;
                                tItem.timestamp = now;
                                call.uiItem = tItem;
                                synchronized (mSessionStore) {
                                    session.uiItems.add(tItem);
                                }
                                notifyItemAdded(tItem);
                            } else if (allowThrottledUpdate) {
                                call.uiItem.toolCallId = resolvedId;
                                call.uiItem.toolName = call.name;
                                call.uiItem.toolSummary = formatStreamingToolSummary(call.arguments.length());
                                call.uiItem.toolArgsJson = call.arguments.length() > 0 ? call.arguments.toString() : "{}";
                                notifyItemUpdated(call.uiItem);
                                didThrottledUpdate = true;
                            }
                        }
                        if (didThrottledUpdate) {
                            lastUiUpdate = now;
                        }
                    }
                }

                if (!sawSseDataLine && !isRunCancelled(runGen)) {
                    String fallbackRaw = nonSseFallback.toString().trim();
                    if (fallbackRaw.startsWith("{")) {
                        JSONObject body = new JSONObject(fallbackRaw);
                        recordUsageFromJson(session, body);
                        applyNonStreamingJsonResponse(body, streamParser, toolCallsMap);
                    }
                }
            }
            streamParser.finish();

            // Populate UI items for non-streaming JSON responses that bypassed SSE incremental hooks
            if (!isRunCancelled(runGen)) {
                String parsedReasoning = reasoningSb.toString().trim();
                if (currentThinkItem == null && !parsedReasoning.isEmpty()) {
                    currentThinkItem = new AcidSessionStore.UiMessageItem();
                    currentThinkItem.type = AcidSessionStore.TYPE_THINKING;
                    currentThinkItem.isRunning = false;
                    currentThinkItem.text = parsedReasoning;
                    currentThinkItem.timestamp = System.currentTimeMillis();
                    synchronized (mSessionStore) {
                        session.uiItems.add(currentThinkItem);
                    }
                    notifyItemAdded(currentThinkItem);
                }
                String parsedContent = contentSb.toString();
                if (currentReplyItem == null && !parsedContent.trim().isEmpty()) {
                    currentReplyItem = new AcidSessionStore.UiMessageItem();
                    currentReplyItem.type = AcidSessionStore.TYPE_ASSISTANT;
                    currentReplyItem.isRunning = false;
                    currentReplyItem.text = parsedContent;
                    currentReplyItem.timestamp = System.currentTimeMillis();
                    synchronized (mSessionStore) {
                        session.uiItems.add(currentReplyItem);
                    }
                    notifyItemAdded(currentReplyItem);
                }
            }
        } catch (Exception e) {
            closeAbortedStreamingItems(session, currentThinkItem, currentReplyItem, toolCallsMap.values());
            throw e;
        } finally {
            if (conn != null && mActiveConnection == conn) {
                mActiveConnection = null;
            }
            if (os != null) {
                try {
                    os.close();
                } catch (Exception ignored) {}
            }
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {}
            } else if (is != null) {
                try {
                    is.close();
                } catch (Exception ignored) {}
            }
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Exception ignored) {}
            }
        }

        if (isRunCancelled(runGen)) {
            closeAbortedStreamingItems(session, currentThinkItem, currentReplyItem, toolCallsMap.values());
            return null;
        }

        // Finalize thinking item
        finishStreamingThinkItemIfNeeded(session, currentThinkItem, reasoningSb, true);

        // Finalize reply item
        currentReplyItem = finishStreamingReplyItemIfNeeded(session, currentReplyItem, contentSb);

        // Assemble tool calls
        JSONArray assembledToolCalls = null;
        if (!toolCallsMap.isEmpty()) {
            assembledToolCalls = new JSONArray();
            for (StreamingToolCall call : toolCallsMap.values()) {
                String resolvedId = (call.id != null && !call.id.isEmpty())
                    ? call.id
                    : ("call_" + step + "_" + call.index);
                if (call.uiItem != null) {
                    call.uiItem.toolCallId = resolvedId;
                }
                JSONObject tc = new JSONObject();
                tc.put("id", resolvedId);
                tc.put("type", (call.type != null && !call.type.isEmpty()) ? call.type : "function");
                JSONObject fn = new JSONObject();
                fn.put("name", call.name != null ? call.name : "");
                fn.put("arguments", call.arguments.toString());
                tc.put("function", fn);
                assembledToolCalls.put(tc);
            }
        }

        JSONObject resultMsg = new JSONObject();
        resultMsg.put("role", "assistant");
        String finalContent = contentSb.toString();
        if (!finalContent.isEmpty()) {
            resultMsg.put("content", finalContent);
        } else {
            resultMsg.put("content", JSONObject.NULL);
        }
        String finalReasoning = reasoningSb.toString().trim();
        if (!finalReasoning.isEmpty()) {
            resultMsg.put("reasoning_content", finalReasoning);
        }
        if (assembledToolCalls != null && assembledToolCalls.length() > 0) {
            resultMsg.put("tool_calls", assembledToolCalls);
        }
        return resultMsg;
    }

    private void finishStreamingThinkItemIfNeeded(
        AcidSessionStore.AgentSession session,
        AcidSessionStore.UiMessageItem thinkItem,
        StringBuilder reasoningSb,
        boolean removeIfEmpty
    ) {
        if (thinkItem == null) return;
        String finR = reasoningSb.toString().trim();
        if (removeIfEmpty && finR.isEmpty()) {
            synchronized (mSessionStore) {
                session.uiItems.remove(thinkItem);
            }
            if (thinkItem.isRunning || (thinkItem.text != null && !thinkItem.text.isEmpty())) {
                thinkItem.text = "";
                thinkItem.isRunning = false;
                notifyItemUpdated(thinkItem);
            }
            return;
        }
        if (thinkItem.isRunning || !finR.equals(thinkItem.text)) {
            thinkItem.isRunning = false;
            thinkItem.text = finR;
            notifyItemUpdated(thinkItem);
        }
    }

    private AcidSessionStore.UiMessageItem finishStreamingReplyItemIfNeeded(
        AcidSessionStore.AgentSession session,
        AcidSessionStore.UiMessageItem replyItem,
        StringBuilder contentSb
    ) {
        String finalContent = contentSb.toString();
        if (replyItem == null) {
            if (finalContent.isEmpty()) {
                return null;
            }
            replyItem = new AcidSessionStore.UiMessageItem();
            replyItem.type = AcidSessionStore.TYPE_ASSISTANT;
            replyItem.isRunning = false;
            replyItem.text = finalContent;
            replyItem.timestamp = System.currentTimeMillis();
            synchronized (mSessionStore) {
                session.uiItems.add(replyItem);
            }
            notifyItemAdded(replyItem);
            return replyItem;
        }
        if (replyItem.isRunning || !finalContent.equals(replyItem.text)) {
            replyItem.isRunning = false;
            replyItem.text = finalContent;
            notifyItemUpdated(replyItem);
        }
        return replyItem;
    }

    private AcidSessionStore.UiMessageItem findRunningToolUiItem(
        AcidSessionStore.AgentSession session,
        String callId
    ) {
        if (session == null || callId == null || callId.isEmpty()) return null;
        Object lock = mSessionStore != null ? (Object) mSessionStore : (Object) session;
        synchronized (lock) {
            for (int i = 0, n = session.uiItems.size(); i < n; i++) {
                AcidSessionStore.UiMessageItem item = session.uiItems.get(i);
                if (item != null && item.isRunning
                        && AcidSessionStore.TYPE_TOOL.equals(item.type)
                        && callId.equals(item.toolCallId)) {
                    return item;
                }
            }
        }
        return null;
    }

    public static String formatStreamingToolSummary(int argChars) {
        return argChars <= 0 ? "正在准备参数..." : ("生成参数中 (" + argChars + " 字符)");
    }

    public static String summarizeToolArgs(String name, JSONObject args) {
        if ("browser".equals(name)) {
            String act = args.optString("action", "observe");
            if ("screenshot".equals(act)) {
                String sp = args.optString("save_path", "");
                if (!sp.isEmpty()) return "screenshot · " + sp;
                return args.optBoolean("som", false) ? "screenshot · som=true" : "screenshot";
            }
            if ("upload".equals(act)) return "upload · " + args.optString("file_path", args.has("file_paths") ? "multi" : "");
            if ("navigate".equals(act)) return "navigate · " + args.optString("url");
            if ("click".equals(act)) {
                String ref = args.optString("ref", "").trim();
                if (!ref.isEmpty()) return "click · [" + ref + "]";
                String text = args.optString("text", "").trim();
                if (!text.isEmpty()) return "click · \"" + text + "\"";
                String sel = args.optString("selector", "").trim();
                if (!sel.isEmpty()) return "click · " + sel;
                if (args.has("x") && args.has("y")) return "click · [" + args.optInt("x") + "," + args.optInt("y") + "]";
                return "click";
            }
            if ("fill".equals(act) || "select".equals(act)) {
                String ref = args.optString("ref", "").trim();
                String sel = args.optString("selector", "").trim();
                String target = !ref.isEmpty() ? ("[" + ref + "] ") : (!sel.isEmpty() ? (sel + " ") : "");
                return act + " · " + target + "\"" + args.optString("text", args.optString("value", "")) + "\"";
            }
            if ("scroll".equals(act)) return "scroll · " + args.optString("direction", "down");
            if ("wait".equals(act)) return "wait · " + args.optString("condition", "stable") + (args.has("selector") ? " [" + args.optString("selector") + "]" : (args.has("text") ? " \"" + args.optString("text") + "\"" : ""));
            if ("set_mode".equals(act)) return "set_mode · " + args.optString("mode");
            if ("tabs".equals(act)) return "tabs · " + args.optString("tab_action", "list");
            if ("eval".equals(act)) return "eval · JS";
            if ("download".equals(act)) return "download · " + args.optString("file_name", args.optString("url"));
            if ("request_takeover".equals(act)) {
                String r = AgentBannerView.extractSingleLineHead(
                    args.optString("reason", ""),
                    AgentBannerView.HEAD_SUMMARY_MAX_CHARS
                );
                return r.isEmpty() ? "request_takeover" : ("request_takeover · " + r);
            }
            return act;
        }
        if ("read".equals(name) || "write".equals(name) || "edit".equals(name)) {
            String fp = args.optString("file_path", "");
            if ("read".equals(name) && (fp.startsWith("skills/") || fp.contains("/skills/"))) {
                return "加载技能 · " + fp;
            }
            return fp;
        }
        if ("bash".equals(name)) {
            String cmd = args.optString("command", "");
            return cmd.length() > 45 ? cmd.substring(0, 45) + "..." : cmd;
        }
        return args.toString();
    }

    private void notifyState(final boolean running, final boolean paused, final int step, final int runGen) {
        if (mListener == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (mRunGeneration.get() != runGen) return;
                mListener.onLoopStateChanged(running, paused, step);
            }
        });
    }

    private void notifyItemAdded(final AcidSessionStore.UiMessageItem item) {
        if (mListener == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                mListener.onUiItemAdded(item);
            }
        });
    }

    private void notifyItemUpdated(final AcidSessionStore.UiMessageItem item) {
        if (mListener == null) return;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                mListener.onUiItemUpdated(item);
            }
        });
    }

    public void notifyContextUsage(final AcidSessionStore.AgentSession session) {
        if (session == null || mListener == null) return;
        final int tt = session.lastTotalTokens > 0 ? session.lastTotalTokens : computeEstimatedTokens(session);
        final int pt = session.lastPromptTokens > 0 ? session.lastPromptTokens : tt;
        final int cached = session.lastCachedTokens;
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                mListener.onContextUsageUpdated(tt, pt, cached);
            }
        });
    }

    public int computeEstimatedTokens(AcidSessionStore.AgentSession session) {
        return estimateTokens(session);
    }

    public static int estimateTokens(AcidSessionStore.AgentSession session) {
        if (session == null) return 0;
        if (session.lastTotalTokens > 0) return session.lastTotalTokens;
        int chars = 0;
        for (JSONObject m : session.apiMessages) {
            if (m != null) {
                Object rawContent = m.opt("content");
                if (rawContent instanceof JSONArray) {
                    JSONArray parts = (JSONArray) rawContent;
                    for (int p = 0; p < parts.length(); p++) {
                        JSONObject part = parts.optJSONObject(p);
                        if (part == null) continue;
                        if ("text".equals(part.optString("type"))) {
                            chars += part.optString("text", "").length();
                        } else if ("image_url".equals(part.optString("type"))) {
                            chars += 2000; // Approximate ~1000 tokens per attached screenshot instead of raw Base64 char count
                        }
                    }
                } else {
                    chars += extractMessageText(m).length();
                }
                chars += m.optString("reasoning_content", "").length();
                JSONArray tc = m.optJSONArray("tool_calls");
                if (tc != null) chars += tc.toString().length();
            }
        }
        return Math.max(1, (int) Math.round(chars / 2.0));
    }
}
