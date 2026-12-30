package io.github.abdurazaaqmohammed.linux;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A local OpenAI-compatible endpoint on 127.0.0.1 that answers by running opencode inside the
 * Linux on the phone.
 *
 * <p>Why a socket and not a new backend class: Studio's chat already speaks this wire to every
 * provider it knows, so the runner costs one provider entry and no change to the chat loop. The
 * free opencode models are served only to opencode's own client, so this is not a proxy to
 * opencode.ai - it runs the real CLI, which is the only way to get them without a key.
 *
 * <p>Loopback only: the socket binds 127.0.0.1, never 0.0.0.0.
 */
public final class LinuxBridge {

    public static final int PORT = 47821;
    public static final String BASE_URL = "http://127.0.0.1:" + PORT + "/v1";

    private static volatile LinuxBridge instance;

    private final Context ctx;
    private volatile ServerSocket server;
    private volatile Thread loop;
    private volatile String lastError;

    private LinuxBridge(Context c) {
        this.ctx = c.getApplicationContext();
    }

    public static LinuxBridge get(Context c) {
        LinuxBridge b = instance;
        if (b == null) {
            synchronized (LinuxBridge.class) {
                b = instance;
                if (b == null) {
                    b = new LinuxBridge(c);
                    instance = b;
                }
            }
        }
        return b;
    }

    /** Starts the endpoint if it is not up yet. Cheap and safe to call on every turn. */
    public static void ensureStarted(Context c) {
        get(c).start();
    }

    public boolean running() {
        return server != null && !server.isClosed();
    }

    public String lastError() {
        return lastError;
    }

