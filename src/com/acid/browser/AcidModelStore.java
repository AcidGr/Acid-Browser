package com.acid.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Model & Provider Catalog Store for Acid Browser.
 *
 * <p>Sole owner of:
 * <ul>
 *   <li>Built-in OpenAI-compatible provider templates (metadata & default Base URLs only; no hardcoded preset models)</li>
 *   <li>Persisted user-configured providers, active model selection, and reasoning effort</li>
 * </ul>
 *
 * <p>Remote {@code /models} discovery lives in {@link ModelDiscoveryClient}.
 */
public class AcidModelStore {

    private static final String TAG = "AcidModelStore";

    private static final String PREF_MODELS = "acid_models_store_v2";
    private static final String KEY_PROVIDERS_JSON = "configured_providers_json";
    private static final String KEY_SELECTED_PROVIDER = "selected_provider_id";
    private static final String KEY_SELECTED_MODEL = "selected_model_id";
    private static final String KEY_SELECTED_EFFORT = "selected_reasoning_effort";

    // Legacy preference keys from AcidAgentLoop v1 for seamless migration
    private static final String LEGACY_PREF_AGENT = "acid_agent_config";
    private static final String LEGACY_KEY_BASE_URL = "base_url";
    private static final String LEGACY_KEY_API_KEY = "api_key";
    private static final String LEGACY_KEY_MODEL = "model_name";

    // Reasoning Effort levels (aligned with DSH dsh-llm-pi-ai & dsh-client-ui-model-selection)
    public static final String EFFORT_DEFAULT = "default";
    public static final String EFFORT_OFF = "off";
    public static final String EFFORT_LOW = "low";
    public static final String EFFORT_MEDIUM = "medium";
    public static final String EFFORT_HIGH = "high";
    public static final String EFFORT_MAX = "max";

    public static final String[] EFFORT_IDS = new String[]{
        EFFORT_DEFAULT, EFFORT_OFF, EFFORT_LOW, EFFORT_MEDIUM, EFFORT_HIGH, EFFORT_MAX
    };

    public static String getEffortDisplayName(String effortId) {
        if (EFFORT_OFF.equals(effortId)) return "关闭";
        if (EFFORT_LOW.equals(effortId)) return "低";
        if (EFFORT_MEDIUM.equals(effortId)) return "中";
        if (EFFORT_HIGH.equals(effortId)) return "高";
        if (EFFORT_MAX.equals(effortId)) return "极高";
        return "默认";
    }

    public static String getEffortShortLabel(String effortId) {
        if (EFFORT_OFF.equals(effortId)) return "关闭思考";
        if (EFFORT_LOW.equals(effortId)) return "思考:低";
        if (EFFORT_MEDIUM.equals(effortId)) return "思考:中";
        if (EFFORT_HIGH.equals(effortId)) return "思考:高";
        if (EFFORT_MAX.equals(effortId)) return "思考:极高";
        return "思考:默认";
    }

    /**
     * Single model descriptor inside a provider.
     */
    public static class ModelEntry {
        public String id;
        public String name;

        public ModelEntry(String id, String name) {
            this.id = id != null ? id.trim() : "";
            this.name = (name != null && !name.trim().isEmpty()) ? name.trim() : this.id;
        }

        public ModelEntry copy() {
            return new ModelEntry(id, name);
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
            } catch (Exception e) {
                Log.w(TAG, "Failed to encode model entry " + id, e);
            }
            return o;
        }

