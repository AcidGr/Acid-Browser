package com.acid.browser;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Userscript Management Sheet & Installer Coordinator built on {@link AcidBottomSheetView}'s
 * sub-page stack, {@link AcidWidgets}, {@link AcidContextMenu}, and {@link AcidDialogs}.
 *
 * <p>Improvements:
 * <ul>
 *   <li>Toggling a script switch updates the row in-place without tearing down the list mid-animation.</li>
 *   <li>Script Detail is promoted from a cramped 3-button dialog to a proper Level-2 {@link SheetPage}
 *       with a pinned footer toolbar.</li>
 *   <li>Remote {@code .user.js} downloads use {@link AcidAsync} and {@link AcidHttp}.</li>
 * </ul>
 */
public class UserscriptSheet extends AcidBottomSheetView {

    public interface OnScriptActionListener {
        void onRunScript(UserscriptMeta meta);
        void onScriptsChanged();
        /** Lists commands scripts registered on the current page; null callback result = none. */
        void onQueryCommands(UserscriptManager.MenuCommandsCallback cb);
        void onRunCommand(UserscriptManager.MenuCommand cmd);
        void onExportScript(UserscriptMeta meta);
        void onExportScripts(List<UserscriptMeta> scripts);
    }

    private final UserscriptManager mManager;
    private final OnScriptActionListener mActionListener;
    private AcidAsync.Handle mSyncHandle = null;
    private AcidAsync.Handle mUpdateCheckHandle = null;
    private AcidAsync.Handle mRemoteInstallHandle = null;
    private AcidAsync.Handle mSourceReadHandle = null;

    public UserscriptSheet(
        Context context,
        UserscriptManager manager,
        OnScriptActionListener listener
    ) {
        super(context);
        mManager = manager;
        mActionListener = listener;
        setRootPage(buildScriptsListPage());
    }

    @Override
    public void dismiss() {
        cancelUpdateCheck();
        cancelSourceRead();
        super.dismiss();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelDiskSync();
        cancelUpdateCheck();
        cancelRemoteInstall();
        cancelSourceRead();
        super.onDetachedFromWindow();
    }

    private void cancelSourceRead() {
        if (mSourceReadHandle != null) {
            mSourceReadHandle.cancel();
            mSourceReadHandle = null;
        }
    }

    private void cancelDiskSync() {
        if (mSyncHandle != null) {
            mSyncHandle.cancel();
            mSyncHandle = null;
        }
    }

    private void cancelUpdateCheck() {
        if (mUpdateCheckHandle != null) {
            mUpdateCheckHandle.cancel();
            mUpdateCheckHandle = null;
        }
    }

    private void cancelRemoteInstall() {
        if (mRemoteInstallHandle != null) {
            mRemoteInstallHandle.cancel();
            mRemoteInstallHandle = null;
        }
    }

    @Override
    protected void onResetToRootPage() {
        cancelUpdateCheck();
        setRootPage(buildScriptsListPage());
    }

    // =========================================================================
    // LEVEL 1: Installed Scripts List Page
    // =========================================================================

    private SheetPage buildScriptsListPage() {
        return new SheetPage("脚本管理", new PageRenderer() {
            @Override
            public void render(LinearLayout pinned, LinearLayout container) {
                if (mManager == null) return;

                Context ctx = getContext();
                final LinearLayout commandBox = new LinearLayout(ctx);
                commandBox.setOrientation(LinearLayout.VERTICAL);
                container.addView(commandBox);
                loadCommands(ctx, commandBox);

                List<UserscriptMeta> scripts = mManager.getScripts();
                cancelDiskSync();
                mSyncHandle = mManager.syncFromDiskIfChangedAsync(new Runnable() {
                    @Override
                    public void run() {
                        if (isAttachedToWindow() && isShowing() && getPageDepth() == 1) {
                            refreshActivePage();
                        }
                    }
                });

                if (scripts.isEmpty()) {
                    setAction(AcidIcons.ICON_PLUS, "导入脚本", 0, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showImportDialog();
                        }
                    });
                    container.addView(AcidWidgets.emptyState(
                        ctx, mIsDarkMode, AcidIcons.ICON_FILE, "暂无用户脚本"
                    ));
                    return;
                }

                final List<UserscriptMeta> snapshot = new ArrayList<UserscriptMeta>(scripts);
                setAction(AcidIcons.ICON_PLUS, "导入 / 导出", 0, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showHeaderActionMenu(v, snapshot);
                    }
                });

