package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.OutputStream;
import java.lang.reflect.Method;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * Runs one real turn through the tool loop against a local stub provider, so the path is
 * executed rather than only compiled: the request carries the tools, the reply asks for a
 * tool call, the registry runs it, the result goes back as a tool message, and the second
 * reply is the answer.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ChatToolLoopTest {

    @Test
    public void aTurnExecutesAToolCallAndComesBack() throws Exception {
        final List<String> bodies = java.util.Collections.synchronizedList(new ArrayList<>());
        final ServerSocket server = new ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"));
        Thread responder = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream();
                    java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
                    int b;
                    while ((b = in.read()) != -1) {
                        head.write(b);
                        String so = head.toString("UTF-8");
                        if (so.endsWith("\r\n\r\n")) break;
                    }
                    String headers = head.toString("UTF-8");
                    int length = 0;
                    for (String line : headers.split("\r\n")) {
                        if (line.toLowerCase().startsWith("content-length:")) {
                            length = Integer.parseInt(line.substring(15).trim());
                        }
                    }
                    byte[] body = new byte[length];
                    int read = 0;
                    while (read < length) {
                        int n = in.read(body, read, length - read);
                        if (n < 0) break;
                        read += n;
                    }
                    bodies.add(new String(body, 0, read, StandardCharsets.UTF_8));
                    String reply = bodies.size() == 1
                            ? "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null,"
                              + "\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\","
                              + "\"function\":{\"name\":\"mp_file_list_roots\",\"arguments\":\"{}\"}}]}}]}"
                            : "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"stub answer\"}}]}";
                    byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                    String out = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                            + bytes.length + "\r\nConnection: close\r\n\r\n";
                    socket.getOutputStream().write(out.getBytes(StandardCharsets.UTF_8));
                    socket.getOutputStream().write(bytes);
                    socket.getOutputStream().flush();
                } catch (Exception ignored) {
                    // closed socket ends the loop
                }
            }
        });
        responder.setDaemon(true);
        responder.start();
        try {
            int port = server.getLocalPort();
            Context context = ApplicationProvider.getApplicationContext();
            PreferenceManager.getDefaultSharedPreferences(context).edit()
                    .putString(AgentStore.P_URL, "http://127.0.0.1:" + port + "/v1")
                    .putString(AgentStore.P_KEY, "")
                    .putString(AgentStore.P_MODEL, "stub")
                    .commit();

            try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
                scenario.onActivity(activity -> {
                    try {
                        Object fragment = activity.getSupportFragmentManager()
                                .findFragmentById(R.id.studio_assistant_full_host);
                        assertNotNull(fragment);

                        JsonArray request = new JsonArray();
                        JsonObject sys = new JsonObject();
                        sys.addProperty("role", "system");
                        sys.addProperty("content", "test");
                        request.add(sys);
                        JsonObject user = new JsonObject();
                        user.addProperty("role", "user");
                        user.addProperty("content", "list the roots");
                        request.add(user);

                        AgentClient client = new AgentClient(
                                "http://127.0.0.1:" + port + "/v1", "", "stub");
                        Method loop = fragment.getClass()
                                .getDeclaredMethod("loop", AgentClient.class, JsonArray.class, String.class);
                        loop.setAccessible(true);
                        loop.invoke(fragment, client, request, null);
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                });
            }

            assertEquals("the model was called twice: once to ask, once to answer", 2, bodies.size());

            JsonObject first = JsonParser.parseString(bodies.get(0)).getAsJsonObject();
            assertTrue("the first request carries a tools array", first.has("tools"));
            JsonArray sentTools = first.getAsJsonArray("tools");
            assertTrue("the tools array is not empty", sentTools.size() > 0);
            // What actually goes over the wire must be the strict shape, not the MCP one.
            JsonObject firstTool = sentTools.get(0).getAsJsonObject();
            assertEquals("function", firstTool.get("type").getAsString());
            assertTrue(firstTool.getAsJsonObject("function").has("parameters"));

            JsonObject second = JsonParser.parseString(bodies.get(1)).getAsJsonObject();
            JsonArray messages = second.getAsJsonArray("messages");
            boolean sawToolResult = false;
            for (int i = 0; i < messages.size(); i++) {
                JsonObject message = messages.get(i).getAsJsonObject();
                if (message.has("role") && "tool".equals(message.get("role").getAsString())) {
                    sawToolResult = true;
                    assertEquals("call_1", message.get("tool_call_id").getAsString());
                    assertTrue("the tool result has content",
                            message.get("content").getAsString().length() > 0);
                }
            }
            assertTrue("the tool result was fed back to the model", sawToolResult);
        } finally {
            server.close();
        }
    }
}
