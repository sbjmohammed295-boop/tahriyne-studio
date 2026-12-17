package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a provider failure into the true reason.
 *
 * <p>The chat used to show the tools fallback line for every failure, so a rejected key
 * looked like a model refusing the tool list. Each failure now carries its own kind, the
 * provider's own words, and the rate-limit facts when the provider sends them, so the user
 * knows whether to fix the key, wait for a reset, or switch provider.</p>
 */
final class AgentErrors {

    enum Kind { AUTH, BALANCE, RATE_LIMIT, TOOLS, NETWORK, OTHER }

    record Detail(Kind kind, String provider, String host, int status, String providerMessage,
                  String limit, String remaining, String reset, String full) {
    }

    private static final Pattern STATUS = Pattern.compile("HTTP (\\d{3})");

    private AgentErrors() {
    }

    static Detail read(String endpoint, Throwable error) {
        int status = 0;
        String body = "";
        String retryAfter = null, limit = null, remaining = null, reset = null;
        if (error instanceof AgentClient.HttpError http) {
            status = http.status;
            body = http.body;
            retryAfter = http.retryAfter;
            limit = http.limit;
            remaining = http.remaining;
            reset = http.reset;
        }
        String message = error == null || error.getMessage() == null ? "" : error.getMessage();
        if (status == 0) {
            Matcher m = STATUS.matcher(message);
            if (m.find()) {
                try {
                    status = Integer.parseInt(m.group(1));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (body.isEmpty()) {
            int at = message.indexOf("HTTP " + status + ": ");
            body = at >= 0 ? message.substring(at + ("HTTP " + status + ": ").length()) : message;
        }
        JsonObject json = null;
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (parsed != null && parsed.isJsonObject()) json = parsed.getAsJsonObject();
        } catch (Throwable ignored) {
            // Not every provider answers with JSON; the raw text is still shown.
        }
        String providerMessage = providerMessage(json, body);
        JsonObject headers = metadataHeaders(json);
        if (headers != null) {
            if (limit == null) limit = header(headers, "X-RateLimit-Limit");
            if (remaining == null) remaining = header(headers, "X-RateLimit-Remaining");
            if (reset == null) reset = header(headers, "X-RateLimit-Reset");
            if (retryAfter == null) retryAfter = header(headers, "Retry-After");
        }
        if (reset == null) reset = retryAfter;

        Kind kind;
        if (status == 401 || status == 403) kind = Kind.AUTH;
        else if (status == 402) kind = Kind.BALANCE;   // balance empty on a paid model
        else if (status == 429) kind = Kind.RATE_LIMIT;
        else if ((status == 400 || status == 422) && looksLikeToolsComplaint(body)) kind = Kind.TOOLS;
        else if (status == 0 && (error instanceof java.io.IOException
                || error instanceof java.net.SocketTimeoutException
                || error instanceof java.net.UnknownHostException
                || error instanceof java.security.GeneralSecurityException
                || error instanceof javax.net.ssl.SSLException
                || isTlsProblem(error))) kind = Kind.NETWORK;
        else kind = Kind.OTHER;

        return new Detail(kind, providerName(endpoint), host(endpoint), status, providerMessage,
                limit, remaining, reset, message);
    }

    /** The provider's own sentence, shortened, so the user sees what it actually said. */
    private static String providerMessage(JsonObject json, String body) {
        if (json != null) {
            JsonElement error = json.get("error");
            if (error != null) {
                if (error.isJsonObject()) {
                    JsonObject o = error.getAsJsonObject();
                    for (String key : new String[]{"message", "detail", "code", "type"}) {
                        JsonElement value = o.get(key);
                        if (value != null && value.isJsonPrimitive()
                                && !value.getAsString().isBlank()) {
                            return shorten(value.getAsString());
                        }
                    }
                } else if (error.isJsonPrimitive() && !error.getAsString().isBlank()) {
                    return shorten(error.getAsString());
                }
            }
            JsonElement message = json.get("message");
            if (message != null && message.isJsonPrimitive() && !message.getAsString().isBlank()) {
                return shorten(message.getAsString());
            }
        }
        String text = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        return shorten(text);
    }

    private static String shorten(String text) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() <= 240 ? clean : clean.substring(0, 240) + "…";
    }

    private static JsonObject metadataHeaders(JsonObject json) {
        if (json == null) return null;
        JsonElement error = json.get("error");
        if (error == null || !error.isJsonObject()) return null;
        JsonElement metadata = error.getAsJsonObject().get("metadata");
        if (metadata == null || !metadata.isJsonObject()) return null;
        JsonElement headers = metadata.getAsJsonObject().get("headers");
        return headers != null && headers.isJsonObject() ? headers.getAsJsonObject() : null;
    }

    private static String header(JsonObject headers, String name) {
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                JsonElement value = headers.get(key);
                if (value != null && value.isJsonPrimitive()) {
                    String text = value.getAsString().trim();
                    return text.isEmpty() ? null : text;
                }
            }
        }
        return null;
    }

    /**
     * A 400 that is about the tools array, not about anything else. Deliberately narrow: the
     * words a provider uses when the function schema is wrong, never a general complaint.
     */
    static boolean looksLikeToolsComplaint(String body) {
        if (body == null || body.isEmpty()) return false;
        String text = body.toLowerCase(Locale.ROOT);
        boolean tools = text.contains("tool") || text.contains("function call")
                || text.contains("function_call") || text.contains("function");
        boolean shape = text.contains("schema") || text.contains("parameters")
                || text.contains("missing field") || text.contains("deserialize")
                || text.contains("invalid type") || text.contains("expected");
        // The real Nvidia-behind-OpenRouter refusal never says "tool": it says the body
        // failed to deserialize and a field type is missing, which is our tools array.
        boolean typed = text.contains("type") || text.contains("properties");
        return shape && (tools || typed);
    }

    /** The name a person would use for the provider, from the endpoint they configured. */
    static String providerName(String endpoint) {
        String host = host(endpoint);
        if (host.contains("openrouter")) return "OpenRouter";
        if (host.contains("opencode")) return "OpenCode Zen";
        if (host.contains("generativelanguage.googleapis")) return "Google Gemini";
        if (host.equals("api.openai.com")) return "OpenAI";
        if (host.contains("nvidia") || host.contains("integrate.api.nvidia")) return "NVIDIA";
        if (host.contains("groq")) return "Groq";
        if (host.contains("mistral")) return "Mistral";
        if (host.contains("deepseek")) return "DeepSeek";
        if (host.contains("anthropic")) return "Anthropic";
        if (host.contains("x.ai")) return "xAI";
        if (host.contains("together")) return "Together";
        if (host.contains("cerebras")) return "Cerebras";
        if (host.contains("localhost") || host.contains("127.0.0.1") || host.contains("192.168.")) return "the local server";
        return host.isEmpty() ? "the provider" : host;
    }

    /** Where a key for that provider comes from. Only named when it is certain. */
    static String keyPlace(String endpoint) {
        String host = host(endpoint);
        if (host.contains("openrouter")) return "openrouter.ai/keys";
        if (host.contains("opencode")) return "opencode.ai";
        if (host.contains("generativelanguage.googleapis")) return "aistudio.google.com/apikey";
        if (host.equals("api.openai.com")) return "platform.openai.com/api-keys";
        if (host.contains("nvidia")) return "build.nvidia.com";
        if (host.contains("groq")) return "console.groq.com/keys";
        if (host.contains("mistral")) return "console.mistral.ai";
        if (host.contains("deepseek")) return "platform.deepseek.com";
        if (host.contains("anthropic")) return "console.anthropic.com";
        return host.isEmpty() ? "the provider's site" : host;
    }

    static String host(String endpoint) {
        if (endpoint == null) return "";
        try {
            java.net.URL url = new java.net.URL(endpoint);
            String host = url.getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * A reset value as a clock time the user can act on. Providers send epoch seconds, epoch
     * milliseconds, or an ISO timestamp; anything else is handed back as it came.
     */
    /** The provider's wait as whole minutes, for a sentence like "try again in 60 minutes". */
    static int resetMinutes(String reset) {
        if (reset == null || reset.isBlank()) return 0;
        String value = reset.trim();
        try {
            long number = Long.parseLong(value);
            if (number > 100000000000L) number /= 1000L;
            if (number > 1000000000L) {
                long seconds = number - System.currentTimeMillis() / 1000L;
                return seconds <= 0 ? 0 : (int) Math.max(1, Math.round(seconds / 60.0));
            }
            if (number <= 0) return 0;
            return (int) Math.max(1, Math.round(number / 60.0));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /**
     * The exception class and message, with the cause chain, so a failure the user can act on
     * ("Error constructing implementation ... DefaultSSLContextImpl$TLSv13") is never flattened
     * into a generic "failed".
     */
    static String describe(Throwable error) {
        if (error == null) return "";
        StringBuilder out = new StringBuilder();
        Throwable t = error;
        for (int depth = 0; t != null && depth < 4; depth++) {
            if (out.length() > 0) out.append(" \u2190 ");
            out.append(t.getClass().getName());
            if (t.getMessage() != null && !t.getMessage().isBlank()) {
                out.append(": ").append(t.getMessage().replaceAll("\\s+", " ").trim());
            }
            if (t.getCause() == t) break;
            t = t.getCause();
        }
        String text = out.toString();
        return text.length() <= 400 ? text : text.substring(0, 400) + "…";
    }

    /** True when the connection never got as far as the provider: TLS, certificates or providers. */
    static boolean isTlsProblem(Throwable error) {
        Throwable t = error;
        for (int depth = 0; t != null && depth < 4; depth++) {
            String name = t.getClass().getName();
            String message = t.getMessage() == null ? "" : t.getMessage();
            if (name.contains("SSL") || name.contains("Cert") || name.contains("GeneralSecurity")
                    || message.contains("SSLContext") || message.contains("DefaultSSLContextImpl")
                    || message.contains("TLSv1") || message.contains("X509")
                    || message.contains("trust anchor")) {
                return true;
            }
            if (t.getCause() == t) break;
            t = t.getCause();
        }
        return false;
    }

    static String resetText(String reset) {
        if (reset == null || reset.isBlank()) return null;
        String value = reset.trim();
        try {
            long number = Long.parseLong(value);
            if (number > 100000000000L) number /= 1000L;
            if (number > 1000000000L) {
                return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(number * 1000L));
            }
            // A plain number of seconds to wait.
            if (number > 0 && number <= 86400) return value + "s";
        } catch (NumberFormatException ignored) {
        }
        if (value.matches("\\d{4}-\\d{2}-\\d{2}T.*")) {
            try {
                java.time.OffsetDateTime at = java.time.OffsetDateTime.parse(value);
                return new SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(new Date(at.toInstant().toEpochMilli()));
            } catch (Throwable ignored) {
            }
        }
        return value.length() > 40 ? value.substring(0, 40) : value;
    }
}
