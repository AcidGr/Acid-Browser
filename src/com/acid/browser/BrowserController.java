package com.acid.browser;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.MediaStore;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebHistoryItem;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import com.acid.browser.download.DownloadCoordinator;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Core controller managing Tab sessions, WebView lifecycle, Mobile/Desktop identity,
 * DeepLink hijack blocking, and coordinating with {@link UserscriptManager},
 * {@link WebAutomationDriver}, and {@link DownloadCoordinator}.
 */
public class BrowserController implements WebAutomationDriver.AutomationHost {
    private static final String TAG = "AcidBrowserCtrl";

    public static final String HOME_URL = "file:///android_asset/homepage/index.html";

    public static final String UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    public static final String UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    /**
     * Ceiling on how many tabs a web page may open through {@code window.open()} /
     * {@code target="_blank"}.
     *
     * <p>{@code setJavaScriptCanOpenWindowsAutomatically(true)} lets a script call
     * {@code window.open()} without a user gesture, and every tab is a full WebView with its own
     * Chromium render context. A page running {@code while(1) window.open()} therefore exhausts
     * the heap within seconds. Capping the total keeps the browser usable while leaving normal
     * OAuth popups and {@code target="_blank"} links untouched.
     */
    public static final int MAX_TABS = 24;

    public interface BrowserStateListener {
        void onUrlChanged(String url, String title);
        void onVisitHistoryUpdated(String url, String title);
        void onProgressChanged(int progress, boolean isLoading);
        void onModeChanged(boolean isDesktopMode, int controlMode, boolean somEnabled);
        void onDeepLinkBlocked(String blockedUri, int totalBlocked);
        void onAppLaunchConfirmRequested(String url, String appName, Intent launchIntent);
        void onTabsChanged(int tabCount, int activeTabId);
        void onDownloadRequested(String url, String fileName, String userAgent, String contentDisposition, String mimeType, long contentLength);
        void onUserscriptInstallRequested(String url, String fileName);
        void onSettingsReloaded();
        void onShowCustomView(View view, WebChromeClient.CustomViewCallback callback);
        void onHideCustomView();
        /** 网页(input type=file)请求选文件：宿主 Activity 负责 startActivityForResult。 */
        void onFileChooserRequested(Intent intent, int requestCode);
        /** 可信主页请求打开浏览器原生面板。 */
        boolean onHomepagePanelRequested(String panel);
        void onWebMediaPermissionConfirmRequested(int requestId, String origin, boolean wantsCamera, boolean wantsMic);
        void onWebMediaPermissionDialogDismissRequested(int requestId);
        void onFileChooserSourcePromptRequested(int promptId, boolean allowImageCapture, boolean allowVideoCapture);
        void onFileChooserSourcePromptDismissRequested(int promptId);
        boolean hasRuntimePermission(String permission);
        void onRuntimePermissionsRequested(String[] permissions, int requestCode);
        void onMediaPermissionNotice(String message);
    }

    public static class TabSession {
        public final int id;
        public final WebView webView;
        public volatile String title = "New Tab";
        public volatile String url = HOME_URL;
        public volatile int progress = 0;
        public volatile boolean isLoading = false;
        public volatile String lastHistoryUrl = "";
        public volatile String lastHistoryTitle = "";
        public volatile boolean isDesktopMode = false;
        public volatile boolean desktopViewportAppliedForNav = false;
        public volatile boolean pendingLazyLoad = false;
        public volatile boolean homepageThemeManaged = false;
        public volatile boolean trustedHomepageCommitted = false;
        public HomepageBridge homepageBridge = null;
        public Bitmap snapshot = null;

        public TabSession(int id, WebView webView) {
            this.id = id;
            this.webView = webView;
        }
    }

    private static final int MSG_LONG_PRESS_IMAGE_ANCHOR = 1;

    private static final class LongPressAnchorRequest {
        final TabSession tab;
        final View anchor;
        final int touchX;
        final int touchY;
        final String fallbackExtra;

        LongPressAnchorRequest(TabSession tab, View anchor, int touchX, int touchY, String fallbackExtra) {
            this.tab = tab;
            this.anchor = anchor;
            this.touchX = touchX;
            this.touchY = touchY;
            this.fallbackExtra = fallbackExtra;
        }
    }

