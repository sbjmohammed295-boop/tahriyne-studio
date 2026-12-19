package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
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

/**
 * Renders what he actually sees for the three surfaces this slice touches: a follow-up answered
 * from the app's ledger, and the confirmation for a picked file and a picked folder.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class StudioLedgerSelectionRenderTest {

    private static void pin() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_api_key").remove("agent_base_url").remove("agent_model").commit();
    }

    private static File project() throws Exception {
        File project = new File(Files.createTempDirectory("render-fixture").toFile(), "DemoApp");
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(),
                "<resources><string name=\"app_name\">Fixture</string></resources>", StandardCharsets.UTF_8);
        return project;
    }

    @Test
    public void aFollowUpAnsweredFromTheLedger() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        File project = project();
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);
        AssistantProject.setKind(context, "java folder");
        AssistantActionLedger.clear(context);
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis() - 60_000, "APPLIED", "DemoApp", "res/values/strings.xml",
                null, project.getAbsolutePath()));
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis() - 300_000, "OFFERED", "DemoApp", "res/values/strings.xml",
                null, project.getAbsolutePath()));

        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = fragment(activity);
                    type(fragment, "علاش كتنسى كل شي");
                    send(fragment);
                    draw(activity, "chat-ar-ledger");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        AssistantProject.clear(context);
        AssistantActionLedger.clear(context);
    }

    @Test
    public void aPickedFileIsConfirmedHonestly() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        AssistantProject.clear(context);
        AssistantSelectionStore.clear(context);
        File picked = new File(project(), "notes.txt");
        Files.writeString(picked.toPath(), "hello", StandardCharsets.UTF_8);
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = fragment(activity);
                    Method record = fragment.getClass().getDeclaredMethod("recordSelection",
                            android.net.Uri.class, boolean.class);
                    record.setAccessible(true);
                    record.invoke(fragment, android.net.Uri.fromFile(picked), false);
                    draw(activity, "chat-ar-selection-file");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        AssistantSelectionStore.clear(context);
    }

    @Test
    public void aPickedFolderIsConfirmedHonestly() throws Exception {
        pin();
        Context context = ApplicationProvider.getApplicationContext();
        AssistantProject.clear(context);
        AssistantSelectionStore.clear(context);
        File folder = new File(project(), "sources");
        assertTrue(folder.mkdirs());
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = fragment(activity);
                    Method record = fragment.getClass().getDeclaredMethod("recordSelection",
                            android.net.Uri.class, boolean.class);
                    record.setAccessible(true);
                    record.invoke(fragment, android.net.Uri.fromFile(folder), true);
                    draw(activity, "chat-ar-selection-folder");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        AssistantSelectionStore.clear(context);
    }

    private static Object fragment(AiAgentActivity activity) {
        Object fragment = activity.getSupportFragmentManager()
                .findFragmentById(R.id.studio_assistant_full_host);
        assertNotNull(fragment);
        return fragment;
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

    private static void draw(AiAgentActivity activity, String name) {
        View root = activity.getWindow().getDecorView();
        int width = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 2; i++) {
            root.measure(width, height);
            root.layout(0, 0, 720, 1600);
        }
        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File file = new File("build/renders/" + name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }
}
