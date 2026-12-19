package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.EditText;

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
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;
import io.github.abdurazaaqmohammed.ui.editor.TextEditorActivity;

/**
 * Renders the mini panel (the docked sheet over the editor) answering a follow-up from the
 * app's own ledger, so the panel is looked at instead of trusted. JVM render of the real views.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class StudioMiniPanelRenderTest {

    private static void pin() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_api_key").remove("agent_base_url").remove("agent_model").commit();
    }

    private static File fixture() throws Exception {
        File project = new File(Files.createTempDirectory("panel-fixture").toFile(), "DemoApp");
        File src = new File(project, "src");
        assertTrue(src.mkdirs());
        File file = new File(src, "Main.java");
        Files.writeString(file.toPath(),
                "public class Main {\n    static final String NAME = \"Fixture\";\n}\n",
                StandardCharsets.UTF_8);
        return file;
    }

    @Test
    public void theMiniPanelAnswersAFollowUpFromTheLedger() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        File file = fixture();
        File project = file.getParentFile().getParentFile();
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);
        AssistantProject.setKind(context, "java folder");
        AssistantActionLedger.clear(context);
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis() - 300_000, "OFFERED", "DemoApp", "src/Main.java",
                null, project.getAbsolutePath()));
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis() - 60_000, "APPLIED", "DemoApp", "src/Main.java",
                null, project.getAbsolutePath()));

        Intent editor = new Intent(context, TextEditorActivity.class);
        editor.putExtra("path", file.getAbsolutePath());
        try (ActivityScenario<TextEditorActivity> scenario = ActivityScenario.launch(editor)) {
            scenario.onActivity(activity -> {
                try {
                    // The real path: the bubble in the editor opens the docked panel.
                    size(activity);
                    View button = activity.findViewById(R.id.studio_assistant_button);
                    assertNotNull("floating bubble", button);
                    assertTrue("bubble opens the panel", button.performClick());
                    org.robolectric.shadows.ShadowLooper loop =
                            org.robolectric.shadow.api.Shadow.extract(android.os.Looper.getMainLooper());
                    loop.idleFor(java.time.Duration.ofSeconds(1));
                    size(activity);
                    activity.getSupportFragmentManager().executePendingTransactions();

                    View content = activity.findViewById(android.R.id.content);
                    Object sheet = content.getTag(R.id.studio_assistant_sheet);
                    assertNotNull("mini panel docked", sheet);
                    Field chatField = sheet.getClass().getDeclaredField("chat");
                    chatField.setAccessible(true);
                    Object fragment = chatField.get(sheet);
                    assertNotNull(fragment);

                    type(fragment, "علاش كتنسى كل شي");
                    send(fragment);
                    draw(activity, "mini-panel-ar-ledger");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        AssistantProject.clear(context);
        AssistantActionLedger.clear(context);
    }

    private static void type(Object fragment, String message) throws Exception {
        Field input = fragment.getClass().getDeclaredField("input");
        input.setAccessible(true);
        ((EditText) input.get(fragment)).setText(message);
    }

    private static void send(Object fragment) throws Exception {
        Method send = fragment.getClass().getDeclaredMethod("onSend");
        send.setAccessible(true);
        send.invoke(fragment);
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
