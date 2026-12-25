package com.acid.browser;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-performance native AdBlock and privacy tracker filter engine for Acid Browser.
 *
 * <p>Features:
 * <ul>
 *   <li>Standard ABP / EasyList syntax compatibility (||domain^, @@||whitelist^, ##selector, /path/).</li>
 *   <li>3-layer rule sources: Built-in offline core (3,142 rules), online GitHub subscriptions, and custom rules.</li>
 *   <li>Agent-editable: Agent can inspect webpage ads and append site rules to adblock/custom_rules.txt.</li>
 *   <li>Zero-overhead sub-millisecond hash matching at WebViewClient.shouldInterceptRequest.</li>
 *   <li>DOM element hiding injection (CSS display: none !important) to eliminate blank placeholders.</li>
 * </ul>
 */
public class AdBlockManager {

    private static final String TAG = "AcidAdBlock";

    public interface AdBlockCallback {
        void onSuccess(int totalRules);
        void onError(String message);
    }

    private static AdBlockManager sInstance;

    public static synchronized AdBlockManager getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new AdBlockManager(context.getApplicationContext());
        }
        return sInstance;
    }

    /**
     * Immutable-after-publish snapshot of parsed ABP rules so WebView IO threads can read
     * concurrently with zero locking, zero empty-window flicker, and zero index-bounds races.
     */
    static final class CssHidingRule {
        final Set<String> includedDomains;
        final Set<String> excludedDomains;
        final String selector;

        CssHidingRule(Set<String> includedDomains, Set<String> excludedDomains, String selector) {
            this.includedDomains = includedDomains;
            this.excludedDomains = excludedDomains;
            this.selector = selector;
        }
    }

    static final int MAX_REGEX_RULES = 200;

    static final class RuleSet {
        final Set<String> blockedDomains = new HashSet<String>();
        final Set<String> whiteListDomains = new HashSet<String>();
        final Map<String, List<String>> domainBlockedPaths = new HashMap<String, List<String>>();
        final Map<String, List<String>> domainWhiteListPaths = new HashMap<String, List<String>>();
        final List<String> pathPatterns = new ArrayList<String>();
        final List<String[]> wildcardPathPatterns = new ArrayList<String[]>();
        final List<java.util.regex.Pattern> regexPatterns = new ArrayList<java.util.regex.Pattern>();
        final Map<String, List<String>> domainElementHiding = new HashMap<String, List<String>>();
        final List<String> globalElementHiding = new ArrayList<String>();
        final List<CssHidingRule> negatedElementHiding = new ArrayList<CssHidingRule>();
        volatile String cachedGlobalCss;
    }

    private final Context mContext;
    private volatile BrowserDataStore mDataStore;

    private volatile RuleSet mRules = new RuleSet();

    private final AtomicInteger mBlockedCount = new AtomicInteger(0);
    private final Object mBlockedPersistLock = new Object();
    private final Object mFilesLock = new Object();
    private volatile int mPersistedBlockedCount = -1;
    private volatile boolean mEnabled = true;

    private volatile int mBuiltinCount = 0;
    private volatile int mSubCount = 0;
    private volatile int mCustomCount = 0;

    private volatile File mAdBlockDir;
    public static synchronized AdBlockManager init(Context context, File workspaceDir, BrowserDataStore dataStore) {
        if (sInstance == null) {
            Context appCtx = context.getApplicationContext();
            sInstance = new AdBlockManager(appCtx != null ? appCtx : context, workspaceDir, dataStore);
        } else {
            if (workspaceDir != null) {
                sInstance.setWorkspaceDir(workspaceDir);
            }
            if (dataStore != null) {
                sInstance.bindDataStore(dataStore);
            }
        }
        return sInstance;
    }

    private volatile File mCustomRulesFile;
    private volatile File mSubscriptionFile;
    private volatile String mCachedCustomRulesText = null;

    private AdBlockManager(Context context) {
        this(context, null, null);
    }

    private AdBlockManager(Context context, File workspaceDir, BrowserDataStore dataStore) {
        mContext = context;
        if (dataStore != null) {
            mDataStore = dataStore;
            mDataStore.observe(AcidSettings.ADBLOCK_ENABLED, mEnabledSettingObserver);
            mEnabled = mDataStore.isAdBlockEnabled();
            int savedCount = mDataStore.getAdBlockBlockedCount();
            mBlockedCount.set(savedCount);
            mPersistedBlockedCount = savedCount;
        } else if (context != null) {
            mDataStore = new BrowserDataStore(context);
            mDataStore.observe(AcidSettings.ADBLOCK_ENABLED, mEnabledSettingObserver);
            mEnabled = mDataStore.isAdBlockEnabled();
            int savedCount = mDataStore.getAdBlockBlockedCount();
            mBlockedCount.set(savedCount);
            mPersistedBlockedCount = savedCount;
        }

        if (workspaceDir != null && workspaceDir.exists()) {
            initDirectories();
            setWorkspaceDirInternal(workspaceDir, false);
        } else {
            initDirectories();
        }
        loadAllRulesAsync(null);
    }

    AdBlockManager(File customRulesFile, File subscriptionFile, BrowserDataStore dataStore) {
        mContext = null;
        mCustomRulesFile = customRulesFile;
        mSubscriptionFile = subscriptionFile;
        if (dataStore != null) {
            mDataStore = dataStore;
            mDataStore.observe(AcidSettings.ADBLOCK_ENABLED, mEnabledSettingObserver);
            mEnabled = mDataStore.isAdBlockEnabled();
            int savedCount = mDataStore.getAdBlockBlockedCount();
            mBlockedCount.set(savedCount);
            mPersistedBlockedCount = savedCount;
        }
    }

    private void initDirectories() {
        File filesDir = mContext.getFilesDir();
        mAdBlockDir = new File(filesDir, "adblock");
        if (!mAdBlockDir.exists()) {
            mAdBlockDir.mkdirs();
        }
        mCustomRulesFile = new File(mAdBlockDir, "custom_rules.txt");
        mSubscriptionFile = new File(mAdBlockDir, "subscriptions.txt");

        if (!mCustomRulesFile.exists()) {
            String header = "! Acid Browser Custom AdBlock Rules\n" +
                            "! 支持 ||domain^ (拦截域名), @@||domain^ (白名单), ##selector (元素隐藏)\n";
            AcidIo.writeFileUtf8Safe(mCustomRulesFile, header);
            mCachedCustomRulesText = header;
        }
    }

    public synchronized void setWorkspaceDir(File workspaceDir) {
        if (setWorkspaceDirInternal(workspaceDir, true)) {
            loadAllRulesAsync(null);
        }
    }

    private boolean setWorkspaceDirInternal(File workspaceDir, boolean checkChanged) {
        if (workspaceDir != null && workspaceDir.exists()) {
            File wsAdblock = new File(workspaceDir, "adblock");
            if (!wsAdblock.exists()) {
                wsAdblock.mkdirs();
            }
            File wsCustom = new File(wsAdblock, "custom_rules.txt");
            if (!wsCustom.exists() && mCustomRulesFile != null && mCustomRulesFile.exists()) {
                try {
                    AcidIo.copyFile(mCustomRulesFile, wsCustom);
                } catch (Exception ignored) {}
            }
            boolean dirChanged = !wsAdblock.equals(mAdBlockDir);
            mAdBlockDir = wsAdblock;
            if (dirChanged || !wsCustom.equals(mCustomRulesFile)) {
                mCachedCustomRulesText = null;
            }
            mCustomRulesFile = wsCustom;
            mSubscriptionFile = new File(wsAdblock, "subscriptions.txt");
            return checkChanged && dirChanged;
        }
        return false;
    }

    private final AcidSettings.KeyObserver<Boolean> mEnabledSettingObserver =
        new AcidSettings.KeyObserver<Boolean>() {
            @Override
            public void onSettingChanged(Boolean newValue) {
                mEnabled = newValue != null && newValue.booleanValue();
            }
        };

    public void bindDataStore(BrowserDataStore store) {
        if (store != null) {
            if (mDataStore != null) {
                mDataStore.unobserve(AcidSettings.ADBLOCK_ENABLED, mEnabledSettingObserver);
            }
            mDataStore = store;
            mDataStore.observe(AcidSettings.ADBLOCK_ENABLED, mEnabledSettingObserver);
            syncFromDataStore();
        }
    }

    public void syncFromDataStore() {
        if (mDataStore != null) {
            mEnabled = mDataStore.isAdBlockEnabled();
            int savedCount = mDataStore.getAdBlockBlockedCount();
            if (savedCount > mBlockedCount.get()) {
                mBlockedCount.set(savedCount);
                mPersistedBlockedCount = savedCount;
            }
        }
    }

    public boolean isEnabled() {
        return mEnabled;
    }

    public void setEnabled(boolean enabled) {
        mEnabled = enabled;
        if (mDataStore != null) {
            mDataStore.setAdBlockEnabled(enabled);
        }
    }

    public int getBlockedCount() {
        return mBlockedCount.get();
    }

    public int getBuiltinRulesCount() {
        return mBuiltinCount;
    }

    public int getSubscriptionRulesCount() {
        return mSubCount;
    }

    public int getCustomRulesCount() {
        return mCustomCount;
    }

    public String getSubscriptionUrl() {
        return mDataStore != null ? mDataStore.getAdBlockSubscriptionUrl() : "";
    }

    public void setSubscriptionUrl(String url) {
        if (mDataStore != null) {
            mDataStore.setAdBlockSubscriptionUrl(url);
        }
    }

    public int getAppLaunchPolicy() {
        return mDataStore != null ? mDataStore.getAppLaunchPolicy() : AcidSettings.APP_LAUNCH_ASK;
    }

    public void setAppLaunchPolicy(int policy) {
        if (mDataStore != null) {
            mDataStore.setAppLaunchPolicy(policy);
        }
    }

    public void loadAllRulesAsync(final Runnable onLoaded) {
        AcidAsync.run(new AcidAsync.Task<Void>() {
            @Override
            public Void execute() {
                loadAllRulesSync();
                return null;
            }
        }, new AcidAsync.Callback<Void>() {
            @Override
            public void onSuccess(Void result) {
                if (onLoaded != null) {
                    onLoaded.run();
                }
            }

            @Override
            public void onError(Exception error) {
                Log.w(TAG, "Failed to reload adblock rules", error);
            }
        });
    }

    public synchronized void loadAllRulesSync() {
        RuleSet next = new RuleSet();

        // 1. Load built-in asset rules
        int builtin = 0;
        if (mContext != null) {
            try {
                builtin = loadRulesFromStream(
                    mContext.getAssets().open("adblock/builtin_rules.txt"),
                    next
                );
            } catch (Exception e) {
                Log.w(TAG, "Could not load assets/adblock/builtin_rules.txt: " + e.getMessage());
            }
        }
        mBuiltinCount = builtin;

        // 2. Load online subscription rules if present
        int sub = 0;
        File subFile = mSubscriptionFile;
        if (subFile != null) {
            synchronized (mFilesLock) {
                if (subFile.exists()) {
                    try {
                        sub = loadRulesFromStream(new FileInputStream(subFile), next);
                    } catch (Exception e) {
                        Log.w(TAG, "Could not load subscriptions.txt: " + e.getMessage());
                    }
                }
            }
        }
        mSubCount = sub;

        // 3. Load custom rules
        int custom = 0;
        String customText = "";
        File customFile = mCustomRulesFile;
        if (customFile != null) {
            synchronized (mFilesLock) {
                if (customFile.exists()) {
                    try {
                        customText = AcidIo.readFileUtf8OrEmpty(customFile, AcidHttp.DEFAULT_MAX_BYTES);
                        custom = loadRulesFromText(customText, next);
                    } catch (Exception e) {
                        Log.w(TAG, "Could not load custom_rules.txt: " + e.getMessage());
                    }
                }
            }
        }
        mCachedCustomRulesText = customText;
        mCustomCount = custom;

        // Atomic single-reference swap into active snapshot
        mRules = next;

        Log.i(TAG, "AdBlock loaded: " + (mBuiltinCount + mSubCount + mCustomCount) +
              " rules (Built-in: " + mBuiltinCount + ", Sub: " + mSubCount + ", Custom: " + mCustomCount +
              ", Unique domains: " + next.blockedDomains.size() + ")");
    }

    private static int loadRulesFromText(String text, RuleSet target) throws java.io.IOException {
        if (text == null || text.isEmpty()) return 0;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new StringReader(text));
            int count = 0;
            String line;
            while ((line = br.readLine()) != null) {
                if (parseRuleLine(line, target)) {
                    count++;
                }
            }
            return count;
        } finally {
            AcidIo.closeQuietly(br);
        }
    }

    private static int loadRulesFromStream(InputStream is, RuleSet target) throws java.io.IOException {
        if (is == null) return 0;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            int count = 0;
            String line;
            while ((line = br.readLine()) != null) {
                if (parseRuleLine(line, target)) {
                    count++;
                }
            }
            return count;
        } finally {
            AcidIo.closeQuietly(br);
            AcidIo.closeQuietly(is);
        }
    }

    public static boolean isPublicSuffixOrTld(String domain) {
        return AcidHttp.isPublicSuffixOrTld(domain);
    }

    static boolean isSafeCssSelector(String selector) {
        if (selector == null) return false;
        String s = selector.trim();
        if (s.isEmpty() || s.length() > 512) return false;
        // Reject CSS block breakouts, comment openers, and uBlock/ABP procedural extensions
        if (s.indexOf('{') >= 0 || s.indexOf('}') >= 0 || s.indexOf(';') >= 0
            || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0 || s.contains("/*")) {
            return false;
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("+js(") || lower.startsWith("^") || lower.contains(":-abp-")
            || lower.contains(":has-text(") || lower.contains(":xpath(") || lower.contains(":style(")
            || lower.contains(":upward(") || lower.contains(":matches-css(") || lower.contains(":remove()")) {
            return false;
        }
        return true;
    }

    private static void addScopedEntry(Map<String, List<String>> map, String key, String value) {
        List<String> list = map.get(key);
        if (list == null) {
            list = new ArrayList<String>();
            map.put(key, list);
        }
        list.add(value);
    }

    static boolean parseRuleLine(String rawLine,
                                 Set<String> blocked,
                                 Set<String> whiteList,
                                 List<String> paths,
                                 Map<String, List<String>> domainHiding,
                                 List<String> globalHiding) {
        RuleSet tmp = new RuleSet();
        boolean ok = parseRuleLine(rawLine, tmp);
        if (ok) {
            if (blocked != null) blocked.addAll(tmp.blockedDomains);
            if (whiteList != null) whiteList.addAll(tmp.whiteListDomains);
            if (paths != null) paths.addAll(tmp.pathPatterns);
            if (domainHiding != null) {
                for (Map.Entry<String, List<String>> e : tmp.domainElementHiding.entrySet()) {
                    for (String sel : e.getValue()) {
                        addScopedEntry(domainHiding, e.getKey(), sel);
                    }
                }
            }
            if (globalHiding != null) globalHiding.addAll(tmp.globalElementHiding);
        }
        return ok;
    }

    static boolean parseRuleLine(String rawLine, RuleSet out) {
        if (rawLine == null || out == null) return false;
        String line = rawLine.trim();
        while (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
            line = line.substring(1).trim();
        }
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")
                || (line.startsWith("#") && !line.startsWith("##"))) {
            return false;
        }

        // Skip unsupported cosmetic exception / procedural rules (#@#, #?#, #$#)
        if (line.contains("#@#") || line.contains("#?#") || line.contains("#$#")) {
            return false;
        }

        // 1. Element hiding rule (##)
        int hashIdx = line.indexOf("##");
        if (hashIdx >= 0) {
            String domainPart = line.substring(0, hashIdx).trim();
            String selector = line.substring(hashIdx + 2).trim();
            if (!isSafeCssSelector(selector)) {
                return false;
            }
            if (domainPart.isEmpty()) {
                out.globalElementHiding.add(selector);
                return true;
            }
            String[] doms = domainPart.split(",");
            Set<String> included = new HashSet<String>();
            Set<String> excluded = new HashSet<String>();
            for (int i = 0; i < doms.length; i++) {
                String d = doms[i].trim().toLowerCase(Locale.ROOT);
                if (d.isEmpty()) continue;
                if (d.startsWith("~")) {
                    String neg = d.substring(1).trim();
                    if (!neg.isEmpty() && !isPublicSuffixOrTld(neg)) {
                        excluded.add(neg);
                    }
                } else {
                    included.add(d);
                }
            }
            if (included.isEmpty() && excluded.isEmpty()) {
                return false;
            }
            if (excluded.isEmpty()) {
                for (String d : included) {
                    addScopedEntry(out.domainElementHiding, d, selector);
                }
            } else {
                out.negatedElementHiding.add(new CssHidingRule(included, excluded, selector));
            }
            return true;
        }

        // Reject network filter options ($...) such as $domain=, $third-party/$3p, $image, $script,
        // $subdocument, $popup, $csp, etc., because WebView shouldIntercept(Uri) lacks page/resource context
        // and stripping options would falsely expand conditional filters into unconditional domain blocks.
        if (!(line.startsWith("/") && line.endsWith("/") && line.length() > 2)) {
            int dollarIdx = line.lastIndexOf('$');
            if (dollarIdx >= 0) {
                return false;
            }
        }

        // 2. Whitelist rule @@||... (ignore unsupported @@ forms instead of falling through)
        if (line.startsWith("@@")) {
            if (line.startsWith("@@||")) {
                return parseDomainAnchorRule(line.substring(4), out.whiteListDomains, out.domainWhiteListPaths);
            }
            return false;
        }

        // 3. Domain anchor block rule ||...
        if (line.startsWith("||")) {
            return parseDomainAnchorRule(line.substring(2), out.blockedDomains, out.domainBlockedPaths);
        }

        // 4. Path or regex pattern (/regex/, /path/, or /path without trailing slash)
        if (line.startsWith("/") && line.length() > 2) {
            if (line.endsWith("/")) {
                String inner = line.substring(1, line.length() - 1);
                if (looksLikeRegexPattern(inner)) {
                    if (out.regexPatterns.size() >= MAX_REGEX_RULES || !isSafeRegexPattern(inner)) {
                        return false;
                    }
                    try {
                        out.regexPatterns.add(java.util.regex.Pattern.compile(inner, java.util.regex.Pattern.CASE_INSENSITIVE));
                        return true;
                    } catch (Exception ignored) {
                        return false;
                    }
                }
            }
            if (line.startsWith("//") || line.contains("^") || line.contains("|")) {
                return false;
            }
            if (line.contains("*")) {
                String[] segments = parseWildcardPathSegments(line);
                if (segments != null) {
                    out.wildcardPathPatterns.add(segments);
                    return true;
                }
                return false;
            }
            // Preserve leading slash (and trailing slash when present) so substring matching
            // stays anchored to URL path boundaries (e.g. "/ads/", "/bannersource", "/ad.js").
            out.pathPatterns.add(line.toLowerCase(Locale.ROOT));
            return true;
        }

        // 5. Bare domain without slash or wildcard
        if (!line.startsWith("|") && !line.startsWith("#")
                && !line.contains("/") && !line.contains("*") && line.contains(".")) {
            String domain = line.trim().toLowerCase(Locale.ROOT);
            if (isValidBareDomain(domain) && !isPublicSuffixOrTld(domain)) {
                out.blockedDomains.add(domain);
                return true;
            }
        }

        return false;
    }

    private static boolean parseDomainAnchorRule(String sub,
                                                 Set<String> wholeDomainSet,
                                                 Map<String, List<String>> scopedPathMap) {
        if (sub == null || sub.isEmpty()) return false;
        int caret = sub.indexOf('^');
        int slash = sub.indexOf('/');
        int colon = sub.indexOf(':');
        int qmark = sub.indexOf('?');
        int hostEnd = sub.length();
        if (caret >= 0 && caret < hostEnd) hostEnd = caret;
        if (slash >= 0 && slash < hostEnd) hostEnd = slash;
        if (colon >= 0 && colon < hostEnd) hostEnd = colon;
        if (qmark >= 0 && qmark < hostEnd) hostEnd = qmark;

        String domain = sub.substring(0, hostEnd).trim().toLowerCase(Locale.ROOT);
        if (domain.isEmpty() || domain.contains("*") || isPublicSuffixOrTld(domain)) {
            return false;
        }

        String remainder = sub.substring(hostEnd).trim();
        // Strip port if specified (e.g. ":8080/ads.js" -> "/ads.js")
        if (remainder.startsWith(":")) {
            int nextSlash = remainder.indexOf('/');
            int nextCaret = remainder.indexOf('^');
            int cut = -1;
            if (nextSlash >= 0 && nextCaret >= 0) cut = Math.min(nextSlash, nextCaret);
            else if (nextSlash >= 0) cut = nextSlash;
            else if (nextCaret >= 0) cut = nextCaret;
            remainder = cut >= 0 ? remainder.substring(cut) : "";
        }

        // Pure whole-domain rule: "||adserver.com", "||adserver.com^", or "||adserver.com/"
        if (remainder.isEmpty() || "^".equals(remainder) || "/".equals(remainder) || "^/".equals(remainder)) {
            wholeDomainSet.add(domain);
            return true;
        }

        // Path-scoped rule (e.g. "||youtube.com/get_midroll_info" or "@@||bing.com/fd/ls/GLinkPing.aspx?"):
        // Never escalate to a whole-domain block/whitelist! Match path prefix under this domain hierarchy.
        if (remainder.startsWith("^")) {
            remainder = remainder.substring(1);
        }
        boolean hasTrailingCaret = false;
        while (remainder.endsWith("^")) {
            hasTrailingCaret = true;
            remainder = remainder.substring(0, remainder.length() - 1);
        }
        if (remainder.isEmpty() || remainder.contains("*") || remainder.contains("^")) {
            return false;
        }
        if (remainder.startsWith("?")) {
            remainder = "/" + remainder;
        } else if (!remainder.startsWith("/")) {
            return false;
        }
        if (hasTrailingCaret) {
            remainder = remainder + "^";
        }
        addScopedEntry(scopedPathMap, domain, remainder.toLowerCase(Locale.ROOT));
        return true;
    }

    private static boolean isValidBareDomain(String domain) {
        if (domain == null || domain.isEmpty() || domain.startsWith(".") || domain.endsWith(".")
                || domain.contains("..")) {
            return false;
        }
        for (int i = 0; i < domain.length(); i++) {
            char c = domain.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '.' || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    private static String normalizeHost(String host) {
        if (host == null) return "";
        String cur = host.toLowerCase(Locale.ROOT).trim();
        while (cur.endsWith(".")) {
            cur = cur.substring(0, cur.length() - 1).trim();
        }
        return cur;
    }

    static boolean matchesDomainHierarchy(String host, Set<String> domainSet) {
        if (host == null || domainSet == null || domainSet.isEmpty()) return false;
        return matchesDomainHierarchyNormalized(host.toLowerCase(Locale.ROOT), domainSet);
    }

    private static boolean matchesDomainHierarchyNormalized(String normalizedHost, Set<String> domainSet) {
        if (normalizedHost == null || normalizedHost.isEmpty() || domainSet == null || domainSet.isEmpty()) return false;
        String cur = normalizedHost;
        while (cur != null && !cur.isEmpty()) {
            if (isPublicSuffixOrTld(cur)) {
                break; // Guard against collateral blocking when climbing up to TLD or public suffixes
            }
            if (domainSet.contains(cur)) return true;
            int dot = cur.indexOf('.');
            if (dot < 0 || dot == cur.length() - 1) break;
            cur = cur.substring(dot + 1);
        }
        return false;
    }

    private static boolean isAbpSeparator(char c) {
        return !((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
            || c == '_' || c == '-' || c == '.' || c == '%');
    }

    private static boolean matchesScopedPrefix(String pathAndQueryLower, String pattern) {
        if (pattern.endsWith("^")) {
            int baseLen = pattern.length() - 1;
            if (pathAndQueryLower.length() >= baseLen
                    && pathAndQueryLower.regionMatches(0, pattern, 0, baseLen)) {
                return pathAndQueryLower.length() == baseLen
                    || isAbpSeparator(pathAndQueryLower.charAt(baseLen));
            }
            return false;
        }
        return pathAndQueryLower.startsWith(pattern);
    }

    private static boolean matchesDomainScopedPathLazy(
        Uri uri,
        String normalizedHost,
        String[] uriAndPathCache,
        Map<String, List<String>> scopedMap
    ) {
        if (normalizedHost == null || normalizedHost.isEmpty() || scopedMap == null || scopedMap.isEmpty()) {
            return false;
        }
        String cur = normalizedHost;
        while (cur != null && !cur.isEmpty()) {
            if (isPublicSuffixOrTld(cur)) break;
            List<String> prefixes = scopedMap.get(cur);
            if (prefixes != null) {
                if (uriAndPathCache[1] == null) {
                    if (uriAndPathCache[0] == null) {
                        uriAndPathCache[0] = uri.toString();
                    }
                    uriAndPathCache[1] = extractPathAndQueryLower(uriAndPathCache[0].toLowerCase(Locale.ROOT));
                }
                String pathAndQueryLower = uriAndPathCache[1];
                for (int i = 0; i < prefixes.size(); i++) {
                    if (matchesScopedPrefix(pathAndQueryLower, prefixes.get(i))) {
                        return true;
                    }
                }
            }
            int dot = cur.indexOf('.');
            if (dot < 0 || dot == cur.length() - 1) break;
            cur = cur.substring(dot + 1);
        }
        return false;
    }

    private static boolean equalsHostOrSubdomain(String host, String rootDomain) {
        return host.equals(rootDomain) || host.endsWith("." + rootDomain);
    }

    public boolean isWhitelisted(String host) {
        return isHostWhitelisted(host, mRules);
    }

    private static boolean looksLikeRegexPattern(String inner) {
        if (inner == null || inner.isEmpty()) return false;
        for (int i = 0; i < inner.length(); i++) {
            char ch = inner.charAt(i);
            if (ch == '\\' || ch == '(' || ch == '[' || ch == '^' || ch == '$'
                || ch == '+' || ch == '?' || ch == '|' || ch == '{') {
                return true;
            }
        }
        return false;
    }

    static boolean isSafeRegexPattern(String inner) {
        if (inner == null || inner.isEmpty() || inner.length() > 256) return false;
        final int maxParenDepth = 12;
        boolean[] groupHasQuantifier = new boolean[maxParenDepth + 1];
        int depth = 0;
        boolean inClass = false;
        // 0 = none, 1 = quantifier (*, +, {m,n}), 2 = optional/lazy '?'
        int quantState = 0;
        int len = inner.length();
        for (int i = 0; i < len; i++) {
            char c = inner.charAt(i);
            if (c == '\\') {
                if (i + 1 >= len) return false;
                char next = inner.charAt(i + 1);
                if (!inClass && next >= '1' && next <= '9') {
                    return false; // Reject backreferences
                }
                i++;
                quantState = 0;
                continue;
            }
            if (inClass) {
                if (c == ']') {
                    inClass = false;
                    quantState = 0;
                }
                continue;
            }
            if (c == '[') {
                inClass = true;
                quantState = 0;
                continue;
            }
            if (c == '(') {
                if (i + 1 < len && inner.charAt(i + 1) == '?') {
                    if (i + 2 < len) {
                        char q2 = inner.charAt(i + 2);
                        if (q2 == '=' || q2 == '!') {
                            return false; // Reject lookaheads
                        }
                        if (q2 == '<' && i + 3 < len) {
                            char q3 = inner.charAt(i + 3);
                            if (q3 == '=' || q3 == '!') {
                                return false; // Reject lookbehinds
                            }
                        }
                    }
                    i++; // Skip '?' group prefix (e.g. (?:...) or (?i)) so it is not parsed as postfix '?'
                }
                depth++;
                if (depth > maxParenDepth) return false;
                groupHasQuantifier[depth] = false;
                quantState = 0;
                continue;
            }
            if (c == ')') {
                if (depth == 0) return false;
                boolean innerQuantified = groupHasQuantifier[depth];
                depth--;
                if (innerQuantified) {
                    groupHasQuantifier[depth] = true;
                }
                if (i + 1 < len) {
                    char next = inner.charAt(i + 1);
                    if (innerQuantified && (next == '*' || next == '+' || next == '{')) {
                        return false; // Reject nested quantifiers such as (a+)+ or ([a-z]+)*
                    }
                }
                quantState = 0;
                continue;
            }
            if (c == '*' || c == '+') {
                if (quantState != 0) return false;
                groupHasQuantifier[depth] = true;
                quantState = 1;
                continue;
            }
            if (c == '{') {
                int close = inner.indexOf('}', i + 1);
                if (close > i + 1) {
                    boolean looksLikeBraceQuant = true;
                    for (int k = i + 1; k < close; k++) {
                        char kc = inner.charAt(k);
                        if (!((kc >= '0' && kc <= '9') || kc == ',')) {
                            looksLikeBraceQuant = false;
                            break;
                        }
                    }
                    if (looksLikeBraceQuant) {
                        if (quantState != 0) return false;
                        groupHasQuantifier[depth] = true;
                        quantState = 1;
                        i = close;
                        continue;
                    }
                }
                quantState = 0;
                continue;
            }
            if (c == '?') {
                if (quantState == 2) return false; // Reject stacked ?? / *??
                quantState = 2;
                continue;
            }
            quantState = 0;
        }
        return !inClass && depth == 0;
    }

    static String[] parseWildcardPathSegments(String rule) {
        if (rule == null || rule.length() > 256) return null;
        String lower = rule.toLowerCase(Locale.ROOT);
        List<String> parts = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= lower.length(); i++) {
            if (i == lower.length() || lower.charAt(i) == '*') {
                if (i > start) {
                    parts.add(lower.substring(start, i));
                }
                start = i + 1;
            }
        }
        if (parts.isEmpty()) return null;
        boolean hasMeaningfulChar = false;
        for (int i = 0; i < parts.size() && !hasMeaningfulChar; i++) {
            String part = parts.get(i);
            for (int j = 0; j < part.length(); j++) {
                if (part.charAt(j) != '/') {
                    hasMeaningfulChar = true;
                    break;
                }
            }
        }
        if (!hasMeaningfulChar) {
            return null; // Avoid degenerate wildcards such as /* or /*/ matching every path
        }
        return parts.toArray(new String[parts.size()]);
    }

    static boolean matchesWildcardSegments(String text, String[] segments) {
        if (text == null || segments == null || segments.length == 0) return false;
        int pos = 0;
        for (int i = 0; i < segments.length; i++) {
            int found = text.indexOf(segments[i], pos);
            if (found < 0) return false;
            pos = found + segments[i].length();
        }
        return true;
    }

    private static boolean isAsciiLowerTwoLetters(String s) {
        if (s == null || s.length() != 2) return false;
        char c0 = s.charAt(0);
        char c1 = s.charAt(1);
        return c0 >= 'a' && c0 <= 'z' && c1 >= 'a' && c1 <= 'z';
    }

    private static boolean isValidGoogleTldSuffix(String suffix) {
        if (suffix == null || suffix.isEmpty()) return false;
        if ("com".equals(suffix) || isAsciiLowerTwoLetters(suffix)) {
            return true;
        }
        if (suffix.startsWith("co.") || suffix.startsWith("com.")) {
            int dot = suffix.indexOf('.');
            return isAsciiLowerTwoLetters(suffix.substring(dot + 1));
        }
        return false;
    }

    private static boolean isGoogleAccountHost(String host, String servicePrefix) {
        // Matches "<servicePrefix>.<validGoogleTld>" or "<sub...>.<servicePrefix>.<validGoogleTld>"
        String fullPrefix = servicePrefix + ".";
        int idx = -1;
        if (host.startsWith(fullPrefix)) {
            idx = 0;
        } else {
            int subIdx = host.indexOf("." + fullPrefix);
            if (subIdx > 0) {
                idx = subIdx + 1;
            }
        }
        if (idx < 0) return false;
        String suffix = host.substring(idx + fullPrefix.length());
        return isValidGoogleTldSuffix(suffix);
    }

    static boolean isHostWhitelisted(String host, RuleSet rules) {
        if (host == null) return false;
        return isHostWhitelistedNormalized(normalizeHost(host), rules);
    }

    private static boolean isHostWhitelistedNormalized(String cur, RuleSet rules) {
        if (cur == null || cur.isEmpty()) return false;
        if (equalsHostOrSubdomain(cur, "apis.google.com")
            || equalsHostOrSubdomain(cur, "gstatic.com")
            || equalsHostOrSubdomain(cur, "googleusercontent.com")
            || isGoogleAccountHost(cur, "accounts.google")
            || isGoogleAccountHost(cur, "myaccount.google")) {
            return true;
        }
        return rules != null && matchesDomainHierarchyNormalized(cur, rules.whiteListDomains);
    }

    public boolean isBlocked(Uri uri) {
        if (!mEnabled || uri == null) return false;
        return isUriBlocked(uri, mRules);
    }

    static boolean isUriBlocked(Uri uri, RuleSet rules) {
        if (uri == null || rules == null) return false;
        String rawHost = uri.getHost();
        if (rawHost == null) return false;
        String host = normalizeHost(rawHost);
        if (host.isEmpty()) return false;

        if (isHostWhitelistedNormalized(host, rules)) {
            return false;
        }

        // [0] = uri.toString(), [1] = pathAndQueryLower (allocated lazily only if needed)
        String[] uriAndPath = new String[2];

        // 1. Scoped path exception (e.g. @@||bing.com/fd/ls/GLinkPing.aspx?)
        if (matchesDomainScopedPathLazy(uri, host, uriAndPath, rules.domainWhiteListPaths)) {
            return false;
        }

        // 2. Whole-domain block hierarchy: e.g. pos.baidu.com -> baidu.com
        if (matchesDomainHierarchyNormalized(host, rules.blockedDomains)) {
            return true;
        }

        // 3. Domain-scoped path block: e.g. ||youtube.com/get_midroll_info
        if (matchesDomainScopedPathLazy(uri, host, uriAndPath, rules.domainBlockedPaths)) {
            return true;
        }

        // 4. Global URL path patterns, linear wildcard path rules & ABP regex patterns
        List<String> patterns = rules.pathPatterns;
        List<String[]> wildcards = rules.wildcardPathPatterns;
        if (!patterns.isEmpty() || !wildcards.isEmpty()) {
            if (uriAndPath[1] == null) {
                if (uriAndPath[0] == null) {
                    uriAndPath[0] = uri.toString();
                }
                uriAndPath[1] = extractPathAndQueryLower(uriAndPath[0].toLowerCase(Locale.ROOT));
            }
            String pathAndQuery = uriAndPath[1];
            for (int i = 0; i < patterns.size(); i++) {
                if (pathAndQuery.contains(patterns.get(i))) {
                    return true;
                }
            }
            for (int i = 0; i < wildcards.size(); i++) {
                if (matchesWildcardSegments(pathAndQuery, wildcards.get(i))) {
                    return true;
                }
            }
        }
        List<java.util.regex.Pattern> regexes = rules.regexPatterns;
        if (!regexes.isEmpty()) {
            if (uriAndPath[0] == null) {
                uriAndPath[0] = uri.toString();
            }
            String uriStr = uriAndPath[0];
            for (int i = 0; i < regexes.size(); i++) {
                if (regexes.get(i).matcher(uriStr).find()) {
                    return true;
                }
            }
        }

        return false;
    }

    private static String extractPathAndQueryLower(String lowerUrl) {
        if (lowerUrl == null) return "/";
        int schemeIdx = lowerUrl.indexOf("://");
        int start = schemeIdx >= 0 ? schemeIdx + 3 : 0;
        int slash = lowerUrl.indexOf('/', start);
        int qmark = lowerUrl.indexOf('?', start);
        int hash = lowerUrl.indexOf('#', start);
        if (hash >= 0) {
            if (slash > hash) slash = -1;
            if (qmark > hash) qmark = -1;
        }
        if (slash >= 0 && (qmark < 0 || slash < qmark)) {
            return lowerUrl.substring(slash);
        }
        if (qmark >= 0) {
            return "/" + lowerUrl.substring(qmark);
        }
        return "/";
    }

    public WebResourceResponse shouldIntercept(Uri uri) {
        if (recordBlockedUri(uri)) {
            return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
        }
        return null;
    }

    boolean recordBlockedUri(Uri uri) {
        if (!isBlocked(uri)) return false;
        int count = mBlockedCount.incrementAndGet();
        final BrowserDataStore store = mDataStore;
        if (store != null && (count % 5 == 0 || count == 1)) {
            schedulePersistBlockedCount(store, count);
        }
        Log.d(TAG, "[AdBlock Intercepted #" + count + "] " + uri);
        return true;
    }

    /**
     * Flushes any un-persisted blocked-request remainder (<5) to {@link BrowserDataStore}
     * monotonically so counts are never lost on pause/exit or overwritten out of order.
     */
    public void flushBlockedCount() {
        BrowserDataStore store = mDataStore;
        if (store != null) {
            persistBlockedCountMonotonic(store, mBlockedCount.get());
        }
    }

    private void schedulePersistBlockedCount(final BrowserDataStore store, final int observedCount) {
        AcidAsync.runSerialized(new Runnable() {
            @Override
            public void run() {
                persistBlockedCountMonotonic(store, observedCount);
            }
        });
    }

    private void persistBlockedCountMonotonic(BrowserDataStore store, int observedCount) {
        if (store == null) return;
        synchronized (mBlockedPersistLock) {
            int target = Math.max(mBlockedCount.get(), observedCount);
            if (target > mPersistedBlockedCount) {
                mPersistedBlockedCount = target;
                store.setAdBlockBlockedCount(target);
            }
        }
    }

    private static final String HIDING_DECL =
        " { display: none !important; height: 0 !important; visibility: hidden !important; pointer-events: none !important; }\n";
    private static final int CSS_BATCH_SIZE = 200;

    private static void appendBatchedSelectors(StringBuilder css, java.util.Collection<String> selectors) {
        if (selectors == null || selectors.isEmpty()) return;
        int count = 0;
        for (String sel : selectors) {
            if (!isSafeCssSelector(sel)) continue;
            if (count > 0) {
                css.append(", ");
            }
            css.append(sel);
            count++;
            if (count >= CSS_BATCH_SIZE) {
                css.append(HIDING_DECL);
                count = 0;
            }
        }
        if (count > 0) {
            css.append(HIDING_DECL);
        }
    }

    private static String getOrBuildGlobalCss(RuleSet rules) {
        if (rules == null || rules.globalElementHiding.isEmpty()) {
            return "";
        }
        String cached = rules.cachedGlobalCss;
        if (cached != null) {
            return cached;
        }
        java.util.LinkedHashSet<String> dedup = new java.util.LinkedHashSet<String>(rules.globalElementHiding.size());
        for (int i = 0; i < rules.globalElementHiding.size(); i++) {
            String sel = rules.globalElementHiding.get(i);
            if (isSafeCssSelector(sel)) {
                dedup.add(sel);
            }
        }
        StringBuilder sb = new StringBuilder(dedup.size() * 24);
        appendBatchedSelectors(sb, dedup);
        String built = sb.toString();
        rules.cachedGlobalCss = built;
        return built;
    }

    static String buildIsolatedElementHidingCss(RuleSet rules, String host) {
        StringBuilder css = new StringBuilder();
        if (rules != null) {
            String globalCss = getOrBuildGlobalCss(rules);
            if (!globalCss.isEmpty()) {
                css.append(globalCss);
            }
            java.util.LinkedHashSet<String> scoped = new java.util.LinkedHashSet<String>();
            if (host != null) {
                String cur = host.toLowerCase(Locale.ROOT);
                while (cur != null && !cur.isEmpty()) {
                    if (isPublicSuffixOrTld(cur)) break;
                    List<String> list = rules.domainElementHiding.get(cur);
                    if (list != null) {
                        for (int i = 0; i < list.size(); i++) {
                            String sel = list.get(i);
                            if (isSafeCssSelector(sel)) {
                                scoped.add(sel);
                            }
                        }
                    }
                    int dot = cur.indexOf('.');
                    if (dot < 0 || dot == cur.length() - 1) break;
                    cur = cur.substring(dot + 1);
                }
            }
            List<CssHidingRule> negated = rules.negatedElementHiding;
            if (negated != null && !negated.isEmpty()) {
                for (int i = 0; i < negated.size(); i++) {
                    CssHidingRule rule = negated.get(i);
                    if (rule == null || !isSafeCssSelector(rule.selector)) continue;
                    boolean included = rule.includedDomains.isEmpty()
                        || (host != null && matchesDomainHierarchy(host, rule.includedDomains));
                    if (!included) continue;
                    if (host != null && matchesDomainHierarchy(host, rule.excludedDomains)) {
                        continue;
                    }
                    scoped.add(rule.selector);
                }
            }
            appendBatchedSelectors(css, scoped);
        }
        // General fallback mobile cleanup selectors
        css.append(".ads, .ad-banner, .advertisement, [id^='ad_'], [id^='ad-'], [class*='app-open']").append(HIDING_DECL);
        return css.toString();
    }

    public void injectElementHidingCss(WebView view, String pageUrl) {
        if (!mEnabled || view == null || pageUrl == null) return;
        if (pageUrl.startsWith("file://") || pageUrl.startsWith("about:")) return;
        Uri uri = Uri.parse(pageUrl);
        String host = uri.getHost();
        if (host != null) host = host.toLowerCase(Locale.ROOT);
        if (host != null && isWhitelisted(host)) return;

        String cssRules = buildIsolatedElementHidingCss(mRules, host);
        String quotedCss = JSONObject.quote(cssRules);
        String js = "(function() {" +
            "var root = document.head || document.documentElement;" +
            "if (!root) return;" +
            "var s = document.getElementById('__acid_adblock_css__');" +
            "if (!s) {" +
            "  s = document.createElement('style');" +
            "  s.id = '__acid_adblock_css__';" +
            "  s.type = 'text/css';" +
            "  s.textContent = " + quotedCss + ";" +
            "  root.appendChild(s);" +
            "} else {" +
            "  s.textContent = " + quotedCss + ";" +
            "}" +
            "})();";
        view.evaluateJavascript(js, null);
    }

    public String getCachedCustomRulesText() {
        return mCachedCustomRulesText;
    }

    public String getCustomRulesText() {
        File customFile = mCustomRulesFile;
        if (customFile == null) return "";
        String text;
        synchronized (mFilesLock) {
            text = AcidIo.readFileUtf8OrEmpty(customFile, AcidHttp.DEFAULT_MAX_BYTES);
        }
        mCachedCustomRulesText = text;
        return text;
    }

    public AcidAsync.Handle loadCustomRulesTextAsync(final AcidAsync.Callback<String> callback) {
        return AcidAsync.run(new AcidAsync.Task<String>() {
            @Override
            public String execute() {
                return getCustomRulesText();
            }
        }, callback);
    }

    public boolean saveCustomRulesText(String text) {
        File customFile = mCustomRulesFile;
        if (customFile == null) return false;
        String safeText = text != null ? text : "";
        synchronized (mFilesLock) {
            if (!AcidIo.writeFileUtf8Safe(customFile, safeText)) {
                return false;
            }
        }
        mCachedCustomRulesText = safeText;
        loadAllRulesSync();
        return true;
    }

    public void saveCustomRulesTextAsync(final String text, final AdBlockCallback callback) {
        AcidAsync.run(new AcidAsync.Task<Boolean>() {
            @Override
            public Boolean execute() {
                return Boolean.valueOf(saveCustomRulesText(text));
            }
        }, new AcidAsync.Callback<Boolean>() {
            @Override
            public void onSuccess(Boolean ok) {
                if (callback != null) {
                    if (Boolean.TRUE.equals(ok)) {
                        callback.onSuccess(mBuiltinCount + mSubCount + mCustomCount);
                    } else {
                        callback.onError("保存失败");
                    }
                }
            }

            @Override
            public void onError(Exception e) {
                if (callback != null) {
                    callback.onError(e != null && e.getMessage() != null ? e.getMessage() : "保存失败");
                }
            }
        });
    }

    public void reloadCustomRules() {
        loadAllRulesAsync(null);
    }

    public void downloadSubscription(final String urlStr, final AdBlockCallback callback) {
        setSubscriptionUrl(urlStr);
        final File targetSubFile = mSubscriptionFile;
        AcidAsync.run(new AcidAsync.Task<Integer>() {
            @Override
            public Integer execute() throws Exception {
                if (targetSubFile == null) {
                    throw new java.io.IOException("Subscription file unavailable");
                }
                File parent = targetSubFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                File tmp = new File(
                    parent,
                    targetSubFile.getName() + ".tmp_" + java.util.UUID.randomUUID().toString()
                );
                try {
                    AcidHttp.downloadToFile(urlStr, tmp, 15000, 20000, AcidHttp.DEFAULT_MAX_BYTES);
                    File dest = mSubscriptionFile != null ? mSubscriptionFile : targetSubFile;
                    File destParent = dest.getParentFile();
                    if (destParent != null && !destParent.exists()) {
                        destParent.mkdirs();
                    }
                    synchronized (mFilesLock) {
                        AcidIo.replaceFileSafely(tmp, dest);
                    }
                } finally {
                    if (tmp.exists()) {
                        try { tmp.delete(); } catch (Exception ignored) {}
                    }
                }
                loadAllRulesSync();
                return Integer.valueOf(mBuiltinCount + mSubCount + mCustomCount);
            }
        }, new AcidAsync.Callback<Integer>() {
            @Override
            public void onSuccess(Integer total) {
                if (callback != null) callback.onSuccess(total.intValue());
            }

            @Override
            public void onError(Exception e) {
                if (callback != null) callback.onError("下载失败: " + e.getMessage());
            }
        });
    }
}
