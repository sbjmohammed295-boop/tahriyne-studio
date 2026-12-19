package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;

/**
 * Renders the two remaining stage surfaces in the same phone size and theme as the chat renders,
 * so the project browser and the settings screen are looked at instead of assumed.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class StudioSurfacesRenderTest {

    private static void pin() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_api_key").remove("agent_base_url").remove("agent_model").commit();
    }

    private static File project() throws Exception {
        File project = new File(Files.createTempDirectory("surface-fixture").toFile(), "DemoApp");
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(),
                "<resources><string name=\"app_name\">Fixture</string></resources>", StandardCharsets.UTF_8);
        Files.writeString(new File(project, "AndroidManifest.xml").toPath(),
                "<manifest package=\"com.example.demo\"/>", StandardCharsets.UTF_8);
        File java = new File(project, "smali/com/example");
        assertTrue(java.mkdirs());
        Files.writeString(new File(java, "Main.smali").toPath(),
                ".class public Lcom/example/Main;\n.super Ljava/lang/Object;\n", StandardCharsets.UTF_8);
        return project;
    }

    @Test
    public void theProjectBrowserOnAPhoneInArabic() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        File project = project();
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);
        AssistantProject.setKind(context, "java folder");
        Intent launch = new Intent(context, ProjectBrowserActivity.class);
        launch.putExtra("dir", project.getAbsolutePath());
        try (ActivityScenario<ProjectBrowserActivity> scenario = ActivityScenario.launch(launch)) {
            scenario.onActivity(activity -> {
                assertNotNull(activity.findViewById(android.R.id.content));
                draw(activity, "project-browser-ar");
            });
        }
        AssistantProject.clear(context);
    }

    @Test
    public void theSettingsScreenOnAPhoneInArabic() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        Intent launch = new Intent(context,
                io.github.abdurazaaqmohammed.feature.files.MainSettingsActivity.class);
        try (ActivityScenario<io.github.abdurazaaqmohammed.feature.files.MainSettingsActivity> scenario =
                     ActivityScenario.launch(launch)) {
            scenario.onActivity(activity -> draw(activity, "settings-ar"));
        }
    }

    /** The real Environment shadow throws when no volume exists; the app only needs the answer. */
    @org.robolectric.annotation.Implements(android.os.Environment.class)
    public static class AllFilesShadow extends org.robolectric.shadows.ShadowEnvironment {
        @org.robolectric.annotation.Implementation
        protected static boolean isExternalStorageManager() { return false; }
    }

    @Test
    @Config(shadows = AllFilesShadow.class)
    public void theLaunchHomeScreenOnAPhoneInArabic() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        // A populated owned fixture, so both panes can be looked at with real rows.
        File home = new File(Files.createTempDirectory("home-fixture").toFile(), "Projects");
        assertTrue(new File(home, "res/values").mkdirs());
        Files.writeString(new File(home, "res/values/strings.xml").toPath(),
                "<resources><string name=\"app_name\">Fixture</string></resources>", StandardCharsets.UTF_8);
        Files.writeString(new File(home, "notes.txt").toPath(), "read me\n", StandardCharsets.UTF_8);
        Files.writeString(new File(home, "AndroidManifest.xml").toPath(),
                "<manifest package=\"com.example.demo\"/>", StandardCharsets.UTF_8);
        assertTrue(new File(home, "DemoApp/smali").mkdirs());
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString("home1", home.getAbsolutePath())
                .putString("home2", home.getAbsolutePath()).commit();
        Intent launch = new Intent(context,
                io.github.abdurazaaqmohammed.ui.main.MainActivity.class);
        try (ActivityScenario<io.github.abdurazaaqmohammed.ui.main.MainActivity> scenario =
                     ActivityScenario.launch(launch)) {
            scenario.onActivity(activity -> {
                assertNotNull(activity.findViewById(android.R.id.content));
                draw(activity, "launch-home-ar");
                android.widget.TextView path = activity.findViewById(
                        io.github.abdurazaaqmohammed.MPManager.R.id.currentFolderPath);
                assertNotNull("folder path label", path);
                String shown = path.getText().toString();
                assertTrue("folder name stays readable: " + shown, shown.contains("Projects"));
                assertEquals("full path is still carried",
                        home.getAbsolutePath(),
                        io.github.abdurazaaqmohammed.ui.main.UIHelper.fullTextOf(path));
            });
        }
    }

    private static void size(Activity activity) {
        View root = activity.getWindow().getDecorView();
        int width = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 2; i++) {
            root.measure(width, height);
            root.layout(0, 0, 720, 1600);
        }
    }

    private static void forceRedraw(View view) {
        view.invalidate();
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) forceRedraw(group.getChildAt(i));
        }
    }

    private static void draw(Activity activity, String name) {
        org.robolectric.shadows.ShadowLooper loop =
                org.robolectric.shadow.api.Shadow.extract(android.os.Looper.getMainLooper());
        loop.idleFor(java.time.Duration.ofSeconds(1));
        size(activity);
        View root = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        forceRedraw(root);
        root.draw(new Canvas(bitmap));
        File out = new File("build/renders/" + name + ".png");
        out.getParentFile().mkdirs();
        try (FileOutputStream stream = new FileOutputStream(out)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }
}
