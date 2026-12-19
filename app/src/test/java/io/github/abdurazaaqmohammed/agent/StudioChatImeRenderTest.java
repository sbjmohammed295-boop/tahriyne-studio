package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.EditText;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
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

/**
 * Renders the full-screen chat on a small phone in Arabic, with the keyboard inset applied and a
 * change waiting for approval, so the composer, the Send button and the card can be looked at
 * instead of trusted. This is a JVM render of the real views, not a device.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class StudioChatImeRenderTest {

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private static void pin() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_api_key").remove("agent_base_url").remove("agent_model").commit();
    }

    private static void seedOffer() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        AssistantApproval.clear();
        new AssistantTaskJournal(context).clear();
        // A project name a person can read, so the card is not showing a random temp directory.
        File project = new File(Files.createTempDirectory("ime-fixture").toFile(), "DemoApp");
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), ORIGINAL, StandardCharsets.UTF_8);
        AssistantApprovalFlow.Offered offer = AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"app_name\",\"value\":\"Tahriyne Studio\"}",
                project.getAbsolutePath());
        assertTrue(offer.offered());
        AssistantApproval.Pending call = AssistantApproval.peek();
        assertNotNull(call);
        new AssistantTaskJournal(context).write(new AssistantTaskJournal.Entry(call.projectDir,
                call.fileRel, call.preview, call.expectedSha256, call.newContent,
                AssistantTaskJournal.Phase.OFFERED.name(), call.createdAt, System.currentTimeMillis(), null));
        AssistantApproval.clear();
    }

    @Test
    public void chatWithKeyboardAndPendingCard() throws Exception {
        pin();
        seedOffer();
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    Method bubble = fragment.getClass().getDeclaredMethod("addBubble", String.class, boolean.class);
                    bubble.setAccessible(true);
                    bubble.invoke(fragment, "بدّل ليا اسم التطبيق ف strings.xml", true);

                    // What he actually does: a long Arabic message, several lines, keyboard up.
                    Field inputField = fragment.getClass().getDeclaredField("input");
                    inputField.setAccessible(true);
                    EditText input = (EditText) inputField.get(fragment);
                    input.setText("بدّل ليا اسم التطبيق ف strings.xml وخليه Tahriyne Studio، "
                            + "ومن بعد شوف واش الملف تبدّل بصح ولا لا، "
                            + "وقول ليا شنو باقي خاصني ندير");
                    input.requestFocus();

                    View root = ((androidx.fragment.app.Fragment) fragment).getView();
                    assertNotNull(root);
                    ViewCompat.dispatchApplyWindowInsets(root, new WindowInsetsCompat.Builder()
                            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 600))
                            .setVisible(WindowInsetsCompat.Type.ime(), true)
                            .build());
                    draw(activity, "chat-ar-ime-pending");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
    }

    @Test
    public void chatWithKeyboardAndProgressOnly() throws Exception {
        pin();
        AssistantApproval.clear();
        new AssistantTaskJournal(ApplicationProvider.getApplicationContext()).clear();
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    Method bubble = fragment.getClass().getDeclaredMethod("addBubble", String.class, boolean.class);
                    bubble.setAccessible(true);
                    bubble.invoke(fragment, "فين وصلنا؟", true);
                    bubble.invoke(fragment, "ما كاين حتى شي حاجة كتخدم دابا، وما كاين حتى تبديل كيتسنا.", false);
                    Method working = fragment.getClass().getDeclaredMethod("showWorking", String.class);
                    working.setAccessible(true);
                    working.invoke(fragment, "mp_project_write_text · strings.xml");

                    View root = ((androidx.fragment.app.Fragment) fragment).getView();
                    assertNotNull(root);
                    ViewCompat.dispatchApplyWindowInsets(root, new WindowInsetsCompat.Builder()
                            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 600))
                            .setVisible(WindowInsetsCompat.Type.ime(), true)
                            .build());
                    draw(activity, "chat-ar-ime-progress");
                } catch (Exception error) {
                    throw new AssertionError(error);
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
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private static void forceRedraw(View view) {
        view.invalidate();
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) forceRedraw(group.getChildAt(i));
        }
    }
}
