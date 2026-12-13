package com.acid.browser;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Thin Browser Activity Orchestrator:
 * - Manages Android lifecycle, top address bar, takeover banner, and 5-button bottom toolbar
 * - Coordinates all Tier-0 viewport overlays and Tier-1/2 modal sheets via {@link OverlayStackManager}
 * - Delegates all modal UI rendering, storage persistence, and script/OTA I/O to dedicated components
 */
public class BrowserActivity extends Activity implements BrowserController.BrowserStateListener {

    private static final String TAG = "BrowserActivity";
    public static final int REQUEST_CODE_AGENT_ATTACH = 0x4644;
    public static final int REQUEST_CODE_IMPORT_BOOKMARKS = 0x4645;
    public static final int REQUEST_CODE_IMPORT_BACKUP_ZIP = 0x4646;

    private BrowserDataStore mDataStore;
    private BrowserController mController;
    private AcidSandboxTools mSandboxTools;
    private HttpControlServer mHttpServer;
    private AcidAgentLoop mAgentLoop;
    private final OverlayStackManager mOverlayStack = new OverlayStackManager();

    private boolean mIsDarkMode = false;
    private boolean mIncognitoMode = false;
    private boolean mPendingZipRestoreOverwrite = false;

    // Root Containers
    private WindowPixelCopyCapturer.MaskingFrameLayout mRootContainer;
    private LinearLayout mMainContentLayout;
    private WindowPixelCopyCapturer mWindowPixelCopyCapturer;

    // Top Bar
    private LinearLayout mTopBar;
    private View mTopBarDivider;
    private LinearLayout mShieldBox;
    private AcidIcons.SvgIconView mBtnShield;
    private LinearLayout mSearchContainer;
    private AcidIcons.SvgIconView mSearchIcon;
    private EditText mEtUrl;
    private LinearLayout mReloadBox;
    private AcidIcons.SvgIconView mBtnReload;
    private FrameLayout mBtnTopAgent;
    private AcidIcons.SvgIconView mIconTopAgent;
    private TextView mAgentUnreadBadge;
    private View mProgressBar;

    // Center Viewport
    private WindowPixelCopyCapturer.MaskingFrameLayout mCenterFrame;
    private FrameLayout mWebViewContainer;
    private AgentOverlayView mOverlayView;
    private AgentLockChromeOverlay mLockBorderOverlay;

    // Takeover Bar
    private AgentBannerView mTakeoverBar;

    // Bottom 5-Button Toolbar
    private View mBottomDivider;
    private LinearLayout mBottomBar;
    private LinearLayout mBtnBack;
    private AcidIcons.SvgIconView mIconBack;
    private LinearLayout mBtnForward;
    private AcidIcons.SvgIconView mIconForward;
    private LinearLayout mBtnHome;
    private AcidIcons.SvgIconView mIconHome;
    private LinearLayout mBtnTabs;
    private AcidIcons.TabBoxView mIconTabs;
    private LinearLayout mBtnMenu;
    private AcidIcons.SvgIconView mIconMenu;

    // Tier-0 Viewport Overlays
    private TabsOverviewView mTabsOverview;
    private AgentFloatingView mAgentFloatingView;

    // Tier-1 / Tier-2 Modal Sheets
    private BrowserMenuSheet mMenuSheet;
    private BookmarksHistorySheet mBookmarksHistorySheet;
    private DownloadsSheet mDownloadsSheet;
    private AgentSessionsSheet mSessionsSheet;
    private AgentModelSelectorSheet mModelSelectorSheet;
    private ModelProviderConfigSheet mProviderConfigSheet;
    private UserscriptSheet mUserscriptSheet;
    private SkillSheet mSkillSheet;
    private AdBlockSheet mAdBlockSheet;
    private BrowserSettingsSheet mSettingsSheet;
    private AboutSheet mAboutSheet;
    private McpSheet mMcpSheet;
    private DownloadConfirmSheet mDownloadConfirmSheet;

    // Fullscreen and CustomView Video
    private FrameLayout mCustomViewContainer;
    private int mOriginalOrientation;
    private boolean mIsFullscreenMode = false;
    private FrameLayout mBtnExitFullscreen;
    private boolean mSyncingHotReload = false;
    private android.app.Dialog mActiveMediaPermDialog = null;
    private int mActiveMediaPermDialogId = 0;
    private android.app.Dialog mActiveFileSourceDialog = null;
    private int mActiveFileSourceDialogId = 0;
    private boolean mUrlBarFocused = false;
    private boolean mAgentInputFocused = false;
    private TextView mInAppToastView;
    private int mInAppToastLevel = AcidFeedback.LEVEL_INFO;
    private final Runnable mHideInAppToastRunnable = new Runnable() {
        @Override
        public void run() {
            hideInAppToastAnimated();
        }
    };
    private final AcidFeedback.InAppToastHost mInAppToastHost = new AcidFeedback.InAppToastHost() {
        @Override
        public boolean showInAppToast(String translatedMessage, int level, long durationMs) {
            return renderInAppToast(translatedMessage, level, durationMs);
        }
    };

    /**
     * Pure placement policy: keep in-app notifications at the top whenever the floating Agent
     * drawer or a text input bar is active so the pill stays well clear of the IME &amp; input bar.
     */
    public static boolean shouldPlaceInAppToastAtTop(
        boolean floatingShowing,
        boolean agentInputFocused,
        boolean urlBarFocused
    ) {
        return floatingShowing || agentInputFocused || urlBarFocused;
    }

    private void syncHumanUiInputFocus() {
        if (mController != null) {
            mController.setHumanUiInputFocused(mUrlBarFocused || mAgentInputFocused);
        }
    }

    private boolean isChromeLockedByAgent() {
        return mController != null && mController.isAgentControllingVisibleTab();
    }

    private boolean blockIfChromeLocked() {
        if (!isChromeLockedByAgent()) return false;
        AgentLockChromeOverlay.showLockedHint(this);
        return true;
    }

    private void navigateFromSecondaryUi(String url) {
        if (mController == null) return;
        if (isChromeLockedByAgent()) {
            mController.createNewTab(url, true);
        } else {
            mController.loadUrl(url);
        }
    }

    private void syncChromeLockUi() {
        if (mController == null || mBottomBar == null) return;
        boolean locked = isChromeLockedByAgent();
        boolean overviewOpen = (mTabsOverview != null && mTabsOverview.isShowing());

        if (locked && mEtUrl != null && mEtUrl.hasFocus()) {
            if (mMainContentLayout != null) {
                mMainContentLayout.requestFocus();
            } else {
                mEtUrl.clearFocus();
            }
            AcidTheme.hideKeyboard(this);
        }

        if (mLockBorderOverlay != null) {
            mLockBorderOverlay.setLockBorderVisible(locked && !overviewOpen);
            if (locked && !overviewOpen) {
                mLockBorderOverlay.invalidateOutlineGeometry();
            }
        }

        AgentLockChromeOverlay.applyUrlBarLockStyle(
            mSearchContainer, mSearchIcon, mEtUrl, locked, mIsDarkMode, mIncognitoMode
        );
        updateShieldVisual();

        int muted = AcidTheme.muted(mIsDarkMode);
        int icon = AcidTheme.icon(mIsDarkMode);
        AgentLockChromeOverlay.applyIconButtonLockStyle(
            mReloadBox, mBtnReload, locked, true, mIsDarkMode, muted, AcidTheme.RADIUS_PILL
        );
        updateNavButtons();
        AgentLockChromeOverlay.applyIconButtonLockStyle(
            mBtnHome, mIconHome, locked, true, mIsDarkMode, icon, AcidTheme.RADIUS_CONTROL
        );
        AgentLockChromeOverlay.applyIconButtonLockStyle(
            mBtnMenu, mIconMenu, locked, true, mIsDarkMode, icon, AcidTheme.RADIUS_CONTROL
        );
    }

    private BroadcastReceiver mDownloadReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        mDataStore = new BrowserDataStore(this);
        AcidLocale.syncFromDataStore(this, mDataStore);
        mDataStore.setCallbackDispatcher(new BrowserDataStore.CallbackDispatcher() {
            @Override
            public void dispatch(Runnable action) {
                runOnUiThread(action);
            }
        });
        mIsDarkMode = mDataStore.isDarkMode(getResources().getConfiguration());
        getWindow().setBackgroundDrawable(new ColorDrawable(AcidTheme.bg(mIsDarkMode)));

        setContentView(buildContentView());

        mController = new BrowserController(this, mWebViewContainer, mOverlayView, this, mDataStore, mIsDarkMode);
        mDataStore.setOnSettingsChangedListener(new BrowserDataStore.OnSettingsChangedListener() {
            @Override
            public void onSettingsChanged() {
                syncFromHotReloadedSettings();
            }
        });
        mDataStore.setOnBookmarksChangedListener(new BrowserDataStore.OnBookmarksChangedListener() {
            @Override
            public void onBookmarksChanged() {
                if (mBookmarksHistorySheet != null && mBookmarksHistorySheet.isShowing()) {
                    mBookmarksHistorySheet.onBookmarksStoreChanged();
                }
            }
        });
        mDataStore.setOnHistoryChangedListener(new BrowserDataStore.OnHistoryChangedListener() {
            @Override
            public void onHistoryChanged() {
                if (mBookmarksHistorySheet != null && mBookmarksHistorySheet.isShowing()) {
                    mBookmarksHistorySheet.onHistoryStoreChanged();
                }
            }
        });

