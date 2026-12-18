package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The allowance a provider reports in its own reply, in one line.
 *
 * <p>Only FLM sends one today: {@code rate_limit.requests.minute}, {@code .requests.day} and
 * {@code .tokens.day}, each with a limit and what is left. The shape was read from a real reply on
 * 2026-12-18, not guessed. A provider that sends nothing gets no line, rather than a made-up one.</p>
 */
public final class Allowance {

    private Allowance() {
    }

    /** A short line of what is left, or "" when the reply carries no allowance. */
    public static String line(JsonObject root) {
        if (root == null) return "";
        try {
            JsonObject rate = obj(root, "rate_limit");
            if (rate == null) return "";
            StringBuilder sb = new StringBuilder();
            append(sb, rate, "requests", "minute", "هذه الدقيقة");
            append(sb, rate, "requests", "day", "اليوم");
            append(sb, rate, "tokens", "day", "توكن اليوم");
            if (sb.length() == 0) return "";
            return "المتبقي: " + sb;
        } catch (Throwable error) {
            return "";
        }
    }

    private static void append(StringBuilder sb, JsonObject rate, String group, String window, String label) {
        JsonObject outer = obj(rate, group);
        if (outer == null) return;
        JsonObject inner = obj(outer, window);
        if (inner == null) return;
        Long limit = num(inner, "limit");
        Long left = num(inner, "remaining");
        if (left == null) return;
        if (sb.length() > 0) sb.append(" · ");
        sb.append(label).append(' ').append(left);
        if (limit != null) sb.append('/').append(limit);
    }

    /** The output cap a provider reports, or 0 when it does not say. */
    public static long maxOutputTokens(JsonObject root) {
        try {
            JsonObject rate = obj(root, "rate_limit");
            if (rate == null) return 0L;
            Long value = num(rate, "max_output_tokens");
            return value == null ? 0L : value;
        } catch (Throwable error) {
            return 0L;
        }
    }

    private static JsonObject obj(JsonObject parent, String key) {
        if (parent == null) return null;
        JsonElement e = parent.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static Long num(JsonObject parent, String key) {
        if (parent == null) return null;
        JsonElement e = parent.get(key);
        if (e == null || !e.isJsonPrimitive()) return null;
        try {
            return e.getAsLong();
        } catch (Throwable error) {
            return null;
        }
    }
}
