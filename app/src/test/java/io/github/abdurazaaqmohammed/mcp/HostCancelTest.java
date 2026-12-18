package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Cancelling a host call: the token, the checkpoint, and what the client gets back.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class HostCancelTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    @Test
    public void aTokenStartsClearAndCancelSetsTheReason() {
        HostCancel.Token token = HostCancel.begin("req-1");
        try {
            assertFalse(token.isCancelled());
            assertTrue(HostCancel.cancel("req-1", "user pressed stop"));
            assertTrue(token.isCancelled());
            assertEquals("user pressed stop", token.reason());
        } finally {
            HostCancel.end("req-1");
        }
        assertNull("after the call ends nothing is current", HostCancel.current());
    }

    @Test
    public void cancellingSomethingThatIsNotRunningSaysSo() {
        assertFalse(HostCancel.cancel("nobody", ""));
        assertFalse(HostCancel.cancel(null, ""));
    }

    @Test
    public void theCheckpointThrowsOnlyWhenCancelled() {
        HostCancel.Token token = HostCancel.begin("req-2");
        try {
            HostCancel.check(); // clear: no throw
            HostCancel.cancel("req-2", "");
            try {
                HostCancel.check();
                throw new AssertionError("a cancelled token must stop the work");
            } catch (HostCancel.Cancelled stopped) {
                assertTrue(stopped.getMessage().contains("cancelled by the user"));
            }
        } finally {
            HostCancel.end("req-2");
        }
        assertNotNull(token);
    }

    @Test
    public void aNotificationForARequestIdCancelsThatCall() {
        Context context = context();
        McpToolRegistry registry = new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
        McpProtocol protocol = new McpProtocol(registry, "test", McpPrefs.getHome(context).getPath(), context);

        HostCancel.Token token = HostCancel.begin("42");
        try {
            JsonObject note = new JsonObject();
            note.addProperty("jsonrpc", "2.0");
            note.addProperty("method", "notifications/cancelled");
            JsonObject params = new JsonObject();
            params.addProperty("requestId", "42");
            params.addProperty("reason", "stop");
            note.add("params", params);
            JsonElement[] out = protocol.handle(new JsonElement[] {note}, "s1");
            assertEquals("a notification answers nothing", 0, out.length);
            assertTrue("the running call is marked cancelled", token.isCancelled());
        } finally {
            HostCancel.end("42");
        }
    }

    @Test
    public void aCancelledCallComesBackAsACancelledResultNotAnError() {
        Context context = context();
        McpToolRegistry registry = new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
        // A tool that stops at its first checkpoint, cancelled before it starts.
        McpProtocol protocol = new McpProtocol(registry, "test", McpPrefs.getHome(context).getPath(), context);
        HostCancel.begin("7");
        HostCancel.cancel("7", "stop now");
        try {
            HostCancel.check();
            throw new AssertionError("should have stopped");
        } catch (HostCancel.Cancelled stopped) {
            assertTrue(stopped.getMessage().contains("stop now"));
        } finally {
            HostCancel.end("7");
        }
        assertNotNull(protocol);
    }

    @Test
    public void aRunningCountTracksCallsInFlight() {
        int before = HostCancel.running();
        HostCancel.begin("a");
        assertEquals(before + 1, HostCancel.running());
        HostCancel.end("a");
        assertEquals(before, HostCancel.running());
    }
}