                container.addView(AcidWidgets.sectionHeader(ctx, mIsDarkMode, "已安装脚本 (" + scripts.size() + ")"));
                for (int i = 0; i < scripts.size(); i++) {
                    container.addView(buildScriptRow(ctx, scripts.get(i)));
                }
            }
        }).withAction(AcidIcons.ICON_PLUS, "导入脚本", new OnClickListener() {
            @Override
            public void onClick(View v) {
                showImportDialog();
            }
        }).withOnPause(new Runnable() {
            @Override
            public void run() {
                cancelDiskSync();
            }
        });
    }

    private void showHeaderActionMenu(View anchor, final List<UserscriptMeta> scripts) {
        final Context ctx = getContext();
        List<AcidContextMenu.ActionItem> actions = new ArrayList<AcidContextMenu.ActionItem>();
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_PLUS, "导入脚本", new Runnable() {
            @Override
            public void run() {
                showImportDialog();
            }
        }));
        if (scripts != null && !scripts.isEmpty()) {
            actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_DOWNLOAD, "导出全部脚本", new Runnable() {
                @Override
                public void run() {
                    if (mActionListener != null) {
                        mActionListener.onExportScripts(new ArrayList<UserscriptMeta>(scripts));
                    }
                }
            }));
            actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_CHECK, "选择导出脚本", new Runnable() {
                @Override
                public void run() {
                    showSelectExportDialog(scripts);
                }
            }));
        }
        AcidContextMenu.showForAnchor(ctx, anchor, mIsDarkMode, AcidLocale.tr("脚本操作"), actions);
    }

    private void showSelectExportDialog(final List<UserscriptMeta> scripts) {
        if (scripts == null || scripts.isEmpty()) return;
        final Context ctx = getContext();
        final String[] labels = new String[scripts.size()];
        final boolean[] checked = new boolean[scripts.size()];
        boolean hasCustom = false;
        for (int i = 0; i < scripts.size(); i++) {
            UserscriptMeta m = scripts.get(i);
            boolean builtin = UserscriptManager.isBuiltinScript(m);
            if (!builtin) hasCustom = true;
            labels[i] = builtin ? (AcidLocale.tr("[预设] ") + m.name) : m.name;
        }
        for (int i = 0; i < scripts.size(); i++) {
            checked[i] = !hasCustom || !UserscriptManager.isBuiltinScript(scripts.get(i));
        }

        AcidDialogs.chooseMulti(
            ctx, mIsDarkMode,
            "选择导出脚本",
            labels,
            checked,
            "导出",
            false,
            new AcidDialogs.MultiChoiceCallback() {
                @Override
                public boolean onConfirmed(boolean[] selected) {
                    List<UserscriptMeta> chosen = new ArrayList<UserscriptMeta>();
                    for (int i = 0; i < scripts.size() && i < selected.length; i++) {
                        if (selected[i]) chosen.add(scripts.get(i));
                    }
                    if (chosen.isEmpty()) {
                        AcidFeedback.warn(ctx, "请至少选择一个脚本");
                        return false;
                    }
                    if (mActionListener != null) {
                        mActionListener.onExportScripts(chosen);
                    }
                    return true;
                }
            }
        );
    }

    /** Fills {@code box} with the commands scripts registered on the page behind this sheet. */
    private void loadCommands(final Context ctx, final LinearLayout box) {
        if (mActionListener == null) return;
        mActionListener.onQueryCommands(new UserscriptManager.MenuCommandsCallback() {
            @Override
            public void onCommands(List<UserscriptManager.MenuCommand> commands) {
                if (!isAttachedToWindow() || commands == null || commands.isEmpty()) return;
                box.removeAllViews();
                box.addView(AcidWidgets.sectionHeader(
                    ctx, mIsDarkMode, "当前页面的脚本命令 (" + commands.size() + ")"));
                for (final UserscriptManager.MenuCommand cmd : commands) {
                    LinearLayout row = new AcidWidgets.ListRow()
                        .leadingIcon(AcidIcons.ICON_CLICK, AcidTheme.accent(mIsDarkMode), 19)
                        .title(cmd.title)
                        .subtitle(cmd.scriptName)
                        .build(ctx, mIsDarkMode);
                    row.setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            closeEntireModalFlow();
                            mActionListener.onRunCommand(cmd);
                        }
                    });
                    box.addView(row);
                }
            }
        });
    }

    private static String formatScriptSubtitle(UserscriptMeta meta) {
        StringBuilder sb = new StringBuilder();
        if (!meta.enabled) sb.append("已停用 · ");
        if (UserscriptManager.isBuiltinScript(meta)) sb.append("[预设] ");
        sb.append(meta.describeScope());
        if (!TextUtils.isEmpty(meta.version)) sb.append(" · v").append(meta.version);
        sb.append(" · ").append(meta.runAt);
        return sb.toString();
    }

    private View buildScriptRow(final Context ctx, final UserscriptMeta meta) {
        final Switch sw = new Switch(ctx);
        sw.setChecked(meta.enabled);
        AcidWidgets.styleSwitch(sw, mIsDarkMode, meta.enabled);

        final AcidWidgets.ListRow rowBuilder = new AcidWidgets.ListRow()
            .leadingIcon(
                AcidIcons.ICON_FILE,
                meta.enabled ? AcidTheme.accent(mIsDarkMode) : AcidTheme.iconDisabled(mIsDarkMode),
                19
            )
            .title(meta.name)
            .subtitle(formatScriptSubtitle(meta))
            .dimmed(!meta.enabled)
            .trailingView(sw);

        final LinearLayout card = rowBuilder.build(ctx, mIsDarkMode);

        // In-place optimistic visual update on toggle so the Switch thumb animation completes smoothly!
        final boolean[] reverting = new boolean[] { false };
        final int[] toggleGen = new int[] { 0 };
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, final boolean isChecked) {
                AcidWidgets.styleSwitch(sw, mIsDarkMode, isChecked);
                if (reverting[0]) return;
                if (mManager != null && meta.enabled != isChecked) {
                    final int expectedGen = ++toggleGen[0];
                    meta.enabled = isChecked;
                    applyScriptRowEnabledVisual(rowBuilder, card, meta, isChecked);
                    mManager.setScriptEnabledAsync(meta.fileName, isChecked, new AcidAsync.Callback<Boolean>() {
                        @Override
                        public void onSuccess(Boolean ok) {
                            if (expectedGen != toggleGen[0] || !isHostActivityAlive()) return;
                            if (Boolean.TRUE.equals(ok)) {
                                AcidFeedback.info(ctx, (isChecked ? "已启用「" : "已停用「") + meta.name + "」");
                                if (mActionListener != null) {
                                    mActionListener.onScriptsChanged();
                                }
                            } else {
                                revertSwitchRow(sw, rowBuilder, card, meta, !isChecked, reverting);
                                AcidFeedback.error(ctx, "保存失败");
                            }
                        }

                        @Override
                        public void onError(Exception error) {
                            if (expectedGen != toggleGen[0] || !isHostActivityAlive()) return;
                            revertSwitchRow(sw, rowBuilder, card, meta, !isChecked, reverting);
                            AcidFeedback.error(ctx, "保存失败");
                        }
                    });
                }
            }
        });

        card.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                pushPage(buildScriptDetailPage(meta));
            }
        });

        card.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showScriptContextMenu(card, meta);
                return true;
            }
        });

        return card;
    }

    private void revertSwitchRow(
        Switch sw,
        AcidWidgets.ListRow rowBuilder,
        LinearLayout card,
        UserscriptMeta meta,
        boolean targetEnabled,
        boolean[] reverting
    ) {
        meta.enabled = targetEnabled;
        reverting[0] = true;
        try {
            sw.setChecked(targetEnabled);
            AcidWidgets.styleSwitch(sw, mIsDarkMode, targetEnabled);
        } finally {
            reverting[0] = false;
        }
        applyScriptRowEnabledVisual(rowBuilder, card, meta, targetEnabled);
    }

    private void applyScriptRowEnabledVisual(
        AcidWidgets.ListRow rowBuilder,
        LinearLayout card,
        UserscriptMeta meta,
        boolean enabled
    ) {
        if (rowBuilder.iconView != null) {
            rowBuilder.iconView.setColor(
                enabled ? AcidTheme.accent(mIsDarkMode) : AcidTheme.iconDisabled(mIsDarkMode)
            );
        }
        if (rowBuilder.titleView != null) {
            rowBuilder.titleView.setTextColor(
                enabled ? AcidTheme.text(mIsDarkMode) : AcidTheme.muted(mIsDarkMode)
            );
            rowBuilder.titleView.setTypeface(enabled ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (rowBuilder.subtitleView != null) {
            rowBuilder.subtitleView.setText(AcidLocale.tr(formatScriptSubtitle(meta)));
        }
        card.setAlpha(enabled ? 1f : 0.75f);
    }

    private void showScriptContextMenu(View anchor, final UserscriptMeta meta) {
        final Context ctx = getContext();
        List<AcidContextMenu.ActionItem> actions = new ArrayList<AcidContextMenu.ActionItem>();
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_CLICK, "在当前页运行一次", new Runnable() {
            @Override
            public void run() {
                if (mActionListener != null) mActionListener.onRunScript(meta);
            }
        }));
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_EDIT, "编辑源码", new Runnable() {
            @Override
            public void run() {
                showEditor(meta);
            }
        }));
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_RELOAD, "检查更新", new Runnable() {
            @Override
            public void run() {
                checkUpdate(meta);
            }
        }));
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_DOWNLOAD, "导出脚本", new Runnable() {
            @Override
            public void run() {
                if (mActionListener != null) mActionListener.onExportScript(meta);
            }
        }));
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_INFO, "查看脚本详情", new Runnable() {
            @Override
            public void run() {
                pushPage(buildScriptDetailPage(meta));
            }
        }));
        actions.add(new AcidContextMenu.ActionItem(
            AcidIcons.ICON_CHECK,
            meta.enabled ? "停用脚本" : "启用脚本",
            new Runnable() {
                @Override
                public void run() {
                    if (mManager == null) return;
                    final boolean next = !meta.enabled;
                    meta.enabled = next;
                    mManager.setScriptEnabledAsync(meta.fileName, next, new AcidAsync.Callback<Boolean>() {
                        @Override
                        public void onSuccess(Boolean ok) {
                            if (!isHostActivityAlive()) return;
                            if (Boolean.TRUE.equals(ok)) {
                                if (mActionListener != null) mActionListener.onScriptsChanged();
                            } else {
                                meta.enabled = !next;
                                AcidFeedback.error(ctx, "保存失败");
                            }
                            if (isAttachedToWindow() && isShowing()) {
                                refreshActivePage();
                            }
                        }

                        @Override
                        public void onError(Exception error) {
                            meta.enabled = !next;
                            if (isHostActivityAlive()) {
                                AcidFeedback.error(ctx, "保存失败");
                            }
                        }
                    });
                }
            }
        ));
        actions.add(new AcidContextMenu.ActionItem(AcidIcons.ICON_TRASH, "删除脚本", true, new Runnable() {
            @Override
            public void run() {
                confirmDelete(meta);
            }
        }));
        AcidContextMenu.showForAnchor(ctx, anchor, mIsDarkMode, meta.name, actions);
    }

    // =========================================================================
    // LEVEL 2: Script Detail Page (Promoted from Cramped Dialog)
    // =========================================================================

    private UserscriptMeta findScriptMetaByFileName(String fileName) {
        if (mManager == null || fileName == null) return null;
        List<UserscriptMeta> list = mManager.getScripts();
        for (int i = 0; i < list.size(); i++) {
            UserscriptMeta m = list.get(i);
            if (fileName.equals(m.fileName)) return m;
        }
        return null;
    }

    private SheetPage buildScriptDetailPage(final UserscriptMeta initialMeta) {
        return new SheetPage(initialMeta.name, new FullPageRenderer() {
            @Override
            public void render(LinearLayout pinned, LinearLayout container, LinearLayout footer) {
                UserscriptMeta latest = findScriptMetaByFileName(initialMeta.fileName);
                final UserscriptMeta meta = (latest != null) ? latest : initialMeta;
                final Context ctx = getContext();
                int accent = AcidTheme.accent(mIsDarkMode);
                boolean en = AcidLocale.isEn();

                container.addView(AcidWidgets.sectionHeader(ctx, mIsDarkMode, "基本信息"));
                LinearLayout infoCard = AcidWidgets.contentCard(ctx, mIsDarkMode);

                if (!TextUtils.isEmpty(meta.description)) {
                    TextView desc = new TextView(ctx);
                    desc.setText(meta.description);
                    desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_BODY);
                    desc.setTextColor(AcidTheme.text(mIsDarkMode));
                    desc.setPadding(0, 0, 0, AcidTheme.dp(ctx, 8));
                    infoCard.addView(desc);
                }

                TextView info = new TextView(ctx);
                StringBuilder sb = new StringBuilder();
                sb.append(en ? "Status: " : "状态: ").append(meta.enabled
                    ? (en ? "Enabled" : "已启用")
                    : (en ? "Disabled" : "已停用")).append("\n");
                sb.append(en ? "Scope: " : "生效范围: ").append(AcidLocale.tr(meta.describeScope())).append("\n");
                sb.append(en ? "Run At: " : "注入时机: ").append(meta.runAt).append("\n");
                if (!meta.requires.isEmpty()) {
                    sb.append(en ? "Requires: " : "依赖脚本: ").append(meta.requires.size())
                      .append(en ? " external libraries\n" : " 个外部库\n");
                }
                if (!meta.grants.isEmpty()) {
                    sb.append(en ? "Grants: " : "权限声明: ");
                    for (int i = 0; i < meta.grants.size(); i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(meta.grants.get(i));
                    }
                    sb.append("\n");
                }
                if (!TextUtils.isEmpty(meta.author)) sb.append(en ? "Author: " : "作者: ").append(meta.author).append("\n");
                if (!TextUtils.isEmpty(meta.version)) sb.append(en ? "Version: v" : "版本: v").append(meta.version).append("\n");
                if (!TextUtils.isEmpty(meta.homepageUrl)) sb.append(en ? "Homepage: " : "主页: ").append(meta.homepageUrl).append("\n");
                if (!TextUtils.isEmpty(meta.supportUrl)) sb.append(en ? "Support: " : "反馈: ").append(meta.supportUrl).append("\n");
                if (!TextUtils.isEmpty(UserscriptManager.updateUrlOf(meta))) {
                    sb.append(en ? "Update URL: " : "更新源: ").append(UserscriptManager.updateUrlOf(meta)).append("\n");
                }
                if (meta.unwrap) sb.append(en ? "Execution: @unwrap (Page Scope)\n" : "运行方式: @unwrap（页面作用域）\n");
                sb.append(en ? "File: " : "文件名: ").append(meta.fileName);
                info.setText(sb.toString());
                info.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_CAPTION);
                info.setTextColor(AcidTheme.muted(mIsDarkMode));
                info.setLineSpacing(AcidTheme.dp(ctx, 2.5f), 1f);
                infoCard.addView(info);
                container.addView(infoCard);

                container.addView(AcidWidgets.sectionHeader(ctx, mIsDarkMode, "源码预览"));
                container.addView(AcidWidgets.codePreviewBox(ctx, mIsDarkMode, meta.body, 2400));

                final boolean[] toggling = new boolean[] { false };
                TextView btnToggle = AcidWidgets.secondaryButton(
                    ctx, mIsDarkMode,
                    meta.enabled ? "停用脚本" : "启用脚本",
                    AcidTheme.text(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(final View v) {
                            if (mManager == null || toggling[0]) return;
                            toggling[0] = true;
                            v.setEnabled(false);
                            v.setAlpha(0.5f);
                            final boolean next = !meta.enabled;
                            meta.enabled = next;
                            mManager.setScriptEnabledAsync(meta.fileName, next, new AcidAsync.Callback<Boolean>() {
                                @Override
                                public void onSuccess(Boolean ok) {
                                    toggling[0] = false;
                                    v.setEnabled(true);
                                    v.setAlpha(1f);
                                    if (!isHostActivityAlive()) return;
                                    if (Boolean.TRUE.equals(ok)) {
                                        AcidFeedback.info(ctx, (next ? "已启用「" : "已停用「") + meta.name + "」");
                                        if (mActionListener != null) mActionListener.onScriptsChanged();
                                    } else {
                                        meta.enabled = !next;
                                        AcidFeedback.error(ctx, "保存失败");
                                    }
                                    if (isAttachedToWindow() && isShowing()) {
                                        refreshActivePage();
                                    }
                                }

                                @Override
                                public void onError(Exception error) {
                                    toggling[0] = false;
                                    v.setEnabled(true);
                                    v.setAlpha(1f);
                                    meta.enabled = !next;
                                    if (isHostActivityAlive()) {
                                        AcidFeedback.error(ctx, "保存失败");
                                    }
                                }
                            });
                        }
                    }
                );
                TextView btnRun = AcidWidgets.primaryButton(
                    ctx, mIsDarkMode, "在当前页运行", accent,
                    new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            closeEntireModalFlow();
                            if (mActionListener != null) mActionListener.onRunScript(meta);
                        }
                    }
                );
                footer.addView(AcidWidgets.buttonRow(ctx, btnToggle, btnRun));

                TextView btnEdit = AcidWidgets.secondaryButton(
                    ctx, mIsDarkMode, "编辑源码", AcidTheme.text(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showEditor(meta);
                        }
                    }
                );
                TextView btnExport = AcidWidgets.secondaryButton(
                    ctx, mIsDarkMode, "导出脚本", AcidTheme.text(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (mActionListener != null) mActionListener.onExportScript(meta);
                        }
                    }
                );
                View secondRow = AcidWidgets.buttonRow(ctx, btnEdit, btnExport);
                LinearLayout.LayoutParams secondLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                secondLp.topMargin = AcidTheme.dp(ctx, 10);
                footer.addView(secondRow, secondLp);

                TextView btnUpdate = AcidWidgets.secondaryButton(
                    ctx, mIsDarkMode, "检查更新", AcidTheme.text(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            checkUpdate(meta);
                        }
                    }
                );
                TextView btnCopy = AcidWidgets.secondaryButton(
                    ctx, mIsDarkMode, "复制源码", AcidTheme.text(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (mManager == null) {
                                AcidFeedback.error(ctx, "无法读取脚本文件");
                                return;
                            }
                            cancelSourceRead();
                            final AcidAsync.Handle[] handleRef = new AcidAsync.Handle[1];
                            handleRef[0] = AcidAsync.run(new AcidAsync.Task<String>() {
                                @Override
                                public String execute() {
                                    return mManager.readScriptSource(meta.fileName);
                                }
                            }, new AcidAsync.Callback<String>() {
                                @Override
                                public void onSuccess(String source) {
                                    if (mSourceReadHandle == handleRef[0]) {
                                        mSourceReadHandle = null;
                                    }
                                    if (!isHostActivityAlive()) return;
                                    if (source == null) {
                                        AcidFeedback.error(ctx, "无法读取脚本文件");
                                        return;
                                    }
                                    AcidIo.copyToClipboard(ctx, meta.name, source, "已复制脚本源码");
                                }

                                @Override
                                public void onError(Exception error) {
                                    if (mSourceReadHandle == handleRef[0]) {
                                        mSourceReadHandle = null;
                                    }
                                    if (isHostActivityAlive()) {
                                        AcidFeedback.error(ctx, "无法读取脚本文件");
                                    }
                                }
                            });
                            mSourceReadHandle = handleRef[0];
                        }
                    }
                );
                View thirdRow = AcidWidgets.buttonRow(ctx, btnUpdate, btnCopy);
                LinearLayout.LayoutParams thirdLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                thirdLp.topMargin = AcidTheme.dp(ctx, 10);
                footer.addView(thirdRow, thirdLp);
            }
        }).withRawTitle().withAction(AcidIcons.ICON_TRASH, "删除", AcidTheme.COLOR_RED, new OnClickListener() {
            @Override
            public void onClick(View v) {
                UserscriptMeta cur = findScriptMetaByFileName(initialMeta.fileName);
                confirmDelete(cur != null ? cur : initialMeta);
            }
        });
    }

    /** Opens the Tier-2 full-sheet source editor; saves back to the same file and reloads the engine. */
    private void showEditor(final UserscriptMeta meta) {
        final Context ctx = getContext();
        if (mManager == null || meta == null) {
            AcidFeedback.error(ctx, "无法读取脚本文件");
            return;
        }
        cancelSourceRead();
        final AcidAsync.Handle[] handleRef = new AcidAsync.Handle[1];
        handleRef[0] = AcidAsync.run(new AcidAsync.Task<String>() {
            @Override
            public String execute() {
                return mManager.readScriptSource(meta.fileName);
            }
        }, new AcidAsync.Callback<String>() {
            @Override
            public void onSuccess(String original) {
                if (mSourceReadHandle == handleRef[0]) {
                    mSourceReadHandle = null;
                }
                if (!isHostActivityAlive() || !isAttachedToWindow() || !isShowing()) return;
                if (original == null) {
                    AcidFeedback.error(ctx, "无法读取脚本文件");
                    return;
                }
                pushPage(buildSourceEditorPage(meta, original));
            }

            @Override
            public void onError(Exception error) {
                if (mSourceReadHandle == handleRef[0]) {
                    mSourceReadHandle = null;
                }
                if (isHostActivityAlive()) {
                    AcidFeedback.error(ctx, "无法读取脚本文件");
                }
            }
        });
        mSourceReadHandle = handleRef[0];
    }

    private SheetPage buildSourceEditorPage(final UserscriptMeta meta, final String original) {
        final String[] draft = new String[] { original };
        return new SheetPage("编辑「" + meta.name + "」", new FullPageRenderer() {
            @Override
            public void render(LinearLayout pinned, LinearLayout container, LinearLayout footer) {
                final Context ctx = getContext();
                container.addView(AcidWidgets.sectionHeader(ctx, mIsDarkMode, "脚本源码"));
                container.addView(AcidWidgets.descriptionText(ctx, mIsDarkMode, meta.fileName));

                final EditText et = AcidWidgets.codeEditorField(
                    ctx, mIsDarkMode, draft[0], "// ==UserScript== ...", 16
                );
                et.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        draft[0] = s != null ? s.toString() : "";
                    }
                });
                container.addView(et);

                TextView btnCancel = AcidWidgets.secondaryButton(
                    ctx, mIsDarkMode, "取消", AcidTheme.muted(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            popPage();
                        }
                    }
                );
                final boolean[] saving = new boolean[] { false };
                TextView btnSave = AcidWidgets.primaryButton(
                    ctx, mIsDarkMode, "保存", AcidTheme.accent(mIsDarkMode),
                    new OnClickListener() {
                        @Override
                        public void onClick(final View v) {
                            if (saving[0]) return;
                            AcidTheme.hideKeyboard(UserscriptSheet.this);
                            final String input = et.getText() != null ? et.getText().toString() : "";
                            if (input.trim().isEmpty()) {
                                AcidFeedback.warn(ctx, "脚本内容不能为空");
                                return;
                            }
                            if (input.equals(original)) {
                                popPage();
                                return;
                            }
                            final UserscriptMeta fresh = UserscriptMeta.parse(meta.fileName, input);
                            if (!fresh.hasMetadata) {
                                AcidFeedback.warn(ctx, "缺少 ==UserScript== 元数据块");
                                return;
                            }
                            if (mManager == null) {
                                AcidFeedback.error(ctx, "保存失败");
                                return;
                            }
                            saving[0] = true;
                            v.setEnabled(false);
                            v.setAlpha(0.5f);
                            AcidAsync.runSerialized(new Runnable() {
                                @Override
                                public void run() {
                                    final String err = mManager.installUserscript(meta.fileName, input);
                                    AcidAsync.postToMain(new Runnable() {
                                        @Override
                                        public void run() {
                                            saving[0] = false;
                                            v.setEnabled(true);
                                            v.setAlpha(1f);
                                            if (!isHostActivityAlive()) return;
                                            if (err != null) {
                                                AcidFeedback.error(ctx, "保存失败: " + err);
                                                return;
                                            }
                                            AcidFeedback.ok(ctx, "已保存「" + fresh.name + "」");
                                            if (mActionListener != null) mActionListener.onScriptsChanged();
                                            if (isAttachedToWindow() && isShowing()) {
                                                popPage();
                                            }
                                        }
                                    });
                                }
                            });
                        }
                    }
                );
                footer.addView(AcidWidgets.buttonRow(ctx, btnCancel, btnSave));
            }
        });
    }

    /** Checks {@code @updateURL} in the background and offers to install a newer version. */
    private void checkUpdate(final UserscriptMeta meta) {
        final Context ctx = getContext();
        if (UserscriptManager.updateUrlOf(meta).isEmpty()) {
            AcidFeedback.warn(ctx, "该脚本未声明 @updateURL / @downloadURL");
            return;
        }
        cancelUpdateCheck();
        AcidFeedback.info(ctx, "正在检查更新...");
        final AcidAsync.Handle[] handleRef = new AcidAsync.Handle[1];
        handleRef[0] = AcidAsync.run(new AcidAsync.Task<UserscriptManager.UpdateInfo>() {
            @Override
            public UserscriptManager.UpdateInfo execute() {
                return mManager.checkForUpdate(meta);
            }
        }, new AcidAsync.Callback<UserscriptManager.UpdateInfo>() {
            @Override
            public void onSuccess(final UserscriptManager.UpdateInfo info) {
                if (mUpdateCheckHandle == handleRef[0]) {
                    mUpdateCheckHandle = null;
                }
                if (!isHostActivityAlive() || !isAttachedToWindow() || !isShowing()) return;
                if (info == null) {
                    AcidFeedback.warn(ctx, "检查更新失败，请检查网络或更新源");
                    return;
                }
                if (!info.newer) {
                    AcidFeedback.ok(ctx, "已是最新版本 v" + meta.version);
                    return;
                }
                AcidDialogs.confirmDanger(
                    ctx, mIsDarkMode,
                    "发现新版本",
                    "「" + meta.name + "」v" + meta.version + " → v" + info.remoteVersion + "，是否更新？",
                    "更新",
                    new Runnable() {
                        @Override
                        public void run() {
                            if (mManager == null) return;
                            AcidAsync.runSerialized(new Runnable() {
                                @Override
                                public void run() {
                                    final String err = mManager.applyUpdate(meta, info.remoteContent);
                                    AcidAsync.postToMain(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!isHostActivityAlive()) return;
                                            if (err == null) {
                                                AcidFeedback.ok(ctx, "已更新到 v" + info.remoteVersion);
                                                if (mActionListener != null) mActionListener.onScriptsChanged();
                                                if (isAttachedToWindow() && isShowing()) {
                                                    setRootPage(buildScriptsListPage());
                                                }
                                            } else {
                                                AcidFeedback.error(ctx, "更新失败: " + err);
                                            }
                                        }
                                    });
                                }
                            });
                        }
                    }
                );
            }

            @Override
            public void onError(Exception error) {
                if (mUpdateCheckHandle == handleRef[0]) {
                    mUpdateCheckHandle = null;
                }
                if (!isHostActivityAlive() || !isAttachedToWindow() || !isShowing()) return;
                AcidFeedback.error(ctx, "检查更新失败");
            }
        });
        mUpdateCheckHandle = handleRef[0];
    }

    private void confirmDelete(final UserscriptMeta meta) {
        final Context ctx = getContext();
        AcidDialogs.confirmDanger(
            ctx, mIsDarkMode,
            "删除脚本",
            "确定删除用户脚本「" + meta.name + "」(" + meta.fileName + ") 吗？",
            "删除",
            new Runnable() {
                @Override
                public void run() {
                    if (mManager == null) return;
                    AcidAsync.runSerialized(new Runnable() {
                        @Override
                        public void run() {
                            final boolean ok = mManager.deleteUserscript(meta.fileName);
                            AcidAsync.postToMain(new Runnable() {
                                @Override
                                public void run() {
                                    if (!isHostActivityAlive()) return;
                                    AcidFeedback.info(ctx, ok ? "已删除「" + meta.name + "」" : "删除失败");
                                    if (isAttachedToWindow() && isShowing()) {
                                        setRootPage(buildScriptsListPage());
                                    }
                                    if (mActionListener != null) {
                                        mActionListener.onScriptsChanged();
                                    }
                                }
                            });
                        }
                    });
                }
            }
        );
    }

    // =========================================================================
    // Script Import & Remote .user.js Installer
    // =========================================================================

    public void showImportDialog() {
        final Context ctx = getContext();
        AcidDialogs.inputMultiLine(
            ctx, mIsDarkMode,
            "导入用户脚本",
            "脚本 URL 或源码",
            "",
            "https://.../script.user.js",
            4,
            "安装",
            "请输入脚本链接或源码",
            new AcidDialogs.InputSubmitListener() {
                @Override
                public boolean onSubmit(String input) {
                    String trimmed = input.trim();
                    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                        String inferred = UserscriptManager.inferFileNameFromUrl(trimmed);
                        requestInstallFromUrl(trimmed, inferred);
                        return true;
                    } else if (input.contains("==UserScript==")) {
                        String resolved = (mManager != null)
                            ? mManager.resolveImportFileName("", "", input)
                            : ("custom_" + (System.currentTimeMillis() % 10000) + ".user.js");
                        showInstallConfirmDialog(
                            "手动导入",
                            resolved,
                            input
                        );
                        return true;
                    } else {
                        AcidFeedback.warn(ctx, "未检测到有效 URL 或 ==UserScript== 元数据头");
                        return false;
                    }
                }
            }
        );
    }

    public void requestInstallFromUrl(final String url, final String fileName) {
        final Context ctx = getContext();
        String label = (fileName != null && !fileName.trim().isEmpty()) ? fileName : url;
        cancelRemoteInstall();
        AcidFeedback.info(ctx, "正在拉取脚本: " + label + "...");
        final AcidAsync.Handle[] handleRef = new AcidAsync.Handle[1];
        handleRef[0] = AcidAsync.run(new AcidAsync.Task<String>() {
            @Override
            public String execute() throws Exception {
                return AcidHttp.fetchText(url, 8000, 12000, UserscriptManager.MAX_SCRIPT_BYTES);
            }
        }, new AcidAsync.Callback<String>() {
            @Override
            public void onSuccess(String scriptContent) {
                if (mRemoteInstallHandle == handleRef[0]) {
                    mRemoteInstallHandle = null;
                }
                if (!isHostActivityAlive()) return;
                if (scriptContent == null || scriptContent.trim().isEmpty()) {
                    AcidFeedback.warn(ctx, "获取脚本失败，内容为空");
                    return;
                }
                String resolvedName = (mManager != null)
                    ? mManager.resolveImportFileName(url, fileName, scriptContent)
                    : UserscriptManager.resolveImportFileName(url, fileName, scriptContent, null);
                showInstallConfirmDialog(url, resolvedName, scriptContent);
            }

            @Override
            public void onError(Exception error) {
                if (mRemoteInstallHandle == handleRef[0]) {
                    mRemoteInstallHandle = null;
                }
                if (!isHostActivityAlive()) return;
                AcidFeedback.error(ctx, "获取脚本失败，请检查网络连接");
            }
        });
        mRemoteInstallHandle = handleRef[0];
    }

    public void showInstallConfirmDialog(
        String sourceLabel,
        final String fileName,
        final String content
    ) {
        final Context ctx = getContext();
        final UserscriptMeta meta = UserscriptMeta.parse(fileName, content);

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView tvName = new TextView(ctx);
        tvName.setText(meta.name + (!TextUtils.isEmpty(meta.version) ? " v" + meta.version : ""));
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_HERO);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setTextColor(AcidTheme.text(mIsDarkMode));
        box.addView(tvName);

        if (!TextUtils.isEmpty(meta.description)) {
            TextView tvDesc = new TextView(ctx);
            tvDesc.setText(meta.description);
            tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_BODY);
            tvDesc.setTextColor(AcidTheme.text(mIsDarkMode));
            tvDesc.setPadding(0, AcidTheme.dp(ctx, 4), 0, 0);
            box.addView(tvDesc);
        }

        boolean en = AcidLocale.isEn();
        StringBuilder scopeSb = new StringBuilder();
        scopeSb.append(en ? "Scope: " : "生效范围: ").append(AcidLocale.tr(meta.describeScope()))
            .append(en ? "\nRun At: " : "\n注入时机: ").append(meta.runAt);
        if (!meta.requires.isEmpty()) {
            scopeSb.append(en ? "\nRequires: " : "\n外部依赖: ").append(meta.requires.size())
                .append(en ? " libraries" : " 个库");
        }
        if (!meta.grants.isEmpty()) {
            scopeSb.append(en ? "\nGrants: " : "\n权限声明: ");
            for (int i = 0; i < meta.grants.size(); i++) {
                if (i > 0) scopeSb.append(", ");
                scopeSb.append(meta.grants.get(i));
            }
        }
        scopeSb.append(en ? "\nSource: " : "\n脚本来源: ").append(AcidLocale.tr(sourceLabel));

        TextView tvScope = new TextView(ctx);
        tvScope.setText(scopeSb.toString());
        tvScope.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_CAPTION);
        tvScope.setTextColor(AcidTheme.muted(mIsDarkMode));
        tvScope.setLineSpacing(AcidTheme.dp(ctx, 2.5f), 1f);
        tvScope.setPadding(0, AcidTheme.dp(ctx, 8), 0, AcidTheme.dp(ctx, 10));
        box.addView(tvScope);

        box.addView(AcidWidgets.codePreviewBox(ctx, mIsDarkMode, content, 360));

        new AcidDialog(ctx, mIsDarkMode)
            .setTitle("安装用户脚本")
            .setCustomView(box)
            .setPositiveButton("安装", new AcidDialog.OnActionListener() {
                @Override
                public boolean onAction(Dialog dialog) {
                    if (mManager == null) return true;
                    AcidAsync.runSerialized(new Runnable() {
                        @Override
                        public void run() {
                            final String err = mManager.installUserscript(fileName, content);
                            AcidAsync.postToMain(new Runnable() {
                                @Override
                                public void run() {
                                    if (!isHostActivityAlive()) return;
                                    if (err == null) {
                                        AcidFeedback.ok(ctx, "已成功安装脚本「" + meta.name + "」");
                                        if (isAttachedToWindow() && isShowing()) {
                                            setRootPage(buildScriptsListPage());
                                        }
                                        if (mActionListener != null) {
                                            mActionListener.onScriptsChanged();
                                        }
                                    } else {
                                        AcidFeedback.error(ctx, "安装失败: " + err);
                                    }
                                }
                            });
                        }
                    });
                    return true;
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }
}
