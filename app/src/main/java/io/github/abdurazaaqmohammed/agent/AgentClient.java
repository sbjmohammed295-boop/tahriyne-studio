package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Minimal OpenAI-compatible chat-completions client (works with OpenAI, OpenRouter, Groq, Ollama, LM Studio...). */
public final class AgentClient {

    private final String baseUrl;
    private final String apiKey;
    private final String model;

    public AgentClient(String baseUrl, String apiKey, String model) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null ? "" : model.trim();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * Cleans whatever the user pasted: whitespace, missing scheme, trailing slashes, a full
     * /chat/completions or /models URL, a missing /v1, and known provider quirks
     * (opencode.ai needs /zen/v1, openrouter.ai needs /api/v1).
     */
    public static String normalizeBaseUrl(String raw) {
        String b = raw == null ? "" : raw.trim().replaceAll("\\s+", "");
        if (b.isEmpty()) return "";
        if (!b.matches("(?i)^https?://.*")) b = "https://" + b;
        int q = b.indexOf('?');
        if (q > 0) b = b.substring(0, q);
        b = b.replaceAll("/+$", "");
        b = b.replaceAll("(?i)/chat/completions$", "").replaceAll("(?i)/completions$", "")
                .replaceAll("(?i)/models$", "").replaceAll("/+$", "");
        String host = "";
        String path = "";
        try {
            java.net.URL u = new java.net.URL(b);
            host = u.getHost().toLowerCase();
            path = u.getPath() == null ? "" : u.getPath();
            String origin = u.getProtocol() + "://" + u.getAuthority();
            if (host.equals("opencode.ai") || host.equals("www.opencode.ai")) {
                if (path.isEmpty() || path.equals("/v1") || path.equals("/zen")) return origin + "/zen/v1";
            } else if (host.equals("openrouter.ai")) {
                if (path.isEmpty() || path.equals("/v1") || path.equals("/api")) return origin + "/api/v1";
            } else if (path.isEmpty()) {
                return origin + "/v1";
            }
        } catch (Exception ignored) {
        }
        return b;
    }

