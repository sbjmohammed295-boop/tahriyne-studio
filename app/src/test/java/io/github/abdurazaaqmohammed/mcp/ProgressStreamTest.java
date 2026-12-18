package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * The opt-in progress stream, over a real socket: off means a clear refusal, on means SSE frames
 * and then the result, and a tool that reports nothing says so instead of going silent.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ProgressStreamTest {

    private static final String TOKEN = "test-token";

    private McpHttpServer server;
    private int port;

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void start(boolean streamEnabled) throws Exception {
        Context context = context();
        McpToolRegistry registry = new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
        McpProtocol protocol = new McpProtocol(registry, "test", McpPrefs.getHome(context).getPath(), context);
        port = freePort();
        server = new McpHttpServer(port, TOKEN, protocol);
        server.setProgressStreamEnabled(streamEnabled);
        server.start();
    }

    private static int freePort() throws Exception {
        try (java.net.ServerSocket probe = new java.net.ServerSocket(0)) {
            return probe.getLocalPort();
        }
    }

    @After
    public void stop() {
        if (server != null) server.stop();
    }

    /** One HTTP POST, and the whole response read back as text. */
    private String post(String path, String body) throws Exception {
        try (Socket socket = new Socket(InetAddress.getByName("127.0.0.1"), port)) {
            socket.setSoTimeout(15000);
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            String head = "POST " + path + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1\r\n"
                    + "Authorization: Bearer " + TOKEN + "\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.UTF_8));
            out.write(payload);
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) buffer.write(chunk, 0, read);
            return buffer.toString("UTF-8");
        }
    }

    private static String toolsCall(String name) {
        return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"" + name
                + "\",\"arguments\":{}}}";
    }

    @Test
    public void whenItIsOffTheAnswerIsAClearRefusalNotASilentConnection() throws Exception {
        start(false);
        String response = post("/mcp/stream", toolsCall("mp_file_list_roots"));
        assertTrue(response, response.startsWith("HTTP/1.1 403"));
        assertTrue("it says why: " + response, response.contains("not enabled"));
        assertTrue("it names where to turn it on: " + response, response.contains("MCP settings"));
    }

    @Test
    public void whenItIsOnTheResultArrivesAsAnSseEvent() throws Exception {
        start(true);
        String response = post("/mcp/stream", toolsCall("mp_file_list_roots"));
        assertTrue(response, response.startsWith("HTTP/1.1 200"));
        assertTrue(response, response.contains("Content-Type: text/event-stream"));
        assertTrue("the result is an event: " + response, response.contains("event: result"));
        assertTrue(response, response.contains("\"jsonrpc\""));
    }

    @Test
    public void aToolThatReportsNothingSaysSoInTheStream() throws Exception {
        start(true);
        String response = post("/mcp/stream", toolsCall("mp_file_list_roots"));
        assertTrue("a read tool reports no progress, and the stream says that: " + response,
                response.contains("event: note"));
        assertTrue(response, response.contains("reports no progress"));
    }

    @Test
    public void theExistingEndpointIsUntouchedAndStillAnswersAPlainRequest() throws Exception {
        start(false);
        String response = post("/mcp", "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"tools/list\"}");
        assertTrue(response, response.startsWith("HTTP/1.1 200"));
        assertTrue("the normal endpoint answers as it always did: " + response, response.contains("result"));
        assertTrue("and it is not an event stream", !response.contains("text/event-stream"));
    }

    @Test
    public void theFrameIsWellFormedJsonInAnEvent() {
        String frame = HostProgress.frame("build", "working", 40);
        assertTrue(frame.startsWith("event: progress\ndata: "));
        assertTrue(frame.endsWith("\n\n"));
        String json = frame.substring(frame.indexOf("data: ") + 6).trim();
        assertTrue(json, json.contains("\"stage\":\"build\""));
        assertTrue(json, json.contains("\"percent\":40"));
    }

    @Test
    public void aPercentIsClampedAndAQuoteIsEscaped() {
        String frame = HostProgress.frame("x", "he said \"stop\"", 400);
        assertTrue(frame, frame.contains("\\\"stop\\\""));
        assertTrue(frame, frame.contains("\"percent\":100"));
        assertTrue(HostProgress.frame("x", "y", -5).contains("\"percent\":0"));
    }

    @Test
    public void progressIsSilentWhenNothingIsListening() {
        HostProgress.report("stage", "message", 50);
        assertEquals(false, HostProgress.usedOnThisThread());
    }
}
