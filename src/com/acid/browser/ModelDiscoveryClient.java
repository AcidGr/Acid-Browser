package com.acid.browser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Remote OpenAI-compatible {@code /models} endpoint discovery client.
 *
 * <p>Owns candidate URL normalization/fallbacks, bounded HTTP response reads,
 * multi-format JSON parsing, and conservative chat-model classification.
 */
public final class ModelDiscoveryClient {

    public static final int CONNECT_TIMEOUT_MS = 10000;
    public static final int READ_TIMEOUT_MS = 15000;
    public static final int MAX_RESPONSE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_ERROR_SNIPPET_BYTES = 4096;

    private static final Set<String> NON_CHAT_TOKENS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "asr", "tts", "whisper", "transcribe", "sensevoice", "funasr", "cosyvoice", "paraformer", "voicedesign",
        "bge", "m3e", "embed", "embedding", "embeddings", "rerank", "reranker",
        "imagen", "flux", "sdxl", "kolors", "midjourney", "cogview", "wanx", "sora", "veo",
        "kling", "vidu", "seedance", "seedream", "jimeng", "i2v", "t2v", "t2i",
        "moderation"
    )));

    private static final String[] NON_CHAT_COMPOUNDS = new String[]{
        "dall-e", "gpt-image", "stable-diffusion", "fish-speech", "voice-design",
        "text-to-image", "image-to-image", "wan2."
    };

    public interface Callback {
        void onModelsDiscovered(List<AcidModelStore.ModelEntry> models);
        void onDiscoveryFailed(String errorMsg);
    }

    private ModelDiscoveryClient() {}

    public static AcidAsync.Handle discoverAsync(
        final String baseUrl,
        final String apiKey,
        final Callback callback
    ) {
        return AcidAsync.run(new AcidAsync.Task<List<AcidModelStore.ModelEntry>>() {
            @Override
            public List<AcidModelStore.ModelEntry> execute() throws Exception {
                return fetchSync(baseUrl, apiKey);
            }
        }, new AcidAsync.Callback<List<AcidModelStore.ModelEntry>>() {
            @Override
            public void onSuccess(List<AcidModelStore.ModelEntry> result) {
                if (callback != null) {
                    callback.onModelsDiscovered(result);
                }
            }

            @Override
            public void onError(Exception error) {
                if (callback != null) {
                    String errMsg = (error != null && error.getMessage() != null)
                        ? error.getMessage()
                        : String.valueOf(error);
                    callback.onDiscoveryFailed(errMsg);
                }
            }
        });
    }

    static List<String> buildCandidateUrls(String rawBaseUrl) throws Exception {
        if (rawBaseUrl == null || rawBaseUrl.trim().isEmpty()) {
            throw new Exception("请先填写 API 地址 (Base URL)");
        }
        String cleaned = rawBaseUrl.trim();
        int hashIdx = cleaned.indexOf('#');
        if (hashIdx >= 0) {
            cleaned = cleaned.substring(0, hashIdx);
        }
        int qIdx = cleaned.indexOf('?');
        String baseNoQuery = qIdx >= 0 ? cleaned.substring(0, qIdx) : cleaned;
        String query = qIdx >= 0 ? cleaned.substring(qIdx) : "";

        while (baseNoQuery.endsWith("/")) {
            baseNoQuery = baseNoQuery.substring(0, baseNoQuery.length() - 1);
        }
        if (baseNoQuery.endsWith("/chat/completions")) {
            baseNoQuery = baseNoQuery.substring(0, baseNoQuery.length() - "/chat/completions".length());
            while (baseNoQuery.endsWith("/")) {
                baseNoQuery = baseNoQuery.substring(0, baseNoQuery.length() - 1);
            }
        }

        boolean alreadyModels = baseNoQuery.endsWith("/models");
        String primaryNoQuery = alreadyModels ? baseNoQuery : (baseNoQuery + "/models");
        String primary = primaryNoQuery + query;

        List<String> candidates = new ArrayList<String>();
        String host = "";
        String path = "";
        try {
            URI uri = URI.create(primaryNoQuery);
            if (uri.getHost() != null) {
                host = uri.getHost().toLowerCase(Locale.ROOT);
            }
            if (uri.getPath() != null) {
                path = uri.getPath().toLowerCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
            path = primaryNoQuery.toLowerCase(Locale.ROOT);
        }

        boolean isSiliconFlow = "api.siliconflow.cn".equals(host) || "api.siliconflow.com".equals(host);
        if (isSiliconFlow && query.isEmpty() && path.endsWith("/v1/models")) {
            candidates.add(primaryNoQuery + "?sub_type=chat");
            candidates.add(primaryNoQuery);
        } else {
            candidates.add(primary);
        }

        if (!alreadyModels && !hasVersionOrCompatPath(path)) {
            candidates.add(baseNoQuery + "/v1/models" + query);
        }
        return candidates;
    }

    private static boolean hasVersionOrCompatPath(String lowerPath) {
        if (lowerPath == null || lowerPath.isEmpty()) {
            return false;
        }
        return lowerPath.contains("/v1")
            || lowerPath.contains("/v2")
            || lowerPath.contains("/v3")
            || lowerPath.contains("/v4")
            || lowerPath.contains("/openai")
            || lowerPath.contains("/compatible-mode");
    }

    public static List<AcidModelStore.ModelEntry> fetchSync(String rawBaseUrl, String apiKey) throws Exception {
        List<String> candidates = buildCandidateUrls(rawBaseUrl);

        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Accept", "application/json");
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey.trim());
        }

        for (int i = 0; i < candidates.size(); i++) {
            String url = candidates.get(i);
            boolean hasMore = (i + 1 < candidates.size());

            HttpURLConnection conn = null;
            InputStream is = null;
            int code;
            String respStr;
            try {
                conn = AcidHttp.openConnectionWithRedirects(
                    url,
                    "GET",
                    headers,
                    CONNECT_TIMEOUT_MS,
                    READ_TIMEOUT_MS,
                    AcidHttp.MAX_REDIRECTS,
                    AcidHttp.createDownloadValidator(url),
                    AcidHttp.SAME_ORIGIN_CREDENTIALS,
                    null
                );
                code = conn.getResponseCode();
                boolean isSuccess = (code >= 200 && code < 300);
                is = isSuccess ? conn.getInputStream() : conn.getErrorStream();
                byte[] bytes = is == null
                    ? new byte[0]
                    : (isSuccess
                        ? AcidIo.readBytesCapped(is, MAX_RESPONSE_BYTES)
                        : readBoundedSnippet(is, MAX_ERROR_SNIPPET_BYTES));
                is = null; // closed by reader helper
                respStr = new String(bytes, StandardCharsets.UTF_8);
            } finally {
                AcidIo.closeQuietly(is);
                if (conn != null) {
                    try { conn.disconnect(); } catch (Exception ignored) {}
                }
            }

            if (code == HttpURLConnection.HTTP_NOT_FOUND && hasMore) {
                continue;
            }
            if (code < 200 || code >= 300) {
                String snippet = respStr.length() > 160 ? respStr.substring(0, 160) : respStr;
                throw new Exception("HTTP " + code + (code == 401 || code == 403 ? " (请检查 API Key)" : "") + ": " + snippet);
            }

            List<AcidModelStore.ModelEntry> parsed = parseModelsResponse(respStr);
            if (!parsed.isEmpty()) {
                return parsed;
            }
            if (hasMore) {
                continue;
            }
            throw new Exception("该端点未返回任何可用模型列表，请手动添加模型 ID");
        }

        throw new Exception("该端点未返回任何可用模型列表，请手动添加模型 ID");
    }

    static List<AcidModelStore.ModelEntry> parseModelsResponse(String respStr) throws Exception {
        String trimmed = respStr != null ? respStr.trim() : "";
        List<AcidModelStore.ModelEntry> result = new ArrayList<AcidModelStore.ModelEntry>();
        Set<String> seenIds = new HashSet<String>();
        if (trimmed.isEmpty()) {
            return result;
        }

        if (trimmed.startsWith("[")) {
            appendArrayModels(new JSONArray(trimmed), result, seenIds);
            return result;
        }

        JSONObject root = new JSONObject(trimmed);
        JSONArray dataArr = root.optJSONArray("data");
        if (dataArr != null) {
            appendArrayModels(dataArr, result, seenIds);
            return result;
        }

        JSONArray modelsArr = root.optJSONArray("models");
        if (modelsArr != null) {
            appendArrayModels(modelsArr, result, seenIds);
            return result;
        }

        JSONObject modelsObj = root.optJSONObject("models");
        if (modelsObj != null) {
            Iterator<String> keys = modelsObj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject item = modelsObj.optJSONObject(key);
                String id = (key != null && !key.trim().isEmpty())
                    ? key.trim()
                    : (item != null ? item.optString("id", "").trim() : "");
                if (id.isEmpty() || !seenIds.add(id)) {
                    continue;
                }
                String name = id;
                if (item != null) {
                    String candidateName = firstNonEmpty(
                        item.optString("display_name", ""),
                        item.optString("displayName", ""),
                        item.optString("name", "")
                    );
                    if (!candidateName.isEmpty() && !candidateName.startsWith("models/")) {
                        name = candidateName;
                    }
                }
                result.add(new AcidModelStore.ModelEntry(id, name));
            }
        }
        return result;
    }

    private static void appendArrayModels(
        JSONArray arr,
        List<AcidModelStore.ModelEntry> out,
        Set<String> seenIds
    ) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            Object raw = arr.opt(i);
            if (raw instanceof String) {
                String id = ((String) raw).trim();
                if (id.startsWith("models/")) {
                    id = id.substring("models/".length()).trim();
                }
                if (!id.isEmpty() && seenIds.add(id)) {
                    out.add(new AcidModelStore.ModelEntry(id, id));
                }
                continue;
            }
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;

            String id = item.optString("id", "").trim();
            if (id.isEmpty()) {
                id = item.optString("model", "").trim();
            }
            boolean fromName = false;
            if (id.isEmpty()) {
                id = item.optString("name", "").trim();
                fromName = true;
            }
            if (fromName && id.startsWith("models/")) {
                id = id.substring("models/".length()).trim();
            }
            if (id.isEmpty() || !seenIds.add(id)) {
                continue;
            }

            String display = firstNonEmpty(
                item.optString("display_name", ""),
                item.optString("displayName", ""),
                item.optString("name", "")
            );
            if (display.isEmpty() || display.startsWith("models/")) {
                display = id;
            }
            out.add(new AcidModelStore.ModelEntry(id, display));
        }
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null) {
                String t = v.trim();
                if (!t.isEmpty()) return t;
            }
        }
        return "";
    }

    private static byte[] readBoundedSnippet(InputStream is, int maxBytes) throws IOException {
        if (is == null || maxBytes <= 0) {
            AcidIo.closeQuietly(is);
            return new byte[0];
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int remaining = maxBytes;
            while (remaining > 0) {
                int r = is.read(buf, 0, Math.min(buf.length, remaining));
                if (r < 0) break;
                bos.write(buf, 0, r);
                remaining -= r;
            }
            return bos.toByteArray();
        } finally {
            AcidIo.closeQuietly(is);
        }
    }

    /**
     * Conservatively identifies clear non-chat model IDs (embeddings, rerank, speech, image/video
     * generation, moderation) so pickers can default to chat-capable models without hiding unknown ones.
     */
    public static boolean isLikelyChatModel(AcidModelStore.ModelEntry entry) {
        if (entry == null || entry.id == null || entry.id.trim().isEmpty()) {
            return false;
        }
        String id = entry.id.toLowerCase(Locale.ROOT);
        for (int i = 0; i < NON_CHAT_COMPOUNDS.length; i++) {
            if (id.contains(NON_CHAT_COMPOUNDS[i])) {
                return false;
            }
        }
        String[] tokens = id.split("[^a-z0-9]+");
        for (int i = 0; i < tokens.length; i++) {
            String tok = tokens[i];
            if (tok.isEmpty()) continue;
            if (NON_CHAT_TOKENS.contains(tok)
                || tok.contains("embedding")
                || tok.contains("rerank")
                || tok.contains("moderation")) {
                return false;
            }
        }
        return true;
    }
}
