package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A turn waiting on a slow provider has to be stoppable. Stop sets the flag the loop checks,
 * and it also has to break the request that is already in flight, otherwise the user waits
 * out the read timeout and the answer lands after he stopped it.
 */
public class AgentClientCancelTest {

    @Test
    public void cancelBreaksARequestAlreadyInFlight() throws Exception {
        final ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        Thread responder = new Thread(() -> {
            try (Socket socket = server.accept()) {
                InputStream in = socket.getInputStream();
                ByteArrayOutputStream head = new ByteArrayOutputStream();
                int b;
                while ((b = in.read()) != -1) {
                    head.write(b);
                    if (head.toString("UTF-8").endsWith("\r\n\r\n")) break;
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
                // A provider that takes its time: the read below blocks until it answers.
                Thread.sleep(8000);
                socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                        + "Content-Length: 2\r\n\r\n{}").getBytes(StandardCharsets.UTF_8));
                socket.getOutputStream().flush();
            } catch (Throwable ignored) {
                // The client hung up, which is the point of the test.
            }
        });
        responder.setDaemon(true);
        responder.start();

        AgentClient client = new AgentClient("http://127.0.0.1:" + server.getLocalPort() + "/v1", "k", "m");
        JsonArray messages = new JsonArray();
        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.addProperty("content", "hello");
        messages.add(user);

        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread call = new Thread(() -> {
            try {
                client.chat(messages, null, 30000);
            } catch (Throwable error) {
                thrown.set(error);
            }
        });
        call.setDaemon(true);
        call.start();
        Thread.sleep(600);
        assertTrue("the request is still running before Stop", call.isAlive());

        long stoppedAt = System.currentTimeMillis();
        client.cancel();
        call.join(5000);

        assertFalse("Stop ended the request instead of waiting it out", call.isAlive());
        assertNotNull("the request failed rather than returning a reply", thrown.get());
        assertTrue("it ended promptly, not after the read timeout",
                System.currentTimeMillis() - stoppedAt < 5000);
        server.close();
    }
}
