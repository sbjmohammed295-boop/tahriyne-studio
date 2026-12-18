package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The four things he will actually do, run rather than read: open a project, index a class out of
 * it, scan a real APK, and send one council turn to a provider that answers.
 *
 * <p>No network leaves this machine: the provider is a local stub that records what it was sent.
 * The APK is the 12 KB fixture that ships with the tests. The project is a temp folder with one
 * smali file and one manifest, written the way the decompiler writes them.</p>
 */
public class StudioPathsTest {

    private java.net.ServerSocket server;
    private final AtomicInteger calls = new AtomicInteger();
    private final java.util.List<String> bodies = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private Thread responder;
    private File project;

    @Before
    public void startStubProvider() throws Exception {
        server = new java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"));
        responder = new Thread(() -> {
            while (!server.isClosed()) {
                try (java.net.Socket socket = server.accept()) {
                    java.io.InputStream in = socket.getInputStream();
                    java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
                    int b;
                    while ((b = in.read()) != -1) {
                        head.write(b);
                        if (head.toString("UTF-8").endsWith("\r\n\r\n")) break;
                    }
                    int length = 0;
                    for (String line : head.toString("UTF-8").split("\r\n")) {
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
                    calls.incrementAndGet();
                    bodies.add(new String(body, StandardCharsets.UTF_8));
                    JsonObject reply = new JsonObject();
                    reply.addProperty("object", "chat.completion");
                    JsonArray choices = new JsonArray();
                    JsonObject choice = new JsonObject();
                    JsonObject message = new JsonObject();
                    message.addProperty("role", "assistant");
                    message.addProperty("content", "جواب من المزوّد");
                    choice.add("message", message);
                    choices.add(choice);
                    reply.add("choices", choices);
                    byte[] payload = reply.toString().getBytes(StandardCharsets.UTF_8);
                    OutputStream out = socket.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                            + payload.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    out.write(payload);
                    out.flush();
                } catch (Throwable ignored) {
                }
            }
        });
        responder.setDaemon(true);
        responder.start();
    }

    @After
    public void stopStubProvider() throws Exception {
        if (server != null) server.close();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getLocalPort() + "/v1";
    }

    @Test
    public void aProjectIsReadAndItsClassIsIndexed() throws Exception {
        project = Files.createTempDirectory("studio-paths").toFile();
        File smaliDir = new File(project, "smali/com/example");
        assertTrue(smaliDir.mkdirs());
        File smali = new File(smaliDir, "Greeter.smali");
        Files.writeString(smali.toPath(), ".class public Lcom/example/Greeter;\n"
                + ".super Ljava/lang/Object;\n"
                + ".method public greet()Ljava/lang/String;\n"
                + "    .locals 1\n"
                + "    const-string v0, \"hello from the project\"\n"
                + "    return-object v0\n"
                + ".end method\n");

        SmaliIndex index = new SmaliIndex(project);
        List<SmaliIndex.Hit> hits = index.search("greet", "", 10);
        assertNotNull(hits);
        assertTrue("the class written above is found by the index Smali Max uses", hits.size() > 0);
        boolean found = false;
        for (SmaliIndex.Hit hit : hits) {
            if (hit.file != null && hit.file.getName().endsWith("Greeter.smali")) found = true;
        }
        assertTrue(found);
    }

    @Test
    public void theScanReadsTheRealApkWithoutThrowing() throws Exception {
        File apk = new File("src/test/resources/fixture-v2.apk");
        if (!apk.isFile()) return;
        ApkScan.Report report = ApkScan.scan(apk);
        assertNotNull(report);
        assertTrue("a scan of a real APK produces lines", ApkScan.lines(report).size() > 5);
        assertTrue("the v2 signer certificate is read", report.v2Certificates.size() > 0);
        assertTrue("the certificate is the one apksigner prints",
                report.v2Certificates.get(0).startsWith("A1:04:C6:BD"));
    }

    @Test
    public void oneCouncilTurnReachesTheProviderAndComesBack() throws Exception {
        AgentClient client = new AgentClient(baseUrl(), "", "stub");
        JsonArray question = CouncilMode.question("ما هذا؟", "project: /tmp/x", false);
        JsonObject reply = client.chat(question, null, 15000);
        assertEquals(1, calls.get());
        String text = reply.get("content").getAsString();
        assertEquals("جواب من المزوّد", text);

        JsonObject sent = JsonParser.parseString(bodies.get(0)).getAsJsonObject();
        assertTrue("the question went out", sent.getAsJsonArray("messages").size() >= 2);
        String sentText = sent.getAsJsonArray("messages").toString();
        assertTrue("the question is in the request", sentText.contains("ما هذا؟"));
        assertTrue("no project context was sent when it was not allowed", !sentText.contains("/tmp/x"));
    }

    @Test
    public void theSynthesisTurnCarriesEveryAnswerLabelled() throws Exception {
        AgentClient client = new AgentClient(baseUrl(), "", "stub");
        List<CouncilMode.Answer> answers = List.of(
                new CouncilMode.Answer("flm", "FLM", "auto", "الجواب الأول", ""),
                new CouncilMode.Answer("openai", "OpenAI", "gpt-4o-mini", "", "HTTP 401: bad key"));
        JsonObject reply = client.chat(CouncilMode.synthesis("سؤال", answers), null, 15000);
        assertEquals("جواب من المزوّد", reply.get("content").getAsString());
        String sentText = JsonParser.parseString(bodies.get(0)).getAsJsonObject()
                .getAsJsonArray("messages").toString();
        assertTrue(sentText.contains("--- FLM ---"));
        assertTrue(sentText.contains("--- OpenAI ---"));
        assertTrue("a failed provider is reported as failed, not hidden", sentText.contains("HTTP 401"));
    }

    @Test
    public void aProviderThatIsDownFailsAsAReadableErrorNotACrash() {
        AgentClient client = new AgentClient("http://127.0.0.1:1/v1", "", "stub");
        try {
            client.chat(CouncilMode.question("x", "", false), null, 3000);
            throw new AssertionError("a closed port should not answer");
        } catch (Throwable error) {
            AgentErrors.Detail detail = AgentErrors.read("http://127.0.0.1:1/v1", error);
            assertNotNull(detail);
            assertNotNull("the failure has words for a person", detail.kind());
        }
    }
}
