package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Every tool screen is opened, empty, with nothing configured and no project loaded, and has to
 * survive it.
 *
 * <p>This is the closest a build machine gets to "open the screen and see": Robolectric builds the
 * activity, runs onCreate and lays the views out. It does not prove the screen looks right or that
 * a button works on his phone, and it does not touch the file system beyond a temp folder. What it
 * does prove is that opening any of these screens with no project, no key and no network does not
 * throw, which is the crash he asked about.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ScreensSmokeTest {

    private static void opens(Class<? extends android.app.Activity> screen) {
        // An explicit intent: these screens are not launchers, and ActivityScenario's default
        // launcher intent would fail to resolve before the screen ever runs.
        android.content.Intent intent = new android.content.Intent(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(), screen);
        try (ActivityScenario<? extends android.app.Activity> scenario = ActivityScenario.launch(intent)) {
            try {
                scenario.onActivity(activity -> {
                    assertNotNull(activity);
                    assertNotNull("a screen with no content view is a blank crash",
                            activity.findViewById(android.R.id.content));
                });
            } catch (NullPointerException closedItself) {
                // A screen that needs a project says so and finishes on purpose; that is the
                // behaviour being kept, not a crash.
                assertTrue(closedItself.getMessage() == null
                        || closedItself.getMessage().contains("destroyed"));
            }
        }
    }

    @Test
    public void scanReportOpensWithNoPath() {
        opens(ScanReportActivity.class);
    }

    @Test
    public void councilOpensWithNoProviderChosen() {
        opens(CouncilActivity.class);
    }

    @Test
    public void webCheckOpensWithNoUrl() {
        opens(WebCheckActivity.class);
    }

    @Test
    public void agentSettingsOpensWithNoKey() {
        opens(AgentSettingsActivity.class);
    }

    @Test
    public void projectToolsOpensWithNoProject() {
        opens(ProjectToolsActivity.class);
    }

    @Test
    public void smaliMaxOpensWithNoProject() {
        opens(SmaliMaxActivity.class);
    }

    @Test
    public void projectBrowserOpensWithNoProject() {
        opens(ProjectBrowserActivity.class);
    }

    @Test
    public void crashLogOpensWithNothingLogged() {
        opens(CrashLogActivity.class);
    }

    @Test
    public void agentLogOpensWithNothingRunning() {
        opens(AgentLogActivity.class);
    }

    @Test
    public void editPlanOpensWithNoPlan() {
        opens(EditPlanActivity.class);
    }

    @Test
    public void imageReskinOpensWithNoProject() {
        opens(ImageReskinActivity.class);
    }

    @Test
    public void manifestEditorOpensWithNoProject() {
        opens(ManifestEditorActivity.class);
    }

    @Test
    public void resourceEditorOpensWithNoProject() {
        opens(ResourceEditorActivity.class);
    }

    @Test
    public void toolsCenterOpensWithNothingConfigured() {
        opens(io.github.abdurazaaqmohammed.mcp.McpServerActivity.class);
    }

    @Test
    public void studioHomeOpens() {
        opens(io.github.abdurazaaqmohammed.studio.StudioHomeActivity.class);
    }

    @Test
    public void problemsScreenOpensWithNothingLogged() {
        opens(io.github.abdurazaaqmohammed.studio.ProblemsActivity.class);
    }

    /**
     * The screens he reaches first, opened with a real project on disk: a folder with one smali
     * file and one xml, set the way the decompiler sets it. This is the "null project" case the
     * empty screens never exercise.
     */
    @Test
    public void theProjectScreensOpenWithARealProject() throws Exception {
        java.io.File project = java.nio.file.Files.createTempDirectory("studio-project").toFile();
        java.io.File smaliDir = new java.io.File(project, "smali/com/example");
        assertTrue(smaliDir.mkdirs());
        java.io.File smali = new java.io.File(smaliDir, "Main.smali");
        try (java.io.FileWriter writer = new java.io.FileWriter(smali)) {
            writer.write(".class public Lcom/example/Main;\n"
                    + ".super Ljava/lang/Object;\n"
                    + ".method public static main()V\n"
                    + "    .locals 1\n"
                    + "    const-string v0, \"hi\"\n"
                    + "    return-void\n"
                    + ".end method\n");
        }
        java.io.File xml = new java.io.File(project, "AndroidManifest.xml");
        try (java.io.FileWriter writer = new java.io.FileWriter(xml)) {
            writer.write("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                    + "package=\"com.example\"><application android:label=\"x\"/></manifest>");
        }
        android.content.Context context =
                androidx.test.core.app.ApplicationProvider.getApplicationContext();
        AssistantProject.set(context, project, "/tmp/source.apk", 1);
        AssistantProject.setOpenFile(context, smali.getAbsolutePath());
        try {
            opens(ProjectBrowserActivity.class);
            opens(ProjectToolsActivity.class);
            opens(SmaliMaxActivity.class);
            opens(ManifestEditorActivity.class);
            assertNotNull("the project is still readable after the screens opened",
                    AssistantProject.source(context));
        } finally {
            AssistantProject.clear(context);
            deleteTree(project);
        }
    }

    private static void deleteTree(java.io.File file) {
        java.io.File[] children = file.listFiles();
        if (children != null) for (java.io.File child : children) deleteTree(child);
        file.delete();
    }
}
