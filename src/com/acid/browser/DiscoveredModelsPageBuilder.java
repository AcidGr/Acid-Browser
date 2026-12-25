package com.acid.browser;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * L4 BottomSheet sub-page builder for searching, filtering, paginating, and toggling
 * remotely discovered models onto a provider draft.
 */
public final class DiscoveredModelsPageBuilder {

    static final int PAGE_SIZE = 60;

    static final class SelectionDelta {
        final int added;
        final int removed;
        final int total;

        SelectionDelta(int added, int removed, int total) {
            this.added = added;
            this.removed = removed;
            this.total = total;
        }
    }

    private static final class PickerState {
        final LinkedHashSet<String> selectedIds = new LinkedHashSet<String>();
        String query = "";
        boolean chatOnly;
        int visibleLimit = PAGE_SIZE;

        PickerState(boolean initialChatOnly) {
            this.chatOnly = initialChatOnly;
        }
    }

    private DiscoveredModelsPageBuilder() {}

    /**
     * Applies the user's checked selection over {@code discovered} to {@code draft.models}:
     * preserves existing models absent from {@code discovered}, keeps checked discovered models,
     * removes unchecked discovered models, and appends newly checked discovered models.
     */
    static SelectionDelta applyDiscoveredSelection(
        AcidModelStore.ConfiguredProvider draft,
        List<AcidModelStore.ModelEntry> discovered,
        Set<String> selectedIds
    ) {
        Set<String> discoveredIds = new HashSet<String>();
        if (discovered != null) {
            for (int i = 0; i < discovered.size(); i++) {
                AcidModelStore.ModelEntry m = discovered.get(i);
                if (m != null && m.id != null && !m.id.isEmpty()) {
                    discoveredIds.add(m.id);
                }
            }
        }
        Set<String> chosen = selectedIds != null ? selectedIds : new HashSet<String>();

        List<AcidModelStore.ModelEntry> nextModels = new ArrayList<AcidModelStore.ModelEntry>();
        Set<String> retainedIds = new HashSet<String>();
        int removed = 0;
        for (int i = 0; i < draft.models.size(); i++) {
            AcidModelStore.ModelEntry existing = draft.models.get(i);
            if (existing == null || existing.id == null || existing.id.isEmpty()) {
                continue;
            }
            if (!discoveredIds.contains(existing.id)) {
                if (retainedIds.add(existing.id)) {
                    nextModels.add(existing);
                }
            } else if (chosen.contains(existing.id)) {
                if (retainedIds.add(existing.id)) {
                    nextModels.add(existing);
                }
            } else {
                removed++;
            }
        }

        int added = 0;
        if (discovered != null) {
            for (int i = 0; i < discovered.size(); i++) {
                AcidModelStore.ModelEntry m = discovered.get(i);
                if (m == null || m.id == null || m.id.isEmpty()) {
                    continue;
                }
                if (chosen.contains(m.id) && retainedIds.add(m.id)) {
                    nextModels.add(m.copy());
                    added++;
                }
            }
        }

        draft.models.clear();
        draft.models.addAll(nextModels);
        return new SelectionDelta(added, removed, draft.models.size());
    }