    /** Lists model ids offered by the provider (GET /models). */
    public java.util.List<String> listModels() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(baseUrl + "/models").openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(40000);
        c.setRequestMethod("GET");
        if (!apiKey.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey);
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : read(in);
        if (code >= 400) throw new Exception("GET " + baseUrl + "/models -> HTTP " + code + ": " + (text.length() > 300 ? text.substring(0, 300) : text));
        JsonElement root = JsonParser.parseString(text);
        JsonArray arr = null;
        if (root.isJsonArray()) arr = root.getAsJsonArray();
        else if (root.isJsonObject()) {
            JsonObject o = root.getAsJsonObject();
            if (o.has("data") && o.get("data").isJsonArray()) arr = o.getAsJsonArray("data");
            else if (o.has("models") && o.get("models").isJsonArray()) arr = o.getAsJsonArray("models");
        }
        java.util.List<String> ids = new java.util.ArrayList<>();
        if (arr != null) for (JsonElement e : arr) {
            if (e.isJsonPrimitive()) ids.add(e.getAsString());
            else if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                if (o.has("id")) ids.add(o.get("id").getAsString());
                else if (o.has("name")) ids.add(o.get("name").getAsString());
            }
        }
        java.util.Collections.sort(ids);
        return ids;
    }

    /** Sends one short message to the given model; returns null when it works, else the error text. */
    public String test(String modelId) {
        try {
            JsonArray m = new JsonArray();
            JsonObject u = new JsonObject();
            u.addProperty("role", "user");
            u.addProperty("content", "Reply with the single word OK.");
            m.add(u);
            JsonObject msg = new AgentClient(baseUrl, apiKey, modelId).chat(m, null, 30000);
            JsonElement c = msg.get("content");
            boolean hasText = c != null && c.isJsonPrimitive() && !c.getAsString().trim().isEmpty();
            boolean hasCalls = msg.has("tool_calls");
            return hasText || hasCalls ? null : "empty reply";
        } catch (Exception e) {
            String t = String.valueOf(e.getMessage());
            return t.length() > 160 ? t.substring(0, 160) : t;
        }
    }

    /** Speech to text via POST /audio/transcriptions (OpenAI-compatible). Returns null when unsupported. */
    public String transcribe(java.io.File audio) {
        try {
            String boundary = "----mp" + System.nanoTime();
            HttpURLConnection c = (HttpURLConnection) new URL(baseUrl + "/audio/transcriptions").openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(90000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            if (!apiKey.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey);
            try (OutputStream os = c.getOutputStream()) {
                String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\nwhisper-1\r\n"
                        + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + audio.getName() + "\"\r\n"
                        + "Content-Type: audio/mp4\r\n\r\n";
                os.write(head.getBytes(StandardCharsets.UTF_8));
                os.write(java.nio.file.Files.readAllBytes(audio.toPath()));
                os.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() >= 400) return null;
            JsonObject o = JsonParser.parseString(read(c.getInputStream())).getAsJsonObject();
            return o.has("text") ? o.get("text").getAsString().trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Plain GET of a web page as text (HTML stripped), for links the user pastes. */
    public static String fetchUrl(String address) throws Exception {
        if (address == null || !address.matches("(?i)^https?://.+")) throw new Exception("Only http(s) links are supported");
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "MPManager-Assistant");
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : read(in);
        if (text.length() > 400000) text = text.substring(0, 400000);
        text = text.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("(?s)<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return "HTTP " + code + " " + address + "\n" + text;
    }

    /**
     * A provider answered with an HTTP error. It keeps the status, the body and the rate-limit
     * headers, because "invalid credential" and "50 free requests per day" need different
     * words in front of the user and only the body and the headers know which it is.
     */
    public static final class HttpError extends Exception {
        public final int status;
        public final String body;
        public final String retryAfter;
        public final String limit;
        public final String remaining;
        public final String reset;
        public final String endpoint;

        HttpError(String endpoint, int status, String body, String retryAfter,
                  String limit, String remaining, String reset) {
            super("POST " + endpoint + " -> HTTP " + status + ": "
                    + (body == null ? "" : body.length() > 600 ? body.substring(0, 600) : body));
            this.endpoint = endpoint;
            this.status = status;
            this.body = body == null ? "" : body;
            this.retryAfter = retryAfter;
            this.limit = limit;
            this.remaining = remaining;
            this.reset = reset;
        }
    }

    public JsonObject chat(JsonArray messages, JsonArray tools) throws Exception {
        return chat(messages, tools, 180000);
    }

    /** Sends the conversation and returns the assistant message object. */
    /** The request in flight, so a Stop can actually stop it instead of waiting it out. */
    private volatile HttpURLConnection active;

    /** Aborts the request in flight; the blocked read throws and the turn unwinds. */
    public void cancel() {
        HttpURLConnection connection = active;
        if (connection == null) return;
        try {
            connection.disconnect();
        } catch (Throwable ignored) {
        }
    }

    /** One free request at a time, and the moment the last one went out. */
    private static final Object FREE_LOCK = new Object();
    private static long lastFreeRequestAt;

    public JsonObject chat(JsonArray messages, JsonArray tools, int readTimeoutMs) throws Exception {
        boolean free = ProviderRequestPolicy.isFreeProvider(baseUrl);
        JsonArray effectiveTools = ProviderRequestPolicy.sendsTools(free) ? tools : null;
        if (!free) return send(messages, effectiveTools, readTimeoutMs);
        // A shared free endpoint: one request in flight, paced, and one retry when it asks us to wait.
        synchronized (FREE_LOCK) {
            int attempts = 0;
            while (true) {
                long wait = ProviderRequestPolicy.waitBeforeMs(true, System.currentTimeMillis(), lastFreeRequestAt);
                if (wait > 0) sleep(wait);
                try {
                    JsonObject message = send(messages, effectiveTools, readTimeoutMs);
                    lastFreeRequestAt = System.currentTimeMillis();
                    return message;
                } catch (HttpError error) {
                    long delay = ProviderRequestPolicy.retryDelayMs(error.status, error.retryAfter, error.body);
                    if (delay < 0 || !ProviderRequestPolicy.retriesOnce(attempts)) throw error;
                    lastFreeRequestAt = System.currentTimeMillis() + delay;
                    attempts++;
                    sleep(delay);
                }
            }
        }
    }

    /** Sleeps without losing the interrupt that a Stop sends. */
    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** The request body as it will be sent. Package-private so a test can read it without a network. */
    JsonObject buildBody(JsonArray messages, JsonArray tools) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.add("messages", messages);
        if (tools != null && tools.size() > 0) {
            body.add("tools", tools);
            body.addProperty("tool_choice", "auto");
        }
        return body;
    }

    private JsonObject send(JsonArray messages, JsonArray tools, int readTimeoutMs) throws Exception {
        JsonObject body = buildBody(messages, tools);
        HttpURLConnection c = (HttpURLConnection) new URL(baseUrl + "/chat/completions").openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        if (!apiKey.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        active = c;
        int code;
        String text;
        try {
            code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            text = in == null ? "" : read(in);
        } finally {
            active = null;
        }
        if (code >= 400) {
            throw new HttpError(baseUrl + "/chat/completions", code, text,
                    c.getHeaderField("Retry-After"), c.getHeaderField("X-RateLimit-Limit"),
                    c.getHeaderField("X-RateLimit-Remaining"), c.getHeaderField("X-RateLimit-Reset"));
        }
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.size() == 0) throw new Exception("Empty response: " + text);
        JsonElement msg = choices.get(0).getAsJsonObject().get("message");
        return msg.getAsJsonObject();
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }
}