    private final Context mContext;
    private final FrameLayout mWebViewContainer;
    private final AgentOverlayView mOverlayView;
    private final BrowserStateListener mListener;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper(), new Handler.Callback() {
        @Override
        public boolean handleMessage(Message msg) {
            if (msg.what == MSG_LONG_PRESS_IMAGE_ANCHOR && msg.obj instanceof LongPressAnchorRequest) {
                handleLongPressImageAnchorMessage((LongPressAnchorRequest) msg.obj, msg.getData());
                return true;
            }
            return false;
        }
    });

    private final UserscriptManager mUserscriptManager;
    private final SkillManager mSkillManager;
    private final WebAutomationDriver mAutomationDriver;
    private final DownloadCoordinator mDownloadCoordinator;
    private final AgentUploadManager mUploadManager = new AgentUploadManager();

    private final List<TabSession> mTabs = new CopyOnWriteArrayList<TabSession>();
    private final List<Integer> mTabHistory = new CopyOnWriteArrayList<Integer>();
    private int mNextTabId = 1;
    private volatile TabSession mActiveTab = null;
    private volatile int mAgentBoundTabId = -1;
    /**
     * True when the agent had a target tab but it disappeared (the user closed it).
     *
     * <p>{@code mAgentBoundTabId == -1} alone is ambiguous: it means both "no task running"
     * and "task running, but its tab is gone". Only the latter must stop {@link #getTargetTab()}
     * from silently falling back to {@link #mActiveTab} — otherwise closing a tab while the
     * agent runs would hand the agent the page the user is currently reading.
     */
    private volatile boolean mAgentTargetLost = false;
    private boolean mOverviewShowing = false;

    private boolean mIsDesktopMode = false;
    private boolean mIncognitoMode = false;
    private boolean mSomEnabled = false;
    private boolean mDarkMode = false;
    private String mTakeoverReason = "";
    private boolean mHumanUiInputFocused = false;
    private int mBlockedDeepLinks = 0;
    private String mLastBlockedDeepLink = "";
    private String mLastAskedAppLaunchUrl = "";
    private long mLastAskedAppLaunchTimeMs = 0L;
    private final AtomicInteger mTriggeredDownloads = new AtomicInteger(0);
    private volatile String mLastTriggeredDownloadInfo = "";
    private volatile boolean mDestroyed = false;
    private final Object mHomeBookmarksPushLock = new Object();
    private Future<?> mHomeBookmarksPushFuture = null;
    private View mCustomView = null;
    private WebChromeClient.CustomViewCallback mCustomViewCallback = null;
    private WindowPixelCopyCapturer mWindowPixelCopyCapturer = null;

    private final HomepageBridge.Host mHomepageHost = new HomepageBridge.Host() {
        @Override
        public boolean isDarkMode() {
            return mDarkMode;
        }

        @Override
        public int getThemeMode() {
            return mDataStore != null ? mDataStore.getThemeMode() : AcidSettings.THEME_SYSTEM;
        }

        @Override
        public String getLanguageCode() {
            return AcidLocale.isEn() ? "en" : "zh";
        }

        @Override
        public BrowserDataStore getDataStore() {
            return mDataStore;
        }

        @Override
        public File getWorkspaceDir() {
            return BrowserController.this.getWorkspaceDir();
        }

        @Override
        public String getFaviconDataUriFast(String url) {
            return mContext != null ? FaviconManager.getInstance(mContext).getFaviconDataUriFast(url) : null;
        }

        @Override
        public org.json.JSONArray getOpenTabsJson() {
            org.json.JSONArray arr = new org.json.JSONArray();
            TabSession active = mActiveTab;
            File wsDir = getWorkspaceDir();
            for (TabSession t : mTabs) {
                if (t == null) continue;
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("id", t.id);
                    o.put("title", t.title != null ? t.title : "");
                    o.put("url", t.url != null ? t.url : "");
                    o.put("active", active != null && active.id == t.id);
                    o.put("isHome", isTrustedLocalHomepageFileUrl(t.url, wsDir));
                    arr.put(o);
                } catch (Exception ignored) {}
            }
            return arr;
        }

        @Override
        public boolean isUrlTrustedHomepage(String url) {
            return isTrustedLocalHomepageFileUrl(url, getWorkspaceDir());
        }

        @Override
        public void onThemeManagedChanged(HomepageBridge bridge, boolean managed) {
            TabSession tab = findTabByHomepageBridge(bridge);
            if (tab == null) return;
            tab.homepageThemeManaged = managed;
            applyDarkModeToTab(tab);
            if (!tab.pendingLazyLoad && tab.webView != null) {
                injectDarkModeCss(tab.webView);
            }
        }

        @Override
        public boolean openPanel(String panelName) {
            return mListener != null && mListener.onHomepagePanelRequested(panelName);
        }

        @Override
        public boolean openTab(String url, boolean background) {
            if (url == null || url.trim().isEmpty()) return false;
            return createNewTab(url.trim(), !background) != null;
        }

        @Override
        public void navigateSearch(HomepageBridge bridge, String query) {
            if (query == null) return;
            String trimmed = query.trim();
            if (trimmed.isEmpty()) return;
            TabSession tab = findTabByHomepageBridge(bridge);
            if (tab == null) tab = mActiveTab;
            if (tab != null) {
                loadUrlWithTab(tab, resolveSearchUrl(trimmed));
            }
        }
    };

    /** 文件选择器请求码：宿主 Activity 用它把结果路由回 onFileChooserResult。 */
    public static final int REQUEST_CODE_FILE_CHOOSER = 0x4643;
    /** WebView 的未决文件选择回调：同一时刻只能有一个，旧的必须收到 null 否则页面永久挂起。 */
    private ValueCallback<Uri[]> mFileChooserCallback = null;
    private boolean mFileChooserAllowMultiple = false;
    private int mFileChooserTabId = -1;
    private WebChromeClient.FileChooserParams mFileChooserParams = null;
    private int mFileChooserPromptId = 0;
    private int mNextFileChooserPromptId = 0;
    private File mPendingCameraOutputFile = null;
    private Uri mPendingCameraOutputUri = null;
    private final WebMediaPermissionCoordinator mMediaPermissionCoordinator;
    private BrowserDataStore mDataStore = null;
    private boolean mApplyingHotReload = false;
    private static final long TAB_SESSION_SAVE_DEBOUNCE_MS = 350L;
    private volatile boolean mSuppressTabSessionPersistence = false;
    private final Runnable mPersistTabSessionRunnable = new Runnable() {
        @Override
        public void run() {
            persistTabSessionNow();
        }
    };
    private final AcidSettings.KeyObserver<Boolean> mRestoreTabsObserver = new AcidSettings.KeyObserver<Boolean>() {
        @Override
        public void onSettingChanged(Boolean newValue) {
            if (Boolean.TRUE.equals(newValue)) {
                persistTabSessionNow();
            } else {
                mMainHandler.removeCallbacks(mPersistTabSessionRunnable);
                if (mDataStore != null) {
                    mDataStore.clearTabSession();
                }
            }
        }
    };
    /**
     * Minimum spacing between cookie flushes triggered by page loads.
     *
     * <p>{@code CookieManager.flush()} writes the whole cookie jar synchronously and is called
     * on the UI thread from {@code onPageFinished}. Flushing on every single page load stalls
     * the main thread on the storage write for no benefit, so page loads coalesce onto one
     * flush per window; {@link #flushCookies()} is also called from {@code onPause} and at
     * teardown so a process death cannot lose cookies that were never flushed.
     */
    public static final long COOKIE_FLUSH_THROTTLE_MS = 5000L;
    private long mLastCookieFlushMs = 0L;

    private void bindDataStoreSideEffects(BrowserDataStore dataStore) {
        if (dataStore == null) return;
        dataStore.observe(AcidSettings.RESTORE_TABS_ON_STARTUP, mRestoreTabsObserver);
        dataStore.setOnBookmarksMutatedListener(new Runnable() {
            @Override
            public void run() {
                pushBookmarksToActiveHomeTabs();
            }
        });
        try {
            WebView.setWebContentsDebuggingEnabled(dataStore.isWebDebuggingEnabled());
        } catch (Exception e) {
            Log.w(TAG, "Failed to set web contents debugging", e);
        }
    }

    public BrowserController(
        Context context,
        FrameLayout webViewContainer,
        AgentOverlayView overlayView,
        BrowserStateListener listener,
        BrowserDataStore dataStore,
        boolean isDarkMode
    ) {
        mContext = context;
        mWebViewContainer = webViewContainer;
        mOverlayView = overlayView;
        mListener = listener;
        mDarkMode = isDarkMode;
        mDataStore = dataStore;

        mUserscriptManager = new UserscriptManager(context);
        mUserscriptManager.setHost(new UserscriptHostBridge(this, mUserscriptManager, mMainHandler, context));
        mSkillManager = new SkillManager(context, getWorkspaceDir());
        if (mDataStore != null) {
            mDataStore.setWorkspaceDir(getWorkspaceDir());
        }
        AdBlockManager.init(context, getWorkspaceDir(), mDataStore);
        mAutomationDriver = new WebAutomationDriver(context, this);
        mDownloadCoordinator = new DownloadCoordinator(context, mDataStore);
        mMediaPermissionCoordinator = new WebMediaPermissionCoordinator(new WebMediaPermissionCoordinator.Host() {
            @Override
            public void showWebPermissionConfirm(int requestId, String originDisplay, boolean wantsCamera, boolean wantsMic) {
                if (mListener != null) {
                    mListener.onWebMediaPermissionConfirmRequested(requestId, originDisplay, wantsCamera, wantsMic);
                } else {
                    mMediaPermissionCoordinator.onUserConfirmDecision(requestId, false);
                }
            }

            @Override
            public void dismissWebPermissionConfirm(int requestId) {
                if (mListener != null) {
                    mListener.onWebMediaPermissionDialogDismissRequested(requestId);
                }
            }

            @Override
            public boolean hasAndroidPermission(String permission) {
                return mListener != null && mListener.hasRuntimePermission(permission);
            }

            @Override
            public void requestAndroidPermissions(String[] permissions, int requestCode) {
                if (mListener != null) {
                    mListener.onRuntimePermissionsRequested(permissions, requestCode);
                } else {
                    mMediaPermissionCoordinator.onRuntimePermissionsResult(requestCode, new String[0], new int[0]);
                }
            }

            @Override
            public void onBeforeGrantWebPermission(int tabId) {
                allowMediaAutoplayForTab(tabId);
            }

            @Override
            public void showUserNotice(String message) {
                if (mListener != null) {
                    mListener.onMediaPermissionNotice(message);
                }
            }

            @Override
            public void emitLog(String message) {
                BrowserController.this.emitLog(message);
            }
        });
        AcidFileProvider.purgeStaleCameraCaptureFiles(mContext, 30L * 60L * 1000L);
        bindDataStoreSideEffects(mDataStore);

        if (mOverlayView != null) {
            mOverlayView.setTabStateProvider(new AgentOverlayView.TabStateProvider() {
                @Override
                public boolean isAgentDrivingCurrentTab() {
                    return BrowserController.this.isAgentDrivingCurrentTab();
                }

                @Override
                public boolean isOverviewShowing() {
                    return BrowserController.this.isOverviewShowing();
                }
            });
        }

        initInitialTabs();
    }

    private void initInitialTabs() {
        if (mDataStore != null && mDataStore.isRestoreTabsOnStartup()) {
            TabSessionRepository.SavedTabSession session = mDataStore.loadTabSession();
            if (session != null && !session.tabs.isEmpty()) {
                List<TabSession> restoredTabs = new ArrayList<TabSession>(session.tabs.size());
                mSuppressTabSessionPersistence = true;
                try {
                    for (TabSessionRepository.SavedTabEntry entry : session.tabs) {
                        String title = !entry.title.isEmpty() ? entry.title : entry.url;
                        restoredTabs.add(allocateTab(entry.url, title, entry.isDesktopMode, true));
                    }
                    TabSession activeTarget = restoredTabs.get(session.activeIndex);
                    mIsDesktopMode = activeTarget.isDesktopMode;
                    switchToTab(activeTarget.id);
                } finally {
                    mSuppressTabSessionPersistence = false;
                }
                persistTabSessionNow();
                return;
            }
        } else if (mDataStore != null) {
            mDataStore.clearTabSession();
        }
        createNewTab(getHomeUrl(), true);
    }

    public Context getContext() {
        return mContext;
    }

    @Override
    public UserscriptManager getUserscriptManager() {
        return mUserscriptManager;
    }

    public WebAutomationDriver getAutomationDriver() {
        return mAutomationDriver;
    }

    public DownloadCoordinator getDownloadCoordinator() {
        return mDownloadCoordinator;
    }

    public File getWorkspaceDir() {
        return mUserscriptManager.getWorkspaceDir();
    }

    public AgentUploadManager getUploadManager() {
        return mUploadManager;
    }

    @Override
    public AgentOverlayView getOverlayView() {
        return mOverlayView;
    }

    @Override
    public void emitLog(final String msg) {
        Log.i(TAG, msg);
    }

    // =========================================================================
    // Tab Management
    // =========================================================================

    public TabSession createNewTab(String initialUrl, boolean switchToIt) {
        return createTabInternal(initialUrl, switchToIt, true, mIsDesktopMode);
    }

    private TabSession allocateTab(
        String initialUrl,
        String initialTitle,
        boolean desktopMode,
        boolean pendingLazyLoad
    ) {
        int tabId = mNextTabId++;
        AcidWebView wv = new AcidWebView(mContext);
        if (mDataStore != null) {
            wv.setImeMultilineComposingFixState(
                mDataStore.boolState(AcidSettings.IME_MULTILINE_COMPOSING_FIX)
            );
        }
        TabSession tab = new TabSession(tabId, wv);
        tab.isDesktopMode = desktopMode;
        if (initialUrl != null) {
            tab.url = initialUrl;
        }
        if (initialTitle != null) {
            tab.title = initialTitle;
        }
        tab.pendingLazyLoad = pendingLazyLoad;
        configureWebView(tab);

        mTabs.add(tab);
        mWebViewContainer.addView(wv, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        wv.setVisibility(android.view.View.INVISIBLE);
        return tab;
    }

    private TabSession createTabInternal(
        String initialUrl,
        boolean switchToIt,
        boolean loadInitialPage,
        boolean initialDesktopMode
    ) {
        final TabSession tab = allocateTab(!loadInitialPage ? "about:blank" : "", null, initialDesktopMode, false);
        final int tabId = tab.id;

        if (switchToIt || mActiveTab == null) {
            switchToTab(tabId);
        } else {
            syncAllTabWebViewPolicies();
        }

        if (loadInitialPage) {
            String targetUrl = (initialUrl != null && !initialUrl.trim().isEmpty())
                ? normalizeUrl(initialUrl)
                : getHomeUrl();
            loadUrlWithTab(tab, targetUrl);
        }

        if (mListener != null) {
            mListener.onTabsChanged(mTabs.size(), mActiveTab != null ? mActiveTab.id : -1);
        }
        schedulePersistTabSession();
        return tab;
    }

    private void ensureTabLoaded(TabSession tab) {
        if (tab == null || !tab.pendingLazyLoad || tab.webView == null) return;
        tab.pendingLazyLoad = false;
        String targetUrl = (tab.url != null && !tab.url.isEmpty()) ? tab.url : getHomeUrl();
        tab.url = targetUrl;
        if (tab.title == null || tab.title.isEmpty()) {
            tab.title = targetUrl;
        }
        tab.webView.loadUrl(targetUrl);
    }

    public void suppressTabSessionPersistence() {
        mSuppressTabSessionPersistence = true;
        mMainHandler.removeCallbacks(mPersistTabSessionRunnable);
    }

    private void schedulePersistTabSession() {
        if (mSuppressTabSessionPersistence || mIncognitoMode || mDataStore == null || !mDataStore.isRestoreTabsOnStartup()) {
            return;
        }
        mMainHandler.removeCallbacks(mPersistTabSessionRunnable);
        mMainHandler.postDelayed(mPersistTabSessionRunnable, TAB_SESSION_SAVE_DEBOUNCE_MS);
    }

    public void flushTabSessionNow() {
        mMainHandler.removeCallbacks(mPersistTabSessionRunnable);
        persistTabSessionNow();
    }

    private void persistTabSessionNow() {
        if (mSuppressTabSessionPersistence || mIncognitoMode || mDataStore == null || !mDataStore.isRestoreTabsOnStartup()) {
            return;
        }
        List<TabSession> snapshotTabs = new ArrayList<TabSession>(mTabs);
        if (snapshotTabs.isEmpty()) {
            return;
        }
        TabSession active = mActiveTab;
        int activeId = active != null ? active.id : -1;
        int activeIndex = 0;
        List<TabSessionRepository.SavedTabEntry> entries =
            new ArrayList<TabSessionRepository.SavedTabEntry>(snapshotTabs.size());
        for (int i = 0; i < snapshotTabs.size(); i++) {
            TabSession t = snapshotTabs.get(i);
            if (t == null) continue;
            if (t.id == activeId) {
                activeIndex = entries.size();
            }
            entries.add(new TabSessionRepository.SavedTabEntry(t.url, t.title, t.isDesktopMode));
        }
        mDataStore.saveTabSession(entries, activeIndex);
    }

    public void captureActiveTabSnapshot() {
        if (mActiveTab == null || mActiveTab.webView == null) return;
        try {
            WebView wv = mActiveTab.webView;
            int w = wv.getWidth();
            int h = wv.getHeight();
            if (w > 0 && h > 0) {
                float density = mContext.getResources().getDisplayMetrics().density;
                int thumbW = Math.round(180 * density);
                int thumbH = Math.round(240 * density);
                Bitmap thumb = Bitmap.createBitmap(thumbW, thumbH, Bitmap.Config.RGB_565);
                Canvas canvas = new Canvas(thumb);
                float scale = Math.max((float) thumbW / w, (float) thumbH / h);
                canvas.scale(scale, scale);
                canvas.translate(-wv.getScrollX(), -wv.getScrollY());
                wv.draw(canvas);
                mActiveTab.snapshot = thumb;
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to capture tab thumbnail", e);
        }
    }

    public boolean switchToTab(int tabId) {
        if (mActiveTab != null && mActiveTab.id == tabId) {
            boolean wasPending = mActiveTab.pendingLazyLoad;
            ensureTabLoaded(mActiveTab);
            if (wasPending) {
                schedulePersistTabSession();
            }
            return true;
        }
        TabSession target = null;
        for (TabSession t : mTabs) {
            if (t.id == tabId) {
                target = t;
                break;
            }
        }
        if (target == null) return false;

        if (isCustomViewShowing()) {
            hideCustomView();
        }
        if (mActiveTab != null && mActiveTab.id != tabId) {
            mMediaPermissionCoordinator.cancelForTab(mActiveTab.id, "tab-switched");
            if (mFileChooserTabId == mActiveTab.id && mFileChooserPromptId > 0) {
                cancelPendingFileChooser("tab-switched");
            }
        }

        captureActiveTabSnapshot();

        try {
            target.webView.onResume();
        } catch (Throwable ignored) {}
        target.webView.bringToFront();
        mActiveTab = target;
        syncAllTabWebViewPolicies();
        ensureTabLoaded(target);

        mTabHistory.remove(Integer.valueOf(tabId));
        mTabHistory.add(tabId);

        if (mOverlayView != null) {
            // mOverlayView sits permanently right above mWebViewContainer and below Tier-0
            // overlays (TabsOverviewView, AgentFloatingView) in mCenterFrame; never bringToFront()
            // here or tab switches will hoist the lock overlay on top of the open Agent drawer.
            mOverlayView.postInvalidateOnAnimation();
        }

        if (mListener != null) {
            mListener.onTabsChanged(mTabs.size(), mActiveTab.id);
            mListener.onUrlChanged(mActiveTab.url, mActiveTab.title);
            mListener.onProgressChanged(mActiveTab.progress, mActiveTab.isLoading);
        }
        schedulePersistTabSession();
        return true;
    }

    public enum BackNavigationResult {
        HANDLED,
        SWITCHED_AWAY_FROM_AGENT_TAB,
        EXIT_APP
    }

    /**
     * Returns true only when {@code tab} has at least one real non-home page before the current
     * history entry. Leading homepage/blank stack entries never count as navigable Back history.
     */
    public boolean canTabGoBack(TabSession tab) {
        if (tab == null || tab.webView == null || !tab.webView.canGoBack()) {
            return false;
        }
        try {
            WebBackForwardList list = tab.webView.copyBackForwardList();
            if (list == null) {
                return true;
            }
            int limit = Math.min(list.getCurrentIndex(), list.getSize());
            if (limit <= 0) {
                return false;
            }
            List<String> backUrls = new ArrayList<String>(limit);
            for (int i = 0; i < limit; i++) {
                WebHistoryItem item = list.getItemAtIndex(i);
                backUrls.add(item != null ? item.getUrl() : null);
            }
            return TabBackNavigationPolicy.hasRealBackHistory(backUrls, getHomeUrl());
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * Resolves and executes system Back navigation for the active tab: WebView history first,
     * otherwise switching away from an agent-driven tab when siblings exist, exiting on the last
     * home/agent-driven tab, or closing the tab (which recreates a fresh home tab on the last tab).
     */
    public BackNavigationResult handleActiveTabBackNavigation() {
        TabSession tab = mActiveTab;
        boolean canWebViewGoBack = canTabGoBack(tab);
        TabBackNavigationPolicy.Decision decision = TabBackNavigationPolicy.resolve(
            tab != null,
            canWebViewGoBack,
            mTabs.size(),
            tab != null && isHomeUrl(tab.url),
            tab != null && isTabDrivenByAgent(tab.id)
        );
        switch (decision) {
            case WEBVIEW_GO_BACK:
                tab.webView.goBack();
                return BackNavigationResult.HANDLED;
            case SWITCH_FROM_AGENT_TAB:
                return switchToPreviousTab(tab.id)
                    ? BackNavigationResult.SWITCHED_AWAY_FROM_AGENT_TAB
                    : BackNavigationResult.EXIT_APP;
            case CLOSE_TAB:
                closeTab(tab.id);
                return BackNavigationResult.HANDLED;
            case EXIT_APP:
            default:
                return BackNavigationResult.EXIT_APP;
        }
    }

    /**
     * Switches away from {@code currentTabId} to the most recently visited remaining tab
     * without closing {@code currentTabId}.
     */
    public boolean switchToPreviousTab(int currentTabId) {
        int targetTabId = -1;
        for (int i = mTabHistory.size() - 1; i >= 0; i--) {
            int id = mTabHistory.get(i);
            if (id == currentTabId) continue;
            for (TabSession t : mTabs) {
                if (t.id == id) {
                    targetTabId = id;
                    break;
                }
            }
            if (targetTabId != -1) break;
        }
        if (targetTabId == -1) {
            for (int i = mTabs.size() - 1; i >= 0; i--) {
                TabSession t = mTabs.get(i);
                if (t.id != currentTabId) {
                    targetTabId = t.id;
                    break;
                }
            }
        }
        if (targetTabId == -1) return false;
        mTabHistory.remove(Integer.valueOf(currentTabId));
        return switchToTab(targetTabId);
    }

    private void destroyTab(TabSession tab) {
        if (tab == null) return;
        mTabs.remove(tab);
        mTabHistory.remove(Integer.valueOf(tab.id));
        tab.trustedHomepageCommitted = false;
        if (tab.homepageBridge != null) {
            tab.homepageBridge.bumpNavGeneration();
            tab.homepageBridge.setTrustedHomepageActive(false);
        }
        tab.snapshot = null;
        if (tab.webView != null) {
            try {
                if (mWebViewContainer != null) {
                    mWebViewContainer.removeView(tab.webView);
                }
                tab.webView.stopLoading();
                tab.webView.removeAllViews();
                tab.webView.destroy();
            } catch (Exception ignored) {}
        }
    }

    public boolean closeTab(int tabId) {
        TabSession toRemove = null;
        int removeIndex = -1;
        for (int i = 0; i < mTabs.size(); i++) {
            if (mTabs.get(i).id == tabId) {
                toRemove = mTabs.get(i);
                removeIndex = i;
                break;
            }
        }
        if (toRemove == null) return false;

        if (mFileChooserTabId == tabId) {
            cancelPendingFileChooser("tab-closed");
        }
        mMediaPermissionCoordinator.cancelForTab(tabId, "tab-closed");
        mUploadManager.cancelForTab(tabId, "tab-closed");
        mAutomationDriver.onTabClosed(tabId);
        if (mAgentBoundTabId == tabId) {
            // The agent's target is gone when actively driving. Mark it lost rather than merely unbinding:
            // without the flag, getTargetTab() would fall back to mActiveTab and the agent would silently
            // start driving whatever page the user switched to. In human mode, unbind without locking out.
            mAgentBoundTabId = -1;
            mAgentTargetLost = (getControlMode() != AgentOverlayView.MODE_HUMAN);
        }

        boolean wasActive = mActiveTab != null && mActiveTab.id == tabId;
        if (isCustomViewShowing() && (wasActive || mTabs.size() <= 1)) {
            hideCustomView();
        }
        if (wasActive) {
            // The WebView is about to be destroyed: never snapshot / switch away from it.
            mActiveTab = null;
        }

        destroyTab(toRemove);

        if (mTabs.isEmpty()) {
            // Fallback: the browser must always own one tab. Closing the last tab destroys it completely
            // (history included) and a brand-new Home tab takes over, so Back can never return to the old page.
            createNewTab(getHomeUrl(), true);
            return true;
        }

        if (wasActive) {
            int targetTabId = -1;
            for (int i = mTabHistory.size() - 1; i >= 0; i--) {
                int id = mTabHistory.get(i);
                for (TabSession t : mTabs) {
                    if (t.id == id) {
                        targetTabId = id;
                        break;
                    }
                }
                if (targetTabId != -1) {
                    break;
                }
            }
            if (targetTabId != -1) {
                switchToTab(targetTabId);
            } else {
                int newActiveIndex = Math.max(0, Math.min(removeIndex - 1, mTabs.size() - 1));
                switchToTab(mTabs.get(newActiveIndex).id);
            }
        } else {
            if (mListener != null) {
                mListener.onTabsChanged(mTabs.size(), mActiveTab != null ? mActiveTab.id : -1);
            }
            schedulePersistTabSession();
        }
        return true;
    }

    public void closeOtherTabs(int keepTabId) {
        if (mFileChooserTabId > 0 && mFileChooserTabId != keepTabId && !isTabDrivenByAgent(mFileChooserTabId)) {
            cancelPendingFileChooser("tab-closed");
        }
        if (mAgentBoundTabId > 0 && mAgentBoundTabId != keepTabId && !isTabDrivenByAgent(mAgentBoundTabId)) {
            mAgentBoundTabId = -1;
            mAgentTargetLost = (getControlMode() != AgentOverlayView.MODE_HUMAN);
        }
        if (isCustomViewShowing() && mActiveTab != null && mActiveTab.id != keepTabId) {
            hideCustomView();
        }
        if (mActiveTab != null && mActiveTab.id != keepTabId && !isTabDrivenByAgent(mActiveTab.id)) {
            // The active tab is about to be destroyed below: clear mActiveTab so
            // switchToTab(keepTabId) never attempts to snapshot/draw a destroyed WebView.
            mActiveTab = null;
        }
        for (int i = mTabs.size() - 1; i >= 0; i--) {
            TabSession t = mTabs.get(i);
            if (t.id != keepTabId) {
                if (isTabDrivenByAgent(t.id)) {
                    continue; // Preserve and protect the active agent-driven tab
                }
                mUploadManager.cancelForTab(t.id, "tab-closed");
                mMediaPermissionCoordinator.cancelForTab(t.id, "tab-closed");
                mAutomationDriver.onTabClosed(t.id);
                destroyTab(t);
            }
        }
        if (mTabs.isEmpty()) {
            createNewTab(getHomeUrl(), true);
            return;
        }
        if (!switchToTab(keepTabId) && mActiveTab == null && !mTabs.isEmpty()) {
            switchToTab(mTabs.get(0).id);
        }
        if (mListener != null) {
            mListener.onTabsChanged(mTabs.size(), mActiveTab != null ? mActiveTab.id : -1);
        }
        schedulePersistTabSession();
    }

    public List<TabSession> getTabs() {
        return new ArrayList<TabSession>(mTabs);
    }

    @Override
    public TabSession getActiveTab() {
        return mActiveTab;
    }

    /**
     * Binds (or unbinds with a value {@code <= 0}) the tab the agent operates on.
     *
     * <p>Any explicit bind clears {@link #mAgentTargetLost}: the caller is deliberately
     * choosing a target, so a previous "target vanished" state no longer applies. This is
     * also what lets the agent recover on its own through {@code browser(action='tabs',
     * tab_action='switch'|'new')} after the user closed the tab it was driving.
     */
    public void setAgentBoundTabId(final int tabId) {
        boolean changed = (mAgentBoundTabId != tabId) || mAgentTargetLost;
        mAgentBoundTabId = tabId;
        mAgentTargetLost = false;
        if (tabId > 0) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                ensureTabLoaded(getTabById(tabId));
            } else {
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        ensureTabLoaded(getTabById(tabId));
                    }
                });
            }
        }
        syncAllTabWebViewPolicies();
        if (mOverlayView != null) {
            mOverlayView.postInvalidateOnAnimation();
        }
        if (changed && mListener != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                mListener.onModeChanged(isDesktopMode(), getControlMode(), mSomEnabled);
            } else {
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mListener != null) {
                            mListener.onModeChanged(isDesktopMode(), getControlMode(), mSomEnabled);
                        }
                    }
                });
            }
        }
    }

    public void setHumanUiInputFocused(boolean focused) {
        if (mHumanUiInputFocused == focused) return;
        mHumanUiInputFocused = focused;
        syncAllTabWebViewPolicies();
    }

    private TabSession findTabByWebView(WebView view) {
        if (view == null) return null;
        for (TabSession t : mTabs) {
            if (t.webView == view) return t;
        }
        return null;
    }

    private void syncAllTabWebViewPolicies() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    applyAllTabWebViewPoliciesOnMain();
                }
            });
            return;
        }
        applyAllTabWebViewPoliciesOnMain();
    }

    private void applyAllTabWebViewPoliciesOnMain() {
        int activeId = (mActiveTab != null) ? mActiveTab.id : -1;
        int controlMode = (mOverlayView != null) ? mOverlayView.getControlMode() : AgentOverlayView.MODE_HUMAN;
        for (TabSession t : mTabs) {
            if (t.webView == null) continue;
            boolean isActive = (t.id == activeId);
            // Keep inactive tabs INVISIBLE (not GONE) so background automation retains layout metrics
            t.webView.setVisibility(isActive ? android.view.View.VISIBLE : android.view.View.INVISIBLE);
            if (t.webView instanceof AcidWebView) {
                boolean isDriven = (mAgentBoundTabId > 0)
                    ? (t.id == mAgentBoundTabId)
                    : (isActive && controlMode == AgentOverlayView.MODE_AGENT);
                AcidWebView.IsolationPolicy policy = AcidWebView.resolveIsolationPolicy(
                    isActive, controlMode, isDriven, mHumanUiInputFocused
                );
                ((AcidWebView) t.webView).applyIsolationPolicy(policy);
            }
        }
    }

    public int getAgentBoundTabId() {
        return mAgentBoundTabId;
    }

    public boolean isAgentTargetLost() {
        return mAgentTargetLost;
    }

    public TabSession getTabById(int tabId) {
        for (TabSession t : mTabs) {
            if (t.id == tabId) return t;
        }
        return null;
    }

    /**
     * Evaluates whether the current tab URL/title represents a new history commit or title upgrade
     * for the active navigation (preventing duplicate writes and stale-title overwrites).
     */
    public static boolean prepareHistoryCommit(TabSession tab) {
        if (tab == null || tab.url == null || tab.url.isEmpty() || isLocalHomeUrl(tab.url)) {
            return false;
        }
        String url = tab.url;
        String lowerUrl = url.toLowerCase(java.util.Locale.ROOT);
        if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://") && !lowerUrl.startsWith("file://")) {
            return false;
        }
        String effectiveTitle = (tab.title != null && !tab.title.isEmpty()) ? tab.title : url;
        if (url.equals(tab.lastHistoryUrl) && effectiveTitle.equals(tab.lastHistoryTitle)) {
            return false;
        }
        if (url.equals(tab.lastHistoryUrl) && effectiveTitle.equals(url)) {
            return false;
        }
        tab.lastHistoryUrl = url;
        tab.lastHistoryTitle = effectiveTitle;
        return true;
    }

    private void commitHistoryVisit(TabSession tab) {
        if (tab == null || mListener == null || isHomeUrl(tab.url)) {
            return;
        }
        if (prepareHistoryCommit(tab)) {
            mListener.onVisitHistoryUpdated(tab.url, tab.lastHistoryTitle);
        }
    }

    /**
     * Resolves which tab a tool call should act on.
     *
     * <p>Three states, matching {@link #resolveAgentTargetState}:
     * <ul>
     *   <li>no binding ({@code boundTabId <= 0}, not lost) — human browsing, fall back to the
     *       active tab;</li>
     *   <li>bound to a live tab — use it;</li>
     *   <li>binding exists but no longer resolves (tab closed, or bound to an id that never
     *       existed) — return {@code null} so tools answer {@code NO_TARGET_TAB} instead of
     *       silently hijacking whatever the user is looking at.</li>
     * </ul>
     */
    public void setWindowPixelCopyCapturer(WindowPixelCopyCapturer capturer) {
        mWindowPixelCopyCapturer = capturer;
    }

    @Override
    public void captureHardwareViewportBitmapOnUiThread(
        TabSession targetTab,
        boolean calledOnMainLooper,
        WindowPixelCopyCapturer.BitmapCaptureCallback callback
    ) {
        if (callback == null) return;
        WindowPixelCopyCapturer capturer = mWindowPixelCopyCapturer;
        if (capturer == null || targetTab == null || targetTab.webView == null
            || findTabByWebView(targetTab.webView) != targetTab) {
            callback.onCaptureComplete(null, null);
            return;
        }
        boolean isForegroundTab = (mActiveTab != null && mActiveTab.id == targetTab.id);
        capturer.captureViewportOnUiThread(
            targetTab.webView,
            isForegroundTab,
            isCustomViewShowing(),
            calledOnMainLooper,
            callback
        );
    }

    @Override
    public TabSession getTargetTab() {
        TabSession bound = mAgentBoundTabId > 0 ? getTabById(mAgentBoundTabId) : null;
        boolean boundUsable = bound != null && bound.webView != null;
        switch (resolveAgentTargetState(mAgentBoundTabId, mAgentTargetLost, boundUsable)) {
            case TARGET_BOUND_TAB:
                return bound;
            case TARGET_LOST:
                return null;
            default:
                return mActiveTab;
        }
    }

    /** Target-state codes returned by {@link #resolveAgentTargetState}. */
    public static final int TARGET_ACTIVE_TAB = 0;
    public static final int TARGET_BOUND_TAB = 1;
    public static final int TARGET_LOST = 2;

    /**
     * Pure decision function behind {@link #getTargetTab()}, extracted so the three-state
     * contract can be unit-tested on the host JVM (a real {@link BrowserController} needs a
     * WebView and cannot be constructed there).
     *
     * @param boundTabId     current {@code mAgentBoundTabId}
     * @param targetLost     current {@code mAgentTargetLost}
     * @param boundTabExists whether a live tab with that id is present right now
     */
    public static int resolveAgentTargetState(int boundTabId, boolean targetLost, boolean boundTabExists) {
        if (targetLost) return TARGET_LOST;
        if (boundTabId > 0) return boundTabExists ? TARGET_BOUND_TAB : TARGET_LOST;
        return TARGET_ACTIVE_TAB;
    }

    /**
     * Decision plan for agent-initiated {@code tabs(new|switch)} actions:
     * {@code activateForeground} controls whether the UI switches foreground focus,
     * and {@code bindToTarget} controls whether the agent binding moves to the target tab
     * (clearing any prior {@code mAgentTargetLost} state).
     */
    public static final class AgentTabActionPlan {
        public final boolean activateForeground;
        public final boolean bindToTarget;

        public AgentTabActionPlan(boolean activateForeground, boolean bindToTarget) {
            this.activateForeground = activateForeground;
            this.bindToTarget = bindToTarget;
        }
    }

    /**
     * Pure decision function for {@link #openTabForAgent(String)} and {@link #switchTabForAgent(int)}.
     * - Bound & watching foreground tab: activate foreground + rebind.
     * - Bound in background while user views another tab: keep user's foreground tab + rebind in background.
     * - Bound tab lost ({@code targetLost == true}): activate foreground + rebind (clears lost state and restores lock overlay).
     * - Unbound human/MCP mode ({@code boundTabId <= 0 && !targetLost}): activate foreground, do not bind.
     */
    public static AgentTabActionPlan planAgentTabAction(int boundTabId, boolean targetLost, int activeTabId) {
        boolean hasBoundTab = boundTabId > 0;
        boolean isWatching = hasBoundTab && activeTabId > 0 && activeTabId == boundTabId;
        boolean activateForeground = !hasBoundTab || isWatching;
        boolean bindToTarget = hasBoundTab || targetLost;
        return new AgentTabActionPlan(activateForeground, bindToTarget);
    }

    /**
     * Opens a tab on behalf of the agent, preserving user foreground focus when the agent
     * was driving in the background and restoring binding if the previous target was lost.
     */
    public TabSession openTabForAgent(String url) {
        int activeId = (mActiveTab != null) ? mActiveTab.id : -1;
        AgentTabActionPlan plan = planAgentTabAction(mAgentBoundTabId, mAgentTargetLost, activeId);
        TabSession created = createNewTab(url, plan.activateForeground);
        if (created != null && plan.bindToTarget) {
            setAgentBoundTabId(created.id);
        }
        return created;
    }

    /**
     * Switches the agent target (and foreground view when watching or unbound/lost) to {@code tabId},
     * clearing any {@code mAgentTargetLost} state when rebinding.
     */
    public boolean switchTabForAgent(int tabId) {
        int activeId = (mActiveTab != null) ? mActiveTab.id : -1;
        AgentTabActionPlan plan = planAgentTabAction(mAgentBoundTabId, mAgentTargetLost, activeId);
        if (plan.activateForeground) {
            if (!switchToTab(tabId)) {
                return false;
            }
            if (plan.bindToTarget) {
                setAgentBoundTabId(tabId);
            }
            return true;
        }
        if (getTabById(tabId) == null) {
            return false;
        }
        if (plan.bindToTarget) {
            setAgentBoundTabId(tabId);
        }
        return true;
    }

    public void setOverviewShowing(boolean showing) {
        mOverviewShowing = showing;
        if (mOverlayView != null) {
            mOverlayView.postInvalidateOnAnimation();
        }
    }

    public boolean isOverviewShowing() {
        return mOverviewShowing;
    }

    public boolean isTabDrivenByAgent(int tabId) {
        int mode = getControlMode();
        return (mAgentBoundTabId > 0 && mAgentBoundTabId == tabId)
            && (mode == AgentOverlayView.MODE_AGENT || mode == AgentOverlayView.MODE_TAKEOVER_REQUESTED);
    }

    private boolean isSourceTabActivelyDrivenByAgent(int tabId) {
        if (getControlMode() != AgentOverlayView.MODE_AGENT) {
            return false;
        }
        if (mAgentBoundTabId > 0) {
            return isTabDrivenByAgent(tabId);
        }
        return mActiveTab != null && mActiveTab.id == tabId;
    }

    public boolean isAgentDrivingCurrentTab() {
        if (mOverviewShowing) return false;
        // A lost target means the agent has nothing to drive: report false so the overlay stops
        // showing the "AI is driving this page" lock on a page the agent can no longer touch.
        if (mAgentTargetLost) return false;
        if (mAgentBoundTabId <= 0) return true;
        return mActiveTab != null && mActiveTab.id == mAgentBoundTabId;
    }

    /**
     * Returns true when browser Chrome navigation/menu controls on the active visible tab
     * must be locked against human interference (unaffected by tabs overview visibility).
     */
    public boolean isAgentControllingVisibleTab() {
        int activeId = (mActiveTab != null) ? mActiveTab.id : -1;
        return AgentLockChromeOverlay.isChromeLocked(
            getControlMode(), mAgentTargetLost, mAgentBoundTabId, activeId
        );
    }

    @Override
    public boolean isTargetTabActive() {
        return isAgentDrivingCurrentTab();
    }

    // =========================================================================
    // WebView Configuration & Callbacks
    // =========================================================================

    private void configureWebView(final TabSession tab) {
        final WebView wv = tab.webView;
        wv.setBackgroundColor(AcidTheme.bg(mDarkMode));
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(true);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(!mIncognitoMode);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        cm.setAcceptThirdPartyCookies(wv, !mIncognitoMode);

        applyIdentityToSettings(wv, tab.isDesktopMode);
        applyDarkModeToSettings(wv, mDarkMode);
        applyIncognitoToSettings(wv, mIncognitoMode);
        int textZoom = mDataStore != null ? mDataStore.getWebTextZoom() : AcidSettings.WEB_TEXT_ZOOM_DEFAULT;
        applyTextZoomToSettings(wv, textZoom);
        boolean blockImages = mDataStore != null && mDataStore.isBlockImagesEnabled();
        s.setLoadsImagesAutomatically(!blockImages);
        s.setBlockNetworkImage(blockImages);
        // Attach Userscript Native Bridge for GM_* API support
        if (mUserscriptManager != null) {
            mUserscriptManager.attachToWebView(wv);
        }
        // Attach Privileged Homepage Bridge (only activated once navigation commits to a trusted homepage)
        HomepageBridge homeBridge = new HomepageBridge(mMainHandler, mHomepageHost);
        homeBridge.attachWebView(wv);
        tab.trustedHomepageCommitted = false;
        homeBridge.setTrustedHomepageActive(false);
        tab.homepageBridge = homeBridge;
        wv.addJavascriptInterface(homeBridge, HomepageBridge.JS_INTERFACE_NAME);

        // Track touch coordinates for floating element context menu (PopupWindow)
        final float[] lastTouch = new float[2];
        wv.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                    lastTouch[0] = event.getRawX();
                    lastTouch[1] = event.getRawY();
                }
                return false;
            }
        });

        // Long-click context menu near touch point without emojis (links, images)
        wv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(final View v) {
                final WebView.HitTestResult result = wv.getHitTestResult();
                if (result == null) return false;
                int type = result.getType();
                if (type == WebView.HitTestResult.UNKNOWN_TYPE || type == WebView.HitTestResult.EDIT_TEXT_TYPE) {
                    return false;
                }

                final int touchX = Math.round(lastTouch[0]);
                final int touchY = Math.round(lastTouch[1]);
                final String extra = result.getExtra();

                if (type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                    Message msg = mMainHandler.obtainMessage(
                        MSG_LONG_PRESS_IMAGE_ANCHOR,
                        new LongPressAnchorRequest(tab, v, touchX, touchY, extra)
                    );
                    wv.requestFocusNodeHref(msg);
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    return true;
                }

                String linkUrl = null;
                String imageUrl = null;

                if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
                    linkUrl = extra;
                } else if (type == WebView.HitTestResult.IMAGE_TYPE) {
                    imageUrl = extra;
                } else if (type == WebView.HitTestResult.PHONE_TYPE || type == WebView.HitTestResult.EMAIL_TYPE) {
                    linkUrl = extra;
                } else {
                    return false;
                }

                if (!v.isAttachedToWindow()) {
                    return false;
                }
                ElementContextMenu.show(mContext, BrowserController.this, v, touchX, touchY, linkUrl, imageUrl, mDarkMode);
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
        });

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    Uri u = request.getUrl();
                    if ("acid-favicon.local".equalsIgnoreCase(u.getHost())) {
                        boolean refererTrusted = false;
                        if (request.isForMainFrame()) {
                            return FaviconManager.buildEmpty404Response();
                        }
                        Map<String, String> reqHeaders = request.getRequestHeaders();
                        if (!isAllowedLocalHomeRequestHeaders(reqHeaders)) {
                            return FaviconManager.buildEmpty404Response();
                        }
                        if (reqHeaders != null) {
                            for (Map.Entry<String, String> e : reqHeaders.entrySet()) {
                                if ("referer".equalsIgnoreCase(e.getKey())
                                        && isTrustedLocalHomepageFileUrl(e.getValue(), getWorkspaceDir())) {
                                    refererTrusted = true;
                                    break;
                                }
                            }
                        }
                        if (!refererTrusted && !(tab.trustedHomepageCommitted
                                && isTrustedLocalHomepageFileUrl(tab.url, getWorkspaceDir()))) {
                            return FaviconManager.buildEmpty404Response();
                        }
                        return interceptFaviconRequest(u);
                    }
                    WebResourceResponse resp = AdBlockManager.getInstance(mContext).shouldIntercept(u);
                    if (resp != null) {
                        return resp;
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (Build.VERSION.SDK_INT >= 24 && request != null && request.getUrl() != null) {
                    if (!request.isForMainFrame()) {
                        return false;
                    }
                    String u = request.getUrl().toString();
                    if (isUserscriptUrl(u)) {
                        String guessName = DownloadCoordinator.smartGuessFileName(u, null, "application/javascript");
                        if (mListener != null) {
                            mListener.onUserscriptInstallRequested(u, guessName);
                        }
                        return true;
                    }
                    String viewUrl = (view != null) ? view.getUrl() : null;
                    boolean fromTrustedHome = (viewUrl != null && !viewUrl.isEmpty())
                        ? isTrustedLocalHomepageFileUrl(viewUrl, getWorkspaceDir())
                        : (tab.trustedHomepageCommitted && isTrustedLocalHomepageFileUrl(tab.url, getWorkspaceDir()));
                    if ((u.startsWith("http://") || u.startsWith("https://")) && fromTrustedHome) {
                        final String targetUrl = u;
                        mMainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (tab != null && getTabById(tab.id) == tab && tab.webView != null) {
                                    loadUrlWithTab(tab, targetUrl);
                                }
                            }
                        });
                        return true;
                    }
                    return handleUrlIntercept(tab, u);
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                tab.isLoading = true;
                tab.homepageThemeManaged = false;
                boolean isTrustedHome = isTrustedLocalHomepageFileUrl(url, getWorkspaceDir());
                tab.trustedHomepageCommitted = isTrustedHome;
                if (tab.homepageBridge != null) {
                    tab.homepageBridge.bumpNavGeneration();
                    tab.homepageBridge.setTrustedHomepageActive(isTrustedHome);
                }
                applyDarkModeToTab(tab);
                if (isTrustedHome && view != null) {
                    view.evaluateJavascript(
                        HomepageBridge.buildClientShimJs(mDarkMode, getThemeModeCode(), AcidLocale.isEn() ? "en" : "zh"),
                        null
                    );
                }
                mAutomationDriver.onTabNavigated(tab.id);
                mAutomationDriver.installInteractionProbe(view, url);
                String prevUrl = tab.url;
                tab.url = url;
                if (url != null && !url.equals(prevUrl)) {
                    tab.title = url;
                }
                tab.lastHistoryUrl = "";
                tab.lastHistoryTitle = "";
                tab.desktopViewportAppliedForNav = false;
                try {
                    view.getSettings().setMediaPlaybackRequiresUserGesture(true);
                } catch (Throwable ignored) {}
                if (mFileChooserTabId == tab.id) {
                    cancelPendingFileChooser("navigated");
                }
                mMediaPermissionCoordinator.cancelForTab(tab.id, "navigated");
                mUploadManager.cancelForTab(tab.id, "navigated");
                // Rotate per-navigation userscript tokens/keys and install the phase bootstrap.
                mUserscriptManager.onPageStarted(view, url);
                AdBlockManager.getInstance(mContext).injectElementHidingCss(view, url);
                if (mDataStore != null && mDataStore.isDoNotTrackEnabled()) {
                    view.evaluateJavascript("try{Object.defineProperty(navigator,'doNotTrack',{get:function(){return'1';},configurable:true,enumerable:true});}catch(e){}", null);
                }
                if (tab.isDesktopMode && DesktopViewportManager.isEligibleUrl(url)) {
                    DesktopViewportManager.applyDesktopViewport(view, true);
                }
                if (mActiveTab != null && mActiveTab.id == tab.id && mListener != null) {
                    mListener.onUrlChanged(url, tab.title);
                    mListener.onProgressChanged(0, true);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                tab.isLoading = false;
                tab.url = url;
                // Userscript phases are driven by the page bootstrap now; onPageFinished is
                // only a safety net for pages whose bootstrap never fired (e.g. JS disabled).
                mUserscriptManager.injectBootstrap(view, url);
                AdBlockManager.getInstance(mContext).injectElementHidingCss(view, url);
                if (tab.isDesktopMode && DesktopViewportManager.isEligibleUrl(url)) {
                    DesktopViewportManager.applyDesktopViewport(view, true);
                }

                if (!mIncognitoMode) {
                    flushCookies();
                }

                if (mDarkMode) {
                    injectDarkModeCss(view);
                }

                boolean isTrustedHome = isTrustedLocalHomepageFileUrl(url, getWorkspaceDir());
                tab.trustedHomepageCommitted = isTrustedHome;
                if (tab.homepageBridge != null) {
                    tab.homepageBridge.setTrustedHomepageActive(isTrustedHome);
                }
                if (isTrustedHome) {
                    if (view != null) {
                        view.evaluateJavascript(
                            HomepageBridge.buildClientShimJs(mDarkMode, getThemeModeCode(), AcidLocale.isEn() ? "en" : "zh"),
                            null
                        );
                    }
                    pushBookmarksToActiveHomeTabs();
                }

                commitHistoryVisit(tab);
                schedulePersistTabSession();
                if (mActiveTab != null && mActiveTab.id == tab.id && mListener != null) {
                    mListener.onUrlChanged(url, tab.title);
                    mListener.onProgressChanged(100, false);
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                String mainUrl = (view != null && view.getUrl() != null && !view.getUrl().isEmpty())
                    ? view.getUrl()
                    : url;
                if (mainUrl != null && !mainUrl.isEmpty() && !mainUrl.equals(tab.url)) {
                    tab.url = mainUrl;
                    boolean isTrustedMain = isTrustedLocalHomepageFileUrl(mainUrl, getWorkspaceDir());
                    tab.trustedHomepageCommitted = isTrustedMain;
                    if (tab.homepageBridge != null) {
                        tab.homepageBridge.setTrustedHomepageActive(isTrustedMain);
                    }
                    commitHistoryVisit(tab);
                    schedulePersistTabSession();
                    if (mActiveTab != null && mActiveTab.id == tab.id && mListener != null) {
                        mListener.onUrlChanged(tab.url, tab.title);
                    }
                }
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                tab.progress = newProgress;
                tab.isLoading = (newProgress < 100);
                if (tab.isDesktopMode && !tab.desktopViewportAppliedForNav && newProgress >= 15
                        && DesktopViewportManager.isEligibleUrl(view.getUrl())) {
                    tab.desktopViewportAppliedForNav = true;
                    DesktopViewportManager.applyDesktopViewport(view, true);
                }
                if (mActiveTab != null && mActiveTab.id == tab.id && mListener != null) {
                    mListener.onProgressChanged(newProgress, tab.isLoading);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                tab.title = (title != null && !title.isEmpty()) ? title : tab.url;
                commitHistoryVisit(tab);
                schedulePersistTabSession();
                if (mActiveTab != null && mActiveTab.id == tab.id && mListener != null) {
                    mListener.onUrlChanged(tab.url, tab.title);
                }
            }

            @Override
            public void onReceivedIcon(WebView view, Bitmap icon) {
                super.onReceivedIcon(view, icon);
                if (icon != null && view != null && view.getUrl() != null && !mIncognitoMode) {
                    FaviconManager.getInstance(mContext).cacheVisitedFavicon(view.getUrl(), icon);
                }
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, final JsResult result) {
                emitLog("[JS_ALERT] " + message);
                if (isSourceTabActivelyDrivenByAgent(tab.id)) {
                    result.confirm();
                    return true;
                }
                showHumanJsAlert(url, message, result);
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, final JsResult result) {
                if (isSourceTabActivelyDrivenByAgent(tab.id)) {
                    emitLog("[JS_CONFIRM] " + message + " -> AUTO_CONFIRM");
                    result.confirm();
                    return true;
                }
                emitLog("[JS_CONFIRM] " + message);
                showHumanJsConfirm(url, message, result);
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, final JsPromptResult result) {
                if (isSourceTabActivelyDrivenByAgent(tab.id)) {
                    emitLog("[JS_PROMPT] " + message + " -> CONFIRM(" + defaultValue + ")");
                    result.confirm(defaultValue != null ? defaultValue : "");
                    return true;
                }
                emitLog("[JS_PROMPT] " + message);
                showHumanJsPrompt(url, message, defaultValue, result);
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) return false;
                // Checked before allocating anything: refusing after createTabInternal() would
                // already have built the WebView we are trying to avoid.
                if (!canOpenScriptedTab(mTabs.size())) {
                    Log.w(TAG, "Refused window.open(): tab limit " + MAX_TABS + " reached");
                    return false;
                }
                try {
                    WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                    TabSession sourceTab = findTabByWebView(view);
                    boolean switchToNew = AcidWebView.shouldSwitchToNewWindow(
                        sourceTab == null || sourceTab == mActiveTab
                    );
                    boolean transferBinding = AcidWebView.shouldTransferAgentBindingToNewWindow(
                        sourceTab != null && sourceTab.id == mAgentBoundTabId,
                        getControlMode(),
                        mAgentBoundTabId,
                        sourceTab == mActiveTab
                    );
                    boolean initialDesktop = sourceTab != null ? sourceTab.isDesktopMode : mIsDesktopMode;
                    TabSession newTab = createTabInternal(null, switchToNew, false, initialDesktop);
                    if (transferBinding) {
                        setAgentBoundTabId(newTab.id);
                    }
                    transport.setWebView(newTab.webView);
                    resultMsg.sendToTarget();
                    return true;
                } catch (Exception e) {
                    Log.w(TAG, "Failed to handle onCreateWindow", e);
                }
                return false;
            }

            @Override
            public void onCloseWindow(WebView window) {
                if (window == null) return;
                for (TabSession t : mTabs) {
                    if (t.webView == window) {
                        closeTab(t.id);
                        break;
                    }
                }
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (view == null || mCustomView != null) {
                    if (callback != null) {
                        try {
                            callback.onCustomViewHidden();
                        } catch (Exception ignored) {}
                    }
                    return;
                }
                mCustomView = view;
                mCustomViewCallback = callback;
                if (mListener != null) {
                    mListener.onShowCustomView(view, callback);
                }
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                return handleFileChooserRequest(view, filePathCallback, fileChooserParams);
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                boolean isActive = (mActiveTab != null && mActiveTab.id == tab.id);
                boolean agentDriven = isSourceTabActivelyDrivenByAgent(tab.id);
                boolean policyEnabled = (mDataStore == null || mDataStore.isSiteMediaCaptureEnabled());
                mMediaPermissionCoordinator.handleWebPermissionRequest(
                    tab.id, isActive, agentDriven, policyEnabled, request
                );
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                mMediaPermissionCoordinator.onWebPermissionRequestCanceled(request);
            }
        });

        wv.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(final String url, final String userAgent, final String contentDisposition, final String mimeType, final long contentLength) {
                requestDownload(tab.id, url, null, userAgent, contentDisposition, mimeType, contentLength);
            }
        });
    }

    /**
     * Unified download entry point: guesses clean UTF-8 filename/size/MIME, records trigger receipt
     * for Agent perception, releases anti-touch lock, and opens the DownloadConfirmSheet.
     */
    public String requestDownload(
        final String url,
        final String customFileName,
        final String userAgent,
        final String contentDisposition,
        final String mimeType,
        final long contentLength
    ) {
        return requestDownload(-1, url, customFileName, userAgent, contentDisposition, mimeType, contentLength);
    }

    private String requestDownload(
        final int sourceTabId,
        final String url,
        final String customFileName,
        final String userAgent,
        final String contentDisposition,
        final String mimeType,
        final long contentLength
    ) {
        final String fileName = (customFileName != null && !customFileName.trim().isEmpty())
            ? com.acid.browser.download.HttpProbe.decodeAndSanitizeFileName(customFileName.trim())
            : DownloadCoordinator.smartGuessFileName(url, contentDisposition, mimeType);
        final String resolvedMime = DownloadCoordinator.resolveMimeType(fileName, mimeType);
        final long resolvedLength = contentLength > 0
            ? contentLength
            : DownloadCoordinator.extractContentLengthFromUrlQuery(url);
        emitLog("[DOWNLOAD] Triggered: " + fileName + " (" + resolvedLength + " B, " + resolvedMime + ")");

        // Intercept userscript downloads directly into the script installer.
        if ((fileName != null && fileName.toLowerCase().endsWith(".user.js")) || isUserscriptUrl(url)) {
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (mListener != null) {
                        mListener.onUserscriptInstallRequested(url, fileName);
                    }
                }
            });
            return fileName + " (userscript installer)";
        }

        mTriggeredDownloads.incrementAndGet();
        final String info = fileName + " ("
            + com.acid.browser.download.DownloadItem.formatSize(resolvedLength)
            + ", " + resolvedMime + ")";
        mLastTriggeredDownloadInfo = info;

        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                boolean shouldReleaseLock = (sourceTabId > 0)
                    ? isSourceTabActivelyDrivenByAgent(sourceTabId)
                    : (getControlMode() == AgentOverlayView.MODE_AGENT
                        && (mAgentBoundTabId <= 0 || isAgentDrivingCurrentTab()));
                if (shouldReleaseLock) {
                    setControlMode(AgentOverlayView.MODE_HUMAN, "");
                }
                if (mListener != null) {
                    mListener.onDownloadRequested(url, fileName, userAgent, contentDisposition, resolvedMime, resolvedLength);
                } else {
                    mDownloadCoordinator.startDownload(url, fileName, userAgent, contentDisposition, resolvedMime, resolvedLength);
                }
            }
        });
        return info;
    }

    public static int resolveEffectiveAppLaunchPolicy(int configuredPolicy, int controlMode) {
        if (controlMode == AgentOverlayView.MODE_AGENT) {
            return AcidSettings.APP_LAUNCH_BLOCK;
        }
        if (configuredPolicy < AcidSettings.APP_LAUNCH_BLOCK || configuredPolicy > AcidSettings.APP_LAUNCH_ALLOW) {
            return AcidSettings.APP_LAUNCH_BLOCK;
        }
        return configuredPolicy;
    }

    /**
     * Decides whether a page-initiated {@code window.open()} may create a tab.
     *
     * <p>Only the total is capped — user-gesture and script-initiated popups are treated alike,
     * because {@code isUserGesture} is unreliable on WebView (form-submit-driven popups report
     * false) and rejecting on it would swallow legitimate OAuth windows. Under the cap a page can
     * still open as many tabs as it wants; past it, every further request is refused.
     *
     * <p>Extracted as a pure function so the boundary can be unit-tested without a WebView.
     *
     * @param currentTabCount number of tabs currently open
     * @return true when one more tab may be created
     */
    public static boolean canOpenScriptedTab(int currentTabCount) {
        return currentTabCount < MAX_TABS;
    }

    public int getEffectiveAppLaunchPolicy() {
        int configured = mDataStore != null ? mDataStore.getAppLaunchPolicy() : AcidSettings.APP_LAUNCH_BLOCK;
        int controlMode = mOverlayView != null ? mOverlayView.getControlMode() : AgentOverlayView.MODE_HUMAN;
        return resolveEffectiveAppLaunchPolicy(configured, controlMode);
    }

    public void recordBlockedDeepLink(String url) {
        mBlockedDeepLinks++;
        mLastBlockedDeepLink = url != null ? url : "";
        emitLog("[HIJACK_SHIELD] Blocked DeepLink -> " + url + " (Total: " + mBlockedDeepLinks + ")");
        if (mListener != null) {
            mListener.onDeepLinkBlocked(url, mBlockedDeepLinks);
        }
    }

    private void handleLongPressImageAnchorMessage(LongPressAnchorRequest req, android.os.Bundle data) {
        if (req == null || req.anchor == null || req.tab == null) return;
        if (getTabById(req.tab.id) != req.tab) return;
        if (!req.anchor.isAttachedToWindow()) return;
        String linkUrl = null;
        String imageUrl = null;
        if (data != null) {
            linkUrl = data.getString("url");
            imageUrl = data.getString("src");
        }
        if (imageUrl == null || imageUrl.isEmpty()) {
            imageUrl = req.fallbackExtra;
        }
        ElementContextMenu.show(
            mContext, BrowserController.this, req.anchor, req.touchX, req.touchY, linkUrl, imageUrl, mDarkMode
        );
    }

    private boolean handleUrlIntercept(final TabSession tab, String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("acid://")) {
            final String normalized = normalizeUrl(url);
            mMainHandler.post(new Runnable() {
                @Override
                public void run() {
                    TabSession target = tab != null ? tab : mActiveTab;
                    if (target != null && getTabById(target.id) == target && target.webView != null) {
                        loadUrlWithTab(target, normalized);
                    }
                }
            });
            return true;
        }
        // Intercept known cloud-drive direct CDN file streams before WebView sends Chrome UA (which gets HTTP 403)
        if (DownloadCoordinator.isCloudDriveDirectStreamUrl(url)) {
            requestDownload(tab != null ? tab.id : -1, url, null, null, null, null, -1);
            return true;
        }
        if (lower.startsWith("file://")) {
            File wsDir = getWorkspaceDir();
            boolean tabTrusted = (tab != null && tab.trustedHomepageCommitted
                && isTrustedLocalHomepageFileUrl(tab.url, wsDir));
            String webUrl = (tab != null && tab.webView != null) ? tab.webView.getUrl() : null;
            boolean webTrusted = (webUrl == null || webUrl.isEmpty() || isTrustedLocalHomepageFileUrl(webUrl, wsDir));
            if (!tabTrusted || !webTrusted) {
                Log.w(TAG, "Blocked file:// navigation from non-trusted page: " + url);
                return true;
            }
            return false;
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("about:") || lower.startsWith("javascript:")
                || lower.startsWith("data:") || lower.startsWith("blob:")) {
            return false;
        }

        // Parse external app Intent (supports both intent:// URI_INTENT_SCHEME and custom schemes like bilibili://, bdnetdisk://, etc.)
        Intent intent = null;
        String fallbackUrl = null;
        try {
            if (lower.startsWith("intent:")) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                if (intent != null) {
                    fallbackUrl = intent.getStringExtra("browser_fallback_url");
                }
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            if (intent != null) {
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.setComponent(null);
                intent.setSelector(null);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse external app URI: " + url, e);
        }

        int policy = getEffectiveAppLaunchPolicy();

        // Level 1: Complete Block (also enforced automatically whenever Agent mode is active)
        if (policy == AcidSettings.APP_LAUNCH_BLOCK) {
            recordBlockedDeepLink(url);
            return true;
        }

        // Check if an installed app on the device can handle this Intent
        PackageManager pm = mContext != null ? mContext.getPackageManager() : null;
        android.content.pm.ResolveInfo ri = (intent != null && pm != null) ? pm.resolveActivity(intent, 0) : null;
        if (ri == null) {
            if (fallbackUrl != null && (fallbackUrl.startsWith("http://") || fallbackUrl.startsWith("https://"))) {
                final String fb = fallbackUrl;
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        TabSession target = tab != null ? tab : mActiveTab;
                        if (target != null && getTabById(target.id) == target && target.webView != null) {
                            loadUrlWithTab(target, fb);
                        }
                    }
                });
                return true;
            }
            recordBlockedDeepLink(url);
            return true;
        }

        String appName = "";
        try {
            CharSequence label = ri.loadLabel(pm);
            if (label != null) appName = label.toString().trim();
        } catch (Exception ignored) {}
        if (appName.isEmpty()) {
            String scheme = Uri.parse(url).getScheme();
            appName = scheme != null ? scheme : "第三方应用";
        }

        // Level 3: Allow Without Blocking
        if (policy == AcidSettings.APP_LAUNCH_ALLOW) {
            try {
                mContext.startActivity(intent);
                emitLog("[HIJACK_SHIELD] Allowed launching external app (" + appName + ") -> " + url);
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch external app: " + url, e);
            }
            return true;
        }

        // Level 2: Ask Confirmation Dialog ("确定" / "取消")
        long now = System.currentTimeMillis();
        if (url.equals(mLastAskedAppLaunchUrl) && (now - mLastAskedAppLaunchTimeMs) < 1500) {
            return true;
        }
        mLastAskedAppLaunchUrl = url;
        mLastAskedAppLaunchTimeMs = now;
        if (mListener != null) {
            mListener.onAppLaunchConfirmRequested(url, appName, intent);
        } else {
            recordBlockedDeepLink(url);
        }
        return true;
    }

    private String mDefaultUserAgent = null;

    public String getDefaultUserAgent() {
        if (mDefaultUserAgent == null && mContext != null) {
            try {
                String raw = WebSettings.getDefaultUserAgent(mContext);
                if (raw != null) {
                    // Standardize to standalone Chrome: strip embedded WebView markers "; wv" and "Version/X.X"
                    raw = raw.replace("; wv", "").replaceAll("Version/\\d+\\.\\d+\\s*", "");
                }
                mDefaultUserAgent = raw;
            } catch (Exception e) {
                mDefaultUserAgent = UA_MOBILE;
            }
        }
        return mDefaultUserAgent != null ? mDefaultUserAgent : UA_MOBILE;
    }

    private void applyIdentityToSettings(WebView wv, boolean desktopMode) {
        if (wv == null) return;
        WebSettings s = wv.getSettings();
        if (desktopMode) {
            s.setUserAgentString(UA_DESKTOP);
        } else {
            // Restore genuine native WebView default UA - "do not spoof, just be yourself"
            String defaultUa = getDefaultUserAgent();
            s.setUserAgentString(defaultUa != null ? defaultUa : null);
        }
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(desktopMode);
    }

    private void applyIncognitoToSettings(WebView wv, boolean incognito) {
        if (wv == null) return;
        WebSettings s = wv.getSettings();
        s.setCacheMode(incognito ? WebSettings.LOAD_NO_CACHE : WebSettings.LOAD_DEFAULT);
        s.setSaveFormData(!incognito);
        try {
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !incognito);
        } catch (Throwable ignored) {}
    }

    /**
     * Flushes pending cookies to disk, at most once per {@link #COOKIE_FLUSH_THROTTLE_MS}.
     *
     * <p>Safe to call from the UI thread: the throttle keeps the synchronous disk write off the
     * hot page-load path, while explicit callers ({@code onPause}, teardown) can use
     * {@link #flushCookiesNow()} when the write must happen immediately.
     */
    public void flushCookies() {
        if (mIncognitoMode) return;
        long now = System.currentTimeMillis();
        if (!shouldFlushCookies(mLastCookieFlushMs, now, COOKIE_FLUSH_THROTTLE_MS)) {
            return;
        }
        mLastCookieFlushMs = now;
        try {
            CookieManager.getInstance().flush();
        } catch (Exception e) {
            Log.w(TAG, "Failed to flush cookies", e);
        }
    }

    /**
     * Pure throttle predicate behind {@link #flushCookies()}, extracted so the window logic is
     * testable on the host JVM (a real BrowserController needs a WebView).
     *
     * @param lastFlushMs    timestamp of the previous flush, or {@code 0} for "never flushed"
     * @param nowMs          current time
     * @param throttleMs     minimum spacing between flushes
     * @return true when a flush should happen now
     */
    public static boolean shouldFlushCookies(long lastFlushMs, long nowMs, long throttleMs) {
        if (lastFlushMs == 0L) return true;                 // never flushed: always allow
        if (nowMs < lastFlushMs) return true;               // clock went backwards: fail open
        return (nowMs - lastFlushMs) >= throttleMs;
    }

    /** Flushes cookies unconditionally; use when the write must not be skipped. */
    public void flushCookiesNow() {
        if (mIncognitoMode) return;
        mLastCookieFlushMs = System.currentTimeMillis();
        try {
            CookieManager.getInstance().flush();
        } catch (Exception e) {
            Log.w(TAG, "Failed to flush cookies", e);
        }
    }

    public void setIncognitoMode(boolean incognito) {
        boolean wasIncognito = mIncognitoMode;
        if (!wasIncognito && incognito) {
            // Persist any pending normal-mode cookies before disabling cookie acceptance.
            flushCookiesNow();
        }
        mIncognitoMode = incognito;
        try {
            CookieManager.getInstance().setAcceptCookie(!incognito);
        } catch (Throwable ignored) {}
        for (TabSession t : mTabs) {
            applyIncognitoToSettings(t.webView, incognito);
        }
        if (wasIncognito && !incognito) {
            // Cookie acceptance was disabled during incognito; do not call removeSessionCookies()
            // because CookieManager is process-global and would wipe normal-tab session cookies.
            clearAllCache();
        }
    }

    private void showHumanJsAlert(String url, String message, final JsResult result) {
        JsDialogHelper.showAlert(mContext, mDarkMode, url, message, result);
    }

    private void showHumanJsConfirm(String url, String message, final JsResult result) {
        JsDialogHelper.showConfirm(mContext, mDarkMode, url, message, result);
    }

    private void showHumanJsPrompt(String url, String message, String defaultValue, final JsPromptResult result) {
        JsDialogHelper.showPrompt(mContext, mDarkMode, url, message, defaultValue, result);
    }

    private TabSession findTabByHomepageBridge(HomepageBridge bridge) {
        if (bridge == null) return null;
        for (TabSession t : mTabs) {
            if (t != null && t.homepageBridge == bridge) {
                return t;
            }
        }
        return null;
    }

    private String getThemeModeCode() {
        int mode = mDataStore != null ? mDataStore.getThemeMode() : AcidSettings.THEME_SYSTEM;
        return HomepageBridge.themeModeCode(mode);
    }

    private void applyDarkModeToTab(TabSession tab) {
        if (tab == null || tab.webView == null) return;
        boolean skipForcedDark = tab.homepageThemeManaged
            && isTrustedLocalHomepageFileUrl(tab.url, getWorkspaceDir());
        applyDarkModeToSettings(tab.webView, skipForcedDark ? false : mDarkMode, mDarkMode);
    }

    private void applyDarkModeToSettings(WebView wv, boolean dark) {
        applyDarkModeToSettings(wv, dark, dark);
    }

    private void applyDarkModeToSettings(WebView wv, boolean webViewDark, boolean bgDark) {
        wv.setBackgroundColor(AcidTheme.bg(bgDark));
        WebSettings s = wv.getSettings();
        if (Build.VERSION.SDK_INT >= 33) {
            // Android 13+ replaces setForceDark with setAlgorithmicDarkeningAllowed (reflected for SDK 23 compile).
            try {
                java.lang.reflect.Method setAlgoDark = s.getClass().getMethod("setAlgorithmicDarkeningAllowed", boolean.class);
                setAlgoDark.invoke(s, Boolean.valueOf(webViewDark));
            } catch (Exception e) {
                Log.w(TAG, "WebSettings.setAlgorithmicDarkeningAllowed unavailable; relying on injected dark CSS", e);
            }
        } else if (Build.VERSION.SDK_INT >= 29) {
            // Android 10-12 原生 Force Dark (通过反射调用，兼容 SDK 23 基础编译)
            try {
                java.lang.reflect.Method setForceDark = s.getClass().getMethod("setForceDark", int.class);
                // 2 = WebSettings.FORCE_DARK_ON, 0 = WebSettings.FORCE_DARK_OFF
                setForceDark.invoke(s, webViewDark ? 2 : 0);
            } catch (Exception e) {
                // Expected on ROMs that strip the hidden API; fall back to injected CSS.
                Log.w(TAG, "WebSettings.setForceDark unavailable; relying on injected dark CSS", e);
            }
        }
    }

    private void injectDarkModeCss(WebView wv) {
        if (wv == null) return;
        boolean dark = mDarkMode;
        String modeCode = getThemeModeCode();
        String js = "(function(){" +
            "var dark=" + (dark ? "true" : "false") + ";" +
            "var mode=" + org.json.JSONObject.quote(modeCode) + ";" +
            "window.__ACID_THEME=dark?'dark':'light';" +
            "window.__ACID_THEME_MODE=mode;" +
            "if(document.documentElement){" +
            "  document.documentElement.setAttribute('data-acid-theme',dark?'dark':'light');" +
            "}" +
            "try{if(window.__updateAcidTheme){window.__updateAcidTheme(dark,mode);}}catch(e){}" +
            "var managed=!!(document.querySelector('meta[name=\"acid-theme-aware\"][content=\"true\"]')" +
            "  ||(document.documentElement&&document.documentElement.getAttribute('data-acid-theme-managed')==='true'));" +
            "if(managed){" +
            "  if(document.documentElement){document.documentElement.style.colorScheme=dark?'dark':'light';}" +
            "  var oldEl=document.getElementById('__acid_dark_mode');" +
            "  if(oldEl)oldEl.remove();" +
            "  return;" +
            "}" +
            "if(document.documentElement){" +
            "  document.documentElement.style.colorScheme=dark?'dark':'';" +
            "}" +
            "var meta=document.querySelector('meta[name=\"color-scheme\"]');" +
            "if(dark){" +
            "  if(!meta){" +
            "    meta=document.createElement('meta');" +
            "    meta.name='color-scheme';" +
            "    (document.head||document.documentElement).appendChild(meta);" +
            "  }" +
            "  meta.content='dark light';" +
            "  var el=document.getElementById('__acid_dark_mode');" +
            "  if(!el){" +
            "    el=document.createElement('style');" +
            "    el.id='__acid_dark_mode';" +
            "    el.textContent=':root{color-scheme:dark light!important;}html,body{background-color:#000000;color:#e5e7eb;}a{color:#60a5fa;}';" +
            "    (document.head||document.documentElement).appendChild(el);" +
            "  }" +
            "}else{" +
            "  if(meta)meta.content='light';" +
            "  var el=document.getElementById('__acid_dark_mode');" +
            "  if(el)el.remove();" +
            "}" +
            "})()";
        wv.evaluateJavascript(js, null);
    }

    public static boolean isUserscriptUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url.trim());
            String path = uri.getPath();
            if (path != null && path.toLowerCase().endsWith(".user.js")) {
                return true;
            }
        } catch (Exception ignored) {}
        String cleanUrl = url.split("[?#]")[0].trim().toLowerCase();
        return cleanUrl.endsWith(".user.js");
    }

    private String resolveSearchUrl(String query) {
        if (mDataStore != null) {
            return mDataStore.buildSearchUrl(query);
        }
        try {
            return "https://www.google.com/search?q=" + java.net.URLEncoder.encode(query, "UTF-8");
        } catch (Exception e) {
            return "https://www.google.com/search?q=" + query;
        }
    }

    @Override
    public String normalizeUrl(String raw) {
        if (raw == null) return getHomeUrl();
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return getHomeUrl();
        if ("acid://home".equalsIgnoreCase(trimmed) || "about:home".equalsIgnoreCase(trimmed)) {
            return getHomeUrl();
        }

        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);

        // Native search protocol: acid://search?q=..., about:search?q=...
        if (lower.startsWith("acid://search") || lower.startsWith("about:search")) {
            String query = "";
            try {
                int qIdx = trimmed.indexOf("?q=");
                if (qIdx < 0) qIdx = trimmed.indexOf("&q=");
                if (qIdx < 0) qIdx = trimmed.indexOf("?wd=");
                if (qIdx < 0) qIdx = trimmed.indexOf("&wd=");
                if (qIdx >= 0) {
                    int valStart = trimmed.indexOf('=', qIdx) + 1;
                    int ampIdx = trimmed.indexOf('&', valStart);
                    String rawVal = ampIdx > 0 ? trimmed.substring(valStart, ampIdx) : trimmed.substring(valStart);
                    query = java.net.URLDecoder.decode(rawVal, "UTF-8").trim();
                }
            } catch (Exception e) {
                query = "";
            }
            if (!query.isEmpty()) {
                return resolveSearchUrl(query);
            }
            return getHomeUrl();
        }

        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("file://")
                || lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("about:")) {
            int schemeEnd = trimmed.indexOf(':');
            if (schemeEnd > 0) {
                return trimmed.substring(0, schemeEnd).toLowerCase(java.util.Locale.ROOT)
                    + trimmed.substring(schemeEnd);
            }
            return trimmed;
        }

        if (lower.equals("localhost") || lower.startsWith("localhost:") || lower.startsWith("localhost/")) {
            return shouldDefaultToHttp(trimmed) ? "http://" + trimmed : "https://" + trimmed;
        }

        if (trimmed.contains(" ") || !trimmed.contains(".")) {
            return resolveSearchUrl(trimmed);
        }

        if (shouldDefaultToHttp(trimmed)) {
            return "http://" + trimmed;
        }
        return "https://" + trimmed;
    }

    /**
     * Determines whether an input hostname or host:port without an explicit scheme should default
     * to HTTP rather than HTTPS (e.g. localhost, loopback, private RFC 1918 LAN IPs, or non-SSL dev ports).
     */
    public static boolean shouldDefaultToHttp(String input) {
        if (input == null) return false;
        String trimmed = input.trim();
        String lower = trimmed.toLowerCase();
        int slashIdx = lower.indexOf('/');
        String hostPort = slashIdx >= 0 ? lower.substring(0, slashIdx) : lower;
        String host = hostPort;
        int port = -1;

        if (hostPort.startsWith("[")) {
            int closeBracket = hostPort.indexOf(']');
            if (closeBracket > 0) {
                host = hostPort.substring(1, closeBracket);
                if (closeBracket + 1 < hostPort.length() && hostPort.charAt(closeBracket + 1) == ':') {
                    try {
                        port = Integer.parseInt(hostPort.substring(closeBracket + 2));
                    } catch (Exception ignored) {}
                }
            }
        } else {
            int firstColon = hostPort.indexOf(':');
            int lastColon = hostPort.lastIndexOf(':');
            if (firstColon >= 0 && firstColon == lastColon) {
                host = hostPort.substring(0, lastColon);
                try {
                    port = Integer.parseInt(hostPort.substring(lastColon + 1));
                } catch (Exception ignored) {}
            }
        }

        if ("localhost".equals(host) || "127.0.0.1".equals(host) || "0.0.0.0".equals(host) || "::1".equals(host)) {
            return port != 443;
        }
        if (isPrivateOrLocalIp(host)) {
            return port != 443;
        }
        // Explicit development ports (e.g., 3000, 3080, 5000, 8000, 8080, 8317, 9090) default to HTTP unless 443 or 8443
        if (port > 0 && port != 443 && port != 8443) {
            return true;
        }
        return false;
    }

    /**
     * Checks if a host is an IPv4 loopback, private LAN (RFC 1918), carrier-grade NAT, or link-local address.
     */
    public static boolean isPrivateOrLocalIp(String host) {
        if (host == null) return false;
        if ("127.0.0.1".equals(host) || "localhost".equals(host) || "0.0.0.0".equals(host) || "::1".equals(host)) {
            return true;
        }
        String[] parts = host.split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            int c = Integer.parseInt(parts[2]);
            int d = Integer.parseInt(parts[3]);
            if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) return false;
            if (a == 127) return true; // 127.0.0.0/8 loopback
            if (a == 10) return true; // 10.0.0.0/8 private
            if (a == 192 && b == 168) return true; // 192.168.0.0/16 private
            if (a == 172 && (b >= 16 && b <= 31)) return true; // 172.16.0.0/12 private
            if (a == 100 && (b >= 64 && b <= 127)) return true; // 100.64.0.0/10 CGNAT / Tailscale
            if (a == 169 && b == 254) return true; // 169.254.0.0/16 Link-local
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    public static boolean isLocalHomeUrl(String url) {
        return isLocalHomeUrl(url, null);
    }

    public static boolean isLocalHomeUrl(String url, File workspaceDir) {
        if (url == null) return false;
        String trimmed = url.trim();
        if (trimmed.isEmpty() || "acid://home".equalsIgnoreCase(trimmed) || "about:home".equalsIgnoreCase(trimmed)
                || "about:blank".equalsIgnoreCase(trimmed)) {
            return true;
        }
        if (HOME_URL.equals(trimmed)) {
            return true;
        }
        if (trimmed.toLowerCase(java.util.Locale.ROOT).startsWith("file://")) {
            return isTrustedLocalHomepageFileUrl(trimmed, workspaceDir);
        }
        if (trimmed.startsWith("workspace://homepage/index.html")) {
            return true;
        }
        return false;
    }

    private static String stripSingleTrailingSlash(String url) {
        if (url == null) return "";
        int len = url.length();
        if (len > 1 && url.charAt(len - 1) == '/' && !url.endsWith("://")) {
            return url.substring(0, len - 1);
        }
        return url;
    }

    static boolean isHomeUrl(String url, String effectiveHomeUrl) {
        return isHomeUrl(url, effectiveHomeUrl, null);
    }

    static boolean isHomeUrl(String url, String effectiveHomeUrl, File workspaceDir) {
        if (isLocalHomeUrl(url, workspaceDir)) {
            return true;
        }
        if (effectiveHomeUrl == null || url == null) {
            return false;
        }
        String trimmedUrl = url.trim();
        String trimmedHome = effectiveHomeUrl.trim();
        if (trimmedHome.isEmpty()) {
            return false;
        }
        if (trimmedHome.equals(trimmedUrl)) {
            return true;
        }
        if ((trimmedHome.startsWith("http://") || trimmedHome.startsWith("https://"))
                && stripSingleTrailingSlash(trimmedHome).equals(stripSingleTrailingSlash(trimmedUrl))) {
            return true;
        }
        return false;
    }

    public boolean isHomeUrl(String url) {
        return isHomeUrl(url, getHomeUrl(), getWorkspaceDir());
    }

    public boolean isCustomViewShowing() {
        return mCustomView != null;
    }

    public boolean hideCustomView() {
        if (mCustomView != null) {
            if (mCustomViewCallback != null) {
                try {
                    mCustomViewCallback.onCustomViewHidden();
                } catch (Exception ignored) {}
                mCustomViewCallback = null;
            }
            mCustomView = null;
            if (mListener != null) {
                mListener.onHideCustomView();
            }
            return true;
        }
        return false;
    }

    public SkillManager getSkillManager() {
        return mSkillManager;
    }

    /**
     * Strictly verifies that {@code url} is either the bundled APK asset homepage
     * ({@code file:///android_asset/homepage/index.html}) or a canonical {@code file://} file
     * inside {@code <workspaceDir>/homepage/}. Remote HTTP(S) URLs ending in
     * {@code /homepage/index.html} and {@code about:blank} are strictly rejected.
     */
    public static boolean isTrustedLocalHomepageFileUrl(String url, File workspaceDir) {
        if (url == null) return false;
        String clean = url.trim();
        int qIdx = clean.indexOf('?');
        if (qIdx >= 0) clean = clean.substring(0, qIdx);
        int hIdx = clean.indexOf('#');
        if (hIdx >= 0) clean = clean.substring(0, hIdx);
        if (clean.isEmpty()) return false;

        if (HOME_URL.equals(clean)) {
            return true;
        }
        String lower = clean.toLowerCase(java.util.Locale.ROOT);
        if (!lower.startsWith("file://")) {
            return false;
        }
        if (lower.startsWith("file:///android_asset/")) {
            return false;
        }
        if (workspaceDir == null) {
            return false;
        }
        try {
            String rawPath = clean.substring("file://".length());
            rawPath = java.net.URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8");
            File targetCanon = new File(rawPath).getCanonicalFile();
            File homeDirCanon = new File(workspaceDir, "homepage").getCanonicalFile();
            String homePrefix = homeDirCanon.getPath() + File.separator;
            return targetCanon.getPath().startsWith(homePrefix);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Rejects subresource requests to {@code acid-favicon.local} carrying an external web
     * {@code Origin} or {@code Referer} header (local {@code file://} pages send {@code Origin: null}
     * or omit {@code Origin}/{@code Referer}).
     */
    public static boolean isAllowedLocalHomeRequestHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return true;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            String k = entry.getKey().trim().toLowerCase(java.util.Locale.ROOT);
            String v = entry.getValue().trim().toLowerCase(java.util.Locale.ROOT);
            if (v.isEmpty()) continue;
            if ("origin".equals(k)) {
                if (!"null".equals(v) && !v.startsWith("file://")) {
                    return false;
                }
            } else if ("referer".equals(k)) {
                if (!v.startsWith("file://")) {
                    return false;
                }
            }
        }
        return true;
    }

    private WebResourceResponse interceptFaviconRequest(Uri reqUri) {
        if (reqUri == null) return null;
        String path = reqUri.getPath();
        if (path != null && path.endsWith("/preload.js")) {
            String lang = AcidLocale.isEn() ? "en" : "zh";
            String js = HomepageBridge.buildClientShimJs(mDarkMode, getThemeModeCode(), lang)
                + "\nwindow.__ACID_LANG=\"" + lang + "\";window.__INITIAL_BOOKMARKS=" + buildBookmarksJsonWithCachedIcons().toString() + ";";
            byte[] jsBytes = js.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            WebResourceResponse resp = new WebResourceResponse(
                "application/javascript", "UTF-8", new java.io.ByteArrayInputStream(jsBytes)
            );
            java.util.Map<String, String> headers = new java.util.HashMap<String, String>();
            headers.put("Cache-Control", "no-store");
            headers.put("X-Content-Type-Options", "nosniff");
            resp.setResponseHeaders(headers);
            return resp;
        }
        return FaviconManager.getInstance(mContext).interceptFaviconWebRequest(reqUri);
    }
    public static final int MAX_INLINE_HOMEPAGE_ICONS = 36;

    private org.json.JSONArray buildBookmarksJsonWithCachedIcons() {
        org.json.JSONArray arr = new org.json.JSONArray();
        if (mDataStore == null) return arr;
        List<BrowserDataStore.EntryItem> items = mDataStore.loadBookmarks();
        FaviconManager fm = FaviconManager.getInstance(mContext);
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                BrowserDataStore.EntryItem it = items.get(i);
                if (it == null) continue;
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("title", it.title);
                    o.put("url", it.url);
                    if (it.folder != null && !it.folder.isEmpty()) {
                        o.put("folder", it.folder);
                    }
                    if (i < MAX_INLINE_HOMEPAGE_ICONS) {
                        String dataUri = fm.getFaviconDataUriFast(it.url);
                        if (dataUri != null) {
                            o.put("cachedIcon", dataUri);
                        }
                    }
                    arr.put(o);
                } catch (Exception ignored) {}
            }
        }
        return arr;
    }

    public void pushBookmarksToActiveHomeTabs() {
        if (mDestroyed || mDataStore == null) return;
        synchronized (mHomeBookmarksPushLock) {
            if (mDestroyed) return;
            if (mHomeBookmarksPushFuture != null) {
                mHomeBookmarksPushFuture.cancel(true);
                mHomeBookmarksPushFuture = null;
            }
            mHomeBookmarksPushFuture = AcidAsync.run(new Runnable() {
                @Override
                public void run() {
                    if (mDestroyed || mDataStore == null || Thread.currentThread().isInterrupted()) return;
                    org.json.JSONArray arr = buildBookmarksJsonWithCachedIcons();
                    if (mDestroyed || Thread.currentThread().isInterrupted()) return;
                    final String lang = AcidLocale.isEn() ? "en" : "zh";
                    final String js = "try{if(window.__updateAcidLanguage){window.__updateAcidLanguage('" + lang + "');}if(window.__updateAcidBookmarks){window.__updateAcidBookmarks(" + arr.toString() + ");}}catch(e){}";
                    mMainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mDestroyed) return;
                            for (TabSession t : mTabs) {
                                if (t != null && t.webView != null && !t.pendingLazyLoad
                                        && isTrustedLocalHomepageFileUrl(t.url, getWorkspaceDir())) {
                                    t.webView.evaluateJavascript(js, null);
                                }
                            }
                        }
                    });
                }
            });
        }
    }

    public void pushLanguageToActiveHomeTabs() {
        final boolean en = AcidLocale.isEn();
        final String lang = en ? "en" : "zh";
        final String quote = en ? "Ask Agent to customize your homepage" : "你可以让Agent帮你自定义主页";
        final String ph = en ? "Search or enter URL..." : "搜索或输入网址...";
        final String js = "try{"
            + "window.__ACID_LANG='" + lang + "';"
            + "if(window.__updateAcidLanguage){window.__updateAcidLanguage('" + lang + "');}"
            + "else{"
            + "var q=document.getElementById('quote-text');if(q&&(q.textContent==='你可以让Agent帮你自定义主页'||q.textContent==='Ask Agent to customize your homepage'))q.textContent='" + quote + "';"
            + "var s=document.getElementById('search-input');if(s&&(!s.placeholder||s.placeholder==='搜索或输入网址...'||s.placeholder==='Search or enter URL...'))s.placeholder='" + ph + "';"
            + "}"
            + "}catch(e){}";
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (TabSession t : mTabs) {
                    if (t != null && t.webView != null && !t.pendingLazyLoad
                            && isTrustedLocalHomepageFileUrl(t.url, getWorkspaceDir())) {
                        t.webView.evaluateJavascript(js, null);
                    }
                }
            }
        });
    }

    /** Reloads any open local homepage tabs so restored custom homepages appear immediately. */
    public void reloadLocalHomeTabs() {
        final String targetHome = getHomeUrl();
        final File wsDir = getWorkspaceDir();
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (TabSession t : mTabs) {
                    if (t != null && t.webView != null && isTrustedLocalHomepageFileUrl(t.url, wsDir)) {
                        if (t.pendingLazyLoad) {
                            t.url = targetHome;
                        } else {
                            t.webView.loadUrl(targetHome);
                        }
                    }
                }
            }
        });
    }

    public String getHomeUrl() {
        if (mDataStore != null) {
            return mDataStore.getEffectiveHomeUrl();
        }
        return HOME_URL;
    }

    public void clearAllCache() {
        for (TabSession t : mTabs) {
            if (t.webView != null) {
                t.webView.clearCache(true);
            }
        }
        AcidFileProvider.purgeStaleCameraCaptureFiles(mContext, 0L);
    }

    public void clearAllHistory() {
        for (TabSession t : mTabs) {
            if (t.webView != null) {
                t.webView.clearHistory();
            }
        }
    }

    public BrowserDataStore getDataStore() {
        return mDataStore;
    }

    public void setWebDebuggingEnabled(boolean enabled) {
        try {
            WebView.setWebContentsDebuggingEnabled(enabled);
        } catch (Exception e) {
            Log.w(TAG, "Failed to toggle web contents debugging", e);
        }
    }

    private void applyTextZoomToSettings(WebView wv, int zoom) {
        if (wv == null) return;
        int clamped = AcidSettings.WEB_TEXT_ZOOM.sanitize(Integer.valueOf(zoom)).intValue();
        WebSettings s = wv.getSettings();
        if (s.getTextZoom() != clamped) {
            s.setTextZoom(clamped);
        }
    }

    public void setWebTextZoom(int zoom) {
        int clamped = AcidSettings.WEB_TEXT_ZOOM.sanitize(Integer.valueOf(zoom)).intValue();
        for (TabSession t : mTabs) {
            applyTextZoomToSettings(t.webView, clamped);
        }
    }

    public void setBlockImages(boolean block) {
        boolean changed = false;
        for (TabSession t : mTabs) {
            if (t.webView != null) {
                WebSettings s = t.webView.getSettings();
                if (s.getBlockNetworkImage() != block) {
                    changed = true;
                }
                s.setLoadsImagesAutomatically(!block);
                s.setBlockNetworkImage(block);
            }
        }
        if (changed && mActiveTab != null && mActiveTab.webView != null) {
            mActiveTab.webView.reload();
        }
    }

    @Override
    public void loadUrl(String url) {
        final String finalUrl = normalizeUrl(url);
        if (mActiveTab != null && mActiveTab.webView != null) {
            loadUrlWithTab(mActiveTab, finalUrl);
        }
    }

    public void loadUrlWithTab(TabSession tab, String url) {
        if (tab == null || tab.webView == null || url == null) return;
        tab.pendingLazyLoad = false;
        tab.homepageThemeManaged = false;
        tab.trustedHomepageCommitted = false;
        if (tab.homepageBridge != null) {
            tab.homepageBridge.bumpNavGeneration();
            tab.homepageBridge.setTrustedHomepageActive(false);
        }
        if (!isTrustedLocalHomepageFileUrl(url, getWorkspaceDir())) {
            if (!url.equals(tab.url)) {
                tab.title = url;
                tab.lastHistoryUrl = "";
                tab.lastHistoryTitle = "";
            }
            tab.url = url;
        }
        tab.webView.loadUrl(url);
        schedulePersistTabSession();
    }

    public void applySettingsHotReload() {
        if (mDataStore == null || mApplyingHotReload) return;
        mApplyingHotReload = true;
        try {
            setWebDebuggingEnabled(mDataStore.isWebDebuggingEnabled());
            setBlockImages(mDataStore.isBlockImagesEnabled());
            setWebTextZoom(mDataStore.getWebTextZoom());
            AdBlockManager.getInstance(mContext).syncFromDataStore();
            boolean resolvedDark = AcidTheme.resolveDarkMode(mContext, mDataStore.getThemeMode());
            if (mDarkMode != resolvedDark) {
                setDarkMode(resolvedDark);
            }
            if (mListener != null) {
                mListener.onSettingsReloaded();
            }
        } finally {
            mApplyingHotReload = false;
        }
    }

    private void applyDesktopModeToTab(TabSession tab, boolean desktop) {
        if (tab == null || tab.webView == null) return;
        tab.isDesktopMode = desktop;
        applyIdentityToSettings(tab.webView, desktop);
        if (!tab.pendingLazyLoad && DesktopViewportManager.isEligibleUrl(tab.url)) {
            DesktopViewportManager.applyDesktopViewport(tab.webView, desktop);
        }
    }

    public void setDesktopMode(boolean desktop, boolean reloadCurrent) {
        setDesktopMode(desktop, reloadCurrent, false);
    }

    public void setDesktopMode(boolean desktop, boolean reloadTarget, boolean targetBoundOnly) {
        TabSession boundTab = mAgentBoundTabId > 0 ? getTabById(mAgentBoundTabId) : null;
        if (targetBoundOnly && boundTab != null) {
            mAutomationDriver.clearAllScreenshotFrames();
            applyDesktopModeToTab(boundTab, desktop);
            if (reloadTarget && boundTab.webView != null) {
                boundTab.webView.reload();
            }
            if (boundTab == mActiveTab && mListener != null) {
                mListener.onModeChanged(isDesktopMode(), mOverlayView.getControlMode(), mSomEnabled);
            }
            schedulePersistTabSession();
            return;
        }

        int activeId = (mActiveTab != null) ? mActiveTab.id : -1;
        int reloadTabId = AcidWebView.resolveModeReloadTabId(
            activeId, boundTab != null ? boundTab.id : -1, false
        );

        mAutomationDriver.clearAllScreenshotFrames();
        mIsDesktopMode = desktop;
        for (TabSession t : mTabs) {
            if (t != mActiveTab && isTabDrivenByAgent(t.id)) {
                continue;
            }
            applyDesktopModeToTab(t, desktop);
        }
        if (reloadTarget) {
            TabSession reloadTab = getTabById(reloadTabId);
            if (reloadTab != null && reloadTab.webView != null) {
                reloadTab.webView.reload();
            }
        }
        if (mListener != null) {
            mListener.onModeChanged(isDesktopMode(), mOverlayView.getControlMode(), mSomEnabled);
        }
        schedulePersistTabSession();
    }

    @Override
    public boolean isDesktopMode() {
        return mActiveTab != null ? mActiveTab.isDesktopMode : mIsDesktopMode;
    }

    public void setControlMode(int mode, String reason) {
        mTakeoverReason = (reason != null) ? reason : "";
        mOverlayView.setControlMode(mode);
        if (mode == AgentOverlayView.MODE_AGENT) {
            mMediaPermissionCoordinator.cancelAll("agent-mode");
            cancelPendingFileChooser("agent-mode");
        }
        syncAllTabWebViewPolicies();
        if (mListener != null) {
            mListener.onModeChanged(isDesktopMode(), mode, mSomEnabled);
        }
    }

    public int getControlMode() {
        return mOverlayView.getControlMode();
    }

    public String getTakeoverReason() {
        return mTakeoverReason;
    }

    public void setSomEnabled(boolean enabled) {
        mSomEnabled = enabled;
        TabSession target = getTargetTab();
        if (target != null && target.webView != null) {
            try {
                target.webView.evaluateJavascript(
                    "if(window.__acidBridge){window.__acidBridge.setSomEnabled(" + enabled + ");}",
                    null
                );
            } catch (Exception ignored) {}
        }
        if (mListener != null) {
            mListener.onModeChanged(isDesktopMode(), mOverlayView.getControlMode(), mSomEnabled);
        }
    }

    @Override
    public boolean isSomEnabled() {
        return mSomEnabled;
    }

    public void setDarkMode(boolean dark) {
        mDarkMode = dark;
        for (TabSession t : mTabs) {
            applyDarkModeToTab(t);
            if (!t.pendingLazyLoad) {
                injectDarkModeCss(t.webView);
            }
        }
    }

    public void pushThemeToActiveHomeTabs() {
        final boolean dark = mDarkMode;
        final String modeCode = getThemeModeCode();
        final String js = "try{window.__ACID_THEME='" + (dark ? "dark" : "light") + "';"
            + "window.__ACID_THEME_MODE='" + modeCode + "';"
            + "if(document.documentElement)document.documentElement.setAttribute('data-acid-theme','" + (dark ? "dark" : "light") + "');"
            + "if(window.__updateAcidTheme){window.__updateAcidTheme(" + dark + ",'" + modeCode + "');}}catch(e){}";
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (TabSession t : mTabs) {
                    if (t != null && t.webView != null && !t.pendingLazyLoad
                            && isTrustedLocalHomepageFileUrl(t.url, getWorkspaceDir())) {
                        t.webView.evaluateJavascript(js, null);
                    }
                }
            }
        });
    }

    @Override
    public int getBlockedDeepLinksCount() {
        return mBlockedDeepLinks;
    }

    @Override
    public String getLastBlockedDeepLink() {
        return mLastBlockedDeepLink;
    }

    @Override
    public int getTriggeredDownloadsCount() {
        return mTriggeredDownloads.get();
    }

    @Override
    public String getLastTriggeredDownloadInfo() {
        return mLastTriggeredDownloadInfo;
    }

    /**
     * Installs a userscript after validation.
     *
     * @return null on success, otherwise a human-readable rejection reason.
     */
    public String installUserscript(String fileName, String content) {
        String error = mUserscriptManager.installUserscript(fileName, content);
        if (error == null) {
            emitLog("[PLUGIN] Userscript installed: " + fileName);
        } else {
            emitLog("[PLUGIN] Userscript rejected: " + error);
        }
        return error;
    }

    /** Runs a script immediately on the active tab, honouring its {@code @match}. */
    public boolean runUserscriptNow(UserscriptMeta meta) {
        TabSession tab = getActiveTab();
        if (tab == null || tab.webView == null) return false;
        boolean ok = mUserscriptManager.runScriptNow(tab.webView, meta);
        emitLog(ok
            ? "[PLUGIN] Ran " + meta.fileName
            : "[PLUGIN] " + meta.fileName + " does not apply to this page");
        return ok;
    }

    /** Menu commands registered by userscripts on the active page. */
    public void queryUserscriptCommands(UserscriptManager.MenuCommandsCallback cb) {
        TabSession tab = getActiveTab();
        mUserscriptManager.queryMenuCommands(tab != null ? tab.webView : null, cb);
    }

    public void runUserscriptCommand(UserscriptManager.MenuCommand cmd) {
        TabSession tab = getActiveTab();
        if (tab != null) mUserscriptManager.runMenuCommand(tab.webView, cmd);
    }

    /**
     * Resumes the active WebView timers and rendering pipeline upon app returning to foreground.
     */
    public void onResume() {
        if (mActiveTab != null && mActiveTab.webView != null) {
            try {
                mActiveTab.webView.onResume();
                mActiveTab.webView.resumeTimers();
            } catch (Exception ignored) {}
        }
    }

    /**
     * Pauses active WebView execution when app transitions to background.
     */
    public void onPause() {
        flushTabSessionNow();
        if (mActiveTab != null && mActiveTab.webView != null) {
            try {
                mActiveTab.webView.onPause();
            } catch (Exception ignored) {}
        }
        if (mContext != null) {
            try {
                AdBlockManager.getInstance(mContext).flushBlockedCount();
            } catch (Exception ignored) {}
        }
    }

    /**
     * Cascading lifecycle teardown for all browser subsystems, WebViews, and native Chromium contexts.
     */
    // ===================== 文件选择器（网页 <input type="file">） =====================

    /**
     * 网页触发文件选择的入口：把 WebView 的请求转成系统文件选择器。
     * 返回 true 表示已接管——WebView 不会再自己尝试打开任何东西。
     */
    public boolean handleFileChooserRequest(WebView view, ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        if (callback == null) return false;
        // 上一次请求若还悬着，先给它 null 收尾，否则 WebView 会两边都不回。
        cancelPendingFileChooser("superseded");

        int tabId = -1;
        for (TabSession t : mTabs) {
            if (t.webView == view) {
                tabId = t.id;
                break;
            }
        }
        boolean allowMultiple = (params != null
            && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);

        AgentUploadManager.ConsumeOutcome armedOutcome = mUploadManager.consumeForTab(tabId, allowMultiple);
        if (armedOutcome != null) {
            try {
                if (armedOutcome.accepted) {
                    emitLog("[FILE_CHOOSER] Agent/MCP 自动上传 " + armedOutcome.uris.length
                        + " 个工作区文件: " + armedOutcome.summary);
                    callback.onReceiveValue(armedOutcome.uris);
                } else {
                    emitLog("[FILE_CHOOSER] 自动上传被拒绝: " + armedOutcome.errorMessage);
                    callback.onReceiveValue(null);
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to deliver armed upload files", e);
            }
            return true;
        }

        if (isSourceTabActivelyDrivenByAgent(tabId)) {
            // Agent 无人值守地驱动页面；弹系统选择器会让它卡死在等结果那一步。
            emitLog("[FILE_CHOOSER] 网页请求选择文件，Agent 模式自动取消（需要上传请切回人工模式或使用 upload 动作）");
            try {
                callback.onReceiveValue(null);
            } catch (Exception ignored) {}
            return true;
        }

        mFileChooserCallback = callback;
        mFileChooserAllowMultiple = allowMultiple;
        mFileChooserTabId = tabId;
        mFileChooserParams = params;

        String[] acceptTypes = (params != null) ? params.getAcceptTypes() : null;
        List<String> mimes = AcidFileProvider.normalizeFileChooserAcceptTypes(acceptTypes, null);
        boolean captureEnabled = (params != null && params.isCaptureEnabled());
        boolean policyEnabled = (mDataStore == null || mDataStore.isSiteMediaCaptureEnabled());

        WebMediaPermissionCoordinator.FileChooserCapturePlan plan =
            WebMediaPermissionCoordinator.classifyFileChooserCapture(captureEnabled, mimes, policyEnabled);

        if (plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.DIRECT_IMAGE_CAPTURE) {
            startCameraCaptureFlow(tabId, false, params);
            return true;
        }
        if (plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.DIRECT_VIDEO_CAPTURE) {
            startCameraCaptureFlow(tabId, true, params);
            return true;
        }
        if (plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_OR_FILE
            || plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_VIDEO_OR_FILE
            || plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_VIDEO_OR_FILE) {
            if (mListener != null) {
                boolean allowImage = (plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_OR_FILE
                    || plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_VIDEO_OR_FILE);
                boolean allowVideo = (plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_VIDEO_OR_FILE
                    || plan == WebMediaPermissionCoordinator.FileChooserCapturePlan.ASK_IMAGE_VIDEO_OR_FILE);
                mFileChooserPromptId = ++mNextFileChooserPromptId;
                emitLog("[FILE_CHOOSER] 网页请求媒体文件 -> 询问拍照或选文件");
                mListener.onFileChooserSourcePromptRequested(mFileChooserPromptId, allowImage, allowVideo);
                return true;
            }
        }

        launchDocumentPicker(params);
        return true;
    }

    public void onFileChooserSourceSelected(int promptId, int choice) {
        if (promptId != mFileChooserPromptId || mFileChooserCallback == null) return;
        mFileChooserPromptId = 0;
        if (choice == WebMediaPermissionCoordinator.FILE_SOURCE_CANCEL) {
            cancelPendingFileChooser("user-cancelled");
            return;
        }
        if (choice == WebMediaPermissionCoordinator.FILE_SOURCE_IMAGE_CAPTURE) {
            startCameraCaptureFlow(mFileChooserTabId, false, mFileChooserParams);
            return;
        }
        if (choice == WebMediaPermissionCoordinator.FILE_SOURCE_VIDEO_CAPTURE) {
            startCameraCaptureFlow(mFileChooserTabId, true, mFileChooserParams);
            return;
        }
        launchDocumentPicker(mFileChooserParams);
    }

    private void launchDocumentPicker(WebChromeClient.FileChooserParams params) {
        if (mFileChooserCallback == null) return;
        Intent intent = buildFileChooserIntent(params);
        emitLog("[FILE_CHOOSER] 网页请求选择文件 -> 打开系统文件选择器");
        if (mListener == null) {
            cancelPendingFileChooser("no-listener");
            return;
        }
        try {
            mListener.onFileChooserRequested(intent, REQUEST_CODE_FILE_CHOOSER);
        } catch (Exception e) {
            Log.w(TAG, "Failed to launch file chooser", e);
            cancelPendingFileChooser("launch-failed");
        }
    }

    private void startCameraCaptureFlow(
        final int tabId,
        final boolean isVideo,
        final WebChromeClient.FileChooserParams params
    ) {
        String[] perms = isVideo
            ? new String[]{ android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO }
            : new String[]{ android.Manifest.permission.CAMERA };
        mMediaPermissionCoordinator.requestCapturePermissions(
            tabId,
            perms,
            new Runnable() {
                @Override
                public void run() {
                    if (mFileChooserCallback == null || mFileChooserTabId != tabId) return;
                    File outFile = AcidFileProvider.createCameraCaptureTempFile(mContext, isVideo ? "mp4" : "jpg");
                    Uri outUri = AcidFileProvider.getCameraCaptureUri(outFile);
                    if (outFile == null || outUri == null) {
                        AcidFileProvider.deleteCameraCaptureFileQuietly(outFile);
                        if (mListener != null) {
                            mListener.onMediaPermissionNotice("无法创建临时拍照文件，已切换为文件选择");
                        }
                        launchDocumentPicker(params);
                        return;
                    }
                    AcidFileProvider.deleteCameraCaptureFileQuietly(mPendingCameraOutputFile);
                    mPendingCameraOutputFile = outFile;
                    mPendingCameraOutputUri = outUri;

                    Intent captureIntent = new Intent(
                        isVideo ? MediaStore.ACTION_VIDEO_CAPTURE : MediaStore.ACTION_IMAGE_CAPTURE
                    );
                    captureIntent.putExtra(MediaStore.EXTRA_OUTPUT, outUri);
                    captureIntent.setClipData(ClipData.newRawUri("", outUri));
                    captureIntent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    );
                    emitLog("[FILE_CHOOSER] 启动系统相机进行" + (isVideo ? "录像" : "拍照"));
                    if (mListener == null) {
                        cancelPendingFileChooser("no-listener");
                        return;
                    }
                    try {
                        mListener.onFileChooserRequested(captureIntent, REQUEST_CODE_FILE_CHOOSER);
                    } catch (Exception e) {
                        Log.w(TAG, "Failed to launch camera capture intent", e);
                        onCameraCaptureLaunchFailed(REQUEST_CODE_FILE_CHOOSER);
                    }
                }
            },
            new Runnable() {
                @Override
                public void run() {
                    if (mFileChooserCallback == null || mFileChooserTabId != tabId) return;
                    emitLog("[FILE_CHOOSER] 相机权限被拒绝，回退系统文件选择器");
                    if (mListener != null) {
                        mListener.onMediaPermissionNotice("未授予相机权限，已切换为文件选择");
                    }
                    launchDocumentPicker(params);
                }
            }
        );
    }

    public void onCameraCaptureLaunchFailed(int requestCode) {
        if (requestCode != REQUEST_CODE_FILE_CHOOSER) return;
        if (mFileChooserCallback != null) {
            AcidFileProvider.deleteCameraCaptureFileQuietly(mPendingCameraOutputFile);
            mPendingCameraOutputFile = null;
            mPendingCameraOutputUri = null;
            emitLog("[FILE_CHOOSER] 未找到相机应用，回退系统文件选择器");
            if (mListener != null) {
                mListener.onMediaPermissionNotice("没有找到可用的相机应用，已切换为文件选择");
            }
            launchDocumentPicker(mFileChooserParams);
            return;
        }
        onFileChooserResult(requestCode, android.app.Activity.RESULT_CANCELED, null);
    }

    /** 宿主 Activity 在 onActivityResult 里把结果交回来。 */
    public void onFileChooserResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_CODE_FILE_CHOOSER) return;
        ValueCallback<Uri[]> callback = mFileChooserCallback;
        boolean allowMultiple = mFileChooserAllowMultiple;
        File pendingCamFile = mPendingCameraOutputFile;
        Uri pendingCamUri = mPendingCameraOutputUri;
        mFileChooserCallback = null;
        mFileChooserAllowMultiple = false;
        mFileChooserTabId = -1;
        mFileChooserParams = null;
        mFileChooserPromptId = 0;
        mPendingCameraOutputFile = null;
        mPendingCameraOutputUri = null;
        if (callback == null) {
            AcidFileProvider.deleteCameraCaptureFileQuietly(pendingCamFile);
            return;
        }

        Uri[] picked = null;
        if (resultCode == android.app.Activity.RESULT_OK) {
            picked = extractChosenUris(data, allowMultiple);
            if (picked != null && picked.length > 0) {
                AcidFileProvider.deleteCameraCaptureFileQuietly(pendingCamFile);
            } else if (pendingCamFile != null && pendingCamUri != null) {
                if (pendingCamFile.exists() && pendingCamFile.length() > 0L) {
                    picked = new Uri[] { pendingCamUri };
                } else {
                    picked = writeThumbnailFallbackToCaptureFile(data, pendingCamFile, pendingCamUri);
                    if (picked == null) {
                        AcidFileProvider.deleteCameraCaptureFileQuietly(pendingCamFile);
                    }
                }
            }
        } else {
            AcidFileProvider.deleteCameraCaptureFileQuietly(pendingCamFile);
        }
        emitLog("[FILE_CHOOSER] 回传 " + (picked == null ? 0 : picked.length) + " 个文件给网页");
        try {
            callback.onReceiveValue(picked);
        } catch (Exception e) {
            Log.w(TAG, "Failed to deliver file chooser result", e);
        }
    }

    private Uri[] writeThumbnailFallbackToCaptureFile(Intent data, File targetFile, Uri targetUri) {
        if (data == null || data.getExtras() == null || targetFile == null || targetUri == null) {
            return null;
        }
        Object extra = data.getExtras().get("data");
        if (!(extra instanceof Bitmap)) return null;
        Bitmap bmp = (Bitmap) extra;
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(targetFile);
            if (bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)) {
                fos.flush();
                if (targetFile.exists() && targetFile.length() > 0L) {
                    return new Uri[] { targetUri };
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    /** 收尾未决请求（页面被关、Activity 销毁、被新请求顶替时）。 */
    public void cancelPendingFileChooser(String reason) {
        ValueCallback<Uri[]> callback = mFileChooserCallback;
        int promptId = mFileChooserPromptId;
        File pendingCamFile = mPendingCameraOutputFile;
        mFileChooserCallback = null;
        mFileChooserAllowMultiple = false;
        mFileChooserTabId = -1;
        mFileChooserParams = null;
        mFileChooserPromptId = 0;
        mPendingCameraOutputFile = null;
        mPendingCameraOutputUri = null;
        if (promptId > 0 && mListener != null) {
            mListener.onFileChooserSourcePromptDismissRequested(promptId);
        }
        mMediaPermissionCoordinator.cancelPendingCapture(reason);
        AcidFileProvider.deleteCameraCaptureFileQuietly(pendingCamFile);
        if (callback == null) return;
        try {
            callback.onReceiveValue(null);
        } catch (Exception ignored) {}
        emitLog("[FILE_CHOOSER] 取消未决请求: " + reason);
    }

    public void onWebMediaPermissionConfirmResult(int requestId, boolean approved) {
        mMediaPermissionCoordinator.onUserConfirmDecision(requestId, approved);
    }

    public void onRuntimePermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        mMediaPermissionCoordinator.onRuntimePermissionsResult(requestCode, permissions, grantResults);
    }

    private void allowMediaAutoplayForTab(int tabId) {
        for (TabSession t : mTabs) {
            if (t != null && t.id == tabId && t.webView != null) {
                try {
                    t.webView.getSettings().setMediaPlaybackRequiresUserGesture(false);
                } catch (Throwable ignored) {}
                break;
            }
        }
    }

    private Uri[] extractChosenUris(Intent data, boolean allowMultiple) {
        if (data == null) return null;
        ArrayList<Uri> picked = new ArrayList<Uri>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (AcidFileProvider.isSafeFileChooserUri(mContext, uri)) {
                    picked.add(uri);
                } else if (uri != null) {
                    emitLog("[FILE_CHOOSER] 已拦截不安全的文件 URI: " + uri.getScheme());
                }
            }
        }
        if (picked.isEmpty() && data.getData() != null) {
            Uri uri = data.getData();
            if (AcidFileProvider.isSafeFileChooserUri(mContext, uri)) {
                picked.add(uri);
            } else {
                emitLog("[FILE_CHOOSER] 已拦截不安全的文件 URI: " + uri.getScheme());
            }
        }
        if (picked.isEmpty()) return null;
        if (!allowMultiple && picked.size() > 1) {
            return new Uri[] { picked.get(0) };
        }
        return picked.toArray(new Uri[picked.size()]);
    }

    private Intent buildFileChooserIntent(WebChromeClient.FileChooserParams params) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");

        String[] acceptTypes = (params != null) ? params.getAcceptTypes() : null;
        List<String> mimes = AcidFileProvider.normalizeFileChooserAcceptTypes(acceptTypes, null);
        if (mimes.size() == 1) {
            intent.setType(mimes.get(0));
        } else if (mimes.size() > 1) {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[mimes.size()]));
        }
        if (params != null && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return intent;
    }

    public void destroy() {
        flushTabSessionNow();
        mDestroyed = true;
        synchronized (mHomeBookmarksPushLock) {
            if (mHomeBookmarksPushFuture != null) {
                mHomeBookmarksPushFuture.cancel(true);
                mHomeBookmarksPushFuture = null;
            }
        }
        mSuppressTabSessionPersistence = true;
        mWindowPixelCopyCapturer = null;
        mMediaPermissionCoordinator.cancelAll("destroy");
        cancelPendingFileChooser("destroy");
        AcidFileProvider.purgeStaleCameraCaptureFiles(mContext, 5L * 60L * 1000L);
        mUploadManager.cancelAll("destroy");
        mAutomationDriver.onAllTabsDestroyed();
        if (isCustomViewShowing()) {
            hideCustomView();
        }
        mMainHandler.removeCallbacksAndMessages(null);
        if (mDataStore != null) {
            mDataStore.unobserve(AcidSettings.RESTORE_TABS_ON_STARTUP, mRestoreTabsObserver);
            mDataStore.setOnBookmarksMutatedListener(null);
        }
        if (mContext != null) {
            AdBlockManager.getInstance(mContext).flushBlockedCount();
        }
        List<TabSession> tabsCopy = new ArrayList<TabSession>(mTabs);
        mTabs.clear();
        mTabHistory.clear();
        mActiveTab = null;
        for (TabSession t : tabsCopy) {
            destroyTab(t);
        }
        if (mDownloadCoordinator != null) {
            mDownloadCoordinator.destroy();
        }
    }
}
