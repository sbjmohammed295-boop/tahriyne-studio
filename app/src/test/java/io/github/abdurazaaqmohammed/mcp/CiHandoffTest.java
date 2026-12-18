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
 * The CI handoff: it writes a real workflow, packs the project, and says what it cannot do.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class CiHandoffTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private McpToolRegistry registry() {
        Context context = context();
        return new McpToolRegistry(new McpToolContext(context,
                new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context))));
    }

    private File project() throws Exception {
        File project = Files.createTempDirectory("ci-project").toFile();
        Files.writeString(new File(project, "settings.gradle").toPath(), "rootProject.name = 'demo'\n");
        File app = new File(project, "app");
        assertTrue(app.mkdirs());
        Files.writeString(new File(app, "build.gradle").toPath(), "// app\n");
        return project;
    }

    @Test
    public void theWorkflowIsARealGradleWorkflowWithNoSecrets() {
        String yaml = CiHandoff.workflow();
        assertTrue(yaml.contains("actions/checkout"));
        assertTrue(yaml.contains("actions/setup-java"));
        assertTrue(yaml.contains("./gradlew assembleDebug"));
        assertTrue(yaml.contains("actions/upload-artifact"));
        assertTrue("no token, no secret, nothing to leak: " + yaml,
                !yaml.toLowerCase(java.util.Locale.ROOT).contains("token"));
        assertTrue(!yaml.toLowerCase(java.util.Locale.ROOT).contains("secrets."));
    }

    @Test
    public void theWorkflowIsWrittenWhereActionsFindsIt() throws Exception {
        File project = project();
        try {
            File written = CiHandoff.writeWorkflow(project);
            assertTrue(written.isFile());
            assertTrue(written.getPath().replace('\\', '/').contains(".github/workflows/"));
            assertTrue(Files.readString(written.toPath()).contains("studio-build"));
        } finally {
            deleteTree(project);
        }
    }

    @Test
    public void theBundleHasTheProjectAndSkipsTheBuildFolder() throws Exception {
        File project = project();
        File out = File.createTempFile("ci-bundle", ".zip");
        try {
            assertTrue(new File(new File(project, "build"), "junk.txt").getParentFile().mkdirs());
            Files.writeString(new File(new File(project, "build"), "junk.txt").toPath(), "skip me");
            File zip = CiHandoff.bundle(project, out);
            assertTrue(zip.isFile() && zip.length() > 0);
            java.util.List<String> names = new java.util.ArrayList<>();
            try (java.util.zip.ZipFile read = new java.util.zip.ZipFile(zip)) {
                read.stream().forEach(entry -> names.add(entry.getName()));
            }
            assertTrue("the settings file is in the zip: " + names, names.contains("settings.gradle"));
            assertTrue("the app module is in the zip: " + names, names.contains("app/build.gradle"));
            assertTrue("a build folder is not shipped: " + names, !names.contains("build/junk.txt"));
        } finally {
            deleteTree(project);
            out.delete();
        }
    }

    @Test
    public void theToolSaysPlainlyWhatItCannotDo() throws Exception {
        File project = project();
        try {
            JsonObject args = new JsonObject();
            args.addProperty("project", project.getAbsolutePath());
            JsonObject result = registry().call("mp_host_ci_handoff", args);
            assertNotNull(result);
            String text = result.toString();
            assertTrue(text, text.contains("cannot"));
            assertTrue("it says it does not push: " + text, text.contains("push to GitHub"));
            assertTrue("it gives the user the steps: " + text, text.contains("git push"));
            assertTrue("it names the zip it packed: " + text, text.contains("zip"));
        } finally {
            deleteTree(project);
        }
    }

    @Test
    public void aMissingProjectIsAToolError() {
        JsonObject args = new JsonObject();
        args.addProperty("project", "/definitely-not-here-3f9a");
        String text = registry().call("mp_host_ci_handoff", args).toString();
        assertTrue(text, text.contains("No project folder"));
    }

    @Test
    public void theHandoffNeedsAConsentSwitch() {
        assertTrue(ToolConsent.needsConsent("mp_host_ci_handoff"));
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
