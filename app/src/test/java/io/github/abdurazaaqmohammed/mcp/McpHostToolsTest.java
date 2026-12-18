package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.google.gson.JsonObject;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;

/**
 * The host build tools: they copy before they build, they refuse politely, and they never claim a
 * build they did not make.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class McpHostToolsTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private McpToolRegistry registry() {
        Context context = context();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    @Test
    public void theTwoHostToolsAreInTheRegistryAndNeedAConsentSwitch() {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (com.google.gson.JsonElement element : registry().listTools()) {
            names.add(element.getAsJsonObject().get("name").getAsString());
        }
        assertTrue(names.contains("mp_host_rebuild"));
        assertTrue(names.contains("mp_host_decompile_class"));
        assertTrue("a build tool needs switching on", ToolConsent.needsConsent("mp_host_rebuild"));
        assertTrue("a decompile tool needs switching on", ToolConsent.needsConsent("mp_host_decompile_class"));
    }

    @Test
    public void theCopyIsMadeAndTheOriginalIsNotTouched() throws Exception {
        File project = Files.createTempDirectory("host-project").toFile();
        File inner = new File(project, "smali");
        assertTrue(inner.mkdirs());
        File source = new File(inner, "Main.smali");
        Files.writeString(source.toPath(), ".class public Lcom/example/Main;\n");
        long before = source.length();
        try {
            File copy = McpHostTools.copyToCache(context(), project);
            assertNotNull(copy);
            assertTrue(copy.isDirectory());
            File copied = new File(new File(copy, "smali"), "Main.smali");
            assertTrue("the file was copied", copied.isFile());
            assertEquals(before, copied.length());
            assertFalse("the copy is in the app cache, not beside the original",
                    copy.getParentFile().getAbsolutePath().equals(project.getParentFile().getAbsolutePath()));
            assertEquals("the original is untouched", before, source.length());
        } finally {
            deleteTree(project);
        }
    }

    @Test
    public void aMissingProjectIsAToolErrorNotACrash() {
        JsonObject args = new JsonObject();
        args.addProperty("project", "/definitely-not-here-3f9a");
        JsonObject result = registry().call("mp_host_rebuild", args);
        assertNotNull(result);
        assertTrue(result.toString(), result.toString().contains("No project folder"));
    }

    @Test
    public void aProjectWithNoDexSaysToDecompileFirst() throws Exception {
        File project = Files.createTempDirectory("host-project").toFile();
        try {
            JsonObject args = new JsonObject();
            args.addProperty("project", project.getAbsolutePath());
            args.addProperty("class", "com.example.Main");
            JsonObject result = registry().call("mp_host_decompile_class", args);
            String text = result.toString();
            assertTrue(text, text.contains("No .dex files"));
            assertTrue("it says what to do next: " + text, text.contains("Decompile the APK first"));
        } finally {
            deleteTree(project);
        }
    }

    @Test
    public void theSha256OfAFileIsTheOneTheFileHas() throws Exception {
        File file = Files.createTempFile("host", ".bin").toFile();
        try {
            Files.writeString(file.toPath(), "hello");
            // sha256("hello")
            assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                    McpHostTools.sha256(file));
        } finally {
            file.delete();
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
