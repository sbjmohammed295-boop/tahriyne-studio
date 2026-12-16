package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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

    /**
     * He decompiled an APK, asked the assistant about it, and got "no file is open in the editor,
     * open one first" followed by a menu of options. A screen that has just produced a project must
     * therefore hand the assistant every project tool, with no file open at all.
     */
    @Test
    public void aDecompileScreenWithNothingOpenStillHasEveryProjectTool() {
        JsonArray tools = registry().openAiTools(AssistantTools.groupsFor(
                "io.github.abdurazaaqmohammed.agent.DecompileEngineActivity", null));
        String wire = tools.toString();
        for (String needed : new String[]{"mp_project_info", "mp_project_search", "mp_project_write_text",
                "mp_file_read_text", "mp_file_list", "mp_dex_decompile"}) {
            assertTrue(needed + " is on the decompile screen", wire.contains("\"" + needed + "\""));
        }
        JsonArray browser = registry().openAiTools(AssistantTools.groupsFor(
                "io.github.abdurazaaqmohammed.agent.ProjectBrowserActivity", null));
        assertTrue("the project browser has them too",
                browser.toString().contains("mp_project_write_text"));
    }

    /**
     * With a project attached and nothing open in an editor, the assistant must be able to read a
     * file by the path it naturally holds: relative to the project folder.
     */
    @Test
    public void aProjectRelativePathReadsWithNoFileOpen() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        OpenFileBridge.clear();
        File project = new File(McpPrefs.getHome(context), "projects/roundtrip");
        File smali = new File(project, "smali/com/example/Foo.smali");
        assertTrue(smali.getParentFile().isDirectory() || smali.getParentFile().mkdirs());
        Files.write(smali.toPath(),
                ".class public Lcom/example/Foo;\n".getBytes(StandardCharsets.UTF_8));
        AssistantProject.set(context, project, "demo.apk", 1);
        AssistantProject.setKind(context, "smali project");
        try {
            McpToolRegistry registry = registry();

            JsonObject args = new JsonObject();
            args.addProperty("path", "smali/com/example/Foo.smali");
            JsonObject read = registry.call("mp_file_read_text", args);
            assertFalse("the read succeeded: " + read, read.has("isError"));
            assertTrue(read.toString(), read.toString().contains("Lcom/example/Foo;"));

            JsonObject info = registry.call("mp_project_info", new JsonObject());
            assertFalse("the project is attached: " + info, info.has("isError"));
            assertTrue(info.toString(), info.toString().contains("smali/com/example/Foo.smali"));
        } finally {
            AssistantProject.clear(context);
            OpenFileBridge.clear();
        }
    }

    /** The old answer sent him to open a file. The tool itself must now say where to look instead. */
    @Test
    public void nothingOpenPointsAtTheProjectInsteadOfAskingHimToOpenAFile() {
        OpenFileBridge.clear();
        JsonObject result = registry().call("mp_open_file_read", new JsonObject());
        String text = result.toString();
        assertTrue("it is still an error", result.has("isError"));
        assertTrue(text, text.contains("mp_project_info"));
        assertTrue(text, text.contains("mp_file_read_text"));
        assertFalse("it must not send him to open a file", text.contains("Open the file first"));
    }
}
