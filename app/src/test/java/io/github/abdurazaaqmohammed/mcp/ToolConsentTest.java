package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/**
 * The consent gate: a tool that changes something does not run until the user switches it on, and
 * a blocked call says so instead of pretending to succeed.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ToolConsentTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private McpToolRegistry registry() {
        Context context = context();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    @Test
    public void readingNeedsNoSwitchAndChangingDoes() {
        assertFalse(ToolConsent.needsConsent("mp_file_read_text"));
        assertFalse(ToolConsent.needsConsent("mp_file_list"));
        assertFalse(ToolConsent.needsConsent("mp_apk_info"));
        assertFalse(ToolConsent.needsConsent("mp_apk_security_scan"));
        assertTrue(ToolConsent.needsConsent("mp_file_write_text"));
        assertTrue(ToolConsent.needsConsent("mp_file_delete"));
        assertTrue(ToolConsent.needsConsent("mp_zip_extract"));
        assertTrue(ToolConsent.needsConsent("mp_apk_build"));
        assertTrue(ToolConsent.needsConsent("mp_apk_install"));
        assertTrue(ToolConsent.needsConsent("mp_dex_decompile"));
    }

    @Test
    public void anUnknownNameIsTreatedAsTheStrictestKind() {
        assertEquals("build", ToolConsent.kind("mp_something_new"));
        assertEquals("build", ToolConsent.kind(null));
        assertTrue(ToolConsent.needsConsent("mp_something_new"));
    }

    @Test
    public void nothingThatChangesIsAllowedBeforeItIsSwitchedOn() {
        Context context = context();
        List<String> tools = new java.util.ArrayList<>();
        for (com.google.gson.JsonElement element : registry().listTools()) {
            tools.add(element.getAsJsonObject().get("name").getAsString());
        }
        assertTrue("the registry still has tools", tools.size() > 50);
        for (String tool : tools) {
            if (!ToolConsent.needsConsent(tool)) {
                assertTrue("a read tool is on: " + tool, ToolConsent.allows(context, tool));
            }
        }
        // A write tool starts off, is switched on, and goes back off.
        String write = "mp_file_write_text";
        ToolConsent.setAllowed(context, write, false);
        assertFalse(ToolConsent.allows(context, write));
        ToolConsent.setAllowed(context, write, true);
        assertTrue(ToolConsent.allows(context, write));
        ToolConsent.setAllowed(context, write, false);
        assertFalse(ToolConsent.allows(context, write));
    }

    /** The host refuses the call; the in-app assistant path is deliberately not touched. */
    private String hostCall(String tool, JsonObject args) {
        Context context = context();
        McpProtocol protocol = new McpProtocol(registry(), "test", McpPrefs.getHome(context).getPath(), context);
        JsonObject params = new JsonObject();
        params.addProperty("name", tool);
        params.add("arguments", args);
        JsonObject request = new JsonObject();
        request.addProperty("jsonrpc", "2.0");
        request.addProperty("id", 1);
        request.addProperty("method", "tools/call");
        request.add("params", params);
        com.google.gson.JsonElement[] out = protocol.handle(new com.google.gson.JsonElement[] {request}, "s1");
        return out.length == 0 ? "" : out[0].toString();
    }

    @Test
    public void theHostRefusesAWriteToolUntilItIsSwitchedOn() {
        Context context = context();
        ToolConsent.setAllowed(context, "mp_file_write_text", false);
        JsonObject args = new JsonObject();
        args.addProperty("path", "notes.txt");
        args.addProperty("content", "hello");
        String refused = hostCall("mp_file_write_text", args);
        assertTrue(refused, refused.contains("mp_file_write_text"));
        assertTrue("it says it is switched off: " + refused, refused.contains("switched off"));
        assertTrue("it says nothing changed: " + refused, refused.contains("Nothing was changed"));

        ToolConsent.setAllowed(context, "mp_file_write_text", true);
        String allowed = hostCall("mp_file_write_text", args);
        assertFalse("once switched on the host no longer refuses it: " + allowed,
                allowed.contains("switched off"));
    }

    @Test
    public void theHostLetsAReadToolThroughWithNoSwitchAtAll() {
        JsonObject args = new JsonObject();
        String answer = hostCall("mp_file_list_roots", args);
        assertFalse(answer.contains("switched off"));
    }

    @Test
    public void theInAppAssistantPathIsNotGated() {
        // The chat calls the registry directly; that path must behave exactly as in 3.4.3.
        Context context = context();
        ToolConsent.setAllowed(context, "mp_file_list_roots", false);
        JsonObject result = registry().call("mp_file_list_roots", new JsonObject());
        assertFalse("the registry itself does not refuse: " + result,
                result.toString().contains("switched off"));
    }

    @Test
    public void theRefusalTellsTheUserWhereToTurnItOn() {
        String line = ToolConsent.refusal("mp_apk_build");
        assertTrue(line.contains("mp_apk_build"));
        assertTrue(line.contains("MCP settings"));
        assertTrue(line.contains("build"));
    }

    @Test
    public void switchingOnEverythingThenOffAgainTouchesOnlyWhatNeedsASwitch() {
        Context context = context();
        List<String> tools = List.of("mp_file_read_text", "mp_file_write_text", "mp_apk_build");
        ToolConsent.setAll(context, tools, true);
        assertTrue(ToolConsent.allows(context, "mp_file_write_text"));
        assertTrue(ToolConsent.allows(context, "mp_apk_build"));
        assertEquals(3, ToolConsent.allowedCount(context, tools));
        ToolConsent.setAll(context, tools, false);
        assertFalse(ToolConsent.allows(context, "mp_file_write_text"));
        assertTrue("a read tool stays on", ToolConsent.allows(context, "mp_file_read_text"));
    }
}
