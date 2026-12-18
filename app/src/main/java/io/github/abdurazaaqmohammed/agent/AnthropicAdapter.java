package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Anthropic's Messages API, translated to and from the shape the rest of the app speaks.
 *
 * <p>Anthropic is not OpenAI-compatible at /chat/completions: the request goes to /v1/messages, the
 * system prompt is its own top-level field rather than a message, tool calls come back as
 * content blocks of type tool_use, tool results go back as a user message containing tool_result
 * blocks, and max_tokens is required. This class does that translation and nothing else, so the
 * chat loop keeps working in one shape.</p>
 *
 * <p>Plain data in and out: no network here, so the conversion can be tested on its own.</p>
 */
public final class AnthropicAdapter {

    /** The API version header Anthropic requires. */
    public static final String VERSION = "2023-06-01";
    /** A default output cap; the API refuses a request without one. */
    public static final int DEFAULT_MAX_TOKENS = 8192;

    private AnthropicAdapter() {
    }

    /** True when this base URL is Anthropic's, whatever trailing path it was given. */
    public static boolean isAnthropic(String baseUrl) {
        if (baseUrl == null) return false;
        String lower = baseUrl.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("api.anthropic.com");
    }

    /** The endpoint, from any base URL pointing at Anthropic. */
    public static String endpoint(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (b.endsWith("/v1/messages")) return b;
        if (b.endsWith("/v1")) return b + "/messages";
        return b + "/v1/messages";
    }

