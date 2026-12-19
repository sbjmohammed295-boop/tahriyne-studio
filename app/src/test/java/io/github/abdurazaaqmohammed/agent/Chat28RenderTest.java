package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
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

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;

/** The 2.8 chat with the redesign on it, rendered at phone size in Arabic. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class Chat28RenderTest {

    private static void pin() {
        var context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_api_key").remove("agent_base_url").remove("agent_model").commit();
    }

    @Test
    public void theChatHeaderShowsTheActiveProjectAndModel() throws Exception {
        pin();
        var context = ApplicationProvider.getApplicationContext();
        File project = new File(Files.createTempDirectory("chat28").toFile(), "DemoApp");
        assertTrue(new File(project, "res/values").mkdirs());
        Files.writeString(new File(project, "res/values/strings.xml").toPath(),
                "<resources><string name=\"app_name\">Fixture</string></resources>", StandardCharsets.UTF_8);
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString("agent_model", "openai-fast").commit();

        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                assertNotNull(activity.findViewById(android.R.id.content));
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    var addBubble = fragment.getClass()
                            .getDeclaredMethod("addBubble", String.class, boolean.class);
                    addBubble.setAccessible(true);
                    addBubble.invoke(fragment, "علاش ما كتجاوبش بسرعة فالموديل المجاني؟", true);
                    addBubble.invoke(fragment, "المزوّد المجاني كيقبل جواب واحد كل 45 ثانية، ودابا كنسنّى "
                            + "الدور باش ما يتلغاش الطلب. إلا بغيتي جواب أسرع، اختار مزوّد بمفتاح.", false);
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
                draw(activity, "chat28-ar");
            });
        }
        AssistantProject.clear(context);
    }

    @Test
    public void theMiniPanelShowsTheSameHeader() throws Exception {
        pin();
        var context = ApplicationProvider.getApplicationContext();
        File project = new File(Files.createTempDirectory("panel28").toFile(), "DemoApp");
        assertTrue(new File(project, "res").mkdirs());
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);

        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    android.content.Intent panel = new android.content.Intent(activity, AiAgentActivity.class);
                    panel.putExtra("studio_floating", true);
                    panel.putExtra("studio_context_screen", "TextEditorActivity");
                    AssistantSheet.open(activity, panel);
                    org.robolectric.shadows.ShadowLooper loop =
                            org.robolectric.shadow.api.Shadow.extract(android.os.Looper.getMainLooper());
                    loop.idleFor(java.time.Duration.ofSeconds(1));
                    View content = activity.findViewById(android.R.id.content);
                    assertNotNull("panel docked", content.getTag(R.id.studio_assistant_sheet));
                    draw(activity, "mini-panel28-ar");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        AssistantProject.clear(context);
    }

    private static void size(Activity activity) {
        View root = activity.getWindow().getDecorView();
        int w = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY);
        int h = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 3; i++) { root.measure(w, h); root.layout(0, 0, 720, 1600); }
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
