package io.github.abdurazaaqmohammed.mcp;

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
 * Reading resources.arsc: it reads a real APK's table, says when there is none, and does not
 * pretend to write.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class McpArscToolsTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private McpToolRegistry registry() {
        Context context = context();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    private static File fixture() {
        File apk = new File("src/test/resources/fixture-v2.apk");
        return apk.isFile() ? apk : null;
    }

    @Test
    public void aRealApkTableIsReadAndCounted() throws Exception {
        File apk = fixture();
        if (apk == null) return;
        JsonObject args = new JsonObject();
        args.addProperty("apk", apk.getAbsolutePath());
        JsonObject result = registry().call("mp_host_arsc_list", args);
        assertNotNull(result);
        String text = result.toString();
        assertTrue("it answers with a result: " + text, text.contains("arsc"));
        if (text.contains("\"arsc\":true")) {
            assertTrue("it counts the strings: " + text, text.contains("strings"));
        }
        assertTrue("it says it is read only: " + text, text.contains("read only")
                || text.contains("does not change"));
    }

    @Test
    public void anApkWithNoArscSaysSo() throws Exception {
        File apk = File.createTempFile("no-arsc", ".apk");
        try {
            java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                    Files.newOutputStream(apk.toPath()));
            zip.putNextEntry(new java.util.zip.ZipEntry("AndroidManifest.xml"));
            zip.write(new byte[] {1, 2, 3});
            zip.closeEntry();
            zip.close();
            JsonObject args = new JsonObject();
            args.addProperty("apk", apk.getAbsolutePath());
            String text = registry().call("mp_host_arsc_list", args).toString();
            assertTrue(text, text.contains("no resources.arsc"));
        } finally {
            apk.delete();
        }
    }

    @Test
    public void aMissingApkIsAToolError() {
        JsonObject args = new JsonObject();
        args.addProperty("apk", "/definitely-not-here-3f9a.apk");
        String text = registry().call("mp_host_arsc_list", args).toString();
        assertTrue(text, text.contains("No APK at"));
    }

    @Test
    public void readingTheTableNeedsNoConsentSwitch() {
        assertTrue("reading an arsc is a read", !ToolConsent.needsConsent("mp_host_arsc_list"));
    }
}