    /**
     * The OpenAI-shaped messages and tools as an Anthropic request body.
     *
     * <p>System messages are joined into the top-level {@code system} field. Assistant messages with
     * tool_calls become tool_use blocks; role "tool" messages become a user message of tool_result
     * blocks, which is what Anthropic expects and what keeps tool ids matched.</p>
     */
    public static JsonObject body(JsonArray messages, JsonArray tools, String model, int maxTokens) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model == null ? "" : model);
        body.addProperty("max_tokens", maxTokens > 0 ? maxTokens : DEFAULT_MAX_TOKENS);
        StringBuilder system = new StringBuilder();
        JsonArray out = new JsonArray();
        if (messages != null) {
            for (JsonElement element : messages) {
                if (element == null || !element.isJsonObject()) continue;
                JsonObject message = element.getAsJsonObject();
                String role = message.has("role") ? message.get("role").getAsString() : "user";
                if ("system".equals(role)) {
                    if (system.length() > 0) system.append("\n\n");
                    system.append(textOf(message.get("content")));
                    continue;
                }
                if ("tool".equals(role)) {
                    JsonObject block = new JsonObject();
                    block.addProperty("type", "tool_result");
                    block.addProperty("tool_use_id",
                            message.has("tool_call_id") ? message.get("tool_call_id").getAsString() : "");
                    block.addProperty("content", textOf(message.get("content")));
                    JsonObject wrapper = new JsonObject();
                    wrapper.addProperty("role", "user");
                    JsonArray content = new JsonArray();
                    content.add(block);
                    wrapper.add("content", content);
                    out.add(wrapper);
                    continue;
                }
                JsonObject converted = new JsonObject();
                converted.addProperty("role", "assistant".equals(role) ? "assistant" : "user");
                JsonArray content = new JsonArray();
                String text = textOf(message.get("content"));
                if (!text.isEmpty()) {
                    JsonObject textBlock = new JsonObject();
                    textBlock.addProperty("type", "text");
                    textBlock.addProperty("text", text);
                    content.add(textBlock);
                }
                JsonElement calls = message.get("tool_calls");
                if (calls != null && calls.isJsonArray()) {
                    for (JsonElement call : calls.getAsJsonArray()) {
                        if (call == null || !call.isJsonObject()) continue;
                        JsonObject c = call.getAsJsonObject();
                        JsonObject function = c.has("function") && c.get("function").isJsonObject()
                                ? c.getAsJsonObject("function") : new JsonObject();
                        JsonObject block = new JsonObject();
                        block.addProperty("type", "tool_use");
                        block.addProperty("id", c.has("id") ? c.get("id").getAsString() : "");
                        block.addProperty("name", function.has("name") ? function.get("name").getAsString() : "");
                        block.add("input", arguments(function.get("arguments")));
                        content.add(block);
                    }
                }
                if (content.size() == 0) {
                    JsonObject empty = new JsonObject();
                    empty.addProperty("type", "text");
                    empty.addProperty("text", "(no content)");
                    content.add(empty);
                }
                converted.add("content", content);
                out.add(converted);
            }
        }
        if (system.length() > 0) body.addProperty("system", system.toString());
        body.add("messages", out);
        JsonArray convertedTools = toolDefinitions(tools);
        if (convertedTools.size() > 0) {
            body.add("tools", convertedTools);
            JsonObject choice = new JsonObject();
            choice.addProperty("type", "auto");
            body.add("tool_choice", choice);
        }
        return body;
    }

    /** OpenAI tool definitions as Anthropic ones: parameters becomes input_schema. */
    public static JsonArray toolDefinitions(JsonArray tools) {
        JsonArray out = new JsonArray();
        if (tools == null) return out;
        for (JsonElement element : tools) {
            if (element == null || !element.isJsonObject()) continue;
            JsonObject tool = element.getAsJsonObject();
            JsonObject function = tool.has("function") && tool.get("function").isJsonObject()
                    ? tool.getAsJsonObject("function") : tool;
            JsonObject converted = new JsonObject();
            converted.addProperty("name", function.has("name") ? function.get("name").getAsString() : "");
            if (function.has("description")) {
                converted.addProperty("description", function.get("description").getAsString());
            }
            JsonObject schema = function.has("parameters") && function.get("parameters").isJsonObject()
                    ? function.getAsJsonObject("parameters") : new JsonObject();
            if (!schema.has("type")) schema.addProperty("type", "object");
            if (!schema.has("properties")) schema.add("properties", new JsonObject());
            converted.add("input_schema", schema);
            out.add(converted);
        }
        return out;
    }

    /**
     * An Anthropic reply as the OpenAI-shaped assistant message the chat loop expects: text blocks
     * joined, tool_use blocks as tool_calls with a JSON-string arguments field.
     */
    public static JsonObject message(JsonObject response) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        if (response == null) {
            message.addProperty("content", "");
            return message;
        }
        StringBuilder text = new StringBuilder();
        JsonArray calls = new JsonArray();
        JsonElement content = response.get("content");
        if (content != null && content.isJsonArray()) {
            for (JsonElement element : content.getAsJsonArray()) {
                if (element == null || !element.isJsonObject()) continue;
                JsonObject block = element.getAsJsonObject();
                String type = block.has("type") ? block.get("type").getAsString() : "";
                if ("text".equals(type) && block.has("text")) {
                    text.append(block.get("text").getAsString());
                } else if ("tool_use".equals(type)) {
                    JsonObject call = new JsonObject();
                    call.addProperty("id", block.has("id") ? block.get("id").getAsString() : "");
                    call.addProperty("type", "function");
                    JsonObject function = new JsonObject();
                    function.addProperty("name", block.has("name") ? block.get("name").getAsString() : "");
                    JsonElement input = block.get("input");
                    function.addProperty("arguments", input == null ? "{}" : input.toString());
                    call.add("function", function);
                    calls.add(call);
                }
            }
        } else if (content != null && content.isJsonPrimitive()) {
            text.append(content.getAsString());
        }
        message.addProperty("content", text.toString());
        if (calls.size() > 0) message.add("tool_calls", calls);
        return message;
    }

    /** The stop reason, so the loop can tell a finished answer from one that hit the token cap. */
    public static String stopReason(JsonObject response) {
        if (response == null || !response.has("stop_reason")) return "";
        try {
            return response.get("stop_reason").getAsString();
        } catch (Throwable error) {
            return "";
        }
    }

    private static String textOf(JsonElement content) {
        if (content == null || content.isJsonNull()) return "";
        if (content.isJsonPrimitive()) return content.getAsString();
        if (content.isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement part : content.getAsJsonArray()) {
                if (part == null || !part.isJsonObject()) continue;
                JsonObject p = part.getAsJsonObject();
                if (p.has("text")) sb.append(p.get("text").getAsString());
                else if (p.has("content")) sb.append(textOf(p.get("content")));
            }
            return sb.toString();
        }
        return content.toString();
    }

    private static JsonElement arguments(JsonElement raw) {
        if (raw == null || raw.isJsonNull()) return new JsonObject();
        if (raw.isJsonObject()) return raw;
        try {
            String text = raw.getAsString();
            if (text == null || text.trim().isEmpty()) return new JsonObject();
            JsonElement parsed = JsonParser.parseString(text);
            return parsed != null && parsed.isJsonObject() ? parsed : new JsonObject();
        } catch (Throwable error) {
            return new JsonObject();
        }
    }
}