    public synchronized void start() {
        if (running()) return;
        try {
            ServerSocket s = new ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"));
            server = s;
            lastError = null;
            Thread t = new Thread(() -> accept(s), "linux-bridge");
            t.setDaemon(true);
            loop = t;
            t.start();
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    public synchronized void stop() {
        try {
            if (server != null) server.close();
        } catch (Throwable ignored) {
        }
        server = null;
    }

    private void accept(ServerSocket s) {
        while (!s.isClosed()) {
            try {
                Socket c = s.accept();
                Thread t = new Thread(() -> handle(c), "linux-bridge-req");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) {
                if (s.isClosed()) return;
            }
        }
    }

    private void handle(Socket socket) {
        try {
            socket.setSoTimeout(30000);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String requestLine = in.readLine();
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String path = parts.length > 1 ? parts[1] : "";
            int length = 0;
            String header;
            while ((header = in.readLine()) != null && !header.isEmpty()) {
                int colon = header.indexOf(':');
                if (colon > 0 && header.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                    try {
                        length = Integer.parseInt(header.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            char[] body = new char[Math.max(0, Math.min(length, 8 * 1024 * 1024))];
            int read = 0;
            while (read < body.length) {
                int n = in.read(body, read, body.length - read);
                if (n < 0) break;
                read += n;
            }
            String json = read > 0 ? new String(body, 0, read) : "";
            String cleanPath = path.split("\\?")[0];
            if (cleanPath.endsWith("/models") && method.equals("GET")) {
                reply(socket, 200, models());
            } else if (cleanPath.endsWith("/chat/completions") && method.equals("POST")) {
                reply(socket, 200, completions(json));
            } else if (cleanPath.equals("/health") || cleanPath.equals("/v1/health")) {
                JsonObject o = new JsonObject();
                LinuxRuntime r = LinuxRuntime.get(ctx);
                o.addProperty("ok", true);
                o.addProperty("installed", r.installed());
                o.addProperty("shell", r.shellAlive());
                o.addProperty("opencode", LinuxRuntime.OPENCODE_VERSION);
                reply(socket, 200, o.toString());
            } else {
                reply(socket, 404, error("no such endpoint: " + method + " " + path));
            }
        } catch (Throwable t) {
            try {
                reply(socket, 500, error(String.valueOf(t.getMessage())));
            } catch (Throwable ignored) {
            }
        } finally {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** GET /v1/models: the free models opencode serves to its own client. */
    private String models() {
        JsonArray data = new JsonArray();
        for (String id : LinuxRuntime.get(ctx).models()) {
            if ("auto".equals(id)) continue;
            JsonObject m = new JsonObject();
            m.addProperty("id", id);
            m.addProperty("object", "model");
            m.addProperty("owned_by", "opencode");
            data.add(m);
        }
        JsonObject root = new JsonObject();
        root.addProperty("object", "list");
        root.add("data", data);
        return root.toString();
    }

    /** POST /v1/chat/completions: flatten the messages, run opencode, return one assistant message. */
    private String completions(String body) throws IOException {
        JsonObject request;
        try {
            request = JsonParser.parseString(body).getAsJsonObject();
        } catch (Exception e) {
            throw new IOException("the request body is not JSON");
        }
        String model = request.has("model") && request.get("model").isJsonPrimitive()
                ? request.get("model").getAsString() : "";
        List<String[]> messages = new ArrayList<>();
        if (request.has("messages") && request.get("messages").isJsonArray()) {
            for (JsonElement e : request.getAsJsonArray("messages")) {
                if (!e.isJsonObject()) continue;
                JsonObject m = e.getAsJsonObject();
                String role = m.has("role") ? m.get("role").getAsString() : "user";
                String content = textOf(m.get("content"));
                messages.add(new String[]{role, content});
            }
        }
        if (messages.isEmpty()) throw new IOException("no messages in the request");

        // Studio's own tools, offered to opencode. It has no idea these exist otherwise, which is
        // exactly why it used to answer "I have no build tool" while Studio was holding one.
        JsonArray tools = request.has("tools") && request.get("tools").isJsonArray()
                ? request.getAsJsonArray("tools") : null;
        java.util.Set<String> toolNames = new java.util.LinkedHashSet<>();
        String catalogue = catalogue(tools, toolNames);

        String prompt = LinuxRuntime.flatten(messages);
        if (!toolNames.isEmpty()) prompt = prompt + "\n\n" + catalogue;
        LinuxRuntime runtime = LinuxRuntime.get(ctx);
        if (!runtime.installed()) throw new IOException("opencode is not set up on this phone yet");
        String answer = runtime.ask(prompt, model);

        JsonObject call = toolNames.isEmpty() ? null : parseCall(answer, toolNames);
        if (call != null) {
            String name = call.get("name").getAsString();
            JsonElement args = call.get("arguments");
            String argsJson = args == null ? "{}" : (args.isJsonPrimitive() ? args.getAsString() : args.toString());
            if (argsJson.trim().isEmpty()) argsJson = "{}";
            JsonObject fn = new JsonObject();
            fn.addProperty("name", name);
            fn.addProperty("arguments", argsJson);
            JsonObject callObj = new JsonObject();
            callObj.addProperty("id", "call_linux_" + System.currentTimeMillis());
            callObj.addProperty("type", "function");
            callObj.add("function", fn);
            JsonArray calls = new JsonArray();
            calls.add(callObj);
            JsonObject message = new JsonObject();
            message.addProperty("role", "assistant");
            message.addProperty("content", "");
            message.add("tool_calls", calls);
            JsonObject choice = new JsonObject();
            choice.addProperty("index", 0);
            choice.add("message", message);
            choice.addProperty("finish_reason", "tool_calls");
            JsonArray choices = new JsonArray();
            choices.add(choice);
            JsonObject root = new JsonObject();
            root.addProperty("id", "chatcmpl-linux-" + System.currentTimeMillis());
            root.addProperty("object", "chat.completion");
            root.addProperty("created", System.currentTimeMillis() / 1000L);
            root.addProperty("model", model == null || model.isEmpty() ? "opencode" : model);
            root.add("choices", choices);
            return root.toString();
        }

        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", answer);
        JsonObject choice = new JsonObject();
        choice.addProperty("index", 0);
        choice.add("message", message);
        choice.addProperty("finish_reason", "stop");
        JsonArray choices = new JsonArray();
        choices.add(choice);
        JsonObject root = new JsonObject();
        root.addProperty("id", "chatcmpl-linux-" + System.currentTimeMillis());
        root.addProperty("object", "chat.completion");
        root.addProperty("created", System.currentTimeMillis() / 1000L);
        root.addProperty("model", model == null || model.isEmpty() ? "opencode" : model);
        root.add("choices", choices);
        return root.toString();
    }

    /**
     * The tools Studio sent, written out for a model that only speaks text, plus the one rule that
     * makes the translation work: to call one, answer with that JSON and nothing else.
     */
    static String catalogue(JsonArray tools, java.util.Set<String> names) {
        if (tools == null || tools.size() == 0) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("Tools you can call on this phone (they are the app's own tools):\n");
        for (JsonElement e : tools) {
            if (!e.isJsonObject()) continue;
            JsonObject t = e.getAsJsonObject();
            JsonObject fn = t.has("function") && t.get("function").isJsonObject()
                    ? t.getAsJsonObject("function") : t;
            String name = fn.has("name") ? fn.get("name").getAsString() : "";
            if (name.isEmpty()) continue;
            names.add(name);
            sb.append("- ").append(name);
            String params = params(fn);
            if (!params.isEmpty()) sb.append("(").append(params).append(")");
            if (fn.has("description") && fn.get("description").isJsonPrimitive()) {
                sb.append(": ").append(fn.get("description").getAsString());
            }
            sb.append('\n');
        }
        if (names.isEmpty()) return "";
        sb.append("\nYou cannot use any tool of your own. Do not read or write files yourself.\n");
        sb.append("If the request needs one of these tools, answer with ONLY this JSON and nothing else:\n");
        sb.append("{\"tool\":\"<name>\",\"arguments\":{...}}\n");
        sb.append("Otherwise answer the user in plain text, in their language, with no JSON at all.");
        return sb.toString();
    }

    private static String params(JsonObject fn) {
        if (!fn.has("parameters") || !fn.get("parameters").isJsonObject()) return "";
        JsonObject p = fn.getAsJsonObject("parameters");
        if (!p.has("properties") || !p.getAsJsonObject("properties").isJsonObject()) return "";
        JsonObject props = p.getAsJsonObject("properties");
        StringBuilder sb = new StringBuilder();
        for (String key : props.keySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(key);
        }
        return sb.toString();
    }

    /** Reads a tool call out of the answer, and only accepts a name that was actually offered. */
    static JsonObject parseCall(String answer, java.util.Set<String> names) {
        if (answer == null) return null;
        String text = answer.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                text = text.substring(firstNewline + 1, lastFence).trim();
            }
        }
        JsonObject o = asObject(text);
        if (o == null) {
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start >= 0 && end > start) o = asObject(text.substring(start, end + 1));
        }
        if (o == null) return null;
        String name = null;
        if (o.has("tool") && o.get("tool").isJsonPrimitive()) name = o.get("tool").getAsString();
        else if (o.has("name") && o.get("name").isJsonPrimitive()) name = o.get("name").getAsString();
        if (name == null || !names.contains(name)) return null;
        JsonElement args = o.has("arguments") ? o.get("arguments")
                : o.has("args") ? o.get("args") : o.has("parameters") ? o.get("parameters") : null;
        JsonObject out = new JsonObject();
        out.addProperty("name", name);
        if (args != null) out.add("arguments", args);
        return out;
    }

    private static JsonObject asObject(String text) {
        try {
            JsonElement e = JsonParser.parseString(text);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** A message's content is a string, or a list of text parts, depending on the client. */
    private static String textOf(JsonElement content) {
        if (content == null || content.isJsonNull()) return "";
        if (content.isJsonPrimitive()) return content.getAsString();
        if (content.isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement part : content.getAsJsonArray()) {
                if (part.isJsonObject()) {
                    JsonObject o = part.getAsJsonObject();
                    if (o.has("text") && o.get("text").isJsonPrimitive()) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(o.get("text").getAsString());
                    }
                } else if (part.isJsonPrimitive()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(part.getAsString());
                }
            }
            return sb.toString();
        }
        return content.toString();
    }

    private static String error(String message) {
        JsonObject e = new JsonObject();
        JsonObject inner = new JsonObject();
        inner.addProperty("message", message == null ? "" : message);
        inner.addProperty("type", "linux_runner_error");
        e.add("error", inner);
        return e.toString();
    }

    private static void reply(Socket socket, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = socket.getOutputStream();
        String head = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : code == 404 ? "Not Found" : "Error") + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    static String portText() {
        return String.format(Locale.US, "%d", PORT);
    }
}
