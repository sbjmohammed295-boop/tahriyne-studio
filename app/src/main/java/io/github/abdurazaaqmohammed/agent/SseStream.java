package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads an OpenAI-style server-sent-events stream and rebuilds the assistant message from it.
 *
 * <p>Providers send one JSON object per {@code data:} line, with the text arriving in
 * {@code choices[0].delta.content} and tool calls arriving in pieces keyed by index. This class takes
 * the lines one at a time, hands each text piece to a listener the moment it arrives, and assembles
 * the same message object a non-streaming call would have returned, so the rest of the app does not
 * have to know which mode it is in.</p>
 *
 * <p>Plain Java over strings: a test can feed it a recorded stream and check both the pieces and the
 * assembled message without a network.</p>
 */
public final class SseStream {

    public interface Listener {
        /** A piece of the answer, exactly as it arrived. */
        void onDelta(String text);
    }

    private final Listener listener;
    private final StringBuilder content = new StringBuilder();
    private final Map<Integer, String> callIds = new LinkedHashMap<>();
    private final Map<Integer, String> callNames = new LinkedHashMap<>();
    private final Map<Integer, StringBuilder> callArgs = new LinkedHashMap<>();
    private String finishReason = "";
    private String model = "";
    private int events;
    private boolean done;

    public SseStream(Listener listener) {
        this.listener = listener;
    }

    /** One line of the stream. Anything that is not a data line is ignored. */
    public void feed(String line) {
        if (line == null) return;
        String trimmed = line.trim();
        if (trimmed.isEmpty()) return;
        if (trimmed.startsWith("data:")) trimmed = trimmed.substring(5).trim();
        if (trimmed.equals("[DONE]")) {
            done = true;
            return;
        }
        if (!trimmed.startsWith("{")) return;
        JsonObject event;
        try {
            event = JsonParser.parseString(trimmed).getAsJsonObject();
        } catch (Throwable ignored) {
            return;
        }
        events++;
        if (event.has("model") && !event.get("model").isJsonNull()) {
            model = event.get("model").getAsString();
        }
        JsonElement choices = event.get("choices");
        if (choices == null || !choices.isJsonArray() || choices.getAsJsonArray().isEmpty()) return;
        JsonObject choice = choices.getAsJsonArray().get(0).getAsJsonObject();
        if (choice.has("finish_reason") && !choice.get("finish_reason").isJsonNull()) {
            finishReason = choice.get("finish_reason").getAsString();
        }
        JsonObject delta = choice.has("delta") && choice.get("delta").isJsonObject()
                ? choice.getAsJsonObject("delta")
                : choice.has("message") && choice.get("message").isJsonObject()
                ? choice.getAsJsonObject("message")
                : null;
        if (delta == null) return;

        if (delta.has("content") && !delta.get("content").isJsonNull()) {
            String piece = delta.get("content").getAsString();
            if (!piece.isEmpty()) {
                content.append(piece);
                if (listener != null) listener.onDelta(piece);
            }
        }
        if (delta.has("tool_calls") && delta.get("tool_calls").isJsonArray()) {
            JsonArray calls = delta.getAsJsonArray("tool_calls");
            for (JsonElement element : calls) {
                if (!element.isJsonObject()) continue;
                JsonObject call = element.getAsJsonObject();
                int index = call.has("index") && !call.get("index").isJsonNull()
                        ? call.get("index").getAsInt() : 0;
                if (call.has("id") && !call.get("id").isJsonNull()) {
                    callIds.put(index, call.get("id").getAsString());
                }
                JsonObject function = call.has("function") && call.get("function").isJsonObject()
                        ? call.getAsJsonObject("function") : null;
                if (function == null) continue;
                if (function.has("name") && !function.get("name").isJsonNull()) {
                    String name = function.get("name").getAsString();
                    if (!name.isEmpty()) callNames.put(index, name);
                }
                if (function.has("arguments") && !function.get("arguments").isJsonNull()) {
                    String piece = function.get("arguments").getAsString();
                    if (!piece.isEmpty()) {
                        StringBuilder args = callArgs.get(index);
                        if (args == null) {
                            args = new StringBuilder();
                            callArgs.put(index, args);
                        }
                        args.append(piece);
                    }
                }
            }
        }
    }

    /** The whole answer, as it stands. */
    public String content() {
        return content.toString();
    }

    public String finishReason() {
        return finishReason;
    }

    public String model() {
        return model;
    }

    public int events() {
        return events;
    }

    public boolean done() {
        return done;
    }

    /** True once any text has arrived, which is what a time-to-first-token number needs. */
    public boolean hasText() {
        return content.length() > 0;
    }

    /** The tool calls, each with its arguments joined back into one string. */
    public JsonArray toolCalls() {
        JsonArray out = new JsonArray();
        List<Integer> indexes = new ArrayList<>(callNames.keySet());
        for (Integer index : indexes) {
            JsonObject call = new JsonObject();
            String id = callIds.get(index);
            call.addProperty("id", id == null ? "call_" + index : id);
            call.addProperty("type", "function");
            JsonObject function = new JsonObject();
            function.addProperty("name", callNames.get(index));
            StringBuilder args = callArgs.get(index);
            function.addProperty("arguments", args == null ? "{}" : args.toString());
            call.add("function", function);
            out.add(call);
        }
        return out;
    }

    /** The assembled message, in the same shape a non-streaming response carries. */
    public JsonObject message() {
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", content.toString());
        JsonArray calls = toolCalls();
        if (calls.size() > 0) message.add("tool_calls", calls);
        return message;
    }
}