    public static AcidBottomSheetView.SheetPage build(
        final Context ctx,
        final AcidBottomSheetView hostSheet,
        final AcidModelStore.ConfiguredProvider draft,
        final List<AcidModelStore.ModelEntry> discovered
    ) {
        final List<AcidModelStore.ModelEntry> safeDiscovered = discovered != null
            ? discovered
            : new ArrayList<AcidModelStore.ModelEntry>();

        int chatCountTmp = 0;
        for (int i = 0; i < safeDiscovered.size(); i++) {
            if (ModelDiscoveryClient.isLikelyChatModel(safeDiscovered.get(i))) {
                chatCountTmp++;
            }
        }
        final int chatCount = chatCountTmp;
        final boolean hasMixedTypes = (chatCount > 0 && chatCount < safeDiscovered.size());

        final PickerState state = new PickerState(hasMixedTypes);
        for (int i = 0; i < safeDiscovered.size(); i++) {
            AcidModelStore.ModelEntry m = safeDiscovered.get(i);
            if (m != null && !m.id.isEmpty() && draft.findModel(m.id) != null) {
                state.selectedIds.add(m.id);
            }
        }

        final EditText[] activeSearchRef = new EditText[1];
        final Runnable[] pendingFilterRef = new Runnable[1];

        return new AcidBottomSheetView.SheetPage("选择模型", new AcidBottomSheetView.FullPageRenderer() {
            @Override
            public void render(LinearLayout pinned, LinearLayout container, LinearLayout footer) {
                final boolean dark = hostSheet.isDarkMode();
                final int accent = AcidTheme.accent(dark);
                final int textCol = AcidTheme.text(dark);
                final int mutedCol = AcidTheme.muted(dark);

                final LinearLayout listBox = new LinearLayout(ctx);
                listBox.setOrientation(LinearLayout.VERTICAL);

                final TextView btnConfirm = AcidWidgets.primaryButton(
                    ctx, dark,
                    "确认选择 (" + state.selectedIds.size() + ")",
                    accent,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            SelectionDelta delta = applyDiscoveredSelection(draft, safeDiscovered, state.selectedIds);
                            AcidFeedback.ok(ctx, "已更新模型列表 (当前 " + delta.total + " 个)");
                            hostSheet.popPage();
                        }
                    }
                );
                footer.addView(btnConfirm, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ));

                final List<AcidModelStore.ModelEntry> filtered = new ArrayList<AcidModelStore.ModelEntry>();
                final int[] renderedCount = new int[]{0};

                final Runnable appendBatch = new Runnable() {
                    @Override
                    public void run() {
                        int target = Math.min(filtered.size(), state.visibleLimit);
                        while (renderedCount[0] < target) {
                            final AcidModelStore.ModelEntry m = filtered.get(renderedCount[0]);
                            renderedCount[0]++;
                            boolean isSel = state.selectedIds.contains(m.id);

                            final LinearLayout row = AcidWidgets.listItemCard(ctx, dark, isSel, accent);
                            row.setOrientation(LinearLayout.HORIZONTAL);
                            row.setGravity(Gravity.CENTER_VERTICAL);

                            final AcidWidgets.CheckIndicator check = new AcidWidgets.CheckIndicator(ctx, dark, isSel);
                            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                                check.view.getLayoutParams().width, check.view.getLayoutParams().height
                            );
                            cLp.rightMargin = AcidTheme.dp(ctx, 10);
                            row.addView(check.view, cLp);

                            LinearLayout textBox = new LinearLayout(ctx);
                            textBox.setOrientation(LinearLayout.VERTICAL);

                            TextView tvTitle = new TextView(ctx);
                            tvTitle.setText(m.name);
                            tvTitle.setTextColor(textCol);
                            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_BODY);
                            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
                            tvTitle.setSingleLine(true);
                            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
                            textBox.addView(tvTitle);

                            if (!m.id.equals(m.name)) {
                                TextView tvSub = new TextView(ctx);
                                tvSub.setText(m.id);
                                tvSub.setTextColor(mutedCol);
                                tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, AcidTheme.SP_BADGE);
                                tvSub.setSingleLine(true);
                                tvSub.setEllipsize(TextUtils.TruncateAt.END);
                                textBox.addView(tvSub);
                            }

                            row.addView(textBox, new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                            ));

