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
        // Only the outer whitespace a paste adds; the value itself is sent untouched.
        this.apiKey = io.github.abdurazaaqmohammed.agent.AgentStore.normalizeKey(apiKey);
        this.model = model == null ? "" : model.trim();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /** The key this client will send, exactly as stored. Used by the settings screen and its tests. */
    public String apiKey() {
        return apiKey;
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
        if (AnthropicAdapter.isAnthropic(b)) return b.replaceAll("/+$", "");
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
            checkModelBeforeSending();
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

    /** True when this client talks to the documented OpenCode chat-completions route. */
    private boolean isOpenCode() {
        return baseUrl != null && baseUrl.contains("opencode.ai");
    }

    /**
     * Refuses to send a request that cannot work: no model id, or an OpenCode model that the
     * documented chat-completions route does not serve. Nothing is sent in either case.
     */
    private void checkModelBeforeSending() throws Exception {
        if (ProviderCatalog.isLegacyOpenCodeUrl(baseUrl)) {
            throw new Exception("That OpenCode address is the old one. The documented route is "
                    + ProviderCatalog.OPENCODE_BASE + "; update the provider in the agent settings."
                    + " Nothing was sent.");
        }
        if (model.isEmpty()) {
            throw new Exception("No model is selected. Pick one in the agent settings before sending;"
                    + " Studio will not send a request with an empty model id.");
        }
        if (isOpenCode() && !ProviderCatalog.isOpenCodeChatModel(model)) {
            throw new Exception(ProviderCatalog.openCodeRefusal(model));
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

    public JsonObject chat(JsonArray messages, JsonArray tools, int readTimeoutMs) throws Exception {
        checkModelBeforeSending();
        try {
            return send(messages, tools, readTimeoutMs, model);
        } catch (HttpError first) {
            // A provider that has moved its model list answers 400 for the old id. Ask it what it
            // serves now and retry once, so a dead alias is not the end of the conversation.
            if (first.status == 400 && looksLikeUnknownModel(first.body)) {
                String fixed = firstServedModel();
                if (fixed != null && !fixed.equals(model)) {
                    lastModelUsed = fixed;
                    return send(messages, tools, readTimeoutMs, fixed);
                }
            }
            // A rate limit is a wait, not a dead model: honour the provider's own number once.
            if (first.status == 429) {
                long wait = retryAfterMs(first);
                if (wait > 0 && wait <= 15000L) {
                    Thread.sleep(wait);
                    return send(messages, tools, readTimeoutMs, model);
                }
            }
            throw first;
        }
    }

    /** The model id the last successful request actually used, when it differs from the configured one. */
    private volatile String lastModelUsed = "";

    /** The last reply body as it arrived, for the allowance a provider reports in it. */
    private volatile JsonObject lastRoot;

    /** The last reply body, or null. Used to read rate_limit where a provider sends one. */
    public JsonObject lastRoot() {
        return lastRoot;
    }

    public String modelUsed() {
        return lastModelUsed == null || lastModelUsed.isEmpty() ? model : lastModelUsed;
    }

    /** True when the provider is saying it does not serve this model id any more. */
    static boolean looksLikeUnknownModel(String body) {
        if (body == null || body.isEmpty()) return false;
        String t = body.toLowerCase(java.util.Locale.ROOT);
        return t.contains("invalid model") || t.contains("model_not_found") || t.contains("model not found")
                || t.contains("unknown model") || t.contains("not a valid model")
                || t.contains("does not exist") && t.contains("model")
                || t.contains("no such model") || t.contains("unsupported model");
    }

    /** The first model id the provider actually serves right now, or null when it will not say. */
    private String firstServedModel() {
        try {
            java.util.List<String> ids = listModels();
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** How long the provider asked us to wait, in milliseconds; 0 when it did not say. */
    static long retryAfterMs(HttpError error) {
        try {
            if (error.retryAfter != null && !error.retryAfter.isBlank()) {
                return Math.max(0L, Long.parseLong(error.retryAfter.trim()) * 1000L);
            }
            if (error.reset != null && !error.reset.isBlank()) {
                long at = Long.parseLong(error.reset.trim());
                long now = System.currentTimeMillis() / 1000L;
                // Some providers send a unix time, some send seconds from now.
                long seconds = at > 1000000000L ? at - now : at;
                return Math.max(0L, seconds * 1000L);
            }
        } catch (NumberFormatException ignored) {
        }
        return 0L;
    }

    private JsonObject send(JsonArray messages, JsonArray tools, int readTimeoutMs, String modelId) throws Exception {
        if (AnthropicAdapter.isAnthropic(baseUrl)) {
            return sendAnthropic(messages, tools, readTimeoutMs, modelId);
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", modelId == null ? "" : modelId);
        body.add("messages", messages);
        if (baseUrl.contains("flm.stonech.at")) {
            // Without this it fills max_tokens=2048 and truncates a long answer mid-file.
            body.addProperty("max_tokens", 8192);
        }
        if (tools != null && tools.size() > 0) {
            body.add("tools", tools);
            body.addProperty("tool_choice", "auto");
        }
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
        lastRoot = root;
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.size() == 0) throw new Exception("Empty response: " + text);
        lastModelUsed = modelId == null ? "" : modelId;
        JsonElement msg = choices.get(0).getAsJsonObject().get("message");
        return msg.getAsJsonObject();
    }

    /**
     * One call to Anthropic's Messages API, answered in the OpenAI shape the loop already speaks.
     *
     * <p>No streaming here: Anthropic's stream uses its own event names, so this build makes the
     * plain call and the answer arrives whole. That is a real difference from the other providers
     * and it is stated as one rather than hidden.</p>
     */
    private JsonObject sendAnthropic(JsonArray messages, JsonArray tools, int readTimeoutMs, String modelId) throws Exception {
        String endpoint = AnthropicAdapter.endpoint(baseUrl);
        JsonObject body = AnthropicAdapter.body(messages, tools, modelId, AnthropicAdapter.DEFAULT_MAX_TOKENS);
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("anthropic-version", AnthropicAdapter.VERSION);
        if (!apiKey.isEmpty()) c.setRequestProperty("x-api-key", apiKey);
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
            throw new HttpError(endpoint, code, text,
                    c.getHeaderField("Retry-After"), c.getHeaderField("anthropic-ratelimit-requests-limit"),
                    c.getHeaderField("anthropic-ratelimit-requests-remaining"),
                    c.getHeaderField("anthropic-ratelimit-requests-reset"));
        }
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        lastRoot = root;
        lastModelUsed = modelId == null ? "" : modelId;
        JsonObject message = AnthropicAdapter.message(root);
        String stop = AnthropicAdapter.stopReason(root);
        if ("max_tokens".equals(stop)) {
            // Say it in the reply itself rather than letting a truncated answer look complete.
            message.addProperty("content", message.get("content").getAsString()
                    + "\n\n[الرد وصل إلى حدّ الرموز المسموح عند هذا المزوّد وتم قطعه]");
        }
        return message;
    }

    /**
     * The same request, streamed: every text piece goes to the listener as it arrives, and the
     * returned message is the assembled one, so the tool loop does not care which mode ran.
     */
    public JsonObject chatStream(JsonArray messages, JsonArray tools, int readTimeoutMs, SseStream.Listener listener) throws Exception {
        checkModelBeforeSending();
        if (AnthropicAdapter.isAnthropic(baseUrl)) {
            // Its stream speaks different event names; one whole answer beats a broken stream.
            return sendAnthropic(messages, tools, readTimeoutMs, model);
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", model == null ? "" : model);
        body.add("messages", messages);
        if (tools != null && tools.size() > 0) {
            body.add("tools", tools);
            body.addProperty("tool_choice", "auto");
        }
        body.addProperty("stream", true);

        HttpURLConnection c = (HttpURLConnection) new URL(baseUrl + "/chat/completions").openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "text/event-stream");
        if (!apiKey.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        active = c;
        SseStream stream = new SseStream(listener);
        try {
            int code = c.getResponseCode();
            if (code >= 400) {
                InputStream err = c.getErrorStream();
                String text = err == null ? "" : read(err);
                throw new HttpError(baseUrl + "/chat/completions", code, text,
                        c.getHeaderField("Retry-After"), c.getHeaderField("X-RateLimit-Limit"),
                        c.getHeaderField("X-RateLimit-Remaining"), c.getHeaderField("X-RateLimit-Reset"));
            }
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    stream.feed(line);
                    if (stream.done()) break;
                }
            }
        } finally {
            active = null;
        }
        if (!stream.model().isEmpty()) lastModelUsed = stream.model();
        else lastModelUsed = model == null ? "" : model;
        JsonObject message = stream.message();
        // A provider that ignored stream:true answers with one whole JSON object; the stream
        // reader sees no choices and the message would come back empty, so fall back to a plain call.
        if (message.get("content").getAsString().isEmpty() && !message.has("tool_calls")) {
            return chat(messages, tools, readTimeoutMs);
        }
        return message;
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