        if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            }, 101);
        }

        mSandboxTools = new AcidSandboxTools(mController);
        initViewportOverlays();
        mHttpServer = new HttpControlServer(mController, mSandboxTools, HttpControlServer.DEFAULT_PORT);
        initModalSheets();

        mWindowPixelCopyCapturer = new WindowPixelCopyCapturer(
            this,
            new WindowPixelCopyCapturer.OverlayMaskController() {
                @Override
                public boolean hasVisibleOverlays() {
                    return (mRootContainer != null && mRootContainer.hasVisibleNonPrimaryChild())
                        || (mCenterFrame != null && mCenterFrame.hasVisibleNonPrimaryChild());
                }

                @Override
                public void setOverlaysMasked(boolean masked) {
                    if (mRootContainer != null) mRootContainer.setMaskOverlays(masked);
                    if (mCenterFrame != null) mCenterFrame.setMaskOverlays(masked);
                }

                @Override
                public boolean hasRecordedMaskedFrame() {
                    return (mRootContainer == null || mRootContainer.hasRecordedMaskedDraw())
                        && (mCenterFrame == null || mCenterFrame.hasRecordedMaskedDraw());
                }
            }
        );
        mController.setWindowPixelCopyCapturer(mWindowPixelCopyCapturer);

        if (mDataStore.isMcpServerEnabled()) {
            mHttpServer.start();
        }

        mDownloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
                    long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (mController != null) {
                        mController.getDownloadCoordinator().onDownloadCompleted(id);
                    }
                    if (mDownloadsSheet != null && mDownloadsSheet.isShowing()) {
                        mDownloadsSheet.refreshDownloads();
                    }
                }
            }
        };
        registerReceiver(mDownloadReceiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));

        applyTheme(mIsDarkMode);
        if (mDataStore != null && mDataStore.isFullscreenEnabled()) {
            setFullscreenMode(true);
        }
        if (mAgentLoop != null && mAgentFloatingView != null) {
            mAgentFloatingView.renderSessionChatStream(mAgentLoop.getActiveSession());
        }
        if (savedInstanceState == null) {
            handleIncomingIntent(getIntent());
        }
    }

    private void initViewportOverlays() {
        // 1. Tabs Overview (Tier 0)
        mTabsOverview = new TabsOverviewView(this, mController);
        mTabsOverview.setOnTabsOverviewListener(new TabsOverviewView.OnTabsOverviewListener() {
            @Override
            public void onOverviewShown() {
                mOverlayStack.notifyViewportShown(mTabsOverview);
                syncChromeLockUi();
            }

            @Override
            public void onOverviewClosed() {
                syncChromeLockUi();
            }
        });
        mCenterFrame.addView(mTabsOverview, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        mOverlayStack.registerViewport(mTabsOverview);

        // 2. Agent Loop & Floating Drawer (Tier 0)
        mAgentLoop = new AcidAgentLoop(this, mController, mSandboxTools, new AcidAgentLoop.AgentLoopListener() {
            private boolean mWasRunning = false;

            @Override
            public void onLoopStateChanged(boolean running, boolean pausedForTakeover, int step) {
                if (mAgentFloatingView != null) {
                    mAgentFloatingView.onLoopStateChanged(running, pausedForTakeover, step);
                }
                if (mWasRunning && !running && !pausedForTakeover) {
                    if (mAgentLoop != null && !mAgentLoop.isStopRequested()) {
                        if (mAgentFloatingView != null && !mAgentFloatingView.isShowing()) {
                            mAgentFloatingView.setHasUnread(true);
                        }
                    }
                }
                boolean startedNewRun = !mWasRunning && running;
                mWasRunning = running;
                if ((!running || startedNewRun) && mTakeoverBar != null) {
                    mTakeoverBar.clearActivitySummary();
                }
                if (mController != null) {
                    onModeChanged(mController.isDesktopMode(), mController.getControlMode(), mController.isSomEnabled());
                } else {
                    updateTopAgentButton(running, pausedForTakeover);
                }
            }

            @Override
            public void onSessionLoaded(AcidSessionStore.AgentSession session) {
                if (mAgentFloatingView != null) {
                    mAgentFloatingView.renderSessionChatStream(session);
                }
            }

            @Override
            public void onUiItemAdded(AcidSessionStore.UiMessageItem item) {
                if (mAgentFloatingView != null) {
                    mAgentFloatingView.appendUiMessageItemView(item, true);
                }
                if (mTakeoverBar != null && mTakeoverBar.onActivityItemAdded(item)) {
                    syncAgentBanner();
                }
            }

            @Override
            public void onUiItemUpdated(AcidSessionStore.UiMessageItem item) {
                if (mAgentFloatingView != null) {
                    mAgentFloatingView.updateUiMessageItem(item);
                }
                if (mTakeoverBar != null && mTakeoverBar.onActivityItemUpdated(item)) {
                    syncAgentBanner();
                }
            }

            @Override
            public void onContextUsageUpdated(int totalTokens, int promptTokens, int cachedTokens) {
                if (mAgentFloatingView != null) {
                    mAgentFloatingView.updateContextUsage(totalTokens, promptTokens, cachedTokens);
                }
            }
        });

        mAgentFloatingView = new AgentFloatingView(this, mAgentLoop, new AgentFloatingView.AgentHostCallback() {
            @Override
            public void onUnreadStateChanged(boolean hasUnread, boolean running, boolean pausedForTakeover) {
                updateTopAgentButton(running, pausedForTakeover);
            }

            @Override
            public void onOpenModelSelector() {
                if (mModelSelectorSheet != null) {
                    mOverlayStack.openRootModal(mModelSelectorSheet);
                }
            }

            @Override
            public void onOpenSessionsSheet() {
                if (mSessionsSheet != null) {
                    mOverlayStack.openRootModal(mSessionsSheet);
                }
            }

            @Override
            public void onFloatingShown() {
                mOverlayStack.notifyViewportShown(mAgentFloatingView);
                hideInAppToastImmediately();
            }

            @Override
            public void onPickAgentAttachments(int currentPendingCount) {
                if (currentPendingCount >= AgentAttachmentHelper.MAX_ATTACHMENTS) {
                    AcidFeedback.warn(BrowserActivity.this, "单次最多上传 " + AgentAttachmentHelper.MAX_ATTACHMENTS + " 个附件");
                    return;
                }
                try {
                    startActivityForResult(
                        AgentAttachmentHelper.buildAttachmentPickerIntent(true),
                        REQUEST_CODE_AGENT_ATTACH
                    );
                } catch (Exception e) {
                    try {
                        startActivityForResult(
                            AgentAttachmentHelper.buildAttachmentPickerIntent(false),
                            REQUEST_CODE_AGENT_ATTACH
                        );
                    } catch (Exception e2) {
                        Log.w(TAG, "No activity can handle agent attachment picker", e2);
                        AcidFeedback.warn(BrowserActivity.this, "没有找到可用的文件选择器");
                    }
                }
            }

            @Override
            public void onAgentInputFocusChanged(boolean focused) {
                mAgentInputFocused = focused;
                if (focused) {
                    hideInAppToastImmediately();
                }
                syncHumanUiInputFocus();
            }
        });
        mAgentFloatingView.setHeightProvider(new AgentFloatingView.HeightProvider() {
            @Override
            public int getAvailableHeight() {
                return mCenterFrame != null ? mCenterFrame.getHeight() : 0;
            }
        });
        mCenterFrame.addView(mAgentFloatingView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        mOverlayStack.registerViewport(mAgentFloatingView);
    }

    private void initModalSheets() {
        // 1. Agent Sessions
        mSessionsSheet = new AgentSessionsSheet(this, mAgentLoop, new AgentSessionsSheet.OnSessionActionListener() {
            @Override
            public void onSessionSwitched(String sessionId) {
                if (mAgentFloatingView != null && mAgentLoop != null) {
                    mAgentFloatingView.clearPendingAttachments(true);
                    mAgentFloatingView.renderSessionChatStream(mAgentLoop.getActiveSession());
                }
            }

            @Override
            public void onSessionCreated() {
                if (mAgentFloatingView != null && mAgentLoop != null) {
                    mAgentFloatingView.clearPendingAttachments(true);
                    mAgentFloatingView.renderSessionChatStream(mAgentLoop.getActiveSession());
                }
            }
        });
        attachModalSheet(mSessionsSheet);

        // 2. Bookmarks & History
        mBookmarksHistorySheet = new BookmarksHistorySheet(
            this, mDataStore, mController,
            new BookmarksHistorySheet.OnNavigateListener() {
                @Override
                public void onNavigateUrl(String url) {
                    mOverlayStack.dismissAllModals();
                    navigateFromSecondaryUi(url);
                }
            }
        );
        mBookmarksHistorySheet.setBookmarkIoListener(new BookmarksHistorySheet.BookmarkIoListener() {
            @Override
            public void onImportBookmarksRequested() {
                requestBookmarkImportPicker();
            }

            @Override
            public void onExportBookmarksRequested() {
                exportBookmarksToHtml();
            }
        });
        attachModalSheet(mBookmarksHistorySheet);

        // 3. Downloads Manager
        mDownloadsSheet = new DownloadsSheet(this, mController.getDownloadCoordinator());
        attachModalSheet(mDownloadsSheet);

        // 4. Download Confirmation
        mDownloadConfirmSheet = new DownloadConfirmSheet(this, mController.getDownloadCoordinator());
        attachModalSheet(mDownloadConfirmSheet);

        // 5. About & OTA Update
        mAboutSheet = new AboutSheet(this, new AboutSheet.OnAboutActionListener() {
            @Override
            public void onNavigateToUrl(String url) {
                mOverlayStack.dismissAllModals();
                navigateFromSecondaryUi(url);
            }

            @Override
            public void onStartApkDownload(String url, String fileName) {
                mOverlayStack.dismissAllModals();
                if (mController != null) {
                    mController.getDownloadCoordinator().startDownload(
                        url, fileName, null, null,
                        "application/vnd.android.package-archive", 0
                    );
                }
            }
        });
        attachModalSheet(mAboutSheet);

        // 6. Userscripts Manager & Installer
        mUserscriptSheet = new UserscriptSheet(
            this, mController.getUserscriptManager(),
            new UserscriptSheet.OnScriptActionListener() {
                @Override
                public void onRunScript(UserscriptMeta meta) {
                    if (mController != null) {
                        boolean ok = mController.runUserscriptNow(meta);
                        if (ok) {
                            AcidFeedback.ok(BrowserActivity.this, "已执行「" + meta.name + "」");
                        } else {
                            AcidFeedback.warn(
                                BrowserActivity.this,
                                "「" + meta.name + "」不适用于当前页面 (" + meta.describeScope() + ")"
                            );
                        }
                    }
                }

                @Override
                public void onScriptsChanged() {
                    updateMenuSheetCards();
                }

                @Override
                public void onQueryCommands(UserscriptManager.MenuCommandsCallback cb) {
                    if (mController != null) mController.queryUserscriptCommands(cb);
                }

                @Override
                public void onRunCommand(UserscriptManager.MenuCommand cmd) {
                    if (mController != null) mController.runUserscriptCommand(cmd);
                }

                @Override
                public void onExportScript(UserscriptMeta meta) {
                    UserscriptTransferHelper.exportSingleAndPromptShare(
                        BrowserActivity.this,
                        mController,
                        mController != null ? mController.getUserscriptManager() : null,
                        meta,
                        mIsDarkMode
                    );
                }

                @Override
                public void onExportScripts(java.util.List<UserscriptMeta> scripts) {
                    UserscriptTransferHelper.exportBatchAndPromptShare(
                        BrowserActivity.this,
                        mController,
                        mController != null ? mController.getUserscriptManager() : null,
                        scripts,
                        mIsDarkMode
                    );
                }
            }
        );
        attachModalSheet(mUserscriptSheet);

        mSkillSheet = new SkillSheet(this, mController != null ? mController.getSkillManager() : null);
        attachModalSheet(mSkillSheet);

        // 7. AdBlock Engine
        mAdBlockSheet = new AdBlockSheet(
            this,
            AdBlockManager.getInstance(this),
            new AdBlockSheet.OnAdBlockStateChangeListener() {
                @Override
                public void onAdBlockStateChanged(boolean enabled) {
                    updateShieldVisual();
                    updateMenuSheetCards();
                    if (mSettingsSheet != null) {
                        mSettingsSheet.refresh();
                    }
                }
            }
        );
        attachModalSheet(mAdBlockSheet);

        // 8. Model Provider Configuration
        mProviderConfigSheet = new ModelProviderConfigSheet(
            this, mAgentLoop.getModelStore(),
            new ModelProviderConfigSheet.OnConfigChangeListener() {
                @Override
                public void onProviderConfigChanged() {
                    if (mAgentFloatingView != null) {
                        mAgentFloatingView.refreshAgentStatusLabel();
                    }
                    updateMenuSheetCards();
                }
            }
        );
        attachModalSheet(mProviderConfigSheet);

        // 9. Session Model & Reasoning Effort Selector
        mModelSelectorSheet = new AgentModelSelectorSheet(
            this, mAgentLoop.getModelStore(),
            new AgentModelSelectorSheet.ModelSelectorListener() {
                @Override
                public void onOpenModelProviderConfig() {
                    mOverlayStack.pushModal(mModelSelectorSheet, mProviderConfigSheet);
                }

                @Override
                public void onModelConfigChanged() {
                    if (mAgentFloatingView != null) {
                        mAgentFloatingView.refreshAgentStatusLabel();
                    }
                    updateMenuSheetCards();
                }
            }
        );
        attachModalSheet(mModelSelectorSheet);

        // 10. MCP Control Gateway & Security Sheet
        mMcpSheet = new McpSheet(
            this, mDataStore, mHttpServer,
            new McpSheet.OnMcpActionListener() {
                @Override
                public void onToggleMcpServer(boolean enable) {
                    if (enable) {
                        startMcpServerInternal();
                    } else {
                        stopMcpServerInternal();
                    }
                }

                @Override
                public void onRestartMcpServer() {
                    restartMcpServerInternal();
                }
            }
        );
        attachModalSheet(mMcpSheet);

        // 11. Settings Center (Hierarchical L1/L2)
        mSettingsSheet = new BrowserSettingsSheet(
            this, mDataStore,
            new BrowserSettingsSheet.OnSettingsActionListener() {
                @Override
                public void onOpenModelConfig() {
                    mOverlayStack.pushModal(mSettingsSheet, mProviderConfigSheet);
                }

                @Override
                public void onOpenMcp() {
                    mOverlayStack.pushModal(mSettingsSheet, mMcpSheet);
                }

                @Override
                public void onOpenAgentFloatingWindow() {
                    mOverlayStack.dismissAllModals();
                    mAgentFloatingView.show();
                }

                @Override
                public void onOpenAdBlock() {
                    mOverlayStack.pushModal(mSettingsSheet, mAdBlockSheet);
                }

                @Override
                public void onOpenUserscripts() {
                    mOverlayStack.pushModal(mSettingsSheet, mUserscriptSheet);
                }

                @Override
                public void onOpenSkills() {
                    mOverlayStack.pushModal(mSettingsSheet, mSkillSheet);
                }

                @Override
                public void onOpenAbout() {
                    mOverlayStack.pushModal(mSettingsSheet, mAboutSheet);
                }

                @Override
                public void onClearDataRequested(
                    final boolean clearCache,
                    final boolean clearCookies,
                    final boolean clearHistory,
                    final boolean clearStorage,
                    final boolean clearWorkspace
                ) {
                    if (mDataStore == null) return;
                    if (clearCache && mController != null) {
                        mController.clearAllCache();
                    }
                    if (clearHistory && mController != null) {
                        mController.clearAllHistory();
                    }
                    boolean clearedStorageOnUi = false;
                    if (clearStorage) {
                        try {
                            android.webkit.WebStorage.getInstance().deleteAllData();
                            android.webkit.GeolocationPermissions.getInstance().clearAll();
                            clearedStorageOnUi = true;
                        } catch (Exception e) {
                            Log.w(TAG, "Failed to clear web storage", e);
                        }
                    }
                    final boolean finalClearedStorage = clearedStorageOnUi;
                    final java.io.File wsDir = (clearWorkspace && mController != null)
                        ? mController.getWorkspaceDir() : null;
                    final BrowserDataStore dataStore = mDataStore;
                    AcidAsync.run(new AcidAsync.Task<int[]>() {
                        @Override
                        public int[] execute() {
                            int wsDeleted = 0;
                            if (clearWorkspace && wsDir != null) {
                                wsDeleted = dataStore.clearWorkspaceTempFiles(wsDir);
                            }
                            int cleaned = dataStore.clearBrowsingData(
                                null, clearCache, clearCookies, clearHistory, false, false
                            );
                            if (finalClearedStorage) {
                                cleaned++;
                            }
                            if (clearWorkspace && wsDir != null) {
                                cleaned++;
                            }
                            return new int[] { cleaned, wsDeleted };
                        }
                    }, new AcidAsync.Callback<int[]>() {
                        @Override
                        public void onSuccess(int[] result) {
                            if (isFinishing() || isDestroyed()) return;
                            int cleaned = (result != null && result.length > 0) ? result[0] : 0;
                            int wsDeleted = (result != null && result.length > 1) ? result[1] : 0;
                            if (mSettingsSheet != null) mSettingsSheet.refresh();
                            String msg;
                            if (clearWorkspace) {
                                String wsDetail = wsDeleted > 0
                                    ? ("清理 " + wsDeleted + " 个工作区临时项")
                                    : "工作区无临时残留";
                                msg = "已清除 " + cleaned + " 类数据 (" + wsDetail + "，配置与脚本已保留)";
                            } else {
                                msg = "已清除所选浏览数据 (" + cleaned + " 类)";
                            }
                            AcidFeedback.ok(BrowserActivity.this, msg);
                        }

                        @Override
                        public void onError(Exception e) {
                            if (isFinishing() || isDestroyed()) return;
                            AcidFeedback.error(BrowserActivity.this, "清除浏览数据失败");
                        }
                    });
                }

                @Override
                public void onClearWorkspaceOnlyRequested() {
                    if (mController == null) return;
                    final java.io.File wsDir = mController.getWorkspaceDir();
                    AcidAsync.run(new AcidAsync.Task<Integer>() {
                        @Override
                        public Integer execute() {
                            return Integer.valueOf(mDataStore.clearWorkspaceTempFiles(wsDir));
                        }
                    }, new AcidAsync.Callback<Integer>() {
                        @Override
                        public void onSuccess(Integer cleanedObj) {
                            int cleaned = cleanedObj != null ? cleanedObj.intValue() : 0;
                            String msg = cleaned > 0
                                ? ("已清理 AI 工作区 (" + cleaned + " 个临时项，settings.json 与脚本已保留)")
                                : "AI 工作区当前无临时残留 (settings.json 与脚本已安全保留)";
                            AcidFeedback.ok(BrowserActivity.this, msg);
                        }

                        @Override
                        public void onError(Exception e) {
                            AcidFeedback.error(BrowserActivity.this, "清理 AI 工作区失败");
                        }
                    });
                }

                @Override
                public void onHomeUrlChanged(int type, String customUrl) {
                    if (mController != null) {
                        mController.loadUrl(mController.getHomeUrl());
                    }
                }

                @Override
                public void onWebDebuggingChanged(boolean enabled) {
                    if (mController != null) {
                        mController.setWebDebuggingEnabled(enabled);
                    }
                    AcidFeedback.info(
                        BrowserActivity.this,
                        enabled ? "已开启网页远程调试" : "已关闭网页远程调试"
                    );
                }

                @Override
                public void onBashToolEnabledChanged(boolean enabled) {
                    if (mHttpServer != null && mHttpServer.isRunning() && !mHttpServer.isBrowserOnlyEnabled()) {
                        mHttpServer.notifyToolsListChanged();
                    }
                    AcidFeedback.info(
                        BrowserActivity.this,
                        enabled ? "已开启 bash 工具" : "已关闭 bash 工具"
                    );
                }

                @Override
                public void onDoNotTrackChanged(boolean enabled) {
                    AcidFeedback.info(
                        BrowserActivity.this,
                        enabled ? "已开启 DNT 请求" : "已关闭 DNT 请求"
                    );
                }

                @Override
                public void onBlockImagesChanged(boolean enabled) {
                    if (mController != null) {
                        mController.setBlockImages(enabled);
                    }
                    AcidFeedback.info(
                        BrowserActivity.this,
                        enabled ? "已开启无图省流模式" : "已恢复正常图片加载"
                    );
                }

                @Override
                public void onLanguageChanged(int langIndex) {
                    applyLanguageHotSwitch();
                }

                @Override
                public void onThemeModeChanged(int themeMode) {
                    applyResolvedTheme(null);
                    updateMenuSheetCards();
                }

                @Override
                public void onWebTextZoomChanged(int zoom) {
                    if (mController != null) {
                        mController.setWebTextZoom(zoom);
                    }
                }

                @Override
                public void onImportBookmarksRequested() {
                    requestBookmarkImportPicker();
                }

                @Override
                public void onExportBookmarksRequested() {
                    exportBookmarksToHtml();
                }

                @Override
                public void onTestWebDavRequested(
                    WebDavClient.WebDavConfig config,
                    BrowserBackupManager.BackupResultCallback callback
                ) {
                    BrowserBackupManager.testConnectionAsync(BrowserActivity.this, config, callback);
                }

                @Override
                public void onWebDavUploadRequested(BrowserBackupManager.BackupResultCallback callback) {
                    BrowserBackupManager.uploadToWebDavAsync(
                        BrowserActivity.this,
                        createBackupWorkspaceTarget(),
                        WebDavClient.loadConfig(BrowserActivity.this),
                        WebDavClient.loadSyncSelection(BrowserActivity.this),
                        callback
                    );
                }

                @Override
                public void onWebDavRestoreRequested(
                    boolean overwriteMode,
                    BrowserBackupManager.BackupResultCallback callback
                ) {
                    BrowserBackupManager.restoreFromWebDavAsync(
                        BrowserActivity.this,
                        createBackupWorkspaceTarget(),
                        WebDavClient.loadConfig(BrowserActivity.this),
                        WebDavClient.loadSyncSelection(BrowserActivity.this),
                        overwriteMode,
                        new Runnable() {
                            @Override
                            public void run() {
                                applyFullBackupRestoreUiRefresh();
                            }
                        },
                        callback
                    );
                }

                @Override
                public void onExportLocalBackupZipRequested(BrowserBackupManager.BackupResultCallback callback) {
                    BrowserBackupManager.exportLocalZipAndShare(
                        BrowserActivity.this,
                        mController,
                        createBackupWorkspaceTarget(),
                        WebDavClient.loadSyncSelection(BrowserActivity.this),
                        mIsDarkMode,
                        callback
                    );
                }

                @Override
                public void onImportLocalBackupZipRequested(boolean overwriteMode) {
                    mPendingZipRestoreOverwrite = overwriteMode;
                    BrowserBackupManager.startZipImportPicker(BrowserActivity.this, REQUEST_CODE_IMPORT_BACKUP_ZIP);
                }
            }
        );
        attachModalSheet(mSettingsSheet);

        // 11. Bottom Main Menu Sheet
        mMenuSheet = new BrowserMenuSheet(this, new BrowserMenuSheet.MenuActionListener() {
            @Override
            public void onToggleDarkMode() {
                toggleDarkMode();
            }

            @Override
            public void onToggleIncognitoMode() {
                toggleIncognitoMode();
            }

            @Override
            public void onOpenBookmarks() {
                BrowserController.TabSession cur = mController.getActiveTab();
                mBookmarksHistorySheet.prepareTab(
                    BookmarksHistorySheet.TAB_BOOKMARKS,
                    cur != null ? cur.title : "",
                    cur != null ? cur.url : ""
                );
                mOverlayStack.openRootModal(mBookmarksHistorySheet);
            }

            @Override
            public void onOpenHistory() {
                BrowserController.TabSession cur = mController.getActiveTab();
                mBookmarksHistorySheet.prepareTab(
                    BookmarksHistorySheet.TAB_HISTORY,
                    cur != null ? cur.title : "",
                    cur != null ? cur.url : ""
                );
                mOverlayStack.openRootModal(mBookmarksHistorySheet);
            }

            @Override
            public void onToggleDesktopMode() {
                boolean nextDesktop = !mController.isDesktopMode();
                mController.setDesktopMode(nextDesktop, true);
                updateMenuSheetCards();
                AcidFeedback.info(
                    BrowserActivity.this,
                    nextDesktop ? "已切换为电脑端视口 (1280px)" : "已切换为移动端视口"
                );
            }

            @Override
            public void onOpenDownloads() {
                mOverlayStack.openRootModal(mDownloadsSheet);
            }

            @Override
            public void onOpenAgentFloatingWindow() {
                mAgentFloatingView.toggle();
            }

            @Override
            public void onOpenModelProviderConfig() {
                mOverlayStack.openRootModal(mProviderConfigSheet);
            }

            @Override
            public void onOpenAbout() {
                mOverlayStack.openRootModal(mAboutSheet);
            }

            @Override
            public void onOpenMcp() {
                if (mMcpSheet != null) {
                    mOverlayStack.openRootModal(mMcpSheet);
                }
            }

            @Override
            public void onOpenUserscripts() {
                mOverlayStack.openRootModal(mUserscriptSheet);
            }

            @Override
            public void onOpenSkills() {
                mOverlayStack.openRootModal(mSkillSheet);
            }

            @Override
            public void onOpenAdBlock() {
                mOverlayStack.openRootModal(mAdBlockSheet);
            }

            @Override
            public void onOpenSettings() {
                mSettingsSheet.setMcpRunning(mHttpServer != null && mHttpServer.isRunning());
                mOverlayStack.openRootModal(mSettingsSheet);
            }

            @Override
            public void onToggleFullscreenMode() {
                toggleFullscreenMode();
            }
        }, mDataStore);
        attachModalSheet(mMenuSheet);
    }

    private void attachModalSheet(AcidBottomSheetView sheet) {
        mRootContainer.addView(sheet, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        mOverlayStack.registerModal(sheet);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    /**
     * Enforces HTTP(S)-only scheme allowlist for external {@code ACTION_VIEW} Intents so exported
     * explicit Intents can never inject {@code javascript:}, {@code file://}, or {@code data:} URIs.
     */
    public static boolean isSafeExternalViewUri(String rawUri) {
        if (rawUri == null) return false;
        String trimmed = rawUri.trim();
        if (trimmed.isEmpty()) return false;
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
            return;
        }
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            Uri data = intent.getData();
            if (data != null && mController != null) {
                String targetUrl = data.toString();
                if (!isSafeExternalViewUri(targetUrl)) {
                    android.util.Log.w("AcidBrowserAct", "Blocked unsafe external Intent URI scheme: " + targetUrl);
                    return;
                }
                BrowserController.TabSession active = mController.getActiveTab();
                boolean reuseInitialHome = !isChromeLockedByAgent()
                    && active != null
                    && mController.getTabs().size() == 1
                    && mController.isHomeUrl(active.url);
                if (reuseInitialHome || (!isChromeLockedByAgent() && !BrowserController.canOpenScriptedTab(mController.getTabs().size()))) {
                    mController.loadUrl(targetUrl);
                } else {
                    mController.createNewTab(targetUrl, true);
                }
            }
        }
    }

    private int dp(float v) {
        return AcidTheme.dp(this, v);
    }

    // =========================================================================
    // Browser Chrome Construction (Top Bar, Viewport, Takeover Banner, Toolbar)
    // =========================================================================

    private View buildContentView() {
        mRootContainer = new WindowPixelCopyCapturer.MaskingFrameLayout(this);
        mRootContainer.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        mMainContentLayout = new LinearLayout(this);
        mMainContentLayout.setOrientation(LinearLayout.VERTICAL);
        mMainContentLayout.setBackgroundColor(AcidTheme.LIGHT_BG);
        // Act as non-editor focus sink so clearFocus()/GONE never bounces into mEtUrl or WebView
        mMainContentLayout.setFocusable(true);
        mMainContentLayout.setFocusableInTouchMode(true);
        mMainContentLayout.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);

        // --- Top Bar ---
        mTopBar = new LinearLayout(this);
        mTopBar.setOrientation(LinearLayout.HORIZONTAL);
        mTopBar.setGravity(Gravity.CENTER_VERTICAL);
        mTopBar.setPadding(dp(8), dp(6), dp(8), dp(6));

        mShieldBox = new LinearLayout(this);
        mShieldBox.setGravity(Gravity.CENTER);
        mShieldBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        mShieldBox.setClickable(true);
        mShieldBox.setFocusable(true);
        mBtnShield = new AcidIcons.SvgIconView(this, AcidIcons.ICON_SHIELD, AcidTheme.LIGHT_ACCENT, 18);
        mShieldBox.addView(mBtnShield);
        mShieldBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (blockIfChromeLocked()) return;
                if (mAdBlockSheet != null) {
                    mOverlayStack.openRootModal(mAdBlockSheet);
                }
            }
        });
        mTopBar.addView(mShieldBox);

        mSearchContainer = new LinearLayout(this);
        mSearchContainer.setOrientation(LinearLayout.HORIZONTAL);
        mSearchContainer.setGravity(Gravity.CENTER_VERTICAL);
        mSearchContainer.setPadding(dp(10), dp(2), dp(4), dp(2));

        mSearchIcon = new AcidIcons.SvgIconView(this, AcidIcons.ICON_SEARCH, AcidTheme.LIGHT_MUTED, 14);
        mSearchContainer.addView(mSearchIcon);

        mEtUrl = new EditText(this);
        mEtUrl.setSingleLine(true);
        mEtUrl.setHint(AcidLocale.tr("搜索或输入网址..."));
        mEtUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_BODY);
        mEtUrl.setBackgroundColor(Color.TRANSPARENT);
        mEtUrl.setPadding(dp(6), dp(4), dp(6), dp(4));
        mEtUrl.setImeOptions(EditorInfo.IME_ACTION_GO);
        mEtUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        mEtUrl.setSelectAllOnFocus(true);
        View.OnClickListener lockedUrlClickGuard = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                blockIfChromeLocked();
            }
        };
        mSearchContainer.setOnClickListener(lockedUrlClickGuard);
        mEtUrl.setOnClickListener(lockedUrlClickGuard);
        mEtUrl.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                mUrlBarFocused = hasFocus;
                if (hasFocus) {
                    hideInAppToastImmediately();
                }
                syncHumanUiInputFocus();
            }
        });
        mEtUrl.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    if (blockIfChromeLocked()) return true;
                    AcidTheme.hideKeyboard(BrowserActivity.this);
                    if (mTabsOverview != null && mTabsOverview.isShowing()) {
                        mTabsOverview.dismiss();
                    }
                    mController.loadUrl(mEtUrl.getText().toString());
                    BrowserController.TabSession tab = mController.getActiveTab();
                    if (tab != null && tab.webView != null && tab.webView.isFocusable()) {
                        tab.webView.requestFocus();
                    } else if (mMainContentLayout != null) {
                        mMainContentLayout.requestFocus();
                    } else {
                        mEtUrl.clearFocus();
                    }
                    return true;
                }
                return false;
            }
        });
        mSearchContainer.addView(mEtUrl, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ));

        mReloadBox = new LinearLayout(this);
        mReloadBox.setGravity(Gravity.CENTER);
        mReloadBox.setClickable(true);
        mReloadBox.setFocusable(true);
        mBtnReload = new AcidIcons.SvgIconView(this, AcidIcons.ICON_RELOAD, AcidTheme.LIGHT_MUTED, 17);
        mBtnReload.setStrokeWidthDp(1.5f);
        mReloadBox.addView(mBtnReload);
        mReloadBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (blockIfChromeLocked()) return;
                BrowserController.TabSession tab = mController.getActiveTab();
                if (tab != null) {
                    if (tab.isLoading) {
                        tab.webView.stopLoading();
                    } else {
                        tab.webView.reload();
                    }
                }
            }
        });
        mSearchContainer.addView(mReloadBox, new LinearLayout.LayoutParams(dp(36), dp(32)));

        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        searchLp.setMargins(dp(4), 0, dp(4), 0);
        mTopBar.addView(mSearchContainer, searchLp);

        // Agent Trigger Button
        mBtnTopAgent = new FrameLayout(this);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        btnLp.gravity = Gravity.CENTER_VERTICAL;
        btnLp.leftMargin = dp(2);
        mBtnTopAgent.setLayoutParams(btnLp);
        mBtnTopAgent.setClickable(true);
        mBtnTopAgent.setFocusable(true);

        int iconSize = dp(19);
        mIconTopAgent = new AcidIcons.SvgIconView(this, AcidIcons.ICON_AGENT, AcidTheme.LIGHT_ICON, 19);
        mBtnTopAgent.addView(mIconTopAgent, new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));

        mAgentUnreadBadge = new TextView(this);
        mAgentUnreadBadge.setText("!");
        mAgentUnreadBadge.setTextColor(Color.WHITE);
        mAgentUnreadBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_MICRO);
        mAgentUnreadBadge.setTypeface(Typeface.DEFAULT_BOLD);
        mAgentUnreadBadge.setGravity(Gravity.CENTER);
        int badgeSize = dp(13);
        mAgentUnreadBadge.setBackground(AcidTheme.pillBg(this, AcidTheme.COLOR_RED, Color.WHITE, AcidTheme.RADIUS_PILL));
        mAgentUnreadBadge.setLayoutParams(new FrameLayout.LayoutParams(
            badgeSize, badgeSize, Gravity.TOP | Gravity.END
        ));
        mAgentUnreadBadge.setVisibility(View.GONE);
        mBtnTopAgent.addView(mAgentUnreadBadge);

        mBtnTopAgent.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mAgentFloatingView != null) {
                    mAgentFloatingView.toggle();
                }
            }
        });
        mTopBar.addView(mBtnTopAgent);

        mMainContentLayout.addView(mTopBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        mTopBarDivider = new View(this);
        mMainContentLayout.addView(mTopBarDivider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ));

        mProgressBar = new View(this);
        mProgressBar.setVisibility(View.INVISIBLE);
        mProgressBar.setPivotX(0f);
        mProgressBar.setScaleX(0f);
        mMainContentLayout.addView(mProgressBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(2)
        ));

        mTakeoverBar = new AgentBannerView(this, new AgentBannerView.OnBannerActionListener() {
            @Override
            public void onBannerActionClicked() {
                handleTakeoverBannerAction();
            }
        });
        mMainContentLayout.addView(mTakeoverBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // --- Center Viewport ---
        mCenterFrame = new WindowPixelCopyCapturer.MaskingFrameLayout(this);
        mWebViewContainer = new FrameLayout(this);
        mOverlayView = new AgentOverlayView(this);
        mOverlayView.setDelegateAgentBorderToChromeOverlay(true);
        mCenterFrame.addView(mWebViewContainer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        mCenterFrame.setPrimaryChild(mWebViewContainer);
        mCenterFrame.addView(mOverlayView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        mCenterFrame.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int oldH = oldBottom - oldTop;
                int newH = bottom - top;
                if (newH > 0 && newH != oldH && mAgentFloatingView != null && mAgentFloatingView.isShowing()) {
                    mAgentFloatingView.updateFloatingWindowPosition(oldH > 0);
                }
            }
        });

        mMainContentLayout.addView(mCenterFrame, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        // --- Bottom 5-Button Toolbar ---
        mBottomDivider = new View(this);
        mMainContentLayout.addView(mBottomDivider, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ));

        mBottomBar = buildBottomToolbar();
        mMainContentLayout.addView(mBottomBar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ));

        mRootContainer.addView(mMainContentLayout, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        mRootContainer.setPrimaryChild(mMainContentLayout);

        mLockBorderOverlay = new AgentLockChromeOverlay(this);
        mLockBorderOverlay.attachTrackedViews(
            mRootContainer,
            mMainContentLayout,
            mTopBar,
            mSearchContainer,
            mBtnTopAgent,
            mTakeoverBar,
            mCenterFrame,
            mBottomBar,
            mBtnTabs
        );
        mRootContainer.addView(mLockBorderOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        View.OnLayoutChangeListener lockOutlineSyncListener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (mLockBorderOverlay != null && mLockBorderOverlay.getVisibility() == View.VISIBLE) {
                    mLockBorderOverlay.invalidateOutlineGeometry();
                }
            }
        };
        mMainContentLayout.addOnLayoutChangeListener(lockOutlineSyncListener);
        mTopBar.addOnLayoutChangeListener(lockOutlineSyncListener);
        mTakeoverBar.addOnLayoutChangeListener(lockOutlineSyncListener);
        mCenterFrame.addOnLayoutChangeListener(lockOutlineSyncListener);
        mBottomBar.addOnLayoutChangeListener(lockOutlineSyncListener);

        // Video / CustomView Fullscreen layer
        mCustomViewContainer = new FrameLayout(this);
        mCustomViewContainer.setBackgroundColor(Color.BLACK);
        mCustomViewContainer.setVisibility(View.GONE);
        mRootContainer.addView(mCustomViewContainer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Floating Exit Fullscreen pill button
        mBtnExitFullscreen = buildExitFullscreenButton();
        mBtnExitFullscreen.setVisibility(View.GONE);
        FrameLayout.LayoutParams exitLp = new FrameLayout.LayoutParams(
            dp(42), dp(42), Gravity.BOTTOM | Gravity.END
        );
        exitLp.rightMargin = dp(16);
        exitLp.bottomMargin = dp(24);
        mRootContainer.addView(mBtnExitFullscreen, exitLp);

        mInAppToastView = buildInAppToastView();
        mInAppToastView.setVisibility(View.GONE);
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
        );
        toastLp.leftMargin = dp(20);
        toastLp.rightMargin = dp(20);
        toastLp.bottomMargin = dp(60);
        mRootContainer.addView(mInAppToastView, toastLp);

        if (Build.VERSION.SDK_INT >= 30) {
            mRootContainer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                    boolean activeFullscreen = mIsFullscreenMode
                        || (mController != null && mController.isCustomViewShowing());
                    int bottomPad = 0;
                    if (activeFullscreen && mCustomViewContainer.getVisibility() != View.VISIBLE) {
                        bottomPad = extractImeBottomInset(insets);
                    }
                    if (v.getPaddingBottom() != bottomPad || v.getPaddingTop() != 0) {
                        v.setPadding(0, 0, 0, bottomPad);
                    }
                    return v.onApplyWindowInsets(insets);
                }
            });
        }

        return mRootContainer;
    }

    private FrameLayout buildExitFullscreenButton() {
        FrameLayout btn = new FrameLayout(this);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setBackground(AcidTheme.pillBg(this, AcidTheme.FULLSCREEN_EXIT_BG, AcidTheme.FULLSCREEN_EXIT_STROKE, dp(21)));
        AcidIcons.SvgIconView icon = new AcidIcons.SvgIconView(this, AcidIcons.ICON_FULLSCREEN_EXIT, Color.WHITE, 20);
        btn.addView(icon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setFullscreenMode(false);
            }
        });
        return btn;
    }

    private TextView buildInAppToastView() {
        TextView tv = new TextView(this) {
            @Override
            public boolean onTouchEvent(android.view.MotionEvent event) {
                return false; // Strictly touch-transparent so underlying controls/inputs are never blocked
            }
        };
        tv.setClickable(false);
        tv.setFocusable(false);
        tv.setFocusableInTouchMode(false);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_CAPTION);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setMaxLines(4);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(14), dp(9), dp(14), dp(9));
        tv.setElevation(dp(8));
        styleInAppToastView(tv, AcidFeedback.LEVEL_INFO);
        return tv;
    }

    private void styleInAppToastView(TextView tv, int level) {
        if (tv == null) return;
        int bg = AcidTheme.toastBg(mIsDarkMode);
        int stroke;
        if (level == AcidFeedback.LEVEL_OK) {
            stroke = AcidTheme.COLOR_GREEN;
        } else if (level == AcidFeedback.LEVEL_WARN) {
            stroke = AcidTheme.COLOR_AMBER;
        } else if (level == AcidFeedback.LEVEL_ERROR) {
            stroke = AcidTheme.COLOR_RED;
        } else {
            stroke = AcidTheme.toastStroke(mIsDarkMode);
        }
        tv.setBackground(AcidTheme.cardBorderBg(this, bg, stroke, 1, AcidTheme.RADIUS_CARD));
        tv.setTextColor(AcidTheme.TOAST_TEXT);
    }

    private boolean renderInAppToast(String translatedMessage, int level, long durationMs) {
        if (mInAppToastView == null || mRootContainer == null) return false;
        boolean destroyed = isDestroyed();
        if (!AcidFeedback.isInAppHostEligible(isFinishing(), destroyed, hasWindowFocus())) {
            return false;
        }
        mInAppToastLevel = level;
        styleInAppToastView(mInAppToastView, level);
        mInAppToastView.setText(translatedMessage);

        boolean placeAtTop = shouldPlaceInAppToastAtTop(
            mAgentFloatingView != null && mAgentFloatingView.isShowing(),
            mAgentInputFocused,
            mUrlBarFocused
        );
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mInAppToastView.getLayoutParams();
        if (lp != null) {
            int desiredGravity = (placeAtTop ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL;
            int desiredTop = placeAtTop ? dp(56) : 0;
            int desiredBottom = placeAtTop ? 0 : dp(60);
            if (lp.gravity != desiredGravity || lp.topMargin != desiredTop || lp.bottomMargin != desiredBottom) {
                lp.gravity = desiredGravity;
                lp.topMargin = desiredTop;
                lp.bottomMargin = desiredBottom;
                mInAppToastView.setLayoutParams(lp);
            }
        }

        mInAppToastView.removeCallbacks(mHideInAppToastRunnable);
        mInAppToastView.animate().cancel();
        mInAppToastView.setAlpha(0f);
        mInAppToastView.setVisibility(View.VISIBLE);
        mInAppToastView.bringToFront();
        mInAppToastView.animate().alpha(1f).setDuration(120L).start();
        mInAppToastView.postDelayed(mHideInAppToastRunnable, Math.max(800L, durationMs));
        return true;
    }

    private void hideInAppToastAnimated() {
        if (mInAppToastView == null || mInAppToastView.getVisibility() != View.VISIBLE) return;
        mInAppToastView.animate().cancel();
        mInAppToastView.animate()
            .alpha(0f)
            .setDuration(120L)
            .withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (mInAppToastView != null) {
                        mInAppToastView.setVisibility(View.GONE);
                    }
                }
            })
            .start();
    }

    private void hideInAppToastImmediately() {
        if (mInAppToastView == null) return;
        mInAppToastView.removeCallbacks(mHideInAppToastRunnable);
        mInAppToastView.animate().cancel();
        mInAppToastView.setAlpha(1f);
        mInAppToastView.setVisibility(View.GONE);
    }

    private void handleTakeoverBannerAction() {
        if (mController == null) return;
        int cur = mController.getControlMode();
        if (cur == AgentOverlayView.MODE_TAKEOVER_REQUESTED) {
            if (mAgentLoop != null && mAgentLoop.isPausedForTakeover()) {
                mAgentLoop.resumeFromTakeover();
            } else if (mAgentLoop == null || !mAgentLoop.isRunning()) {
                mController.setControlMode(AgentOverlayView.MODE_HUMAN, "");
            }
            return;
        }
        if (cur == AgentOverlayView.MODE_AGENT) {
            boolean isDrivingCurrent = mController.isAgentDrivingCurrentTab();
            if (!isDrivingCurrent) {
                int boundTabId = mController.getAgentBoundTabId();
                if (boundTabId > 0) {
                    mController.switchToTab(boundTabId);
                }
                return;
            }
            if (mAgentLoop != null && mAgentLoop.isRunning()) {
                mAgentLoop.pauseForTakeover("用户主动接管");
            } else {
                mController.setControlMode(AgentOverlayView.MODE_HUMAN, "");
            }
            return;
        }
        if (mAgentLoop != null && mAgentLoop.isRunning()) {
            if (!mController.isAgentDrivingCurrentTab()) {
                int boundTabId = mController.getAgentBoundTabId();
                if (boundTabId > 0) {
                    mController.switchToTab(boundTabId);
                    return;
                }
            }
            if (mAgentFloatingView != null) {
                mAgentFloatingView.toggle();
            }
            return;
        }
        boolean hasActiveAutomation = (mHttpServer != null && mHttpServer.isRunning());
        mController.setControlMode(
            hasActiveAutomation ? AgentOverlayView.MODE_AGENT : AgentOverlayView.MODE_HUMAN,
            ""
        );
    }

    private LinearLayout buildBottomToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        mBtnBack = createBottomTabItem();
        mIconBack = new AcidIcons.SvgIconView(this, AcidIcons.ICON_BACK, AcidTheme.LIGHT_ICON_DISABLED, 20);
        mBtnBack.addView(mIconBack);
        mBtnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mTabsOverview != null && mTabsOverview.isShowing()) {
                    mTabsOverview.dismiss();
                    return;
                }
                if (blockIfChromeLocked()) return;
                BrowserController.TabSession tab = mController != null ? mController.getActiveTab() : null;
                if (mController != null && mController.canTabGoBack(tab)) {
                    tab.webView.goBack();
                }
            }
        });
        bar.addView(mBtnBack, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        mBtnForward = createBottomTabItem();
        mIconForward = new AcidIcons.SvgIconView(this, AcidIcons.ICON_FORWARD, AcidTheme.LIGHT_ICON_DISABLED, 20);
        mBtnForward.addView(mIconForward);
        mBtnForward.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mTabsOverview != null && mTabsOverview.isShowing()) {
                    mTabsOverview.dismiss();
                    return;
                }
                if (blockIfChromeLocked()) return;
                BrowserController.TabSession tab = mController.getActiveTab();
                if (tab != null && tab.webView.canGoForward()) {
                    tab.webView.goForward();
                }
            }
        });
        bar.addView(mBtnForward, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        mBtnHome = createBottomTabItem();
        mIconHome = new AcidIcons.SvgIconView(this, AcidIcons.ICON_HOME, AcidTheme.LIGHT_ICON, 21);
        mBtnHome.addView(mIconHome);
        mBtnHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mTabsOverview != null && mTabsOverview.isShowing()) {
                    mTabsOverview.dismiss();
                    return;
                }
                if (blockIfChromeLocked()) return;
                mController.loadUrl(mController.getHomeUrl());
            }
        });
        bar.addView(mBtnHome, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        mBtnTabs = createBottomTabItem();
        mIconTabs = new AcidIcons.TabBoxView(this, AcidTheme.LIGHT_ICON, 18);
        mBtnTabs.addView(mIconTabs);
        mBtnTabs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mTabsOverview != null) {
                    mTabsOverview.toggle();
                }
            }
        });
        bar.addView(mBtnTabs, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        mBtnMenu = createBottomTabItem();
        mIconMenu = new AcidIcons.SvgIconView(this, AcidIcons.ICON_MENU, AcidTheme.LIGHT_ICON, 20);
        mBtnMenu.addView(mIconMenu);
        mBtnMenu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (blockIfChromeLocked()) return;
                if (mMenuSheet != null) {
                    if (mMenuSheet.isShowing()) {
                        mMenuSheet.dismiss();
                    } else {
                        updateMenuSheetCards();
                        mOverlayStack.openRootModal(mMenuSheet);
                    }
                }
            }
        });
        bar.addView(mBtnMenu, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        return bar;
    }

    private LinearLayout createBottomTabItem() {
        LinearLayout item = new LinearLayout(this);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(true);
        return item;
    }

    // =========================================================================
    // Mode Switches & Theme Propagation
    // =========================================================================

    private boolean syncFromHotReloadedSettings() {
        if (mSyncingHotReload) return false;
        mSyncingHotReload = true;
        try {
            boolean langChanged = AcidLocale.syncFromDataStore(this, mDataStore);
            if (mController != null) {
                mController.applySettingsHotReload();
            }
            applyResolvedTheme(null);
            boolean storeFullscreen = mDataStore.isFullscreenEnabled();
            if (mIsFullscreenMode != storeFullscreen) {
                setFullscreenMode(storeFullscreen);
            }
            if (mHttpServer != null) {
                boolean wantMcp = mDataStore.isMcpServerEnabled();
                boolean wantLan = mDataStore.isMcpLanEnabled();
                if (wantMcp) {
                    if (!mHttpServer.isRunning()) {
                        mHttpServer.start();
                    } else if (mHttpServer.isLanBound() != wantLan) {
                        mHttpServer.stop();
                        mHttpServer.start();
                    }
                } else if (mHttpServer.isRunning()) {
                    mHttpServer.stop();
                }
            }
            updateShieldVisual();
            if (mSettingsSheet != null) {
                mSettingsSheet.setMcpRunning(mHttpServer != null && mHttpServer.isRunning());
            }
            if (langChanged) {
                applyLanguageHotSwitch();
                return true;
            } else {
                updateMenuSheetCards();
                if (mSettingsSheet != null) {
                    mSettingsSheet.refresh();
                }
                return false;
            }
        } finally {
            mSyncingHotReload = false;
        }
    }

    private void applyLanguageHotSwitch() {
        AcidLocale.syncFromDataStore(this, mDataStore);
        updateAddressBarVisual();
        syncAgentBanner();
        if (mOverlayView != null) {
            mOverlayView.postInvalidate();
        }
        if (mMenuSheet != null) {
            mMenuSheet.refreshLanguage();
            updateMenuSheetCards();
        }
        if (mAgentFloatingView != null) {
            mAgentFloatingView.refreshLanguage();
        }
        if (mTabsOverview != null && mTabsOverview.isShowing()) {
            mTabsOverview.renderTabsGrid();
        }
        AcidBottomSheetView[] allSheets = new AcidBottomSheetView[]{
            mSettingsSheet, mAboutSheet, mMcpSheet, mAdBlockSheet,
            mUserscriptSheet, mSkillSheet, mBookmarksHistorySheet,
            mDownloadsSheet, mDownloadConfirmSheet, mSessionsSheet,
            mModelSelectorSheet, mProviderConfigSheet
        };
        for (AcidBottomSheetView s : allSheets) {
            if (s == null) continue;
            if (s.isShowing()) {
                s.refreshActivePage();
            } else {
                s.markNeedsRenderOnShow();
            }
        }
        if (mController != null) {
            mController.pushLanguageToActiveHomeTabs();
        }
    }

    private void applyResolvedTheme(android.content.res.Configuration configOverride) {
        if (mDataStore == null) return;
        android.content.res.Configuration cfg = (configOverride != null)
            ? configOverride
            : getResources().getConfiguration();
        boolean nextDark = mDataStore.isDarkMode(cfg);
        if (mIsDarkMode != nextDark) {
            mIsDarkMode = nextDark;
            if (mController != null) {
                mController.setDarkMode(mIsDarkMode);
            }
            applyTheme(mIsDarkMode);
        } else if (mController != null) {
            mController.pushThemeToActiveHomeTabs();
        }
    }

    private void toggleDarkMode() {
        int currentMode = mDataStore != null ? mDataStore.getThemeMode() : AcidSettings.THEME_SYSTEM;
        int nextMode = AcidTheme.nextThemeMode(currentMode);
        if (mDataStore != null) {
            mDataStore.setThemeMode(nextMode);
        }
        applyResolvedTheme(null);
        updateMenuSheetCards();
        AcidFeedback.info(this, "外观主题已切换为: " + AcidSettings.THEME_MODE.indexToLabel(nextMode));
    }

    private void toggleIncognitoMode() {
        mIncognitoMode = !mIncognitoMode;
        if (mController != null) {
            mController.setIncognitoMode(mIncognitoMode);
        }
        updateAddressBarVisual();
        updateMenuSheetCards();
        AcidFeedback.info(
            this,
            mIncognitoMode
                ? "已开启无痕模式 (禁用历史记录、表单保存与磁盘缓存)"
                : "已退出无痕模式 (已自动清理临时缓存与会话 Cookie)"
        );
    }

    public void setFullscreenMode(boolean enabled) {
        mIsFullscreenMode = enabled;
        if (mDataStore != null && mDataStore.isFullscreenEnabled() != enabled) {
            mDataStore.setFullscreenEnabled(enabled);
        }
        applyFullscreenWindowFlags(enabled);

        mTopBar.setVisibility(View.VISIBLE);
        if (enabled) {
            mTopBar.setPadding(dp(10), dp(3), dp(10), dp(3));
        } else {
            mTopBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        }
        mTopBarDivider.setVisibility(View.VISIBLE);
        if (mProgressBar != null && mProgressBar.getVisibility() == View.GONE) {
            mProgressBar.setVisibility(View.INVISIBLE);
        }
        mBottomBar.setVisibility(enabled ? View.GONE : View.VISIBLE);
        mBottomDivider.setVisibility(enabled ? View.GONE : View.VISIBLE);

        if (mBtnExitFullscreen != null) {
            mBtnExitFullscreen.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
        updateMenuSheetCards();
        syncChromeLockUi();
    }

    public void toggleFullscreenMode() {
        setFullscreenMode(!mIsFullscreenMode);
        AcidFeedback.info(
            this,
            mIsFullscreenMode ? "已开启全屏模式 (按返回键或点右下角退出)" : "已退出全屏模式"
        );
    }

    private static int extractImeBottomInset(android.view.WindowInsets insets) {
        if (insets == null || Build.VERSION.SDK_INT < 30) return 0;
        try {
            // WindowInsets.Type.ime() == 8 (1 << 3)
            java.lang.reflect.Method getInsets = insets.getClass().getMethod("getInsets", int.class);
            Object imeInsets = getInsets.invoke(insets, 8);
            if (imeInsets != null) {
                int bottom = imeInsets.getClass().getField("bottom").getInt(imeInsets);
                return Math.max(0, bottom);
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private void applyFullscreenWindowFlags(boolean fullscreen) {
        Window window = getWindow();
        if (window == null) return;
        View decorView = window.getDecorView();

        // Android 9+ (API 28): permit window & top search bar into display cutout band (eliminates black letterbox bar)
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                WindowManager.LayoutParams lp = window.getAttributes();
                if (lp != null) {
                    java.lang.reflect.Field cutoutField = lp.getClass().getField("layoutInDisplayCutoutMode");
                    // 3 = ALWAYS (API 30+), 1 = SHORT_EDGES (API 28-29), 0 = DEFAULT
                    int targetMode = fullscreen ? (Build.VERSION.SDK_INT >= 30 ? 3 : 1) : 0;
                    if (cutoutField.getInt(lp) != targetMode) {
                        cutoutField.setInt(lp, targetMode);
                        window.setAttributes(lp);
                    }
                }
            } catch (Exception ignored) {}
        }

        if (Build.VERSION.SDK_INT >= 30) {
            try {
                // Release decor insets pinning so top bar sits cleanly at physical y=0
                java.lang.reflect.Method setDecorFits = window.getClass().getMethod("setDecorFitsSystemWindows", boolean.class);
                setDecorFits.invoke(window, !fullscreen);

                java.lang.reflect.Method getInsetsController = window.getClass().getMethod("getInsetsController");
                Object controller = getInsetsController.invoke(window);
                if (controller != null) {
                    Class<?> insetsClass = controller.getClass();
                    if (fullscreen) {
                        java.lang.reflect.Method setBehavior = insetsClass.getMethod("setSystemBarsBehavior", int.class);
                        setBehavior.invoke(controller, 2); // BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2
                        java.lang.reflect.Method hide = insetsClass.getMethod("hide", int.class);
                        hide.invoke(controller, 7); // Type.systemBars() = 7
                    } else {
                        java.lang.reflect.Method show = insetsClass.getMethod("show", int.class);
                        show.invoke(controller, 7);
                    }
                }
            } catch (Exception ignored) {}
        }

        int flags = decorView.getSystemUiVisibility();
        final int FULLSCREEN_FLAGS = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;

        if (fullscreen) {
            flags |= FULLSCREEN_FLAGS;
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        } else {
            flags &= ~FULLSCREEN_FLAGS;
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        decorView.setSystemUiVisibility(flags);
        if (mRootContainer != null) {
            if (!fullscreen && (mRootContainer.getPaddingBottom() != 0 || mRootContainer.getPaddingTop() != 0)) {
                mRootContainer.setPadding(0, 0, 0, 0);
            }
            mRootContainer.requestApplyInsets();
        }
    }

    private void syncMcpUiState(boolean running) {
        updateMenuSheetCards();
        if (mSettingsSheet != null) {
            mSettingsSheet.setMcpRunning(running);
            mSettingsSheet.refresh();
        }
        if (mMcpSheet != null) {
            mMcpSheet.renderContent();
        }
    }

    private void startMcpServerWithFeedback(final boolean isRestart) {
        if (mHttpServer == null) return;
        final boolean lan = mDataStore.isMcpLanEnabled();
        final int port = HttpControlServer.DEFAULT_PORT;
        mHttpServer.start(new HttpControlServer.StartCallback() {
            @Override
            public void onStartResult(boolean success, String errorMessage) {
                if (isFinishing() || isDestroyed()) return;
                String verb = isRestart ? "重启" : "启动";
                if (success) {
                    if (!isRestart) {
                        mDataStore.setMcpServerEnabled(true);
                    }
                    AcidFeedback.ok(BrowserActivity.this,
                        "MCP 服务已" + verb + " (" + (lan ? "0.0.0.0:" : "127.0.0.1:") + port
                            + (lan ? " 局域网模式" : " 本机模式") + ")");
                } else {
                    mDataStore.setMcpServerEnabled(false);
                    AcidFeedback.error(BrowserActivity.this,
                        "MCP 服务" + verb + "失败"
                            + (errorMessage != null && !errorMessage.isEmpty() ? ": " + errorMessage : ""));
                }
                syncMcpUiState(success);
            }
        });
    }

    private void startMcpServerInternal() {
        startMcpServerWithFeedback(false);
    }

    private void stopMcpServerInternal() {
        if (mHttpServer == null) return;
        if (mHttpServer.isRunning()) {
            mHttpServer.stop();
        }
        mDataStore.setMcpServerEnabled(false);
        AcidFeedback.info(this, "MCP 服务已停止 (" + HttpControlServer.DEFAULT_PORT + " 端口已释放)");
        syncMcpUiState(false);
    }

    private void restartMcpServerInternal() {
        if (mHttpServer == null) return;
        if (mHttpServer.isRunning()) {
            mHttpServer.stop();
            startMcpServerWithFeedback(true);
        } else {
            syncMcpUiState(false);
        }
    }

    private void updateMenuSheetCards() {
        if (mMenuSheet == null) return;
        int themeMode = mDataStore != null ? mDataStore.getThemeMode() : AcidSettings.THEME_SYSTEM;
        mMenuSheet.updateCards(
            themeMode,
            mIncognitoMode,
            mController != null && mController.isDesktopMode(),
            mIsFullscreenMode,
            mHttpServer != null && mHttpServer.isRunning()
        );
    }

    private void updateShieldVisual() {
        if (mBtnShield == null) return;
        boolean adBlockEnabled = AdBlockManager.getInstance(this).isEnabled();
        int normalColor = adBlockEnabled ? AcidTheme.accent(mIsDarkMode) : AcidTheme.muted(mIsDarkMode);
        AgentLockChromeOverlay.applyIconButtonLockStyle(
            mShieldBox, mBtnShield, isChromeLockedByAgent(), true,
            mIsDarkMode, normalColor, AcidTheme.RADIUS_CONTROL
        );
    }

    private void updateAddressBarVisual() {
        if (mSearchContainer == null || mSearchIcon == null || mEtUrl == null) return;
        int searchBg = AcidTheme.searchBg(mIsDarkMode);
        int searchBorder = mIncognitoMode
            ? AcidTheme.COLOR_PURPLE
            : AcidTheme.searchBorder(mIsDarkMode);
        mSearchContainer.setBackground(AcidTheme.pillBg(this, searchBg, searchBorder, AcidTheme.RADIUS_PILL));
        mSearchIcon.setIcon(mIncognitoMode ? AcidIcons.ICON_INCOGNITO : AcidIcons.ICON_SEARCH);
        mEtUrl.setHint(AcidLocale.tr(mIncognitoMode ? "无痕模式 · 搜索或输入网址..." : "搜索或输入网址..."));
        mEtUrl.setTextColor(AcidTheme.text(mIsDarkMode));
        mEtUrl.setHintTextColor(AcidTheme.muted(mIsDarkMode));
        AgentLockChromeOverlay.applyUrlBarLockStyle(
            mSearchContainer, mSearchIcon, mEtUrl, isChromeLockedByAgent(), mIsDarkMode, mIncognitoMode
        );
    }

    private void applyTheme(boolean dark) {
        int bg = AcidTheme.bg(dark);
        int bar = AcidTheme.bar(dark);
        int border = AcidTheme.border(dark);
        int icon = AcidTheme.icon(dark);
        int accent = AcidTheme.accent(dark);
        int pressed = AcidTheme.rowPressed(dark);

        Window window = getWindow();
        window.setStatusBarColor(bar);
        window.setNavigationBarColor(bar);
        int flags = window.getDecorView().getSystemUiVisibility();
        if (!dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            final int FLAG_LIGHT_NAV = 0x00000010;
            if (!dark) {
                flags |= FLAG_LIGHT_NAV;
            } else {
                flags &= ~FLAG_LIGHT_NAV;
            }
        }
        window.getDecorView().setSystemUiVisibility(flags);

        getWindow().setBackgroundDrawable(new ColorDrawable(bg));
        mMainContentLayout.setBackgroundColor(bg);
        if (mCenterFrame != null) mCenterFrame.setBackgroundColor(bg);
        if (mWebViewContainer != null) mWebViewContainer.setBackgroundColor(bg);
        mTopBar.setBackgroundColor(bar);
        mTopBarDivider.setBackgroundColor(border);
        mBottomBar.setBackgroundColor(bar);
        mBottomDivider.setBackgroundColor(border);
        if (mTakeoverBar != null) {
            mTakeoverBar.applyTheme(dark);
            syncAgentBanner();
        }

        updateAddressBarVisual();
        mProgressBar.setBackgroundColor(accent);

        if (mBtnTabs != null) {
            mBtnTabs.setBackground(AcidTheme.interactiveBg(this, Color.TRANSPARENT, pressed, 0, AcidTheme.RADIUS_CONTROL));
        }
        if (mIconTabs != null) {
            mIconTabs.setColor(icon);
        }
        syncChromeLockUi();

        updateTopAgentButton(
            mAgentLoop != null && mAgentLoop.isRunning(),
            mAgentLoop != null && mAgentLoop.isPausedForTakeover()
        );

        mOverlayStack.applyTheme(dark);
        if (mInAppToastView != null && mInAppToastView.getVisibility() == View.VISIBLE) {
            styleInAppToastView(mInAppToastView, mInAppToastLevel);
        }

        if (mIsFullscreenMode || (mController != null && mController.isCustomViewShowing())) {
            applyFullscreenWindowFlags(true);
        }
    }

    private void updateTopAgentButton(boolean running, boolean pausedForTakeover) {
        if (mIconTopAgent == null || mBtnTopAgent == null) return;
        if (running) {
            int yellow = AcidTheme.COLOR_AMBER;
            mIconTopAgent.setColor(yellow);
            mBtnTopAgent.setBackground(AcidTheme.interactiveBg(
                this, AcidTheme.softTint(yellow, 32), AcidTheme.softTint(yellow, 64), yellow, AcidTheme.RADIUS_CARD
            ));
        } else if (pausedForTakeover) {
            int orange = AcidTheme.COLOR_ORANGE;
            mIconTopAgent.setColor(orange);
            mBtnTopAgent.setBackground(AcidTheme.interactiveBg(
                this, AcidTheme.softTint(orange, 32), AcidTheme.softTint(orange, 64), orange, AcidTheme.RADIUS_CARD
            ));
        } else {
            mIconTopAgent.setColor(AcidTheme.icon(mIsDarkMode));
            mBtnTopAgent.setBackground(AcidTheme.interactiveBg(
                this, Color.TRANSPARENT, AcidTheme.rowPressed(mIsDarkMode), 0, AcidTheme.RADIUS_CONTROL
            ));
        }

        if (mAgentUnreadBadge != null) {
            boolean hasUnread = mAgentFloatingView != null && mAgentFloatingView.hasUnread();
            boolean showBadge = hasUnread && (mAgentFloatingView == null || !mAgentFloatingView.isShowing());
            mAgentUnreadBadge.setVisibility(showBadge ? View.VISIBLE : View.GONE);
        }
    }

    private void updateNavButtons() {
        BrowserController.TabSession tab = mController != null ? mController.getActiveTab() : null;
        boolean canBack = mController != null && mController.canTabGoBack(tab);
        boolean canForward = tab != null && tab.webView.canGoForward();
        boolean locked = isChromeLockedByAgent();
        int activeIcon = AcidTheme.icon(mIsDarkMode);
        AgentLockChromeOverlay.applyIconButtonLockStyle(
            mBtnBack, mIconBack, locked, canBack, mIsDarkMode, activeIcon, AcidTheme.RADIUS_CONTROL
        );
        AgentLockChromeOverlay.applyIconButtonLockStyle(
            mBtnForward, mIconForward, locked, canForward, mIsDarkMode, activeIcon, AcidTheme.RADIUS_CONTROL
        );
    }

    // =========================================================================
    // BrowserController.BrowserStateListener Callbacks
    // =========================================================================

    @Override
    public void onUrlChanged(final String url, final String title) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!mEtUrl.hasFocus()) {
                    mEtUrl.setText(mController != null && mController.isHomeUrl(url) ? "acid://home" : url);
                }
                updateNavButtons();
            }
        });
    }

    @Override
    public void onVisitHistoryUpdated(final String url, final String title) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mDataStore != null) {
                    mDataStore.recordHistory(url, title, mIncognitoMode);
                }
            }
        });
    }

    @Override
    public void onProgressChanged(final int progress, final boolean isLoading) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mProgressBar != null) {
                    if (isLoading) {
                        mProgressBar.setPivotX(0f);
                        float scale = Math.max(0.06f, Math.min(1.0f, progress / 100f));
                        mProgressBar.setScaleX(scale);
                        mProgressBar.setVisibility(View.VISIBLE);
                    } else {
                        mProgressBar.setScaleX(1.0f);
                        mProgressBar.setVisibility(View.INVISIBLE);
                    }
                }
                mBtnReload.setIcon(isLoading ? AcidIcons.ICON_CLOSE : AcidIcons.ICON_RELOAD);
                updateNavButtons();
            }
        });
    }

    private void syncAgentBanner() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mController == null || mTakeoverBar == null) return;
                boolean agentRunning = mAgentLoop != null && mAgentLoop.isRunning();
                boolean visibilityChanged = mTakeoverBar.render(
                    mController.getControlMode(),
                    agentRunning,
                    mController.isAgentDrivingCurrentTab(),
                    mController.getTakeoverReason(),
                    mIsDarkMode
                );
                if (visibilityChanged && mLockBorderOverlay != null) {
                    mLockBorderOverlay.invalidateOutlineGeometry();
                }
            }
        });
    }

    @Override
    public void onModeChanged(final boolean isDesktopMode, final int controlMode, final boolean somEnabled) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mController == null) return;
                updateTopAgentButton(
                    mAgentLoop != null && mAgentLoop.isRunning(),
                    mAgentLoop != null && mAgentLoop.isPausedForTakeover()
                );
                syncAgentBanner();
                syncChromeLockUi();
                updateMenuSheetCards();
            }
        });
    }

    @Override
    public void onDeepLinkBlocked(final String blockedUri, final int totalBlocked) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!isChromeLockedByAgent() && mBtnShield != null) {
                    mBtnShield.setColor(AcidTheme.COLOR_AMBER);
                }
                AcidFeedback.info(BrowserActivity.this, "已拦截 App 唤端跳转 (共 " + totalBlocked + " 次)");
            }
        });
    }

    @Override
    public void onAppLaunchConfirmRequested(final String url, final String appName, final Intent launchIntent) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                String shortUrl = url != null && url.length() > 90 ? url.substring(0, 90) + "..." : (url != null ? url : "");
                new AcidDialog(BrowserActivity.this, mIsDarkMode)
                    .setTitle("允许打开第三方应用？")
                    .setMessage("当前网页请求唤起外部应用「" + appName + "」\n\n目标链接: " + shortUrl)
                    .setPositiveButton("确定", new AcidDialog.OnActionListener() {
                        @Override
                        public boolean onAction(android.app.Dialog dialog) {
                            try {
                                startActivity(launchIntent);
                            } catch (Exception e) {
                                AcidFeedback.warn(BrowserActivity.this, "无法启动应用: " + appName);
                            }
                            return true;
                        }
                    })
                    .setNegativeButton("取消", new AcidDialog.OnActionListener() {
                        @Override
                        public boolean onAction(android.app.Dialog dialog) {
                            if (mController != null) {
                                mController.recordBlockedDeepLink(url);
                            }
                            return true;
                        }
                    })
                    .show();
            }
        });
    }

    @Override
    public void onTabsChanged(final int tabCount, final int activeTabId) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mIconTabs.setCount(tabCount);
                updateNavButtons();
                if (mTabsOverview != null && mTabsOverview.isShowing()) {
                    mTabsOverview.renderTabsGrid();
                }
                if (mController != null) {
                    onModeChanged(mController.isDesktopMode(), mController.getControlMode(), mController.isSomEnabled());
                }
            }
        });
    }

    @Override
    public void onDownloadRequested(
        final String url,
        final String fileName,
        final String userAgent,
        final String contentDisposition,
        final String mimeType,
        final long contentLength
    ) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mDownloadConfirmSheet != null) {
                    mDownloadConfirmSheet.prepareConfirm(
                        url, fileName, userAgent, contentDisposition, mimeType, contentLength
                    );
                    mOverlayStack.openRootModal(mDownloadConfirmSheet);
                }
            }
        });
    }

    @Override
    public void onUserscriptInstallRequested(final String url, final String fileName) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mUserscriptSheet != null) {
                    mUserscriptSheet.requestInstallFromUrl(url, fileName);
                }
            }
        });
    }

    @Override
    public void onSettingsReloaded() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                syncFromHotReloadedSettings();
            }
        });
    }

    @Override
    public void onShowCustomView(final View view, final WebChromeClient.CustomViewCallback callback) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (view == null) return;
                mOriginalOrientation = getRequestedOrientation();
                mCustomViewContainer.removeAllViews();
                mCustomViewContainer.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                ));
                mCustomViewContainer.setVisibility(View.VISIBLE);
                mMainContentLayout.setVisibility(View.INVISIBLE);
                applyFullscreenWindowFlags(true);
                view.setKeepScreenOn(true);
            }
        });
    }

    @Override
    public void onHideCustomView() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mCustomViewContainer.setVisibility(View.GONE);
                mCustomViewContainer.removeAllViews();
                mMainContentLayout.setVisibility(View.VISIBLE);
                setRequestedOrientation(mOriginalOrientation);
                applyFullscreenWindowFlags(mIsFullscreenMode);
            }
        });
    }

    /**
     * 网页 <input type="file"> 落到这里：拉起系统文件选择器或相机拍照，结果在 onActivityResult 交回 controller。
     */
    @Override
    public void onFileChooserRequested(final Intent intent, final int requestCode) {
        final boolean isCameraCapture = intent != null
            && (MediaStore.ACTION_IMAGE_CAPTURE.equals(intent.getAction())
                || MediaStore.ACTION_VIDEO_CAPTURE.equals(intent.getAction()));
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    startActivityForResult(intent, requestCode);
                } catch (Exception e) {
                    Log.w(TAG, "No activity can handle the file chooser intent", e);
                    if (isCameraCapture && mController != null) {
                        mController.onCameraCaptureLaunchFailed(requestCode);
                        return;
                    }
                    AcidFeedback.warn(BrowserActivity.this, "没有找到可用的文件选择器");
                    if (mController != null) {
                        mController.onFileChooserResult(requestCode, RESULT_CANCELED, null);
                    }
                }
            }
        });
    }

    @Override
    public void onWebMediaPermissionConfirmRequested(
        final int requestId,
        final String origin,
        final boolean wantsCamera,
        final boolean wantsMic
    ) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mActiveMediaPermDialog != null) {
                    try { mActiveMediaPermDialog.dismiss(); } catch (Exception ignored) {}
                    mActiveMediaPermDialog = null;
                    mActiveMediaPermDialogId = 0;
                }
                String deviceLabel = WebMediaPermissionCoordinator.describeDevices(wantsCamera, wantsMic);
                String title = "允许使用" + deviceLabel + "？";
                String safeOrigin = (origin != null && !origin.isEmpty()) ? origin : "当前网页";
                String msg = "网站 " + safeOrigin + " 请求使用" + deviceLabel
                    + "。\n\n仅本次访问有效，可在「设置 → 隐私与高级」中关闭。";

                final boolean[] settled = new boolean[]{false};
                mActiveMediaPermDialogId = requestId;
                mActiveMediaPermDialog = new AcidDialog(BrowserActivity.this, mIsDarkMode)
                    .setTitle(title)
                    .setMessage(msg)
                    .setPositiveButton("允许", new AcidDialog.OnActionListener() {
                        @Override
                        public boolean onAction(android.app.Dialog dialog) {
                            if (!settled[0]) {
                                settled[0] = true;
                                if (mActiveMediaPermDialogId == requestId) {
                                    mActiveMediaPermDialog = null;
                                    mActiveMediaPermDialogId = 0;
                                }
                                if (mController != null) {
                                    mController.onWebMediaPermissionConfirmResult(requestId, true);
                                }
                            }
                            return true;
                        }
                    })
                    .setNegativeButton("拒绝", null)
                    .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                        @Override
                        public void onDismiss(android.content.DialogInterface d) {
                            if (mActiveMediaPermDialogId == requestId) {
                                mActiveMediaPermDialog = null;
                                mActiveMediaPermDialogId = 0;
                            }
                            if (!settled[0]) {
                                settled[0] = true;
                                if (mController != null) {
                                    mController.onWebMediaPermissionConfirmResult(requestId, false);
                                }
                            }
                        }
                    })
                    .show();
            }
        });
    }

    @Override
    public void onWebMediaPermissionDialogDismissRequested(final int requestId) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mActiveMediaPermDialog != null && mActiveMediaPermDialogId == requestId) {
                    android.app.Dialog d = mActiveMediaPermDialog;
                    mActiveMediaPermDialog = null;
                    mActiveMediaPermDialogId = 0;
                    try { d.dismiss(); } catch (Exception ignored) {}
                }
            }
        });
    }

    @Override
    public void onFileChooserSourcePromptRequested(
        final int promptId,
        final boolean allowImageCapture,
        final boolean allowVideoCapture
    ) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mActiveFileSourceDialog != null) {
                    try { mActiveFileSourceDialog.dismiss(); } catch (Exception ignored) {}
                    mActiveFileSourceDialog = null;
                    mActiveFileSourceDialogId = 0;
                }
                final java.util.List<String> labels = new java.util.ArrayList<String>(3);
                final java.util.List<Integer> actions = new java.util.ArrayList<Integer>(3);
                if (allowImageCapture) {
                    labels.add("拍照");
                    actions.add(Integer.valueOf(WebMediaPermissionCoordinator.FILE_SOURCE_IMAGE_CAPTURE));
                }
                if (allowVideoCapture) {
                    labels.add("录像");
                    actions.add(Integer.valueOf(WebMediaPermissionCoordinator.FILE_SOURCE_VIDEO_CAPTURE));
                }
                labels.add("从相册或文件选择");
                actions.add(Integer.valueOf(WebMediaPermissionCoordinator.FILE_SOURCE_DOCUMENT));

                final boolean[] settled = new boolean[]{false};
                mActiveFileSourceDialogId = promptId;
                mActiveFileSourceDialog = new AcidDialog(BrowserActivity.this, mIsDarkMode)
                    .setTitle("选择上传方式")
                    .setSingleChoiceItems(
                        labels.toArray(new String[labels.size()]),
                        -1,
                        new AcidDialog.OnSingleChoiceListener() {
                            @Override
                            public void onItemSelected(android.app.Dialog dialog, int which) {
                                if (!settled[0]) {
                                    settled[0] = true;
                                    if (mActiveFileSourceDialogId == promptId) {
                                        mActiveFileSourceDialog = null;
                                        mActiveFileSourceDialogId = 0;
                                    }
                                    dialog.dismiss();
                                    if (mController != null && which >= 0 && which < actions.size()) {
                                        mController.onFileChooserSourceSelected(promptId, actions.get(which).intValue());
                                    }
                                }
                            }
                        }
                    )
                    .setNegativeButton("取消", null)
                    .setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                        @Override
                        public void onDismiss(android.content.DialogInterface d) {
                            if (mActiveFileSourceDialogId == promptId) {
                                mActiveFileSourceDialog = null;
                                mActiveFileSourceDialogId = 0;
                            }
                            if (!settled[0]) {
                                settled[0] = true;
                                if (mController != null) {
                                    mController.onFileChooserSourceSelected(
                                        promptId, WebMediaPermissionCoordinator.FILE_SOURCE_CANCEL
                                    );
                                }
                            }
                        }
                    })
                    .show();
            }
        });
    }

    @Override
    public void onFileChooserSourcePromptDismissRequested(final int promptId) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mActiveFileSourceDialog != null && mActiveFileSourceDialogId == promptId) {
                    android.app.Dialog d = mActiveFileSourceDialog;
                    mActiveFileSourceDialog = null;
                    mActiveFileSourceDialogId = 0;
                    try { d.dismiss(); } catch (Exception ignored) {}
                }
            }
        });
    }

    @Override
    public boolean hasRuntimePermission(String permission) {
        if (permission == null || permission.isEmpty()) return false;
        return checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRuntimePermissionsRequested(final String[] permissions, final int requestCode) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed() || permissions == null || permissions.length == 0) {
                    if (mController != null) {
                        mController.onRuntimePermissionsResult(requestCode, new String[0], new int[0]);
                    }
                    return;
                }
                requestPermissions(permissions, requestCode);
            }
        });
    }

    @Override
    public void onMediaPermissionNotice(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (message != null && !message.isEmpty()) {
                    AcidFeedback.warn(BrowserActivity.this, message);
                }
            }
        });
    }

    private static final java.util.Set<String> SUPPORTED_HOMEPAGE_PANELS = new java.util.HashSet<String>(
        java.util.Arrays.asList(
            "bookmarks", "history", "downloads", "settings", "agent",
            "tabs", "userscripts", "skills", "adblock", "mcp", "about"
        )
    );

    @Override
    public boolean onHomepagePanelRequested(final String panel) {
        if (panel == null || panel.trim().isEmpty()) return false;
        final String key = panel.trim().toLowerCase(java.util.Locale.ROOT);
        if (!SUPPORTED_HOMEPAGE_PANELS.contains(key)) return false;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                if ("bookmarks".equals(key) || "history".equals(key)) {
                    int tab = "history".equals(key)
                        ? BookmarksHistorySheet.TAB_HISTORY
                        : BookmarksHistorySheet.TAB_BOOKMARKS;
                    BrowserController.TabSession cur = mController != null ? mController.getActiveTab() : null;
                    if (mBookmarksHistorySheet != null) {
                        mBookmarksHistorySheet.prepareTab(
                            tab,
                            cur != null ? cur.title : "",
                            cur != null ? cur.url : ""
                        );
                        mOverlayStack.openRootModal(mBookmarksHistorySheet);
                    }
                } else if ("downloads".equals(key)) {
                    if (mDownloadsSheet != null) mOverlayStack.openRootModal(mDownloadsSheet);
                } else if ("settings".equals(key)) {
                    if (mSettingsSheet != null) {
                        mSettingsSheet.setMcpRunning(mHttpServer != null && mHttpServer.isRunning());
                        mOverlayStack.openRootModal(mSettingsSheet);
                    }
                } else if ("agent".equals(key)) {
                    if (mAgentFloatingView != null) mAgentFloatingView.show();
                } else if ("tabs".equals(key)) {
                    if (mTabsOverview != null) mTabsOverview.toggle();
                } else if ("userscripts".equals(key)) {
                    if (mUserscriptSheet != null) mOverlayStack.openRootModal(mUserscriptSheet);
                } else if ("skills".equals(key)) {
                    if (mSkillSheet != null) mOverlayStack.openRootModal(mSkillSheet);
                } else if ("adblock".equals(key)) {
                    if (mAdBlockSheet != null) mOverlayStack.openRootModal(mAdBlockSheet);
                } else if ("mcp".equals(key)) {
                    if (mMcpSheet != null) mOverlayStack.openRootModal(mMcpSheet);
                } else if ("about".equals(key)) {
                    if (mAboutSheet != null) mOverlayStack.openRootModal(mAboutSheet);
                }
            }
        });
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (mController != null && requestCode == BrowserController.REQUEST_CODE_FILE_CHOOSER) {
            mController.onFileChooserResult(requestCode, resultCode, data);
            return;
        }
        if (mAgentFloatingView != null && requestCode == REQUEST_CODE_AGENT_ATTACH) {
            mAgentFloatingView.handleAttachmentPickerResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_CODE_IMPORT_BOOKMARKS) {
            handleBookmarkImportResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_CODE_IMPORT_BACKUP_ZIP) {
            handleBackupZipImportResult(resultCode, data);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == WebMediaPermissionCoordinator.REQUEST_CODE_MEDIA_PERMISSION && mController != null) {
            mController.onRuntimePermissionsResult(requestCode, permissions, grantResults);
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private BrowserBackupManager.WorkspaceTarget createBackupWorkspaceTarget() {
        return BrowserBackupManager.WorkspaceTarget.from(this, mController, mDataStore);
    }

    private void handleBackupZipImportResult(int resultCode, Intent data) {
        BrowserBackupManager.handleZipImportResult(
            this,
            createBackupWorkspaceTarget(),
            WebDavClient.loadSyncSelection(this),
            mPendingZipRestoreOverwrite,
            resultCode,
            data,
            new Runnable() {
                @Override
                public void run() {
                    applyFullBackupRestoreUiRefresh();
                }
            },
            new BrowserBackupManager.BackupResultCallback() {
                @Override
                public void onResult(boolean ok, BrowserBackupManager.SyncSummary summary, String message) {
                    if (ok) {
                        AcidFeedback.ok(BrowserActivity.this, message);
                    } else {
                        AcidFeedback.error(BrowserActivity.this, message);
                    }
                }
            }
        );
    }

    private void applyFullBackupRestoreUiRefresh() {
        boolean allSheetsRefreshed = syncFromHotReloadedSettings();
        if (!allSheetsRefreshed) {
            AcidBottomSheetView[] moduleSheets = new AcidBottomSheetView[]{
                mBookmarksHistorySheet, mUserscriptSheet, mSkillSheet, mAdBlockSheet
            };
            for (AcidBottomSheetView s : moduleSheets) {
                if (s == null) continue;
                if (s.isShowing()) {
                    s.refreshActivePage();
                } else {
                    s.markNeedsRenderOnShow();
                }
            }
        }
        if (mController != null) {
            mController.reloadLocalHomeTabs();
        }
    }

    private void requestBookmarkImportPicker() {
        BookmarkTransferHelper.startImportPicker(this, REQUEST_CODE_IMPORT_BOOKMARKS);
    }

    private void handleBookmarkImportResult(int resultCode, Intent data) {
        BookmarkTransferHelper.handleImportResult(this, mDataStore, resultCode, data, new Runnable() {
            @Override
            public void run() {
                if (mBookmarksHistorySheet != null) {
                    if (mBookmarksHistorySheet.isShowing()) {
                        mBookmarksHistorySheet.refreshActivePage();
                    } else {
                        mBookmarksHistorySheet.markNeedsRenderOnShow();
                    }
                }
            }
        });
    }

    private void exportBookmarksToHtml() {
        BookmarkTransferHelper.exportAndPromptShare(this, mDataStore, mController, mIsDarkMode);
    }

    @Override
    public void onBackPressed() {
        if (mController != null && mController.isCustomViewShowing()) {
            mController.hideCustomView();
            return;
        }
        if (mOverlayStack.handleBackPressed()) {
            return;
        }
        if (mIsFullscreenMode) {
            setFullscreenMode(false);
            return;
        }
        if (isChromeLockedByAgent()) {
            BrowserController.TabSession active = mController != null ? mController.getActiveTab() : null;
            if (active != null && mController.isTabDrivenByAgent(active.id)
                    && mController.getTabs().size() > 1
                    && mController.switchToPreviousTab(active.id)) {
                AcidFeedback.info(this, "Agent 仍在后台继续操作原标签页");
                return;
            }
            AgentLockChromeOverlay.showLockedHint(this);
            return;
        }
        if (mController != null) {
            BrowserController.BackNavigationResult result = mController.handleActiveTabBackNavigation();
            if (result == BrowserController.BackNavigationResult.HANDLED) {
                return;
            }
            if (result == BrowserController.BackNavigationResult.SWITCHED_AWAY_FROM_AGENT_TAB) {
                String msg = (mController.getControlMode() == AgentOverlayView.MODE_TAKEOVER_REQUESTED)
                    ? "等待人工接管协助"
                    : "Agent 仍在后台继续操作原标签页";
                AcidFeedback.info(this, msg);
                return;
            }
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AcidFeedback.registerHost(mInAppToastHost);
        applyResolvedTheme(null);
        if (mController != null) {
            mController.onResume();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && (mIsFullscreenMode || (mController != null && mController.isCustomViewShowing()))) {
            applyFullscreenWindowFlags(true);
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (AcidLocale.onSystemConfigurationChanged(this, newConfig, mDataStore)) {
            applyLanguageHotSwitch();
        }
        applyResolvedTheme(newConfig);
        updateMenuSheetCards();
        if (mIsFullscreenMode) {
            applyFullscreenWindowFlags(true);
        }
        if (mAgentFloatingView != null && mAgentFloatingView.isShowing()) {
            mAgentFloatingView.post(new Runnable() {
                @Override
                public void run() {
                    mAgentFloatingView.requestLayout();
                }
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        hideInAppToastImmediately();
        AcidFeedback.unregisterHost(mInAppToastHost);
        if (mController != null) {
            mController.onPause();
        }
        if (mController != null && mController.getUserscriptManager() != null) {
            try {
                mController.getUserscriptManager().getStorage().flushSync();
            } catch (Exception ignored) {}
        }
        // Unconditional: the throttled page-load flush may have skipped recent cookies, and
        // this is the last reliable point before the process can be killed in the background.
        if (mController != null) {
            mController.flushCookiesNow();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (mController != null) {
            mController.flushTabSessionNow();
        }
    }

    @Override
    protected void onDestroy() {
        hideInAppToastImmediately();
        AcidFeedback.unregisterHost(mInAppToastHost);
        if (mController != null && mController.getUserscriptManager() != null) {
            try {
                mController.getUserscriptManager().getStorage().flushSync();
            } catch (Exception ignored) {}
        }
        if (mController != null) {
            mController.flushCookiesNow();
        }
        if (isFinishing() && mDataStore != null && mDataStore.isClearOnExit()) {
            if (mController != null) {
                mController.suppressTabSessionPersistence();
            }
            mDataStore.clearBrowsingData(mController, true, true, true, true, false);
            mDataStore.clearTabSession();
        }
        if (mDownloadReceiver != null) {
            try {
                unregisterReceiver(mDownloadReceiver);
            } catch (Exception e) {
                Log.w(TAG, "Download receiver was not registered at teardown", e);
            }
        }
        if (mAgentLoop != null) {
            mAgentLoop.stopLoop();
        }
        if (mHttpServer != null) {
            mHttpServer.stop();
        }
        if (mWindowPixelCopyCapturer != null) {
            mWindowPixelCopyCapturer.shutdown();
            mWindowPixelCopyCapturer = null;
        }
        if (mController != null) {
            mController.setWindowPixelCopyCapturer(null);
            mController.destroy();
        }
        if (mDataStore != null) {
            mDataStore.setOnSettingsChangedListener(null);
            mDataStore.setOnBookmarksChangedListener(null);
            mDataStore.setOnHistoryChangedListener(null);
            mDataStore.setCallbackDispatcher(null);
            mDataStore.stopWatchingSettingsFile();
            mDataStore.close();
        }
        AdBlockManager.getInstance(this).flushBlockedCount();
        super.onDestroy();
    }
}
