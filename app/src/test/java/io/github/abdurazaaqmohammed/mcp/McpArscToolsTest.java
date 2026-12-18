package io.github.abdurazaaqmohammed.mcp;

import static org.junit.Assert.assertEquals;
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

    /**
     * The whole write path, on a real APK: patch app_name on a copy, read the new value back out of
     * the rewritten APK, and prove every other entry kept its CRC.
     */
    @Test
    public void theWritePathPatchesReadsBackAndLeavesEveryOtherEntryAlone() throws Exception {
        File apk = fixture();
        if (apk == null) return;
        File copy = File.createTempFile("arsc-source", ".apk");
        Files.copy(apk.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try {
            JsonObject args = new JsonObject();
            args.addProperty("apk", copy.getAbsolutePath());
            args.addProperty("name", "app_name");
            args.addProperty("value", "Tahriyne Patched");
            JsonObject result = registry().call("mp_host_arsc_set_string", args);
            String text = result.toString();
            assertTrue("the write path ran on the fixture: " + text,
                    !text.contains("No resource called") && !text.contains("has no resources.arsc"));
            assertTrue("the new value reads back: " + text, text.contains("Tahriyne Patched"));
            assertTrue("it names the resource: " + text, text.contains("string/app_name"));
            assertTrue("it lists what changed: " + text, text.contains("changed_entries"));
            assertTrue("it says the copy is unsigned: " + text, text.contains("unsigned"));
            assertTrue("it counted the untouched entries: " + text, text.contains("unchanged_entries"));

            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("patched_apk\\\"?:\\\"?\\\"?([^\\\"]+?)\\\"?[,}]").matcher(text);
            assertTrue("the answer names the patched file: " + text, matcher.find());
            File patched = new File(matcher.group(1).replace("\\\\", ""));
            assertTrue(patched.isFile());
            // The original is untouched.
            assertEquals(apk.length(), copy.length());
            // Every entry except resources.arsc and the dropped signature files is byte-identical.
            java.util.Map<String, Long> before = crcs(apk);
            java.util.Map<String, Long> after = crcs(patched);
            assertTrue("resources.arsc changed", !before.get("resources.arsc").equals(after.get("resources.arsc")));
            for (String name : after.keySet()) {
                if (name.equals("resources.arsc") || name.startsWith("META-INF/")) continue;
                assertTrue("entry kept its CRC: " + name, before.get(name).equals(after.get(name)));
            }
            assertTrue("the stale signature is gone", !after.containsKey("META-INF/ANDROIDD.RSA"));
            assertTrue("it names the keystore that could sign it: " + text, text.contains("signing_keystore"));
            io.github.abdurazaaqmohammed.agent.ApkScan.Report scan =
                    io.github.abdurazaaqmohammed.agent.ApkScan.scan(patched);
            assertNotNull(scan);
            assertTrue("the patched file is still a readable APK", scan.bytes > 0);
        } finally {
            copy.delete();
        }
    }

    private static java.util.Map<String, Long> crcs(File apk) throws Exception {
        java.util.Map<String, Long> out = new java.util.HashMap<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                out.put(entry.getName(), entry.getCrc());
            }
        }
        return out;
    }

    @Test
    public void patchingNeedsAConsentSwitch() {
        assertTrue(ToolConsent.needsConsent("mp_host_arsc_set_string"));
    }
}