        public static ModelEntry fromJson(JSONObject o) {
            String id = o.optString("id", "").trim();
            String name = o.optString("name", id).trim();
            return new ModelEntry(id, name);
        }
    }

    /**
     * Built-in provider template (name, alphabetical sort key, default endpoint URL, key hint).
     */
    public static class CatalogProviderPreset {
        public final String id;
        public final String displayName;
        public final String sortKey;
        public final String defaultBaseUrl;
        public final String envKeyHint;

        public CatalogProviderPreset(
            String id,
            String displayName,
            String sortKey,
            String defaultBaseUrl,
            String envKeyHint
        ) {
            this.id = id;
            this.displayName = displayName;
            this.sortKey = sortKey;
            this.defaultBaseUrl = defaultBaseUrl;
            this.envKeyHint = envKeyHint;
        }
    }

    /**
     * A user-loaded/configured provider instance stored on device.
     */
    public static class ConfiguredProvider {
        public String id;
        public String displayName;
        public boolean isCustom;
        public String baseUrl;
        public String apiKey;
        String preservedEncryptedKey = "";
        public final List<ModelEntry> models = new ArrayList<ModelEntry>();

        public ConfiguredProvider(String id, String displayName, boolean isCustom, String baseUrl, String apiKey) {
            this.id = id != null ? id.trim() : "";
            this.displayName = (displayName != null && !displayName.trim().isEmpty()) ? displayName.trim() : this.id;
            this.isCustom = isCustom;
            this.baseUrl = baseUrl != null ? baseUrl.trim() : "";
            this.apiKey = apiKey != null ? apiKey.trim() : "";
        }

        public boolean hasApiKey() {
            if (!TextUtils.isEmpty(apiKey)) return true;
            return AcidAgentLoop.isLoopbackBaseUrl(baseUrl);
        }

        public ModelEntry findModel(String modelId) {
            if (modelId == null) return null;
            for (ModelEntry m : models) {
                if (modelId.equals(m.id)) return m;
            }
            return null;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("displayName", displayName);
                o.put("isCustom", isCustom);
                o.put("baseUrl", baseUrl);
                String encodedKey;
                if (!TextUtils.isEmpty(apiKey)) {
                    encodedKey = AcidSecretCipher.encrypt(apiKey);
                } else if (!TextUtils.isEmpty(preservedEncryptedKey)) {
                    encodedKey = preservedEncryptedKey;
                } else {
                    encodedKey = "";
                }
                o.put("apiKey", encodedKey);
                JSONArray arr = new JSONArray();
                for (ModelEntry m : models) {
                    arr.put(m.toJson());
                }
                o.put("models", arr);
            } catch (Exception e) {
                Log.w(TAG, "Failed to encode provider " + id, e);
            }
            return o;
        }

        public static ConfiguredProvider fromJson(JSONObject o) {
            String rawApiKey = o.optString("apiKey", "");
            String decryptedApiKey = AcidSecretCipher.decrypt(rawApiKey);
            ConfiguredProvider p = new ConfiguredProvider(
                o.optString("id", ""),
                o.optString("displayName", ""),
                o.optBoolean("isCustom", false),
                o.optString("baseUrl", ""),
                decryptedApiKey
            );
            if (AcidSecretCipher.isEncrypted(rawApiKey) && decryptedApiKey.isEmpty()) {
                p.preservedEncryptedKey = rawApiKey;
            }
            JSONArray arr = o.optJSONArray("models");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject mo = arr.optJSONObject(i);
                    if (mo != null) {
                        ModelEntry me = ModelEntry.fromJson(mo);
                        if (!me.id.isEmpty()) {
                            p.models.add(me);
                        }
                    }
                }
            }
            return p;
        }
    }

    private final Context mContext;
    private final SharedPreferences mTestPrefs;
    private final List<ConfiguredProvider> mProviders = new ArrayList<ConfiguredProvider>();
    private String mSelectedProviderId = "";
    private String mSelectedModelId = "";
    private String mSelectedEffort = EFFORT_DEFAULT;
    /**
     * Set when the persisted provider blob could not be decoded. Writes are refused while
     * this is true so a parse failure cannot overwrite recoverable API keys with empty data.
     */
    private boolean mStorageCorrupted = false;

    public AcidModelStore(Context context) {
        mContext = context;
        mTestPrefs = null;
        loadFromPrefs();
    }

    AcidModelStore(SharedPreferences testPrefs) {
        mContext = null;
        mTestPrefs = testPrefs;
        loadFromPrefs();
    }

    private SharedPreferences openModelPrefs() {
        return mTestPrefs != null
            ? mTestPrefs
            : mContext.getSharedPreferences(PREF_MODELS, Context.MODE_PRIVATE);
    }

    private static final List<CatalogProviderPreset> BUILTIN_PRESETS;

    static {
        List<CatalogProviderPreset> list = new ArrayList<CatalogProviderPreset>();

        list.add(new CatalogProviderPreset(
            "qwen-cn", "阿里云百炼", "aliyun",
            "https://dashscope.aliyuncs.com/compatible-mode/v1", "DASHSCOPE_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "deepseek", "DeepSeek", "deepseek",
            "https://api.deepseek.com/v1", "DEEPSEEK_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "gemini", "Gemini", "gemini",
            "https://generativelanguage.googleapis.com/v1beta/openai", "GEMINI_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "siliconflow", "硅基流动", "guijiliudong",
            "https://api.siliconflow.cn/v1", "SILICONFLOW_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "volcengine-ark", "火山方舟", "huoshanfangzhou",
            "https://ark.cn-beijing.volces.com/api/v3", "ARK_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "moonshotai-cn", "Kimi", "kimi",
            "https://api.moonshot.cn/v1", "MOONSHOT_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "minimax-cn", "MiniMax", "minimax",
            "https://api.minimaxi.com/v1", "MINIMAX_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "ollama", "Ollama", "ollama",
            "http://127.0.0.1:11434/v1", "本地部署无需 API Key"
        ));
        list.add(new CatalogProviderPreset(
            "openai", "OpenAI", "openai",
            "https://api.openai.com/v1", "OPENAI_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "openrouter", "OpenRouter", "openrouter",
            "https://openrouter.ai/api/v1", "OPENROUTER_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "xai", "xAI", "xai",
            "https://api.x.ai/v1", "XAI_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "xiaomi", "小米 MiMo", "xiaomi",
            "https://api.xiaomimimo.com/v1", "XIAOMI_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "zhipu-glm", "智谱 GLM", "zhipuglm",
            "https://open.bigmodel.cn/api/paas/v4", "ZHIPU_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "zhipu-glm-coding", "智谱 GLM Coding Plan", "zhipuglmcoding",
            "https://open.bigmodel.cn/api/coding/paas/v4", "ZHIPU_API_KEY"
        ));
        list.add(new CatalogProviderPreset(
            "aiapi-network", "AI API (aiapi.network)", "aiapi",
            "https://api.aiapi.network/v1", "AIAPI_API_KEY"
        ));

        Collections.sort(list, new Comparator<CatalogProviderPreset>() {
            @Override
            public int compare(CatalogProviderPreset a, CatalogProviderPreset b) {
                return a.sortKey.compareToIgnoreCase(b.sortKey);
            }
        });
        BUILTIN_PRESETS = Collections.unmodifiableList(list);
    }

    /**
     * Built-in OpenAI-compatible provider templates sorted alphabetically by {@code sortKey}.
     * Models are intentionally NOT hardcoded; users fetch them live or add manually.
     */
    public static List<CatalogProviderPreset> getBuiltinCatalogPresets() {
        return BUILTIN_PRESETS;
    }

    public static CatalogProviderPreset findBuiltinPreset(String id) {
        if (id == null) return null;
        for (CatalogProviderPreset p : getBuiltinCatalogPresets()) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    // =========================================================================
    // Persistence & Legacy v1 Migration
    // =========================================================================

    private synchronized void loadFromPrefs() {
        SharedPreferences sp = openModelPrefs();
        String raw = sp.getString(KEY_PROVIDERS_JSON, null);
        mProviders.clear();

        if (raw == null) {
            migrateLegacyV1IfPresent();
            ensureValidSelection();
            return;
        }

        boolean needsKeyEncryptionMigration = false;
        if (!raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) {
                        Log.w(TAG, "provider[" + i + "] is not a JSON object; skipped");
                        continue;
                    }
                    String rawKey = o.optString("apiKey", "");
                    if (!needsKeyEncryptionMigration && AcidSecretCipher.needsMigration(rawKey)) {
                        needsKeyEncryptionMigration = true;
                    }
                    ConfiguredProvider cp = ConfiguredProvider.fromJson(o);
                    if (cp.id.isEmpty()) {
                        Log.w(TAG, "provider[" + i + "] has no id; skipped");
                        continue;
                    }
                    mProviders.add(cp);
                }
            } catch (Exception e) {
                // A corrupt provider blob must not be overwritten on subsequent saves.
                Log.e(TAG, "Provider config is unreadable; keeping stored data untouched", e);
                mStorageCorrupted = true;
                return;
            }
        }

        mSelectedProviderId = sp.getString(KEY_SELECTED_PROVIDER, "");
        mSelectedModelId = sp.getString(KEY_SELECTED_MODEL, "");
        mSelectedEffort = sp.getString(KEY_SELECTED_EFFORT, EFFORT_DEFAULT);
        ensureValidSelection();
        if (needsKeyEncryptionMigration && AcidSecretCipher.isAvailable()) {
            saveToPrefs();
        }
    }

    private void migrateLegacyV1IfPresent() {
        if (mContext == null) return;
        SharedPreferences legacy = mContext.getSharedPreferences(LEGACY_PREF_AGENT, Context.MODE_PRIVATE);
        String legacyUrl = legacy.getString(LEGACY_KEY_BASE_URL, "");
        String legacyKey = legacy.getString(LEGACY_KEY_API_KEY, "");
        String legacyModel = legacy.getString(LEGACY_KEY_MODEL, "");

        boolean hasAny = !TextUtils.isEmpty(legacyUrl)
            || !TextUtils.isEmpty(legacyKey)
            || !TextUtils.isEmpty(legacyModel);
        if (!hasAny) {
            return;
        }

        String trimmedUrl = legacyUrl != null ? legacyUrl.trim() : "";
        String trimmedKey = legacyKey != null ? legacyKey.trim() : "";
        String trimmedModel = legacyModel != null ? legacyModel.trim() : "";
        boolean isLegacyDeepSeek = trimmedUrl.contains("deepseek.com");

        ConfiguredProvider migrated = new ConfiguredProvider(
            isLegacyDeepSeek ? "deepseek" : "custom-migrated",
            isLegacyDeepSeek ? "DeepSeek" : "已迁移自定义接口",
            !isLegacyDeepSeek,
            trimmedUrl,
            trimmedKey
        );
        if (!trimmedModel.isEmpty()) {
            migrated.models.add(new ModelEntry(trimmedModel, trimmedModel));
        }
        mProviders.add(migrated);
        mSelectedProviderId = migrated.id;
        mSelectedModelId = trimmedModel;
        mSelectedEffort = EFFORT_DEFAULT;
        ensureValidSelection();
        saveToPrefs();
        legacy.edit().clear().apply();
    }

    private void ensureValidSelection() {
        if (TextUtils.isEmpty(mSelectedEffort)) {
            mSelectedEffort = EFFORT_DEFAULT;
        }
        if (mProviders.isEmpty()) {
            mSelectedProviderId = "";
            mSelectedModelId = "";
            return;
        }
        ConfiguredProvider p = getProvider(mSelectedProviderId);
        if (p == null || p.models.isEmpty()) {
            ConfiguredProvider fallback = null;
            for (ConfiguredProvider candidate : mProviders) {
                if (!candidate.models.isEmpty()) {
                    fallback = candidate;
                    break;
                }
            }
            if (fallback == null) {
                mSelectedProviderId = "";
                mSelectedModelId = "";
                return;
            }
            p = fallback;
            mSelectedProviderId = fallback.id;
        }
        if (p.findModel(mSelectedModelId) == null) {
            mSelectedModelId = p.models.get(0).id;
        }
    }

    public synchronized void saveToPrefs() {
        if (mStorageCorrupted) {
            // Refuse to write: the in-memory list is empty because parsing failed, not because
            // the user has no providers. Persisting it would destroy the recoverable original.
            Log.e(TAG, "Refusing to save provider config while stored data is unreadable");
            return;
        }
        JSONArray arr = new JSONArray();
        for (ConfiguredProvider p : mProviders) {
            arr.put(p.toJson());
        }
        openModelPrefs()
            .edit()
            .putString(KEY_PROVIDERS_JSON, arr.toString())
            .putString(KEY_SELECTED_PROVIDER, mSelectedProviderId)
            .putString(KEY_SELECTED_MODEL, mSelectedModelId)
            .putString(KEY_SELECTED_EFFORT, mSelectedEffort)
            .apply();
    }

    // =========================================================================
    // Public Query & Mutation API
    // =========================================================================

    public synchronized List<ConfiguredProvider> getProviders() {
        return new ArrayList<ConfiguredProvider>(mProviders);
    }

    public synchronized ConfiguredProvider getProvider(String providerId) {
        if (providerId == null) return null;
        for (ConfiguredProvider p : mProviders) {
            if (providerId.equals(p.id)) return p;
        }
        return null;
    }

    public synchronized int getTotalLoadedModelsCount() {
        int count = 0;
        for (ConfiguredProvider p : mProviders) {
            count += p.models.size();
        }
        return count;
    }

    public synchronized ConfiguredProvider getActiveProvider() {
        ensureValidSelection();
        return getProvider(mSelectedProviderId);
    }

    public synchronized ModelEntry getActiveModel() {
        ConfiguredProvider p = getActiveProvider();
        if (p == null || p.models.isEmpty()) return null;
        ModelEntry m = p.findModel(mSelectedModelId);
        if (m == null) {
            m = p.models.get(0);
        }
        return m;
    }

    /**
     * Immutable snapshot of the active provider, model, and reasoning effort captured under one lock.
     */
    public static final class ActiveModelSnapshot {
        public final String providerId;
        public final String providerDisplayName;
        public final String baseUrl;
        public final String apiKey;
        public final String modelId;
        public final String modelName;
        public final String reasoningEffort;

        public ActiveModelSnapshot(
            String providerId,
            String providerDisplayName,
            String baseUrl,
            String apiKey,
            String modelId,
            String modelName,
            String reasoningEffort
        ) {
            this.providerId = providerId != null ? providerId : "";
            this.providerDisplayName = providerDisplayName != null ? providerDisplayName : "";
            this.baseUrl = baseUrl != null ? baseUrl : "";
            this.apiKey = apiKey != null ? apiKey : "";
            this.modelId = modelId != null ? modelId : "";
            this.modelName = modelName != null ? modelName : "";
            this.reasoningEffort = (reasoningEffort != null && !reasoningEffort.isEmpty())
                ? reasoningEffort
                : EFFORT_DEFAULT;
        }
    }

    public synchronized String getSelectedReasoningEffort() {
        return mSelectedEffort != null ? mSelectedEffort : EFFORT_DEFAULT;
    }

    /**
     * Atomically resolves the active provider, active model, and reasoning effort under one lock.
     * Returns {@code null} if no provider or model is currently available.
     */
    public synchronized ActiveModelSnapshot captureActiveModelSnapshot() {
        ConfiguredProvider p = getActiveProvider();
        if (p == null || p.models.isEmpty()) return null;
        ModelEntry m = p.findModel(mSelectedModelId);
        if (m == null) {
            m = p.models.get(0);
        }
        if (m == null) return null;
        String effort = (mSelectedEffort != null && !mSelectedEffort.isEmpty())
            ? mSelectedEffort
            : EFFORT_DEFAULT;
        return new ActiveModelSnapshot(
            p.id,
            p.displayName,
            p.baseUrl,
            p.apiKey,
            m.id,
            m.name,
            effort
        );
    }

    private void saveSelectionToPrefsLocked() {
        if (mStorageCorrupted) {
            Log.e(TAG, "Refusing to save model selection while stored data is unreadable");
            return;
        }
        openModelPrefs()
            .edit()
            .putString(KEY_SELECTED_PROVIDER, mSelectedProviderId)
            .putString(KEY_SELECTED_MODEL, mSelectedModelId)
            .putString(KEY_SELECTED_EFFORT, mSelectedEffort)
            .apply();
    }

    public synchronized void selectModel(String providerId, String modelId, String reasoningEffort) {
        ConfiguredProvider p = getProvider(providerId);
        if (p != null && p.findModel(modelId) != null) {
            mSelectedProviderId = providerId;
            mSelectedModelId = modelId;
            if (reasoningEffort != null && !reasoningEffort.isEmpty()) {
                mSelectedEffort = reasoningEffort;
            }
            saveSelectionToPrefsLocked();
        }
    }

    public synchronized void setReasoningEffort(String reasoningEffort) {
        if (reasoningEffort != null && !reasoningEffort.isEmpty()) {
            mSelectedEffort = reasoningEffort;
            saveSelectionToPrefsLocked();
        }
    }

    public synchronized void upsertProvider(ConfiguredProvider provider) {
        if (provider == null || TextUtils.isEmpty(provider.id)) return;
        int idx = -1;
        for (int i = 0; i < mProviders.size(); i++) {
            if (mProviders.get(i).id.equals(provider.id)) {
                idx = i;
                break;
            }
        }
        if (idx >= 0) {
            ConfiguredProvider existing = mProviders.get(idx);
            if (!TextUtils.isEmpty(provider.apiKey)) {
                provider.preservedEncryptedKey = "";
            } else if (TextUtils.isEmpty(provider.preservedEncryptedKey)
                    && TextUtils.isEmpty(existing.apiKey)
                    && !TextUtils.isEmpty(existing.preservedEncryptedKey)) {
                provider.preservedEncryptedKey = existing.preservedEncryptedKey;
            }
            mProviders.set(idx, provider);
        } else {
            mProviders.add(provider);
        }
        ensureValidSelection();
        saveToPrefs();
    }

    public synchronized void deleteProvider(String providerId) {
        if (providerId == null) return;
        for (int i = mProviders.size() - 1; i >= 0; i--) {
            if (providerId.equals(mProviders.get(i).id)) {
                mProviders.remove(i);
            }
        }
        ensureValidSelection();
        saveToPrefs();
    }

    /**
     * Formatted string for Agent Card subtitle & Selector header:
     * Shows "供应商 + 模型名称" + optional "思考深度"
     */
    public synchronized String getStatusDisplayText() {
        ConfiguredProvider p = getActiveProvider();
        ModelEntry m = getActiveModel();
        if (p == null || m == null) {
            return "未装载模型 · 请在功能-模型配置中添加";
        }
        String base = p.displayName + " / " + m.name;
        if (!EFFORT_DEFAULT.equals(mSelectedEffort)) {
            return base + " · " + getEffortShortLabel(mSelectedEffort);
        }
        return base;
    }
}
