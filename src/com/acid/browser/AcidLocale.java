package com.acid.browser;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Unified Localization & Hot-Switch Engine for Acid Browser.
 *
 * <p>Supports three modes configured via {@link AcidSettings#LANGUAGE}:
 * <ul>
 *   <li>{@link AcidSettings#LANG_SYSTEM} (0): Follow Android OS language</li>
 *   <li>{@link AcidSettings#LANG_ZH} (1): Simplified Chinese (简体中文)</li>
 *   <li>{@link AcidSettings#LANG_EN} (2): English</li>
 * </ul>
 *
 * <p>Combines standard Android {@code res/values/strings.xml} & {@code res/values-en/strings.xml}
 * resource resolution (via {@code ConfigurationContext}) with automatic widget-level string and
 * dynamic pattern translation so the entire browser UI hot-switches in-place without destroying
 * active WebView tabs or interrupting running Agent/MCP sessions.
 */
public final class AcidLocale {

    private static volatile int sLanguageIndex = AcidSettings.LANG_SYSTEM;
    private static volatile boolean sEffectiveEnglish = false;
    private static volatile Resources sLocalizedResources = null;
    private static volatile Locale sObservedSystemLocale = null;

    private static final Map<String, String> EN_MAP = new HashMap<String, String>(512);

    static {
        initDictionary();
    }

    private AcidLocale() {}

    /**
     * Synchronizes active language from {@link BrowserDataStore} and updates the Android
     * {@link Configuration} resources context.
     *
     * @return {@code true} if the effective display language changed
     */
    public static synchronized boolean syncFromDataStore(Context context, BrowserDataStore store) {
        int idx = store != null ? store.getLanguageIndex() : AcidSettings.LANG_SYSTEM;
        return applyLanguageIndex(context, idx);
    }

    /**
     * Captures a live OS / per-app {@link Configuration} change delivered to {@code Activity.onConfigurationChanged}
     * and refreshes the effective language when {@link AcidSettings#LANG_SYSTEM} is selected.
     */
    public static synchronized boolean onSystemConfigurationChanged(
        Context context,
        Configuration newConfig,
        BrowserDataStore store
    ) {
        Locale updated = extractPrimaryLocale(newConfig);
        if (updated != null) {
            sObservedSystemLocale = updated;
        }
        if (store != null && store.getLanguageIndex() == AcidSettings.LANG_SYSTEM) {
            return applyLanguageIndex(context, AcidSettings.LANG_SYSTEM);
        }
        return false;
    }

    public static synchronized boolean applyLanguageIndex(Context context, int langIndex) {
        boolean prevEn = sEffectiveEnglish;
        int prevIdx = sLanguageIndex;
        sLanguageIndex = langIndex;

        if (context == null) {
            sObservedSystemLocale = null;
        }

        boolean nextEn;
        if (langIndex == AcidSettings.LANG_EN) {
            nextEn = true;
        } else if (langIndex == AcidSettings.LANG_ZH) {
            nextEn = false;
        } else {
            Locale sys = detectSystemLocale(context);
            String lang = sys != null && sys.getLanguage() != null ? sys.getLanguage().toLowerCase(Locale.US) : "";
            nextEn = lang.startsWith("en");
        }
        sEffectiveEnglish = nextEn;

        Locale targetLocale = nextEn ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE;
        if (context != null) {
            try {
                Resources baseRes = context.getResources();
                if (baseRes != null) {
                    if (sObservedSystemLocale == null) {
                        Locale baseLoc = extractPrimaryLocale(baseRes.getConfiguration());
                        if (baseLoc != null) {
                            sObservedSystemLocale = baseLoc;
                        }
                    }
                    Configuration cfg = new Configuration(baseRes.getConfiguration());
                    cfg.setLocale(targetLocale);
                    Context localizedCtx = context.createConfigurationContext(cfg);
                    sLocalizedResources = localizedCtx.getResources();
                }
            } catch (Throwable ignored) {
                // Safe no-op in JVM unit test stubs
            }
        }
        return (prevEn != nextEn) || (prevIdx != langIndex);
    }

    private static Locale extractPrimaryLocale(Configuration cfg) {
        if (cfg == null) return null;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                java.lang.reflect.Method getLocales = cfg.getClass().getMethod("getLocales");
                Object localeList = getLocales.invoke(cfg);
                if (localeList != null) {
                    java.lang.reflect.Method isEmpty = localeList.getClass().getMethod("isEmpty");
                    if (!Boolean.TRUE.equals(isEmpty.invoke(localeList))) {
                        java.lang.reflect.Method get = localeList.getClass().getMethod("get", int.class);
                        Object first = get.invoke(localeList, Integer.valueOf(0));
                        if (first instanceof Locale) {
                            return (Locale) first;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return cfg.locale;
    }

    private static Locale detectSystemLocale(Context context) {
        if (context != null) {
            if (sObservedSystemLocale != null) {
                return sObservedSystemLocale;
            }
            try {
                Resources ctxRes = context.getResources();
                if (ctxRes != null) {
                    Locale ctxLoc = extractPrimaryLocale(ctxRes.getConfiguration());
                    if (ctxLoc != null) {
                        sObservedSystemLocale = ctxLoc;
                        return ctxLoc;
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            Resources sysRes = Resources.getSystem();
            if (sysRes != null) {
                Locale sysLoc = extractPrimaryLocale(sysRes.getConfiguration());
                if (sysLoc != null) {
                    return sysLoc;
                }
            }
        } catch (Throwable ignored) {
            // Stub environment in JVM tests: default to Chinese so legacy unit test assertions stay deterministic
            if (context == null) {
                return Locale.SIMPLIFIED_CHINESE;
            }
        }
        Locale def = Locale.getDefault();
        return def != null ? def : Locale.SIMPLIFIED_CHINESE;
    }

    public static boolean isEn() {
        return sEffectiveEnglish;
    }

    /**
     * Resolves an Android {@code R.string.*} resource ID using the active localized {@link Resources},
     * with a fallback for headless JVM tests.
     */
    public static String getString(int resId, String fallbackZh, String fallbackEn) {
        Resources res = sLocalizedResources;
        if (res != null && resId != 0) {
            try {
                String val = res.getString(resId);
                if (val != null && !val.isEmpty()) return val;
            } catch (Throwable ignored) {}
        }
        return sEffectiveEnglish ? fallbackEn : fallbackZh;
    }

    /**
     * Translates a UI label, sentence, or dynamic status phrase into English when {@link #isEn()}
     * is active; returns {@code text} unchanged in Simplified Chinese mode.
     */
    public static String tr(String text) {
        if (text == null || text.isEmpty() || !sEffectiveEnglish) {
            return text;
        }
        String direct = EN_MAP.get(text);
        if (direct != null) {
            return direct;
        }
        boolean hasNonAscii = false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7F) {
                hasNonAscii = true;
                break;
            }
        }
        if (!hasNonAscii) {
            return text;
        }
        return translateDynamicPattern(text);
    }

    private static String translateDynamicPattern(String s) {
        // 1. Section headers & counts: "xxx (N)"
        if (s.endsWith(")")) {
            int open = s.lastIndexOf(" (");
            if (open > 0) {
                String prefix = s.substring(0, open);
                String tail = s.substring(open); // " (N)"
                if ("全部会话".equals(prefix)) return "All Chats" + tail;
                if ("已装载供应商".equals(prefix)) return "Configured Providers" + tail;
                if ("预设供应商".equals(prefix)) return "Preset Providers" + tail;
                if ("对话模型".equals(prefix)) return "Chat Models" + tail;
                if ("全部".equals(prefix)) return "All" + tail;
                if ("确认选择".equals(prefix)) return "Confirm" + tail;
                if ("全部书签".equals(prefix)) return "All Bookmarks" + tail;
                if ("未分类".equals(prefix)) return "Uncategorized" + tail;
                if ("搜索结果".equals(prefix)) return "Search Results" + tail;
                if ("删除".equals(prefix)) return "Delete" + tail;
                if ("今天".equals(prefix)) return "Today" + tail;
                if ("昨天".equals(prefix)) return "Yesterday" + tail;
                if ("最近 7 天".equals(prefix)) return "Last 7 Days" + tail;
                if ("更早以前".equals(prefix)) return "Earlier" + tail;
                if ("内置核心技能".equals(prefix)) return "Built-in Core Skills" + tail;
                if ("自定义与导入技能".equals(prefix)) return "Custom & Imported Skills" + tail;
                if ("附属参考文档与脚本".equals(prefix)) return "Companion Docs & Scripts" + tail;
                if ("已安装脚本".equals(prefix)) return "Installed Userscripts" + tail;
                if ("当前页面的脚本命令".equals(prefix)) return "Page Script Commands" + tail;
                if ("标签页".equals(prefix)) return "Tabs" + tail;
            }
        }

        // 2. Version & status prefixes
        if (s.startsWith("版本 v") || s.startsWith("版本 ")) {
            return "Version " + s.substring(3).trim();
        }
        if (s.startsWith("发现新版本 v")) {
            return "New Version " + s.substring(6).trim();
        }
        if (s.startsWith("当前已是最新版本 (v")) {
            return "Already up to date (" + s.substring(10);
        }
        if (s.startsWith("已是最新版本 v")) {
            return "Already up to date (v" + s.substring(8) + ")";
        }
        if (s.startsWith("已更新到 v")) {
            return "Updated to v" + s.substring(6);
        }
        if (s.startsWith("安装包大小: ")) {
            String v = s.substring(7);
            return "APK Size: " + ("未知".equals(v) ? "Unknown" : v);
        }
        if (s.startsWith("运行中 · Step ")) {
            return "Running · Step " + s.substring(11);
        }
        if (s.startsWith("思考中 · ")) {
            return "Thinking · " + s.substring(6);
        }
        if (s.startsWith("思考过程 · ")) {
            return "Thought Process · " + s.substring(7);
        }
        if (s.startsWith("[工具] ")) {
            return "[Tool] " + s.substring(5);
        }
        if (s.startsWith("思考: ")) {
            return "Thinking: " + s.substring(4);
        }
        if (s.startsWith("回答: ")) {
            return "Reply: " + s.substring(4);
        }
        if (s.startsWith("异常: ")) {
            return "Error: " + s.substring(4);
        }
        if (s.startsWith("加载技能 · ")) {
            return "Load skill · " + s.substring(7);
        }
        String count = extractBetween(s, "生成参数中 (", " 字符)");
        if (count != null) {
            return "Streaming args (" + count.trim() + " chars)";
        }
        int streamGenIdx = s.indexOf(" · 生成参数中 (");
        if (streamGenIdx > 0 && s.endsWith(" 字符)")) {
            String streamCount = extractBetween(s.substring(streamGenIdx), " · 生成参数中 (", " 字符)");
            if (streamCount != null) {
                String toolPrefix = s.substring(0, streamGenIdx);
                return toolPrefix + " · Streaming args (" + streamCount.trim() + " chars)";
            }
        }
        if (s.endsWith(" · 正在准备参数...")) {
            return s.substring(0, s.length() - 12) + " · Preparing arguments...";
        }
        if (s.startsWith("当前供应商 [")) {
            int close = s.indexOf("] 尚未配置 API Key！", 7);
            if (close >= 7) {
                String pName = s.substring(7, close);
                return "Provider [" + pName + "] has no API Key configured! Please set it in [Menu -> Model Configuration] or switch to another configured model.";
            }
            int urlClose = s.indexOf("] 尚未配置 Base URL！", 7);
            if (urlClose >= 7) {
                String pName = s.substring(7, urlClose);
                return "Provider [" + pName + "] has no Base URL configured! Please set it in [Menu -> Model Configuration].";
            }
        }
        if (s.startsWith("请求异常: ")) {
            return "Request error: " + s.substring(6);
        }
        if (s.startsWith("请人工协助: ")) {
            String r = s.substring(7);
            if ("请完成页面操作".equals(r)) {
                return "Human Takeover: Please complete the action on page";
            }
            String mapped = EN_MAP.get(r);
            return "Human Takeover: " + (mapped != null ? mapped : r);
        }
        String blockedTimes = extractBetween(s, "已拦截 ", " 次");
        if (blockedTimes != null) {
            return "Blocked " + blockedTimes.trim() + " times";
        }
        if (s.endsWith(" 次") && Character.isDigit(s.charAt(0))) {
            return s.substring(0, s.length() - 2).trim() + " times";
        }
        if (s.endsWith(" 条") && Character.isDigit(s.charAt(0))) {
            return s.substring(0, s.length() - 2).trim() + " rules";
        }
        String appHijackCount = extractBetween(s, "已拦截 App 唤端跳转 (共 ", " 次)");
        if (appHijackCount != null) {
            return "Blocked external app launch (" + appHijackCount.trim() + " total)";
        }
        if (s.startsWith("当前网页请求唤起外部应用「")) {
            return s.replace("当前网页请求唤起外部应用「", "This page wants to open external app \"")
                    .replace("」\n\n目标链接: ", "\"\n\nTarget URL: ");
        }
        if (s.startsWith("无法启动应用: ")) {
            return "Cannot launch app: " + s.substring(8);
        }
        if (s.contains(" · 缓存 ")) {
            return s.replace(" · 缓存 ", " · Cache ");
        }
        if (s.startsWith("上下文窗口: ")) {
            return s.replace("上下文窗口: ", "Context Window: ")
                    .replace("提示词缓存命中: ", "Prompt Cache Hit: ");
        }
        String foldedCount = extractBetween(s, "已折叠 ", " 条更早历史记录 · 点击加载更多");
        if (foldedCount != null) {
            return foldedCount.trim() + " earlier messages folded · Tap to load more";
        }
        if (s.endsWith(" 条消息") && s.contains(" · ")) {
            int idx = s.lastIndexOf(" · ");
            if (idx > 0 && idx + 3 <= s.length() - 4) {
                String timePart = translateYesterdayPrefix(s.substring(0, idx));
                String countPart = s.substring(idx + 3, s.length() - 4).trim();
                return timePart + " · " + countPart + " msgs";
            }
        }
        if (s.startsWith("昨天 ")) {
            return "Yesterday " + s.substring(3);
        }
        if (s.endsWith(" (当前)")) {
            String base = s.substring(0, s.length() - 5);
            if ("新对话".equals(base)) base = "New Chat";
            return base + " (Current)";
        }
        String delChatName = extractBetween(s, "确定删除对话「", "」吗？删除后无法恢复。");
        if (delChatName != null) {
            if ("新对话".equals(delChatName)) delChatName = "New Chat";
            return "Delete chat \"" + delChatName + "\"? This cannot be undone.";
        }
        if (s.startsWith("默认搜索引擎已切换为: ")) {
            return "Default search engine switched to: " + tr(s.substring(12).trim());
        }
        if (s.startsWith("主页已切换为: ")) {
            return "Homepage switched to: " + tr(s.substring(8).trim());
        }
        if (s.startsWith("下载引擎已切换为: ")) {
            return "Download engine switched to: " + tr(s.substring(10).trim());
        }
        if (s.startsWith("界面语言已切换为: ")) {
            return "Language switched to: " + tr(s.substring(10).trim());
        }
        if (s.startsWith("外观主题已切换为: ")) {
            return "Theme switched to: " + tr(s.substring(10).trim());
        }
        if (s.endsWith(" (标准)")) {
            return s.substring(0, s.length() - 5) + " (Default)";
        }
        if (s.startsWith("已切换模型: ")) {
            return "Switched model: " + s.substring(7);
        }
        if (s.contains(" · 思考:") || s.endsWith(" · 关闭思考")) {
            return s.replace(" · 关闭思考", " · Think:Off")
                    .replace(" · 思考:低", " · Think:Low")
                    .replace(" · 思考:中", " · Think:Med")
                    .replace(" · 思考:高", " · Think:High")
                    .replace(" · 思考:极高", " · Think:Max")
                    .replace(" · 思考:默认", " · Think:Auto");
        }
        if (s.startsWith("接口: ")) {
            return "Endpoint: " + s.substring(4).replace("(默认地址)", "(Default)");
        }
        if (s.contains(" 个模型: ") && Character.isDigit(s.charAt(0))) {
            return s.replace(" 个模型: ", " models: ").replace(" 等", " etc.");
        }
        String connModelCount = extractBetween(s, "连接成功！服务端返回 ", " 个可用模型");
        if (connModelCount != null) {
            return "Connected! Server returned " + connModelCount.trim() + " available models";
        }
        if (s.startsWith("连接测试失败: ")) {
            return "Connection test failed: " + s.substring(8);
        }
        if (s.startsWith("获取模型列表失败: ")) {
            return "Failed to fetch models: " + s.substring(10);
        }
        if (s.startsWith("确定删除自定义供应商「")) {
            return s.replace("确定删除自定义供应商「", "Delete custom provider \"")
                    .replace("」及其已配置的模型列表吗？", "\" and its configured models?");
        }
        if (s.startsWith("确定删除供应商「")) {
            return s.replace("确定删除供应商「", "Delete provider \"")
                    .replace("」及其已配置的模型列表吗？", "\" and its configured models?");
        }
        if (s.startsWith("已删除供应商: ")) {
            return "Deleted provider: " + s.substring(8);
        }
        if (s.startsWith("已保存供应商: ")) {
            return "Saved provider: " + s.substring(8);
        }
        if (s.startsWith("编辑: ")) {
            return "Edit: " + s.substring(4);
        }
        if (s.startsWith("编辑 ")) {
            return "Edit " + s.substring(3);
        }
        if (s.startsWith("配置 ")) {
            return "Configure " + s.substring(3);
        }
        String foundModelCount = extractBetween(s, "选择要装载的模型 (共 ", " 个)");
        if (foundModelCount != null) {
            return "Select models to load (" + foundModelCount.trim() + " found)";
        }
        String addedModelCount = extractBetween(s, "已添加 ", " 个模型");
        if (addedModelCount != null) {
            return "Added " + addedModelCount.trim() + " models";
        }
        String updatedModelCount = extractBetween(s, "已更新模型列表 (当前 ", " 个)");
        if (updatedModelCount != null) {
            return "Updated model list (" + updatedModelCount.trim() + " loaded)";
        }
        String notFoundQuery = extractBetween(s, "未找到与 \"", "\" 相关的记录");
        if (notFoundQuery != null) {
            return "No records matching \"" + notFoundQuery + "\"";
        }
        String delBmTitle = extractBetween(s, "确定要删除书签「", "」吗？");
        if (delBmTitle != null) {
            return "Delete bookmark \"" + delBmTitle + "\"?";
        }
        if (s.startsWith("已导入 ")) {
            String rest = s.substring(4);
            int idx = rest.indexOf(" 条书签");
            if (idx >= 0) {
                String added = rest.substring(0, idx).trim();
                String tail = rest.substring(idx + 4);
                String skipped = extractBetween(tail, "（跳过 ", " 条重复）");
                if (skipped != null) {
                    return "Imported " + added + " bookmarks (" + skipped.trim() + " duplicates skipped)";
                }
                return "Imported " + added + " bookmarks";
            }
        }
        String noNewBmSkipped = extractBetween(s, "没有新增书签（", " 条与现有书签重复）");
        if (noNewBmSkipped != null) {
            return "No new bookmarks (" + noNewBmSkipped.trim() + " duplicates skipped)";
        }
        String renamedFolderCount = extractBetween(s, "已重命名文件夹 (", " 条书签)");
        if (renamedFolderCount != null) {
            return "Renamed folder (" + renamedFolderCount.trim() + " bookmarks)";
        }
        String dissolvedFolderCount = extractBetween(s, "已解散文件夹 (", " 条书签)");
        if (dissolvedFolderCount != null) {
            return "Dissolved folder (" + dissolvedFolderCount.trim() + " bookmarks)";
        }
        String deletedFolderCount = extractBetween(s, "已删除文件夹及 ", " 条书签");
        if (deletedFolderCount != null) {
            return "Deleted folder and " + deletedFolderCount.trim() + " bookmarks";
        }
        String dissolveName = extractBetween(s, "解散「", "」后，书签将移至未分类。");
        if (dissolveName != null) {
            return "Dissolving \"" + dissolveName + "\" moves its bookmarks to Uncategorized.";
        }
        String delFolderName = extractBetween(s, "确定要删除文件夹「", "」及其中的全部书签吗？此操作无法撤销。");
        if (delFolderName != null) {
            return "Delete folder \"" + delFolderName + "\" and all bookmarks inside? This cannot be undone.";
        }
        if (s.startsWith("导入书签失败: ")) {
            return "Failed to import bookmarks: " + s.substring(8);
        }
        if (s.startsWith("导出书签失败: ")) {
            return "Failed to export bookmarks: " + s.substring(8);
        }
        if (s.startsWith("导出脚本失败: ")) {
            return "Failed to export script: " + tr(s.substring(8));
        }
        String exportCapCount = extractBetween(s, "导出脚本数量超过上限（最多 ", " 个）");
        if (exportCapCount != null) {
            return "Too many scripts to export (max " + exportCapCount.trim() + ")";
        }
        if (s.startsWith("[预设] ")) {
            return "[Preset] " + tr(s.substring(5));
        }
        if (s.startsWith("无法拉起系统分享: ")) {
            return "Unable to open share sheet: " + s.substring(10);
        }
        if (s.startsWith("预估大小: ")) {
            return s.replace("预估大小: ", "Estimated Size: ").replace("未知大小", "Unknown size");
        }
        if (s.startsWith("下载引擎: ")) {
            return "Download Engine: " + tr(s.substring(6).trim());
        }
        if (s.startsWith("来源: ")) {
            return "Source: " + s.substring(4);
        }
        if (s.startsWith("网站 ") && s.contains(" 请求使用")) {
            String out = s.startsWith("网站 当前网页 ")
                ? ("This site" + s.substring("网站 当前网页".length()))
                : ("Site " + s.substring("网站 ".length()));
            return out.replace(" 请求使用摄像头和麦克风", " wants to use your camera and microphone")
                      .replace(" 请求使用摄像头", " wants to use your camera")
                      .replace(" 请求使用麦克风", " wants to use your microphone")
                      .replace("。\n\n仅本次访问有效，可在「设置 → 隐私与高级」中关闭。",
                               ".\n\nAllowed for this visit only. You can disable this in Settings → Privacy & Advanced.");
        }
        String rmDlName = extractBetween(s, "确定移除下载记录「", "」吗？");
        if (rmDlName != null) {
            return "Remove download record \"" + rmDlName + "\"?";
        }
        String selectedCount = extractBetween(s, "已选择 ", " 项");
        if (selectedCount != null) {
            return "Selected " + selectedCount.trim() + " items";
        }
        String delSelBm = extractBetween(s, "确定要删除选中的 ", " 条书签吗？此操作无法撤销。");
        if (delSelBm != null) {
            return "Delete " + delSelBm.trim() + " selected bookmarks? This cannot be undone.";
        }
        String delBmCount = extractBetween(s, "已删除 ", " 条书签");
        if (delBmCount != null) {
            return "Deleted " + delBmCount.trim() + " bookmarks";
        }
        String movedUncatCount = extractBetween(s, "已将 ", " 条书签移至未分类");
        if (movedUncatCount != null) {
            return "Moved " + movedUncatCount.trim() + " bookmarks to Uncategorized";
        }
        if (s.startsWith("已将 ") && s.endsWith("」")) {
            int idx = s.indexOf(" 条书签移至「", 3);
            if (idx >= 3 && idx + 7 <= s.length() - 1) {
                String n = s.substring(3, idx).trim();
                String folder = s.substring(idx + 7, s.length() - 1);
                return "Moved " + n + " bookmarks to \"" + folder + "\"";
            }
        }
        String delSelHist = extractBetween(s, "确定要删除选中的 ", " 条历史浏览记录吗？");
        if (delSelHist != null) {
            return "Delete " + delSelHist.trim() + " selected history items?";
        }
        String delHistCount = extractBetween(s, "已删除 ", " 条历史记录");
        if (delHistCount != null) {
            return "Deleted " + delHistCount.trim() + " history items";
        }
        String rmSelDl = extractBetween(s, "确定移除选中的 ", " 个下载任务吗？");
        if (rmSelDl != null) {
            return "Remove " + rmSelDl.trim() + " selected download tasks?";
        }
        String delTaskFiles = extractBetween(s, "已删除 ", " 个任务及本地源文件");
        if (delTaskFiles != null) {
            return "Deleted " + delTaskFiles.trim() + " tasks and local files";
        }
        String rmTaskRecords = extractBetween(s, "已移除 ", " 个下载任务记录");
        if (rmTaskRecords != null) {
            return "Removed " + rmTaskRecords.trim() + " download records";
        }
        String cloudUpCount = extractBetween(s, "云端上传完成（", " 条书签）");
        if (cloudUpCount != null) {
            return "Cloud upload complete (" + cloudUpCount.trim() + " bookmarks)";
        }
        if (s.startsWith("已恢复 ")) {
            boolean partialArchiveNote = false;
            String core = s;
            String noteSuffix = "（云端暂无完整包，仅恢复书签）";
            if (core.endsWith(noteSuffix)) {
                partialArchiveNote = true;
                core = core.substring(0, core.length() - noteSuffix.length());
            }
            int modEnd = core.indexOf(" 项模块数据", 4);
            if (modEnd >= 4) {
                String modCount = core.substring(4, modEnd).trim();
                String tail = core.substring(modEnd + 6);
                StringBuilder en = new StringBuilder("Restored ").append(modCount).append(" modules");
                if (tail.startsWith(" · 新增书签 ")) {
                    en.append(" · ").append(tail.substring(8).trim()).append(" new bookmarks");
                } else if (tail.startsWith(" · 书签 ")) {
                    en.append(" · ").append(tail.substring(6).trim()).append(" bookmarks");
                }
                if (partialArchiveNote) {
                    en.append(" (bookmarks.html only; no full archive on server)");
                }
                return en.toString();
            }
        }
        String authCode = extractBetween(s, "认证失败（HTTP ", "），请检查用户名或应用专用密码");
        if (authCode != null) {
            return "Authentication failed (HTTP " + authCode.trim() + "). Check username or app password.";
        }
        String davDirCode = extractBetween(s, "云端目录尚未创建或服务权限不足（HTTP ", "）");
        if (davDirCode != null) {
            return "Remote folder missing or insufficient permissions (HTTP " + davDirCode.trim() + ")";
        }
        String davSpaceCode = extractBetween(s, "云端存储空间不足或单文件超出限制（HTTP ", "）");
        if (davSpaceCode != null) {
            return "Insufficient cloud storage or file too large (HTTP " + davSpaceCode.trim() + ")";
        }
        String sizeLimitMb = extractBetween(s, "文件体积超过安全限制（最大 ", " MB）");
        if (sizeLimitMb != null) {
            return "File exceeds size limit (max " + sizeLimitMb.trim() + " MB)";
        }
        final String exportZipPrefix = "已导出至 Download/";
        if (s.startsWith(exportZipPrefix)) {
            return "Exported to Download/" + s.substring(exportZipPrefix.length());
        }
        final String davPolicyPrefix = "WebDAV 地址被安全策略拦截：";
        if (s.startsWith(davPolicyPrefix)) {
            return "WebDAV URL blocked by security policy: " + s.substring(davPolicyPrefix.length());
        }
        final String tlsVerifyPrefix = "TLS 主机名校验失败：";
        if (s.startsWith(tlsVerifyPrefix)) {
            return "TLS hostname verification failed: " + s.substring(tlsVerifyPrefix.length());
        }
        if (s.startsWith("最近记录：")) {
            String rest = s.substring(5);
            int sep = rest.indexOf(" · ");
            if (sep > 0) {
                return "Last activity: " + rest.substring(0, sep) + " · " + tr(rest.substring(sep + 3));
            }
            return "Last activity: " + rest;
        }
        if (s.startsWith("[")) {
            int close = s.indexOf("] ", 1);
            if (close >= 1) {
                String rawCat = s.substring(1, close);
                if (isDownloadCategoryLabel(rawCat)) {
                    String cat = tr(rawCat);
                    return "[" + cat + "] " + translateDownloadStatusRest(s.substring(close + 2));
                }
            }
        }
        int firstDownloadSep = s.indexOf(" · ");
        if (firstDownloadSep > 0) {
            String rawCat = s.substring(0, firstDownloadSep);
            if (isDownloadCategoryLabel(rawCat)) {
                String cat = tr(rawCat);
                return cat + " · " + translateDownloadStatusRest(s.substring(firstDownloadSep + 3));
            }
        }
        if (s.startsWith("已停用 · ") || s.startsWith("[官方核心] ") || s.startsWith("[技能包")
                || s.startsWith("[预设] ") || s.startsWith("所有网站 · ")) {
            String out = s;
            if (out.startsWith("已停用 · ")) {
                out = "Disabled · " + out.substring(6);
            }
            out = out.replace("[官方核心] ", "[Core] ")
                     .replace("[技能包] ", "[Package] ")
                     .replace("[预设] ", "[Preset] ");
            if (out.contains("[技能包 · ") && out.contains("个文件] ")) {
                out = out.replace("[技能包 · ", "[Package · ").replace("个文件] ", " files] ");
            }
            out = out.replace("所有网站 · ", "All Sites · ");
            return out;
        }
        if (s.startsWith("安装失败: ")) {
            return "Install failed: " + s.substring(6);
        }
        if (s.startsWith("下载失败: ")) {
            return "Download failed: " + s.substring(6);
        }
        if (s.startsWith("保存失败: ")) {
            return "Save failed: " + s.substring(6);
        }
        if (s.startsWith("更新失败: ")) {
            return "Update failed: " + s.substring(6);
        }
        if (s.startsWith("复制失败: ")) {
            return "Copy failed: " + s.substring(6);
        }
        if (s.startsWith("正在拉取脚本: ")) {
            return "Fetching userscript: " + s.substring(8);
        }
        if (s.startsWith("正在多线程下载: ")) {
            return s.replace("正在多线程下载: ", "Multi-thread downloading: ").replace(" · 剩余 ", " · ETA ");
        }
        if (s.startsWith("已恢复下载: ")) return "Resumed download: " + s.substring(7);
        if (s.startsWith("正在重试下载: ")) return "Retrying download: " + s.substring(8);
        if (s.startsWith("已暂停: ")) return "Paused: " + s.substring(5);
        if (s.startsWith("已暂存至下载管理: ")) {
            return s.replace("已暂存至下载管理: ", "Saved for later: ")
                    .replace("\n可在「下载管理」中随时点击下载", "\nTap to start anytime in Downloads");
        }
        if (s.startsWith("已开始内置下载: ")) {
            return s.replace("已开始内置下载: ", "Download started: ")
                    .replace("保存至手机 Download 目录", "Saved to system Download folder")
                    .replace("保存至应用专属 Download 目录（可在下载管理中直接打开或分享）", "Saved to app Download folder");
        }
        if (s.startsWith("已通过系统下载器开始下载: ")) {
            return "Started via System Downloader: " + s.substring(14);
        }
        if (s.startsWith("当前暂不支持下载此协议资源: ")) {
            return "Unsupported download protocol: " + s.substring(15);
        }
        if (s.startsWith("内置下载发起失败: ")) {
            return "Failed to start built-in download: " + s.substring(10);
        }
        if (s.startsWith("未找到下载文件: ")) {
            return "Downloaded file not found: " + s.substring(9);
        }
        if (s.startsWith("系统未找到可打开此类型文件的应用 (") && s.endsWith(")")) {
            return "No app found to open this file (" + s.substring(18);
        }
        if (s.startsWith("无法打开文件: ")) {
            return "Cannot open file: " + s.substring(8);
        }
        if (s.startsWith("存储目录: ")) {
            return "Storage folder: " + s.substring(6);
        }
        if (s.startsWith("选择打开方式: ")) {
            return "Open with: " + s.substring(8);
        }
        String rulesUpdatedCount = extractBetween(s, "规则更新成功！当前活跃规则共 ", " 条");
        if (rulesUpdatedCount != null) {
            return "Rules updated! " + rulesUpdatedCount.trim() + " active rules loaded";
        }
        String enabledName = extractBetween(s, "已启用「", "」");
        if (enabledName != null) {
            return "Enabled \"" + enabledName + "\"";
        }
        String disabledName = extractBetween(s, "已停用「", "」");
        if (disabledName != null) {
            return "Disabled \"" + disabledName + "\"";
        }
        String executedName = extractBetween(s, "已执行「", "」");
        if (executedName != null) {
            return "Executed \"" + executedName + "\"";
        }
        String savedName = extractBetween(s, "已保存「", "」");
        if (savedName != null) {
            return "Saved \"" + savedName + "\"";
        }
        String deletedName = extractBetween(s, "已删除「", "」");
        if (deletedName != null) {
            return "Deleted \"" + deletedName + "\"";
        }
        String installedScriptName = extractBetween(s, "已成功安装脚本「", "」");
        if (installedScriptName != null) {
            return "Installed userscript \"" + installedScriptName + "\"";
        }
        String editName = extractBetween(s, "编辑「", "」");
        if (editName != null) {
            return "Edit \"" + editName + "\"";
        }
        String updatePromptInner = extractBetween(s, "「", "，是否更新？");
        if (updatePromptInner != null && updatePromptInner.contains("」v")) {
            return "Update \"" + updatePromptInner.replace("」v", "\" v") + "?";
        }
        if (s.startsWith("「") && s.endsWith(")")) {
            int idx = s.indexOf("」不适用于当前页面 (", 1);
            if (idx >= 1 && idx + 11 <= s.length() - 1) {
                String name = s.substring(1, idx);
                String scope = tr(s.substring(idx + 11, s.length() - 1));
                return "\"" + name + "\" does not match current page (" + scope + ")";
            }
        }
        if (s.startsWith("确定删除用户脚本「")) {
            return s.replace("确定删除用户脚本「", "Delete userscript \"").replace("」(", "\" (").replace(") 吗？", ")?");
        }
        String enabledSkill = extractBetween(s, "已启用技能「", "」");
        if (enabledSkill != null) {
            return "Enabled skill \"" + enabledSkill + "\"";
        }
        String disabledSkill = extractBetween(s, "已停用技能「", "」");
        if (disabledSkill != null) {
            return "Disabled skill \"" + disabledSkill + "\"";
        }
        String deletedSkill = extractBetween(s, "已删除技能「", "」");
        if (deletedSkill != null) {
            return "Deleted skill \"" + deletedSkill + "\"";
        }
        if (s.startsWith("已导入技能包「") && s.endsWith(" 个文件)")) {
            return s.replace("已导入技能包「", "Imported skill package \"")
                    .replace("」(共 ", "\" (")
                    .replace(" 个文件)", " files)");
        }
        String importedSkill = extractBetween(s, "已导入技能「", "」");
        if (importedSkill != null) {
            return "Imported skill \"" + importedSkill + "\"";
        }
        String savedSkill = extractBetween(s, "技能「", "」已保存");
        if (savedSkill != null) {
            return "Skill \"" + savedSkill + "\" saved";
        }
        if (s.startsWith("已更新 ")) {
            return "Updated " + s.substring(4);
        }
        if (s.startsWith("确定删除技能")) {
            return s.replace("确定删除技能包「", "Delete skill package \"")
                    .replace("确定删除技能「", "Delete skill \"")
                    .replace(" 及其全部附属文件) 吗？", " and all companion files)?")
                    .replace("」(", "\" (")
                    .replace(") 吗？", ")?");
        }
        String resetSkillName = extractBetween(s, "确定将「", "」恢复为初始官方版本吗？你所做的自定义修改将被覆盖。");
        if (resetSkillName != null) {
            return "Reset \"" + resetSkillName + "\" to default? Custom edits will be overwritten.";
        }
        if (s.startsWith("已清除 ") && s.contains(" 类数据")) {
            return s.replace("已清除 ", "Cleared ")
                    .replace(" 类数据 (", " data types (")
                    .replace("清理 ", "removed ")
                    .replace(" 个工作区临时项", " temp workspace items")
                    .replace("工作区无临时残留", "no temp files")
                    .replace("，配置与脚本已保留)", ", configs & scripts kept)");
        }
        String cleanedWsCount = extractBetween(s, "已清理 AI 工作区 (", " 个临时项，settings.json 与脚本已保留)");
        if (cleanedWsCount != null) {
            return "Cleaned AI workspace (" + cleanedWsCount.trim() + " temp items removed, configs & scripts kept)";
        }
        String clearedTypes = extractBetween(s, "已清除所选浏览数据 (", " 类)");
        if (clearedTypes != null) {
            return "Cleared selected browsing data (" + clearedTypes + " types)";
        }
        if (s.startsWith("确定关闭除当前页")) {
            return s.replace("确定关闭除当前页及运行中的 AI 标签页以外的其余 ", "Close ")
                    .replace("确定关闭除当前页以外的其余 ", "Close ")
                    .replace(" 个标签页吗？", " other tabs?");
        }
        if (s.startsWith("MCP 服务已启动 (")) {
            return s.replace("MCP 服务已启动 (", "MCP Server started (")
                    .replace("局域网模式", "LAN mode")
                    .replace("本机模式", "Localhost mode");
        }
        if (s.startsWith("MCP 服务已重启 (")) {
            return s.replace("MCP 服务已重启 (", "MCP Server restarted (")
                    .replace("局域网模式", "LAN mode")
                    .replace("本机模式", "Localhost mode");
        }
        if (s.startsWith("已复制") && s.endsWith("到剪贴板")) {
            return "Copied to clipboard";
        }
        return s;
    }

    /**
     * Safely extracts the substring strictly between {@code prefix} and {@code suffix},
     * guarding against overlapping prefix/suffix matches that would otherwise cause
     * {@link StringIndexOutOfBoundsException}.
     */
    private static String extractBetween(String s, String prefix, String suffix) {
        if (s == null || prefix == null || suffix == null) {
            return null;
        }
        int minLen = prefix.length() + suffix.length();
        if (s.length() < minLen) {
            return null;
        }
        if (!s.startsWith(prefix) || !s.endsWith(suffix)) {
            return null;
        }
        return s.substring(prefix.length(), s.length() - suffix.length());
    }

    private static String translateDownloadStatusRest(String rest) {
        return rest.replace("待下载 · ", "Saved · ")
                   .replace(" · 点击开始下载", " · Tap to start")
                   .replace("正在下载 ", "Downloading ")
                   .replace("已暂停 · ", "Paused · ")
                   .replace("排队等待下载...", "Queued...")
                   .replace("下载失败 · ", "Failed · ")
                   .replace("已完成 · ", "Completed · ")
                   .replace("未知大小", "Unknown size");
    }

    private static boolean isDownloadCategoryLabel(String cat) {
        return "全部".equals(cat) || "安装包".equals(cat) || "压缩包".equals(cat)
            || "文档".equals(cat) || "图片".equals(cat) || "视频".equals(cat)
            || "音频".equals(cat) || "其它".equals(cat);
    }

    private static String translateYesterdayPrefix(String t) {
        if (t != null && t.startsWith("昨天 ")) {
            return "Yesterday " + t.substring(3);
        }
        return t;
    }

    private static void initDictionary() {
        // Common actions & buttons
        EN_MAP.put("确定", "OK");
        EN_MAP.put("取消", "Cancel");
        EN_MAP.put("保存", "Save");
        EN_MAP.put("删除", "Delete");
        EN_MAP.put("关闭", "Close");
        EN_MAP.put("添加", "Add");
        EN_MAP.put("更新", "Update");
        EN_MAP.put("安装", "Install");
        EN_MAP.put("重置", "Reset");
        EN_MAP.put("选择", "Select");
        EN_MAP.put("下一步", "Next");
        EN_MAP.put("分享", "Share");
        EN_MAP.put("发送", "Send");
        EN_MAP.put("停止", "Stop");
        EN_MAP.put("继续", "Resume");
        EN_MAP.put("丢弃", "Discard");
        EN_MAP.put("先收起", "Save for Later");
        EN_MAP.put("立即下载", "Download Now");
        EN_MAP.put("立即更新", "Update Now");
        EN_MAP.put("稍后再说", "Later");
        EN_MAP.put("立即清理", "Clean Now");
        EN_MAP.put("立即清除", "Clear Now");
        EN_MAP.put("清空全部", "Clear All");
        EN_MAP.put("全部关闭", "Close All");
        EN_MAP.put("全部展开", "Expand All");

        // Language & Settings
        EN_MAP.put("界面语言", "Language");
        EN_MAP.put("选择界面语言", "Select Language");
        EN_MAP.put("跟随系统", "Follow System");
        EN_MAP.put("外观主题", "Theme");
        EN_MAP.put("选择外观主题", "Select Theme");
        EN_MAP.put("浅色模式", "Light Mode");
        EN_MAP.put("深色模式", "Dark Mode");
        EN_MAP.put("设置", "Settings");
        EN_MAP.put("功能", "Menu");
        EN_MAP.put("浏览与智能体", "Browsing & AI Agent");
        EN_MAP.put("通用与搜索", "General & Search");
        EN_MAP.put("AI 与自动化", "AI & Automation");
        EN_MAP.put("防护与扩展", "Protection & Extensions");
        EN_MAP.put("系统与关于", "System & About");
        EN_MAP.put("隐私与高级", "Privacy & Advanced");
        EN_MAP.put("关于 Acid Browser", "About Acid Browser");
        EN_MAP.put("关于", "About");
        EN_MAP.put("地址栏与启动", "Address Bar & Startup");
        EN_MAP.put("默认搜索引擎", "Search Engine");
        EN_MAP.put("选择默认搜索引擎", "Select Search Engine");
        EN_MAP.put("自定义搜索引擎", "Custom Search Engine");
        EN_MAP.put("自定义搜索引擎地址", "Custom Search URL");
        EN_MAP.put("自定义搜索 URL 不能为空", "Custom search URL cannot be empty");
        EN_MAP.put("已保存自定义搜索引擎", "Custom search engine saved");
        EN_MAP.put("自定义", "Custom");
        EN_MAP.put("主页设置", "Homepage");
        EN_MAP.put("选择主页类型", "Select Homepage");
        EN_MAP.put("Acid 默认首页", "Acid Default Home");
        EN_MAP.put("自定义网址", "Custom URL");
        EN_MAP.put("自定义主页网址", "Custom Homepage URL");
        EN_MAP.put("主页网址不能为空", "Homepage URL cannot be empty");
        EN_MAP.put("已保存自定义主页", "Custom homepage saved");
        EN_MAP.put("保留上次未关闭的标签页", "Restore Tabs on Startup");
        EN_MAP.put("已开启保留未关闭标签页", "Restore tabs on startup enabled");
        EN_MAP.put("已关闭保留未关闭标签页", "Restore tabs on startup disabled");
        EN_MAP.put("下载引擎", "Download Engine");
        EN_MAP.put("选择默认下载引擎", "Select Download Engine");
        EN_MAP.put("内置下载器", "Built-in Downloader");
        EN_MAP.put("系统下载器", "System Downloader");
        EN_MAP.put("显示与排版", "Display & Typography");
        EN_MAP.put("网页字体大小", "Webpage Font Size");
        EN_MAP.put("实时效果预览", "Live Preview");
        EN_MAP.put("Acid Browser · 网页排版预览", "Acid Browser · Webpage Typography Preview");
        EN_MAP.put("发布于今天 · 阅读约 3 分钟 · 评论 12", "Published today · 3 min read · 12 comments");
        EN_MAP.put("字号调节", "Scale Adjustment");
        EN_MAP.put("全局网页缩放", "Global Web Text Scale");
        EN_MAP.put("100% 标准", "100% Default");
        EN_MAP.put("恢复默认 (100%)", "Reset (100%)");
        EN_MAP.put("已恢复默认网页字号 (100%)", "Webpage font size reset to default (100%)");
        EN_MAP.put("浏览数据管理", "Browsing Data");
        EN_MAP.put("清除浏览数据", "Clear Browsing Data");
        EN_MAP.put("退出时自动清理", "Clear Data on Exit");
        EN_MAP.put("请至少勾选一项要清除的数据", "Please select at least one item to clear");

        // AI & Automation settings
        EN_MAP.put("智能体与模型", "Agent & Models");
        EN_MAP.put("模型配置", "Model Configuration");
        EN_MAP.put("打开 Agent 对话窗", "Open Agent Chat");
        EN_MAP.put("远程网关与沙盒存储", "Remote Gateway & Sandbox");
        EN_MAP.put("MCP 运行中", "MCP Running");
        EN_MAP.put("运行中", "Running");
        EN_MAP.put("已停止", "Stopped");
        EN_MAP.put("已开启", "Enabled");
        EN_MAP.put("已暂停", "Paused");
        EN_MAP.put("清理 AI 工作区文件", "Clean AI Workspace Temp Files");
        EN_MAP.put("清理 AI 工作区", "Clean AI Workspace");
        EN_MAP.put("AI 工作区当前无临时残留 (settings.json 与脚本已安全保留)", "No temporary files in AI workspace (configs & scripts preserved)");

        // Protection & Extensions
        EN_MAP.put("内容净化与脚本引擎", "Content Filtering & Scripts");
        EN_MAP.put("广告拦截", "AdBlock");
        EN_MAP.put("脚本管理", "Userscripts");
        EN_MAP.put("技能管理 (Skills)", "Skills");
        EN_MAP.put("技能管理", "Skills");

        // Privacy & Advanced
        EN_MAP.put("隐私与省流", "Privacy & Data Saving");
        EN_MAP.put("不跟踪 (DNT)", "Do Not Track (DNT)");
        EN_MAP.put("无图省流模式", "Block Images (Data Saver)");
        EN_MAP.put("输入与兼容", "Input & Compatibility");
        EN_MAP.put("AI 语音排版防截断", "Prevent AI Voice Format Truncation");
        EN_MAP.put("已开启 AI 语音排版防截断", "Enabled AI voice format truncation protection");
        EN_MAP.put("已关闭 AI 语音排版防截断", "Disabled AI voice format truncation protection");
        EN_MAP.put("开发者与配置同步", "Developer & Config Sync");
        EN_MAP.put("网页远程调试", "WebView Remote Debugging");
        EN_MAP.put("配置文件", "Config File");
        EN_MAP.put("已关闭网页远程调试", "Disabled WebView Remote Debugging");
        EN_MAP.put("已开启无图省流模式", "Enabled Block Images mode");
        EN_MAP.put("已恢复正常图片加载", "Restored image loading");

        // Main Menu Tiles & Browser Mode Toasts
        EN_MAP.put("无痕模式", "Incognito");
        EN_MAP.put("书签收藏", "Bookmarks");
        EN_MAP.put("历史浏览", "History");
        EN_MAP.put("电脑模式", "Desktop Site");
        EN_MAP.put("手机模式", "Mobile Site");
        EN_MAP.put("下载管理", "Downloads");
        EN_MAP.put("全屏模式", "Fullscreen");
        EN_MAP.put("已切换为电脑端视口 (1280px)", "Switched to Desktop viewport (1280px)");
        EN_MAP.put("已切换为移动端视口", "Switched to Mobile viewport");
        EN_MAP.put("已开启无痕模式 (禁用历史记录、表单保存与磁盘缓存)", "Incognito enabled (history & cache disabled)");
        EN_MAP.put("已退出无痕模式 (已自动清理临时缓存与会话 Cookie)", "Incognito exited (session cache & cookies cleared)");
        EN_MAP.put("已开启全屏模式 (按返回键或点右下角退出)", "Fullscreen enabled (press Back or tap bottom-right to exit)");
        EN_MAP.put("已退出全屏模式", "Fullscreen exited");
        EN_MAP.put("MCP 服务已停止 (3090 端口已释放)", "MCP Server stopped (port 3090 released)");
        EN_MAP.put("搜索或输入网址...", "Search or enter URL...");
        EN_MAP.put("无痕模式 · 搜索或输入网址...", "Incognito · Search or enter URL...");
        EN_MAP.put("允许打开第三方应用？", "Open External App?");
        EN_MAP.put("Agent 仍在后台继续操作原标签页", "Agent continues running in the background tab");
        EN_MAP.put("该标签页正在被 Agent 使用，无法关闭。", "This tab is currently in use by Agent and cannot be closed.");

        // Takeover & Overlay
        EN_MAP.put("AI 请求接管", "AI Takeover Requested");
        EN_MAP.put("交还AI", "Return to AI");
        EN_MAP.put("点此接管", "Take Over");
        EN_MAP.put("点击查看", "View Tab");
        EN_MAP.put("自动化运行中 · 页面触控已锁定", "Agent running · Touch locked");
        EN_MAP.put("后台自动化进行中 · 当前页可自由浏览", "Agent running in background · Free to browse");
        EN_MAP.put("Agent 运行中 · 正在思考准备...", "Agent running · Preparing...");
        EN_MAP.put("查看对话", "View Chat");
        EN_MAP.put("正在准备参数...", "Preparing arguments...");
        EN_MAP.put("正在生成调用参数...", "Streaming tool arguments...");
        EN_MAP.put("[流式传输中断]", "[Stream interrupted]");
        EN_MAP.put("用户主动接管", "User took over manually");
        EN_MAP.put("需要人工协助完成当前页面操作（如登录或验证码）", "Manual action required on page (e.g. login or CAPTCHA)");
        EN_MAP.put("思考中...", "Thinking...");
        EN_MAP.put("正在回答...", "Replying...");
        EN_MAP.put("[AI LOCK] AI 正在操作此网页，如需手动操作请点击顶部 [点此接管]", "[AI LOCK] Agent is controlling this page. Tap [Take Over] at top for manual control.");
        EN_MAP.put("Agent正在操作此页面", "Agent is controlling this page");
        EN_MAP.put("请保持浏览器在前台或小窗。", "Please keep the browser in foreground.");
        EN_MAP.put("切换标签页不影响Agent继续运行。", "Switching tabs will not interrupt the Agent.");
        EN_MAP.put("● 点击关闭遮罩提示 ●", "● Tap to dismiss overlay hint ●");

        // Agent Floating View & Sessions
        EN_MAP.put("新对话", "New Chat");
        EN_MAP.put("会话", "Chats");
        EN_MAP.put("历史会话", "Chat History");
        EN_MAP.put("新建对话", "New Chat");
        EN_MAP.put("删除对话记录", "Delete Chat");
        EN_MAP.put("已删除对话", "Chat deleted");
        EN_MAP.put("执行中", "Running");
        EN_MAP.put("失败", "Failed");
        EN_MAP.put("完成", "Done");
        EN_MAP.put("正在执行...", "Running...");
        EN_MAP.put("[任务已由用户手动停止]", "[Task stopped by user]");
        EN_MAP.put("[用户接管，任务等待]", "[Paused for user takeover]");
        EN_MAP.put("[已收到新指令]", "[New instruction received]");
        EN_MAP.put("[执行结束]", "[Execution finished]");
        EN_MAP.put("[思考结束]", "[Thinking finished]");
        EN_MAP.put("[回答结束]", "[Reply finished]");
        EN_MAP.put("Agent 正在运行中，请先点击停止按钮中断当前任务。", "Agent is already running. Please tap Stop to interrupt the current task first.");
        EN_MAP.put("尚未装载任何可用模型！请点击浏览器右下角 [功能 -> 模型配置] 添加供应商与模型。", "No model loaded! Tap [Menu -> Model Configuration] at bottom-right to add a provider and model.");
        EN_MAP.put("等待人工接管协助", "Waiting for human takeover");
        EN_MAP.put("已停止当前 Agent 任务", "Stopped current Agent task");
        EN_MAP.put("已复制回答内容到剪贴板", "Copied reply to clipboard");
        EN_MAP.put("已复制代码块到剪贴板", "Copied code block to clipboard");
        EN_MAP.put("已复制表格 Markdown 到剪贴板", "Copied Markdown table to clipboard");

        // Model Selector & Provider Config
        EN_MAP.put("选择模型", "Select Model");
        EN_MAP.put("● 待填 API Key", "● API Key Required");
        EN_MAP.put("添加供应商", "Add Provider");
        EN_MAP.put("内置", "Built-in");
        EN_MAP.put("内置目录", "Preset");
        EN_MAP.put("测试中...", "Testing...");
        EN_MAP.put("删除供应商", "Delete Provider");
        EN_MAP.put("添加模型供应商", "Add Model Provider");
        EN_MAP.put("创建自定义供应商", "Create Custom Provider");
        EN_MAP.put("已恢复预设模型目录", "Restored preset models");
        EN_MAP.put("供应商名称不能为空", "Provider name cannot be empty");
        EN_MAP.put("+ 手动添加", "+ Add Manually");
        EN_MAP.put("获取中...", "Fetching...");
        EN_MAP.put("获取模型", "Fetch Models");
        EN_MAP.put("暂未配置模型供应商\n点击右上角「添加供应商」开始配置",
            "No model providers configured\nTap \"Add Provider\" above to get started");
        EN_MAP.put("暂无模型，请点击「获取模型」或手动添加",
            "No models yet. Tap \"Fetch Models\" or add manually");
        EN_MAP.put("本地部署无需 API Key", "No API Key needed for local server");
        EN_MAP.put("如 deepseek-chat / glm-5", "e.g. deepseek-chat / glm-5");
        EN_MAP.put("接口未返回任何可用模型", "Endpoint returned no available models");
        EN_MAP.put("手动添加模型", "Add Model Manually");
        EN_MAP.put("模型 ID 不能为空", "Model ID cannot be empty");
        EN_MAP.put("该模型 ID 已存在", "Model ID already exists");
        EN_MAP.put("添加所选", "Add Selected");
        EN_MAP.put("关闭思考", "Think:Off");
        EN_MAP.put("思考:低", "Think:Low");
        EN_MAP.put("思考:中", "Think:Med");
        EN_MAP.put("思考:高", "Think:High");
        EN_MAP.put("思考:极高", "Think:Max");
        EN_MAP.put("思考:默认", "Think:Auto");
        EN_MAP.put("未装载模型 · 请在功能-模型配置中添加", "No Model · Add in Menu -> Models");

        // Tabs Overview
        EN_MAP.put("其余标签页正在执行 AI 自动化任务，已受保护", "Other tabs are running AI tasks and are protected");
        EN_MAP.put("当前没有其他标签页可关闭", "No other tabs to close");
        EN_MAP.put("关闭其他标签页", "Close Other Tabs");
        EN_MAP.put("已关闭其余闲置标签页（AI 标签页已保留）", "Closed idle tabs (AI tab kept)");
        EN_MAP.put("已关闭其余标签页", "Closed other tabs");
        EN_MAP.put("● AI操作中", "● AI Active");
        EN_MAP.put("空白页面", "Blank Page");

        // Bookmarks & History
        EN_MAP.put("今天", "Today");
        EN_MAP.put("昨天", "Yesterday");
        EN_MAP.put("最近 7 天", "Last 7 Days");
        EN_MAP.put("更早以前", "Earlier");
        EN_MAP.put("书签与历史", "Bookmarks & History");
        EN_MAP.put("收藏当前页", "Bookmark Page");
        EN_MAP.put("暂无书签收藏", "No bookmarks yet");
        EN_MAP.put("暂无历史浏览记录", "No browsing history yet");
        EN_MAP.put("全选", "Select All");
        EN_MAP.put("取消全选", "Deselect All");
        EN_MAP.put("批量选择", "Select Multiple");
        EN_MAP.put("移至文件夹", "Move to...");
        EN_MAP.put("批量移至文件夹", "Move Bookmarks");
        EN_MAP.put("移动", "Move");
        EN_MAP.put("批量删除书签", "Delete Bookmarks");
        EN_MAP.put("批量删除历史", "Delete History");
        EN_MAP.put("删除此条记录", "Delete Record");
        EN_MAP.put("已删除历史记录", "History item deleted");
        EN_MAP.put("管理 / 清空", "Manage / Clear");
        EN_MAP.put("历史操作", "History Actions");
        EN_MAP.put("清空全部历史", "Clear All History");
        EN_MAP.put("新标签页打开", "Open in New Tab");
        EN_MAP.put("后台打开", "Open in Background Tab");
        EN_MAP.put("已在后台打开新标签", "Opened in background tab");
        EN_MAP.put("编辑书签", "Edit Bookmark");
        EN_MAP.put("删除书签", "Delete Bookmark");
        EN_MAP.put("添加到书签", "Add to Bookmarks");
        EN_MAP.put("已添加至书签收藏", "Added to bookmarks");
        EN_MAP.put("网址不能为空", "URL cannot be empty");
        EN_MAP.put("书签已更新", "Bookmark updated");
        EN_MAP.put("已删除书签", "Bookmark deleted");
        EN_MAP.put("清空历史记录", "Clear Browsing History");
        EN_MAP.put("确定要清空全部历史浏览记录吗？此操作无法撤销。", "Clear all browsing history? This cannot be undone.");
        EN_MAP.put("已清空历史浏览记录", "Browsing history cleared");
        EN_MAP.put("收藏 / 管理", "Bookmark / Manage");
        EN_MAP.put("添加 / 导入", "Add / Import");
        EN_MAP.put("书签操作", "Bookmark Actions");
        EN_MAP.put("手动添加书签", "Add Bookmark");
        EN_MAP.put("添加书签", "Add Bookmark");
        EN_MAP.put("未分类", "Uncategorized");
        EN_MAP.put("管理", "Manage");
        EN_MAP.put("重命名文件夹", "Rename Folder");
        EN_MAP.put("文件夹名称", "Folder Name");
        EN_MAP.put("文件夹名称不能为空", "Folder name cannot be empty");
        EN_MAP.put("解散", "Dissolve");
        EN_MAP.put("删除文件夹及书签", "Delete Folder & Bookmarks");
        EN_MAP.put("选择书签文件 (.html / .json)", "Select Bookmark File (.html / .json)");
        EN_MAP.put("书签导出成功", "Bookmarks Exported");
        EN_MAP.put("分享文件", "Share File");
        EN_MAP.put("已导出 ", "Exported ");
        EN_MAP.put(" 条书签至：", " bookmarks to:");
        EN_MAP.put("分享书签文件", "Share Bookmark File");
        EN_MAP.put("当前没有可导出的书签", "No bookmarks to export");
        EN_MAP.put("文件内容为空", "File is empty");
        EN_MAP.put("未在文件中识别到有效的书签记录", "No valid bookmarks found in file");
        EN_MAP.put("未在 JSON 文件中找到有效书签", "No valid bookmarks found in JSON file");
        EN_MAP.put("无法读取不受支持的文件路径", "Cannot read unsupported file path");
        EN_MAP.put("无法打开选中的书签文件", "Unable to open selected bookmark file");
        EN_MAP.put("文件过大（超过 16 MB 上限）", "File is too large (exceeds 16 MB limit)");
        EN_MAP.put("未找到可用的文件选择器", "No file picker found");
        EN_MAP.put("请输入有效的网址", "Please enter a valid URL");

        // Downloads & Download Confirm
        EN_MAP.put("全部", "All");
        EN_MAP.put("安装包", "APK");
        EN_MAP.put("压缩包", "Archive");
        EN_MAP.put("文档", "Docs");
        EN_MAP.put("图片", "Image");
        EN_MAP.put("视频", "Video");
        EN_MAP.put("音频", "Audio");
        EN_MAP.put("其它", "Other");
        EN_MAP.put("打开目录", "Open Folder");
        EN_MAP.put("暂无下载任务记录", "No download tasks yet");
        EN_MAP.put("开始下载", "Start Download");
        EN_MAP.put("暂停下载", "Pause Download");
        EN_MAP.put("继续下载", "Resume Download");
        EN_MAP.put("继续/重试下载", "Resume / Retry");
        EN_MAP.put("打开文件", "Open File");
        EN_MAP.put("其他应用打开", "Open With...");
        EN_MAP.put("打开所在目录", "Open Containing Folder");
        EN_MAP.put("复制下载链接", "Copy Download Link");
        EN_MAP.put("重新下载", "Redownload");
        EN_MAP.put("删除任务", "Delete Task");
        EN_MAP.put("同时删除本地已下载的源文件", "Also delete downloaded file from disk");
        EN_MAP.put("删除下载任务", "Delete Download Task");
        EN_MAP.put("批量删除下载任务", "Delete Download Tasks");
        EN_MAP.put("管理 / 目录", "Manage / Folder");
        EN_MAP.put("下载操作", "Download Actions");
        EN_MAP.put("打开下载目录", "Open Download Folder");
        EN_MAP.put("已删除任务及本地源文件", "Deleted task and local file");
        EN_MAP.put("已移除下载任务记录", "Removed download record");
        EN_MAP.put("新建下载", "New Download");
        EN_MAP.put("保存目录: /Download/", "Folder: /Download/");
        EN_MAP.put("浏览目录", "Browse");
        EN_MAP.put("复制链接", "Copy Link");
        EN_MAP.put("已复制到剪贴板", "Copied to clipboard");
        EN_MAP.put("系统下载器不可用，自动转为内置下载", "System downloader unavailable, switched to built-in downloader");

        // AdBlock Sheet
        EN_MAP.put("防护已开启", "Protection Active");
        EN_MAP.put("防护已暂停", "Protection Paused");
        EN_MAP.put("广告拦截已开启", "AdBlock enabled");
        EN_MAP.put("广告拦截已暂停", "AdBlock paused");
        EN_MAP.put("累计已拦截请求: ", "Total Blocked Requests: ");
        EN_MAP.put("内置规则", "Built-in");
        EN_MAP.put("订阅规则", "Subscribed");
        EN_MAP.put("自定义规则", "Custom");
        EN_MAP.put("阻止调用第三方 APP", "Block External App Launches");
        EN_MAP.put("完全拦截", "Block All");
        EN_MAP.put("弹窗询问", "Ask First");
        EN_MAP.put("在线规则订阅", "Filter Subscription");
        EN_MAP.put("请输入有效的订阅规则 URL", "Please enter a valid subscription URL");
        EN_MAP.put("自定义拦截规则", "Custom Filter Rules");
        EN_MAP.put("自定义拦截规则已保存生效", "Custom rules saved and applied");

        // Userscripts Sheet
        EN_MAP.put("导入脚本", "Import");
        EN_MAP.put("导入 / 导出", "Import / Export");
        EN_MAP.put("脚本操作", "Script Actions");
        EN_MAP.put("导出脚本", "Export Script");
        EN_MAP.put("导出全部脚本", "Export All Scripts");
        EN_MAP.put("选择导出脚本", "Select Scripts to Export");
        EN_MAP.put("导出", "Export");
        EN_MAP.put("[预设] ", "[Preset] ");
        EN_MAP.put("复制源码", "Copy Source");
        EN_MAP.put("已复制脚本源码", "Script source copied");
        EN_MAP.put("请至少选择一个脚本", "Select at least one script");
        EN_MAP.put("当前没有可导出的用户脚本", "No userscripts available to export");
        EN_MAP.put("无法读取脚本信息", "Unable to read script info");
        EN_MAP.put("无法定位本地下载目录", "Unable to locate local Download folder");
        EN_MAP.put("导出脚本总体积超过 32 MB 安全上限", "Total exported scripts exceed the 32 MB safety limit");
        EN_MAP.put("写入脚本压缩包失败", "Failed to write scripts archive");
        EN_MAP.put("写入错误", "Write error");
        EN_MAP.put("脚本导出成功", "Userscript Exported");
        EN_MAP.put("分享用户脚本", "Share Userscript");
        EN_MAP.put("分享脚本压缩包", "Share Userscripts Archive");
        EN_MAP.put("已导出脚本「", "Exported script \"");
        EN_MAP.put("」（", "\" (");
        EN_MAP.put("）至：", ") to:");
        EN_MAP.put("已打包导出 ", "Exported ");
        EN_MAP.put(" 个用户脚本（", " userscripts (");
        EN_MAP.put("手动导入", "Manual Import");
        EN_MAP.put("所有网站", "All Sites");
        EN_MAP.put("在当前页运行一次", "Run Once on Current Page");
        EN_MAP.put("在当前页运行", "Run on Page");
        EN_MAP.put("编辑源码", "Edit Source");
        EN_MAP.put("检查更新", "Check Update");
        EN_MAP.put("检查中...", "Checking...");
        EN_MAP.put("查看脚本详情", "Script Details");
        EN_MAP.put("停用脚本", "Disable Script");
        EN_MAP.put("启用脚本", "Enable Script");
        EN_MAP.put("删除脚本", "Delete Script");
        EN_MAP.put("基本信息", "Script Info");
        EN_MAP.put("源码预览", "Source Preview");
        EN_MAP.put("无法读取脚本文件", "Unable to read script file");
        EN_MAP.put("脚本源码", "Script Source");
        EN_MAP.put("脚本内容不能为空", "Script content cannot be empty");
        EN_MAP.put("缺少 ==UserScript== 元数据块", "Missing ==UserScript== metadata header");
        EN_MAP.put("该脚本未声明 @updateURL / @downloadURL", "No @updateURL / @downloadURL declared in script");
        EN_MAP.put("正在检查更新...", "Checking for updates...");
        EN_MAP.put("检查更新失败，请检查网络或更新源", "Update check failed. Check network or update URL.");
        EN_MAP.put("检查更新失败", "Update check failed");
        EN_MAP.put("发现新版本", "Update Available");
        EN_MAP.put("导入用户脚本", "Import Userscript");
        EN_MAP.put("请输入脚本链接或源码", "Please enter a script URL or source code");
        EN_MAP.put("未检测到有效 URL 或 ==UserScript== 元数据头", "No valid URL or ==UserScript== header detected");
        EN_MAP.put("获取脚本失败，内容为空", "Failed to fetch script: empty content");
        EN_MAP.put("获取脚本失败，请检查网络连接", "Failed to fetch script: check network");
        EN_MAP.put("安装用户脚本", "Install Userscript");

        // Skills Sheet
        EN_MAP.put("添加技能", "Add Skill");
        EN_MAP.put("查看技能详情", "Skill Details");
        EN_MAP.put("停用技能", "Disable Skill");
        EN_MAP.put("启用技能", "Enable Skill");
        EN_MAP.put("重置为官方默认", "Reset to Default");
        EN_MAP.put("重置默认", "Reset");
        EN_MAP.put("删除技能", "Delete Skill");
        EN_MAP.put("技能元数据", "Skill Metadata");
        EN_MAP.put("复制全文", "Copy Full Text");
        EN_MAP.put("已复制技能 Markdown 全文", "Copied skill Markdown to clipboard");
        EN_MAP.put("编辑修改", "Edit Skill");
        EN_MAP.put("附属文件路径", "Companion File Path");
        EN_MAP.put("文件内容", "File Content");
        EN_MAP.put("复制内容", "Copy Content");
        EN_MAP.put("已复制附属文件内容", "Copied companion file content");
        EN_MAP.put("编辑文件", "Edit File");
        EN_MAP.put("重置内置技能", "Reset Built-in Skill");
        EN_MAP.put("已重置为官方默认版本", "Reset to default version");
        EN_MAP.put("重置失败", "Reset failed");
        EN_MAP.put("删除失败", "Delete failed");
        EN_MAP.put("保存技能失败", "Failed to save skill");
        EN_MAP.put("保存失败", "Save failed");
        EN_MAP.put("添加或导入技能", "Add or Import Skill");
        EN_MAP.put("请输入有效的 GitHub 或技能文件链接", "Please enter a valid GitHub or skill URL");
        EN_MAP.put("正在从远程拉取技能及附属文件...", "Fetching skill and companion files...");
        EN_MAP.put("内容不能为空", "Content cannot be empty");
        EN_MAP.put("技能名不能为空", "Skill name cannot be empty");
        EN_MAP.put("保存修改", "Save Changes");

        // MCP Sheet
        EN_MAP.put("MCP 服务", "MCP Server");
        EN_MAP.put("MCP 服务运行中", "MCP Server Running");
        EN_MAP.put("MCP 服务已停止", "MCP Server Stopped");
        EN_MAP.put("连接地址", "Endpoints");
        EN_MAP.put("本机地址", "Localhost Endpoint");
        EN_MAP.put("局域网地址", "LAN Endpoint");
        EN_MAP.put("未启动", "Stopped");
        EN_MAP.put("未就绪", "Not Ready");
        EN_MAP.put("服务端口", "Port");
        EN_MAP.put("当前未检测到局域网 IP，请确认已连接 Wi-Fi", "No LAN IP detected. Please check your Wi-Fi connection.");
        EN_MAP.put("新令牌已生成并复制到剪贴板", "New token generated and copied to clipboard");
        EN_MAP.put("网络访问控制", "Network Access");
        EN_MAP.put("已允许局域网连接，建议开启上方令牌认证以保安全", "LAN access enabled. Keeping token auth enabled is recommended.");
        EN_MAP.put("已允许局域网连接", "LAN access enabled");
        EN_MAP.put("已限制仅本机回环访问", "Restricted to localhost (127.0.0.1) only");

        // About & Begging Sheet
        EN_MAP.put("乞讨", "Donate");
        EN_MAP.put("开发者与开源仓库", "Developer & Repository");
        EN_MAP.put("开发者", "Developer");
        EN_MAP.put("GitHub 开源仓库", "GitHub Repository");
        EN_MAP.put("内核简介", "Architecture");
        EN_MAP.put("此为作者的乞讨页面，您可以付款但是您得不到任何好处！",
            "This is the author's begging page — you can pay, but you will get nothing in return!");
        EN_MAP.put("微信", "WeChat Pay");
        EN_MAP.put("支付宝", "Alipay");
        EN_MAP.put("推荐使用支付宝", "Alipay Recommended");
        EN_MAP.put("推荐使用微信支付", "WeChat Pay Recommended");
        EN_MAP.put("打开支付宝 [扫一扫]", "Scan with Alipay");
        EN_MAP.put("微信扫一扫向作者付款", "Scan with WeChat to pay author");
        EN_MAP.put("以后都隐藏乞讨按钮", "Hide This Button Forever");
        EN_MAP.put("已隐藏乞讨按钮", "Donate button hidden");
        EN_MAP.put("更新说明", "Release Notes");
        EN_MAP.put("修复已知问题，提升稳定性与浏览体验", "Bug fixes and stability improvements");
        EN_MAP.put("检查更新失败，请访问 GitHub Releases 查看", "Update check failed. Please check GitHub Releases.");

        // Element Context Menu & JS Dialogs
        EN_MAP.put("拨打电话", "Call Number");
        EN_MAP.put("无法拨打电话", "Cannot place call");
        EN_MAP.put("复制号码", "Copy Number");
        EN_MAP.put("号码已复制", "Phone number copied");
        EN_MAP.put("发送邮件", "Send Email");
        EN_MAP.put("无法发送邮件", "Cannot send email");
        EN_MAP.put("复制邮箱", "Copy Email");
        EN_MAP.put("邮箱已复制", "Email copied");
        EN_MAP.put("查看图片", "View Image");
        EN_MAP.put("下载图片", "Download Image");
        EN_MAP.put("链接已复制", "Link copied");
        EN_MAP.put("复制图片链接", "Copy Image Link");
        EN_MAP.put("图片链接已复制", "Image link copied");
        EN_MAP.put("分享链接", "Share Link");
        EN_MAP.put("分享图片", "Share Image");
        EN_MAP.put("无法发起分享", "Cannot share");
        EN_MAP.put("网页提示", "Page Alert");
        EN_MAP.put("网页确认", "Page Confirm");
        EN_MAP.put("网页输入", "Page Prompt");

        // Agent Chat Attachments
        EN_MAP.put("正在读取附件...", "Importing attachments...");
        EN_MAP.put("正在导入所选附件，请稍候...", "Importing selected attachments, please wait...");
        EN_MAP.put("任务执行或接管中，暂不支持添加新附件", "Cannot attach files while Agent is running or paused for takeover");
        EN_MAP.put("请输入要让 Agent 执行的任务指令，或点击左侧 + 上传附件", "Enter a task instruction or tap + on the left to attach files");
        EN_MAP.put("工作区路径: ", "Workspace path: ");
        EN_MAP.put("继续加载更多", "Load more");

        // Sync & Backup Center + WebDAV
        EN_MAP.put("同步与备份", "Sync & Backup");
        EN_MAP.put("WebDAV 云同步", "WebDAV Cloud Sync");
        EN_MAP.put("WebDAV 服务器", "WebDAV Server");
        EN_MAP.put("已配置", "Configured");
        EN_MAP.put("未配置", "Not Configured");
        EN_MAP.put("最近记录：", "Last activity: ");
        EN_MAP.put("立即上传", "Upload Now");
        EN_MAP.put("上传中...", "Uploading...");
        EN_MAP.put("从云端恢复", "Restore from Cloud");
        EN_MAP.put("恢复中...", "Restoring...");
        EN_MAP.put("请先配置 WebDAV 服务器账号", "Please configure WebDAV server credentials first");
        EN_MAP.put("请至少勾选一项要同步的内容", "Select at least one item to sync");
        EN_MAP.put("请至少勾选一项要恢复的内容", "Select at least one item to restore");
        EN_MAP.put("请至少勾选一项要导出的内容", "Select at least one item to export");
        EN_MAP.put("请至少勾选一项要备份的内容", "Select at least one item to back up");
        EN_MAP.put("选择云端恢复方式", "Cloud Restore Mode");
        EN_MAP.put("选择本地备份恢复方式", "Local Backup Restore Mode");
        EN_MAP.put("合并恢复（保留本地数据）", "Merge & Restore (Keep local data)");
        EN_MAP.put("完全覆盖", "Overwrite Local");
        EN_MAP.put("同步内容", "Sync Scope");
        EN_MAP.put("书签", "Bookmarks");
        EN_MAP.put("浏览器设置", "Browser Settings");
        EN_MAP.put("油猴脚本", "Userscripts");
        EN_MAP.put("Skills 与自定义主页", "AI Skills & Homepage");
        EN_MAP.put("本地备份", "Local Backup");
        EN_MAP.put("导出备份包", "Export Backup");
        EN_MAP.put("导入备份包", "Import Backup");
        EN_MAP.put("书签文件", "Bookmark Files");
        EN_MAP.put("导入书签", "Import Bookmarks");
        EN_MAP.put("导出书签", "Export Bookmarks");
        EN_MAP.put("不包含浏览历史、Cookie、API Key 与 Token。", "Excludes history, cookies, API Keys, and Tokens.");
        EN_MAP.put("WebDAV 配置", "WebDAV Setup");
        EN_MAP.put("预设", "Presets");
        EN_MAP.put("坚果云", "Jianguoyun");
        EN_MAP.put("坚果云需使用第三方应用专用密码", "Jianguoyun requires an app-specific password");
        EN_MAP.put("同步目录", "Remote Folder");
        EN_MAP.put("留空为根目录", "Blank for root");
        EN_MAP.put("用户名", "Username");
        EN_MAP.put("选填", "Optional");
        EN_MAP.put("密码", "Password");
        EN_MAP.put("显示密码", "Show Password");
        EN_MAP.put("隐藏密码", "Hide Password");
        EN_MAP.put("测试连接", "Test Connection");
        EN_MAP.put("保存配置", "Save Config");
        EN_MAP.put("WebDAV 配置已保存", "WebDAV configuration saved");
        EN_MAP.put("清空", "Clear");
        EN_MAP.put("已清除 WebDAV 服务器配置", "Cleared WebDAV server configuration");
        EN_MAP.put("本地备份导出成功", "Backup Exported");
        EN_MAP.put("已导出整套环境备份包（", "Exported full backup package (");
        EN_MAP.put("）至：", ") to:");
        EN_MAP.put("分享备份压缩包", "Share Backup Archive");
        EN_MAP.put("选择完整备份压缩包 (.zip)", "Select Full Backup Archive (.zip)");
        EN_MAP.put("云端同步上传成功", "Cloud sync upload succeeded");
        EN_MAP.put("从云端恢复完成", "Cloud restore completed");
        EN_MAP.put("本地备份包导出成功", "Local backup archive exported");
        EN_MAP.put("本地备份包恢复完成", "Local backup restore completed");
        EN_MAP.put("云端上传完成", "Cloud upload complete");
        EN_MAP.put("备份包中未包含所选模块数据", "No matching module data found in backup archive");
        EN_MAP.put("连接成功（云端同步目录将在首次上传时自动创建）",
            "Connected (remote sync folder will be created on first upload)");
        EN_MAP.put("连接成功，云端同步目录已就绪", "Connected, remote sync folder is ready");
        EN_MAP.put("连接成功，WebDAV 服务可用", "Connected, WebDAV service is available");
        EN_MAP.put("云端路径或备份文件不存在（HTTP 404）", "Remote path or backup file not found (HTTP 404)");
        EN_MAP.put("云端目录中未找到备份文件（acid_backup.zip 或 bookmarks.html）",
            "No backup files found in remote folder (acid_backup.zip or bookmarks.html)");
        EN_MAP.put("WebDAV 服务器地址格式无效", "Invalid WebDAV server URL");
        EN_MAP.put("云端备份文件体积超出安全上限", "Remote backup file exceeds size limit");
        EN_MAP.put("无效的 Acid 备份包：缺少 manifest.json", "Invalid Acid backup archive: missing manifest.json");
        EN_MAP.put("备份元数据 manifest.json 已损坏", "Corrupted backup manifest.json");
        EN_MAP.put("备份包内容为空", "Backup archive is empty");
        EN_MAP.put("无法读取选中的备份包", "Unable to read selected backup archive");
        EN_MAP.put("无法定位本地下载目录", "Unable to locate local Downloads folder");
        EN_MAP.put("操作失败，请稍后重试", "Operation failed, please try again");

        // Concise UI Labels across Settings, Models, MCP, AdBlock & Sheets
        EN_MAP.put("百度", "Baidu");
        EN_MAP.put("必应", "Bing");
        EN_MAP.put("空白页", "Blank Page");
        EN_MAP.put("允许唤起", "Allow");
        EN_MAP.put("低", "Low");
        EN_MAP.put("中", "Medium");
        EN_MAP.put("高", "High");
        EN_MAP.put("极高", "Max");
        EN_MAP.put("默认", "Default");
        EN_MAP.put("配置文件: settings.json", "Config file: settings.json");
        EN_MAP.put("拖动滑块实时调整全局网页字号。", "Drag the slider to adjust webpage text size.");
        EN_MAP.put("将清除 Agent 生成的临时文件，保留设置、书签、脚本与拦截规则。",
            "Removes temporary Agent files; keeps settings, bookmarks, scripts, and filters.");
        EN_MAP.put("网页缓存", "Web Cache");
        EN_MAP.put("Cookie 与登录状态", "Cookies & Login Data");
        EN_MAP.put("浏览历史", "Browsing History");
        EN_MAP.put("网站本地存储", "Site Storage");
        EN_MAP.put("AI 工作区临时文件", "Agent Temp Files");
        EN_MAP.put("已开启网页远程调试", "WebView remote debugging enabled");
        EN_MAP.put("当前模型", "Active Model");
        EN_MAP.put("暂无可用模型", "No models available");
        EN_MAP.put("思考深度", "Reasoning Effort");
        EN_MAP.put("搜索模型", "Search models");
        EN_MAP.put("未找到匹配模型", "No matching models");
        EN_MAP.put("配置", "Configure");
        EN_MAP.put("名称", "Name");
        EN_MAP.put("如 Ollama", "e.g. Ollama");
        EN_MAP.put("恢复默认", "Reset Defaults");
        EN_MAP.put("模型列表", "Models");
        EN_MAP.put("请至少保留一个模型", "Keep at least one model");
        EN_MAP.put("暂无模型", "No models");
        EN_MAP.put("模型 ID", "Model ID");
        EN_MAP.put("如 gpt-4o", "e.g. gpt-4o");
        EN_MAP.put("显示名称", "Display Name");
        EN_MAP.put("允许外部 AI 客户端控制浏览器", "Allow external AI clients to control the browser");
        EN_MAP.put("未连接 Wi-Fi", "Wi-Fi Disconnected");
        EN_MAP.put("未开启", "Disabled");
        EN_MAP.put("请先启动 MCP 服务", "Start MCP server first");
        EN_MAP.put("请先开启局域网访问", "Enable LAN access first");
        EN_MAP.put("允许局域网连接", "Allow LAN Connections");
        EN_MAP.put("同一 Wi-Fi 设备可访问", "Accessible over the same Wi-Fi");
        EN_MAP.put("使用说明", "Guide");
        EN_MAP.put("已设为完全拦截", "Set to Block All");
        EN_MAP.put("已设为弹窗询问", "Set to Ask First");
        EN_MAP.put("已设为允许唤起", "Set to Allow");
        EN_MAP.put("Agent 运行期间自动锁定为完全拦截", "Locked to Block All while Agent runs");
        EN_MAP.put("更新订阅", "Update");
        EN_MAP.put("更新中...", "Updating...");
        EN_MAP.put("规则列表（支持 ||domain^ 与 ##selector）", "Rules (||domain^ & ##selector)");
        EN_MAP.put("保存规则", "Save Rules");
        EN_MAP.put("暂无用户脚本", "No userscripts");
        EN_MAP.put("手动新建", "Create Manually");
        EN_MAP.put("导入", "Import");
        EN_MAP.put("---\nname: my-skill\ndescription: 技能描述\n---\n",
            "---\nname: my-skill\ndescription: Skill description\n---\n");
        EN_MAP.put("文件名", "File Name");
        EN_MAP.put("搜索书签", "Search bookmarks");
        EN_MAP.put("搜索历史", "Search history");
        EN_MAP.put("暂无书签", "No bookmarks");
        EN_MAP.put("暂无历史记录", "No history");
        EN_MAP.put("标题", "Title");
        EN_MAP.put("文件夹", "Folder");
        EN_MAP.put("选填，多级用 / 分隔", "Optional, use / for nested");
        EN_MAP.put("新名称", "New name");
        EN_MAP.put("解散文件夹", "Dissolve Folder");
        EN_MAP.put("留空为未分类", "Blank for Uncategorized");
        EN_MAP.put("移至目标文件夹（留空为未分类）：", "Move to folder (blank for Uncategorized):");
        EN_MAP.put("搜索下载", "Search downloads");
        EN_MAP.put("暂无下载记录", "No downloads");
        EN_MAP.put("未找到匹配任务", "No matching downloads");
        EN_MAP.put("暂无历史对话", "No chat history");
        EN_MAP.put("输入任务指令...", "Enter task...");
        EN_MAP.put("参数", "Args");
        EN_MAP.put("结果", "Output");
        EN_MAP.put("零第三方依赖的轻量 AI 浏览器，内置自主智能体、油猴脚本、广告拦截与 MCP 服务。",
            "Lightweight, zero-dependency AI browser with an autonomous Agent, Userscripts, AdBlock, and MCP.");

        // Preserved Technical Terms (Skills / MCP / Token / URL / Key / DNT / WebDAV)
        EN_MAP.put("已开启 DNT 请求", "Do Not Track (DNT) enabled");
        EN_MAP.put("已关闭 DNT 请求", "Do Not Track (DNT) disabled");
        EN_MAP.put("搜索 URL（%s 代表搜索词）", "Search URL (%s for query)");
        EN_MAP.put("自定义主页 URL", "Custom Homepage URL");
        EN_MAP.put("主页 URL", "Homepage URL");
        EN_MAP.put("请输入有效的 http:// 或 https:// URL", "Please enter a valid http:// or https:// URL");
        EN_MAP.put("● Key 已就绪", "● Key Ready");
        EN_MAP.put("自定义 API", "Custom API");
        EN_MAP.put("sk-...（选填）", "sk-... (Optional)");
        EN_MAP.put("显示 Key", "Show Key");
        EN_MAP.put("隐藏 Key", "Hide Key");
        EN_MAP.put("拉取 /models", "Fetch /models");
        EN_MAP.put("请先填写有效的 Base URL", "Please enter a valid Base URL first");
        EN_MAP.put("Token 认证", "Token Auth");
        EN_MAP.put("启用 Token 认证", "Require Token Auth");
        EN_MAP.put("已启用 MCP Token 认证", "MCP Token auth enabled");
        EN_MAP.put("已停用 Token 认证", "MCP Token auth disabled");
        EN_MAP.put("访问 Token", "Access Token");
        EN_MAP.put("重置 Token", "Reset Token");
        EN_MAP.put("重置后旧 Token 立即失效，客户端需更新。",
            "Resetting invalidates the current Token for all clients.");
        EN_MAP.put("复制 Token", "Copy Token");
        EN_MAP.put("请求头携带 Authorization: Bearer <Token> 或参数 ?token=<Token>。\n局域网通信未加密，请仅在可信 Wi-Fi 开启。",
            "Use Authorization: Bearer <Token> or ?token=<Token>.\nLAN traffic is unencrypted; use on trusted Wi-Fi only.");
        EN_MAP.put("工具权限", "Tool Exposure");
        EN_MAP.put("仅允许暴露 browser 工具", "Expose browser Tool Only");
        EN_MAP.put("确认开放全部 MCP 工具？", "Expose All MCP Tools?");
        EN_MAP.put("关闭此选项前，请确保你清楚其含义：关闭后外部 MCP 客户端将可调用 read、write、edit、bash，具备读写沙盒配置/脚本与执行命令的能力。建议同时保持 Token 认证开启。",
            "Make sure you understand the impact before turning this off: external MCP clients will gain access to read, write, edit, and bash, allowing them to read/write sandbox configs or scripts and run shell commands. Keeping Token Auth enabled is strongly recommended.");
        EN_MAP.put("确认关闭", "Disable");
        EN_MAP.put("已限制仅暴露 browser 工具", "Restricted MCP to browser tool only");
        EN_MAP.put("已开放全部 MCP 工具", "All MCP tools exposed");
        EN_MAP.put("订阅 URL", "Subscription URL");
        EN_MAP.put("脚本 URL 或源码", "Script URL or source");
        EN_MAP.put("暂无 Skill", "No skills");
        EN_MAP.put("Markdown 内容", "Markdown Content");
        EN_MAP.put("从 URL 导入", "Import from URL");
        EN_MAP.put("从 URL 导入 Skill", "Import Skill from URL");
        EN_MAP.put("GitHub 目录、SKILL.md 或 .zip URL", "GitHub folder, SKILL.md, or .zip URL");
        EN_MAP.put("新建 Skill", "New Skill");
        EN_MAP.put("保存 Skill", "Save Skill");
        EN_MAP.put("允许使用 bash 工具", "Allow bash Tool");
        EN_MAP.put("已开启 bash 工具", "bash tool enabled");
        EN_MAP.put("已关闭 bash 工具", "bash tool disabled");
        EN_MAP.put("书签列表已更新，请重试", "Bookmarks updated, please try again");
        EN_MAP.put("当前暴露：browser", "Currently exposed: browser");
        EN_MAP.put("当前暴露：browser, read, write, edit, bash", "Currently exposed: browser, read, write, edit, bash");
        EN_MAP.put("当前暴露：browser, read, write, edit（bash 已在设置中关闭）",
            "Currently exposed: browser, read, write, edit (bash disabled in Settings)");
        EN_MAP.put("关闭此选项前，请确保你清楚其含义：关闭后外部 MCP 客户端将可调用 read、write、edit，具备读写沙盒配置/脚本的能力（bash 已在浏览器设置中关闭）。建议同时保持 Token 认证开启。",
            "Make sure you understand the impact before turning this off: external MCP clients will gain access to read, write, and edit, allowing them to read/write sandbox configs or scripts (bash is disabled in Browser Settings). Keeping Token Auth enabled is strongly recommended.");

        // Web Camera & Microphone Permissions
        EN_MAP.put("允许网页使用摄像头与麦克风", "Allow Camera & Microphone for Sites");
        EN_MAP.put("已允许网页按需请求摄像头与麦克风", "Sites can now request camera & mic on demand");
        EN_MAP.put("已禁止网页访问摄像头与麦克风", "Camera & mic access blocked for all sites");
        EN_MAP.put("允许使用摄像头和麦克风？", "Allow Camera & Microphone?");
        EN_MAP.put("允许使用摄像头？", "Allow Camera?");
        EN_MAP.put("允许使用麦克风？", "Allow Microphone?");
        EN_MAP.put("允许", "Allow");
        EN_MAP.put("拒绝", "Deny");
        EN_MAP.put("选择上传方式", "Choose Upload Source");
        EN_MAP.put("拍照", "Take Photo");
        EN_MAP.put("录像", "Record Video");
        EN_MAP.put("从相册或文件选择", "Choose from Gallery or Files");
        EN_MAP.put("部分权限未授予，已仅开启已允许的设备", "Some permissions were denied; enabled granted devices only");
        EN_MAP.put("未授予系统摄像头或麦克风权限", "System camera or microphone permission was denied");
        EN_MAP.put("未授予相机权限，已切换为文件选择", "Camera permission denied; switched to file picker");
        EN_MAP.put("没有找到可用的相机应用，已切换为文件选择", "No camera app found; switched to file picker");
        EN_MAP.put("无法创建临时拍照文件，已切换为文件选择", "Could not create temp capture file; switched to file picker");
    }
}