                            row.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    boolean nowSelected;
                                    if (state.selectedIds.contains(m.id)) {
                                        state.selectedIds.remove(m.id);
                                        nowSelected = false;
                                    } else {
                                        state.selectedIds.add(m.id);
                                        nowSelected = true;
                                    }
                                    check.setChecked(ctx, dark, nowSelected);
                                    AcidWidgets.updateListItemCardSelection(ctx, dark, row, nowSelected, accent);
                                    btnConfirm.setText(AcidLocale.tr("确认选择 (" + state.selectedIds.size() + ")"));
                                }
                            });

                            listBox.addView(row);
                        }
                    }
                };

                final Runnable rebuildList = new Runnable() {
                    @Override
                    public void run() {
                        filtered.clear();
                        renderedCount[0] = 0;
                        listBox.removeAllViews();
                        ScrollView sv = hostSheet.getScrollView();
                        if (sv != null) {
                            sv.scrollTo(0, 0);
                        }

                        String q = state.query != null ? state.query.trim().toLowerCase(Locale.US) : "";
                        for (int i = 0; i < safeDiscovered.size(); i++) {
                            AcidModelStore.ModelEntry m = safeDiscovered.get(i);
                            if (m == null || m.id.isEmpty()) continue;
                            if (state.chatOnly && !ModelDiscoveryClient.isLikelyChatModel(m)) {
                                continue;
                            }
                            if (!q.isEmpty()) {
                                String idLow = m.id.toLowerCase(Locale.US);
                                String nameLow = m.name != null ? m.name.toLowerCase(Locale.US) : "";
                                if (!idLow.contains(q) && !nameLow.contains(q)) {
                                    continue;
                                }
                            }
                            filtered.add(m);
                        }

                        if (filtered.isEmpty()) {
                            listBox.addView(AcidWidgets.emptyState(
                                ctx, dark, AcidIcons.ICON_MODEL, "未找到匹配模型"
                            ));
                            return;
                        }
                        appendBatch.run();
                    }
                };

                if (safeDiscovered.size() > 6) {
                    final EditText etSearch = new EditText(ctx);
                    etSearch.setText(state.query);
                    activeSearchRef[0] = etSearch;
                    pinned.addView(AcidWidgets.searchBox(ctx, dark, etSearch, "搜索模型"));

                    etSearch.addTextChangedListener(new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                        @Override
                        public void onTextChanged(CharSequence s, int start, int before, int count) {
                            state.query = s != null ? s.toString() : "";
                            if (pendingFilterRef[0] != null) {
                                etSearch.removeCallbacks(pendingFilterRef[0]);
                            }
                            pendingFilterRef[0] = new Runnable() {
                                @Override
                                public void run() {
                                    if (listBox.isAttachedToWindow()) {
                                        state.visibleLimit = PAGE_SIZE;
                                        rebuildList.run();
                                    }
                                }
                            };
                            etSearch.postDelayed(pendingFilterRef[0], 120L);
                        }
                        @Override public void afterTextChanged(Editable s) {}
                    });
                } else {
                    activeSearchRef[0] = null;
                }

                if (hasMixedTypes) {
                    pinned.addView(AcidWidgets.filterChipBar(
                        ctx,
                        dark,
                        new String[]{"对话模型 (" + chatCount + ")", "全部 (" + safeDiscovered.size() + ")"},
                        state.chatOnly ? 0 : 1,
                        new AcidWidgets.OnTabSelectedListener() {
                            @Override
                            public void onTabSelected(int index) {
                                boolean nextChatOnly = (index == 0);
                                if (state.chatOnly != nextChatOnly) {
                                    state.chatOnly = nextChatOnly;
                                    state.visibleLimit = PAGE_SIZE;
                                    rebuildList.run();
                                }
                            }
                        }
                    ));
                }

                container.addView(listBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ));
                rebuildList.run();

                hostSheet.setOnScrollNearBottomListener(new AcidBottomSheetView.OnScrollNearBottomListener() {
                    @Override
                    public void onScrollNearBottom() {
                        if (!listBox.isAttachedToWindow()) return;
                        if (renderedCount[0] < filtered.size()) {
                            state.visibleLimit = Math.min(filtered.size(), renderedCount[0] + PAGE_SIZE);
                            appendBatch.run();
                        }
                    }
                });
            }
        })
            .withMinContentHeightDp(safeDiscovered.size() > 6 ? 320f : 0f)
            .withOnPause(new Runnable() {
                @Override
                public void run() {
                    hostSheet.setOnScrollNearBottomListener(null);
                    EditText et = activeSearchRef[0];
                    if (et != null && pendingFilterRef[0] != null) {
                        et.removeCallbacks(pendingFilterRef[0]);
                    }
                    pendingFilterRef[0] = null;
                }
            });
    }
}
