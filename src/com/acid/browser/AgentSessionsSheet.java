package com.acid.browser;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Agent Conversation Sessions Sheet built on {@link AcidBottomSheetView}'s {@link SheetPage}
 * template, {@link AcidWidgets.ListRow}, and {@link AcidDialogs}.
 */
public class AgentSessionsSheet extends AcidBottomSheetView {

    private final AcidAgentLoop mAgentLoop;
    private AcidAsync.Handle mLoadSessionsHandle = null;
    private int mLoadGeneration = 0;

    public AgentSessionsSheet(Context context, AcidAgentLoop agentLoop) {
        super(context);
        mAgentLoop = agentLoop;
        setRootPage(buildSessionsPage());
    }

    private void cancelSessionsLoad() {
        mLoadGeneration++;
        if (mLoadSessionsHandle != null) {
            mLoadSessionsHandle.cancel();
            mLoadSessionsHandle = null;
        }
    }

    @Override
    public void dismiss() {
        cancelSessionsLoad();
        super.dismiss();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSessionsLoad();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onResetToRootPage() {
        setRootPage(buildSessionsPage());
    }

    @Override
    public void show() {
        if (getPageDepth() == 0) {
            setRootPage(buildSessionsPage());
        }
        super.show();
    }

    private SheetPage buildSessionsPage() {
        return new SheetPage("历史会话", new PageRenderer() {
            @Override
            public void render(LinearLayout pinned, final LinearLayout container) {
                if (mAgentLoop == null || mAgentLoop.getSessionStore() == null) return;

                Context ctx = getContext();
                TextView loadingTv = new TextView(ctx);
                loadingTv.setText(AcidLocale.tr("加载中..."));
                loadingTv.setTextColor(AcidTheme.muted(mIsDarkMode));
                loadingTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_BODY);
                loadingTv.setGravity(Gravity.CENTER);
                int padV = AcidTheme.dp(ctx, 20);
                loadingTv.setPadding(0, padV, 0, padV);
                container.addView(loadingTv);

                final AcidSessionStore store = mAgentLoop.getSessionStore();
                cancelSessionsLoad();
                final int expectedGen = mLoadGeneration;

                mLoadSessionsHandle = AcidAsync.run(new AcidAsync.Task<List<AcidSessionStore.SessionMeta>>() {
                    @Override
                    public List<AcidSessionStore.SessionMeta> execute() {
                        return store.listSessions();
                    }
                }, new AcidAsync.Callback<List<AcidSessionStore.SessionMeta>>() {
                    @Override
                    public void onSuccess(List<AcidSessionStore.SessionMeta> sessions) {
                        if (expectedGen != mLoadGeneration) return;
                        mLoadSessionsHandle = null;
                        if (!isShowing() || !isAttachedToWindow()) return;
                        container.removeAllViews();
                        renderSessionList(container, sessions);
                    }

                    @Override
                    public void onError(Exception error) {
                        if (expectedGen == mLoadGeneration) {
                            mLoadSessionsHandle = null;
                        }
                    }
                });
            }
        }).withAction(AcidIcons.ICON_PLUS, "新建对话", new OnClickListener() {
            @Override
            public void onClick(View v) {
                closeEntireModalFlow();
                if (mAgentLoop != null) {
                    mAgentLoop.startNewSession();
                }
            }
        });
    }

    private void renderSessionList(LinearLayout container, List<AcidSessionStore.SessionMeta> sessions) {
        if (mAgentLoop == null) return;
        final Context ctx = getContext();
        final AcidSessionStore.AgentSession active = mAgentLoop.getActiveSession();

        if (sessions == null || sessions.isEmpty()) {
            container.addView(AcidWidgets.emptyState(
                ctx, mIsDarkMode, AcidIcons.ICON_CHAT_LIST, "暂无历史对话"
            ));
            return;
        }

        container.addView(AcidWidgets.sectionHeader(ctx, mIsDarkMode, "全部会话 (" + sessions.size() + ")"));
        int accent = AcidTheme.accent(mIsDarkMode);

        for (int i = 0; i < sessions.size(); i++) {
            final AcidSessionStore.SessionMeta meta = sessions.get(i);
            boolean isCurrent = (active != null && active.id.equals(meta.id));

            String baseTitle = "新对话".equals(meta.title) ? AcidLocale.tr("新对话") : meta.title;
            String displayTitle = baseTitle + (isCurrent ? (AcidLocale.isEn() ? " (Current)" : " (当前)") : "");
            LinearLayout row = new AcidWidgets.ListRow()
                .leadingIcon(AcidIcons.ICON_CHAT_LIST, accent, 18)
                .title(displayTitle)
                .subtitle(meta.getFormattedTime() + " · " + meta.messageCount + " 条消息")
                .selected(isCurrent, accent)
                .trailingIconAction(ctx, mIsDarkMode, AcidIcons.ICON_TRASH, AcidTheme.muted(mIsDarkMode), new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmDeleteSession(meta);
                    }
                })
                .onClick(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeEntireModalFlow();
                        if (mAgentLoop != null) {
                            mAgentLoop.switchSession(meta.id);
                        }
                    }
                })
                .build(ctx, mIsDarkMode);

            container.addView(row);
        }
    }

    private void confirmDeleteSession(final AcidSessionStore.SessionMeta meta) {
        final Context ctx = getContext();
        AcidDialogs.confirmDanger(
            ctx, mIsDarkMode,
            "删除对话记录",
            "确定删除对话「" + meta.title + "」吗？删除后无法恢复。",
            "删除",
            new Runnable() {
                @Override
                public void run() {
                    if (mAgentLoop == null) return;
                    mAgentLoop.deleteSession(meta.id, new Runnable() {
                        @Override
                        public void run() {
                            if (isAttachedToWindow() && isShowing()) {
                                refreshActivePage();
                            }
                            if (isHostActivityAlive()) {
                                AcidFeedback.info(ctx, "已删除对话");
                            }
                        }
                    });
                }
            }
        );
    }
}
