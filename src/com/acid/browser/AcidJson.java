package com.acid.browser;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Null-safe helpers over Android {@code org.json}, whose {@code optString}
 * coerces {@link JSONObject#NULL} to the literal string {@code "null"} and
 * whose {@code has} returns {@code true} for explicit JSON {@code null}.
 */
public final class AcidJson {

    private AcidJson() {
    }

    public static boolean hasNonNull(JSONObject obj, String key) {
        return obj != null && key != null && obj.has(key) && !obj.isNull(key);
    }

    public static String optString(JSONObject obj, String key, String fallback) {
        return hasNonNull(obj, key) ? obj.optString(key, fallback) : fallback;
    }

    public static String optString(JSONObject obj, String key) {
        return optString(obj, key, "");
    }

    public static String optString(JSONArray arr, int index, String fallback) {
        return (arr != null && index >= 0 && index < arr.length() && !arr.isNull(index))
            ? arr.optString(index, fallback)
            : fallback;
    }

    public static String optString(JSONArray arr, int index) {
        return optString(arr, index, "");
    }
}
