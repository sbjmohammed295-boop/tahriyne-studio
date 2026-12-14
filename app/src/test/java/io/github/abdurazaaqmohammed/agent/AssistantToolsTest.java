package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.List;

import io.github.abdurazaaqmohammed.mcp.McpPathPolicy;
import io.github.abdurazaaqmohammed.mcp.McpPrefs;
import io.github.abdurazaaqmohammed.mcp.McpToolContext;
import io.github.abdurazaaqmohammed.mcp.McpToolRegistry;

/**
 * Two things cost the user directly: a tools array so large that every reply waits on it,
 * and a panel conversation that resets. Both are decided here, so both are held here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantToolsTest {

    private McpToolRegistry registry() {
        Context context = ApplicationProvider.getApplicationContext();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    private static int bytes(JsonArray tools) {
        return tools.toString().getBytes(StandardCharsets.UTF_8).length;
    }

    @Test
    public void aScreenOnlyPaysForTheToolsItCanUse() {
        McpToolRegistry registry = registry();
        JsonArray everything = registry.openAiTools();
        JsonArray dexEditor = registry.openAiTools(AssistantTools.groupsFor(
                "modder.hub.dexeditor.activity.DexEditorActivity", "Counter.smali"));
        JsonArray plainEditor = registry.openAiTools(AssistantTools.groupsFor(
                "io.github.abdurazaaqmohammed.ui.editor.TextEditorActivity", "notes.txt"));

        System.out.println("PAYLOAD all=" + bytes(everything) + " tools=" + everything.size()
                + " dexEditor=" + bytes(dexEditor) + " tools=" + dexEditor.size()
                + " plainEditor=" + bytes(plainEditor) + " tools=" + plainEditor.size());

        assertTrue("the whole registry is still what it was", everything.size() > 70);
        assertTrue("a screen sends far less than the whole registry", bytes(dexEditor) * 2 < bytes(everything));
        assertTrue("a plain editor sends even less", bytes(plainEditor) < bytes(dexEditor));
        assertTrue("but it is never helpless", plainEditor.size() >= 4);

        // The scoped list keeps the strict shape the strictest provider demands.
        for (JsonElement element : dexEditor) {
            var tool = element.getAsJsonObject();
            assertEquals("function", tool.get("type").getAsString());
            var function = tool.getAsJsonObject("function");
            assertTrue(function.get("description").getAsString().length() > 0);
            assertEquals("object", function.getAsJsonObject("parameters").get("type").getAsString());
            assertTrue("one line, not a paragraph",
                    function.get("description").getAsString().length() <= 120);
        }
        // The core is always there, whatever the screen.
        for (String name : McpToolRegistry.core()) {
            assertTrue(name + " is always available",
                    dexEditor.toString().contains("\"" + name + "\""));
        }
    }

    @Test
    public void theDexEditorGetsTheDexAndProjectTools() {
        List<String> groups = AssistantTools.groupsFor(
                "modder.hub.dexeditor.activity.DexEditorActivity", "Counter.smali");
        assertTrue(groups.contains(McpToolRegistry.GROUP_DEX));
        JsonArray tools = registry().openAiTools(groups);
        String wire = tools.toString();
        assertTrue(wire.contains("mp_dex_decompile"));
        assertTrue(wire.contains("mp_project_info"));
        assertTrue(wire.contains("mp_file_replace_text"));
        assertTrue("the APK rebuild tools are not on the dex screen",
                !wire.contains("mp_apk_build"));
    }

    @Test
    public void anApkScreenGetsTheApkTools() {
        List<String> groups = AssistantTools.groupsFor(
                "io.github.abdurazaaqmohammed.feature.apk.ApkEditorActivity", "base.apk");
        assertTrue(groups.contains(McpToolRegistry.GROUP_APK));
        assertTrue(registry().openAiTools(groups).toString().contains("mp_apk_build"));
    }

    @Test
    public void thePanelKeyFollowsTheScreenAndItsProjectOnly() {
        String a = AssistantTools.panelKey("DexEditorActivity", "/storage/app.apk");
        assertEquals("the same screen and project always key the same conversation",
                a, AssistantTools.panelKey("DexEditorActivity", "/storage/app.apk"));
        assertNotEquals("another project is another conversation",
                a, AssistantTools.panelKey("DexEditorActivity", "/storage/other.apk"));
        assertNotEquals("another screen is another conversation",
                a, AssistantTools.panelKey("TextEditorActivity", "/storage/app.apk"));
        assertTrue("it is a studio assistant key", a.startsWith("studio://assistant/screen/"));
        assertTrue("a screen with nothing open still keys",
                AssistantTools.panelKey("DexEditorActivity", null).endsWith("|-"));
        assertEquals("screen", AssistantTools.slug(null));
        assertEquals("dexeditoractivity", AssistantTools.slug("DexEditorActivity"));
        assertEquals("dex-editor-activity", AssistantTools.slug("Dex Editor Activity"));
    }
}
