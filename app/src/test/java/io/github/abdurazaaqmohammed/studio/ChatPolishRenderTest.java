package io.github.abdurazaaqmohammed.studio;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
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
import java.lang.reflect.Method;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.agent.AiAgentActivity;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;

/**
 * Renders the assistant chat at 720x1600 in Arabic so the avatars, the timestamps,
 * the grouping and the empty state can be looked at instead of trusted.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class ChatPolishRenderTest {

    private static void pin() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_api_key").remove("agent_base_url").remove("agent_model").commit();
    }

    @Test
    @Config(sdk = 35, qualifiers = "en-rUS-w360dp-h800dp-night-xhdpi")
    public void englishChat() throws Exception {
        renderChat("chat-empty-en", "chat-turn-en",
                "How do I read AndroidManifest.xml from inside an APK?",
                "Open the APK in the browser, then More, then decompile with REAndroid APKEditor. "
                        + "When it finishes, AndroidManifest.xml is inside the resources folder.",
                "Can I edit it after that?",
                "Yes, in the text editor, with a before/after diff and an undo button.");
    }

    @Test
    public void emptyStateAndOneTurn() throws Exception {
        renderChat("chat-empty-ar", "chat-turn-ar",
                "كيف أقرأ AndroidManifest.xml من داخل APK؟",
                "افتح ملف APK من المتصفح، ثم المزيد، ثم تفكيك (REAndroid APKEditor). "
                        + "بعد انتهاء الفك ستجد AndroidManifest.xml داخل مجلد الموارد.",
                "وبعدها أستطيع تعديله؟",
                "نعم، من محرر النصوص مع مقارنة قبل/بعد وزر تراجع.");
    }

    @Test
    public void toolsHub() {
        pin();
        try (ActivityScenario<io.github.abdurazaaqmohammed.feature.system.ToolsHubActivity> scenario =
                     ActivityScenario.launch(io.github.abdurazaaqmohammed.feature.system.ToolsHubActivity.class)) {
            scenario.onActivity(activity -> draw(activity, "tools-hub-ar"));
        }
    }

    private void renderChat(String emptyName, String turnName, String q1, String a1, String q2, String a2) {
        pin();
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    draw(activity, emptyName);

                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    Method bubble = fragment.getClass()
                            .getDeclaredMethod("addBubble", String.class, boolean.class);
                    bubble.setAccessible(true);
                    bubble.invoke(fragment, q1, true);
                    bubble.invoke(fragment, a1, false);
                    bubble.invoke(fragment, q2, true);
                    bubble.invoke(fragment, a2, false);

                    Method tool = fragment.getClass().getDeclaredMethod("addTool", String.class);
                    tool.setAccessible(true);
                    tool.invoke(fragment, "read_file res/AndroidManifest.xml");

                    draw(activity, turnName);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    private static View size(Activity a) {
        View root = a.getWindow().getDecorView();
        int width = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 2; i++) {
            root.measure(width, height);
            root.layout(0, 0, 720, 1600);
        }
        return root;
    }

    private static void draw(Activity a, String name) {
        View root = size(a);
        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        forceRedraw(root);
        root.draw(canvas);
        File file = new File("build/renders/" + name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void forceRedraw(View view) {
        view.invalidate();
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) forceRedraw(group.getChildAt(i));
        }
    }
}
