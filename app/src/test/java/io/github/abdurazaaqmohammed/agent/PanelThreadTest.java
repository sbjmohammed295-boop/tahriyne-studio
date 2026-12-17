package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;
import modder.hub.dexeditor.activity.DexEditorActivity;

/**
 * The panel he actually uses used to wipe its conversation. The screen in his screenshot is
 * the Dex editor's package list, which hands the chat no open file at all, so the panel had
 * no thread target and nothing was ever written.
 *
 * <p>This drives the real path: open that screen, press the assistant button, hold a
 * conversation, leave, come back, and press it again.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class PanelThreadTest {

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursive(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static void settleStore() {
        try {
            var field = AssistantChatFragment.class.getDeclaredField("THREAD_IO");
            field.setAccessible(true);
            ((ExecutorService) field.get(null)).submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (ReflectiveOperationException | java.util.concurrent.ExecutionException
                 | java.util.concurrent.TimeoutException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void idleMain() {
        ((org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(Looper.getMainLooper())).idle();
    }

    private static Object chatPanel(DexEditorActivity activity) {
        var chat = activity.getSupportFragmentManager().findFragmentByTag("studio-chat-panel");
        assertNotNull("the panel exists", chat);
        return chat;
    }

    private static String targetKey(Object chat) throws ReflectiveOperationException {
        Field field = chat.getClass().getDeclaredField("threadTarget");
        field.setAccessible(true);
        Object target = field.get(chat);
        assertNotNull("the panel has a thread target", target);
        return (String) target.getClass().getMethod("key").invoke(target);
    }

    private static void say(Object chat, String role, String text) {
        try {
            Method record = chat.getClass()
                    .getDeclaredMethod("recordTurn", String.class, String.class, String.class);
            record.setAccessible(true);
            record.invoke(chat, role, text, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> turns(Object chat) {
        try {
            Field field = chat.getClass().getDeclaredField("turns");
            field.setAccessible(true);
            return new ArrayList<>((List<Object>) field.get(chat));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static String textOf(Object message) {
        try {
            return (String) message.getClass().getMethod("text").invoke(message);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Intent launchOn(Context app, File dex) {
        Intent launch = new Intent(app, DexEditorActivity.class);
        launch.putStringArrayListExtra("SelectedDexFiles", new ArrayList<>(List.of(dex.getPath())));
        return launch;
    }

    private static File dex(Context app) throws Exception {
        File dex = File.createTempFile("studio-panel-", ".dex", app.getCacheDir());
        try (var in = PanelThreadTest.class.getResourceAsStream("/studio/counter.dex");
             var out = new FileOutputStream(dex)) {
            assertNotNull(in);
            in.transferTo(out);
        }
        return dex;
    }

    @Test
    public void thePanelKeepsItsConversationOnAScreenWithNoOpenFile() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(app, BuiltInThemes.DARK_ID);
        PreferenceManager.getDefaultSharedPreferences(app).edit()
                .remove("floating_assistant_on").remove("studio_assistant_right")
                .remove("studio_assistant_fraction").remove("agent_api_key").remove("agent_base_url").commit();
        deleteRecursive(new File(app.getNoBackupFilesDir(), "assistant-threads-v1"));
        AssistantProject.clear(app);
        File dex = dex(app);
        String key;

        try (var scenario = ActivityScenario.<DexEditorActivity>launch(launchOn(app, dex))) {
            final String[] opened = new String[1];
            scenario.onActivity(a -> {
                assertNull("this screen hands the chat no open file", a.assistantContext());
                View button = a.findViewById(R.id.studio_assistant_button);
                assertNotNull(button);
                assertTrue(button.performClick());
                try {
                    Object chat = chatPanel(a);
                    opened[0] = targetKey(chat);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            settleStore();
            idleMain();
            scenario.onActivity(a -> {
                Object chat = chatPanel(a);
                say(chat, "user", "ماذا في هذا المشروع؟");
                say(chat, "assistant", "مشروع مؤقت فيه حزمة واحدة.");
            });
            settleStore();
            key = opened[0];
            // One conversation everywhere: the key no longer depends on the screen or the file,
            // because opening the assistant from another place has to continue the same chat.
            assertEquals("the panel uses the single assistant thread: " + key,
                    "studio://assistant/one", key);
        }

        // It is on disk, under that key.
        AssistantThreadStore store = new AssistantThreadStore(app);
        AssistantThreadStore.ThreadData data = store.read(new AssistantThreadStore.Target(key, "panel"));
        for (int attempt = 0; attempt < 20 && (data == null || data.messages().size() < 2); attempt++) {
            Thread.sleep(150);
            data = store.read(new AssistantThreadStore.Target(key, "panel"));
        }
        assertNotNull("the panel conversation was written", data);
        assertEquals("both turns are stored", 2, data.messages().size());
        assertEquals("ماذا في هذا المشروع؟", data.messages().get(0).text());

        // Come back to the same screen: the same conversation, not an empty one.
        try (var again = ActivityScenario.<DexEditorActivity>launch(launchOn(app, dex))) {
            again.onActivity(a -> {
                View button = a.findViewById(R.id.studio_assistant_button);
                assertNotNull(button);
                assertTrue(button.performClick());
            });
            settleStore();
            idleMain();
            again.onActivity(a -> {
                try {
                    Object chat = chatPanel(a);
                    assertEquals("the same conversation comes back", key, targetKey(chat));
                    List<Object> turns = turns(chat);
                    assertEquals("both turns came back", 2, turns.size());
                    assertEquals("ماذا في هذا المشروع؟", textOf(turns.get(0)));
                    assertEquals("مشروع مؤقت فيه حزمة واحدة.", textOf(turns.get(1)));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    @Test
    public void openingAClassTabDoesNotStartANewPanelConversation() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(app, BuiltInThemes.DARK_ID);
        deleteRecursive(new File(app.getNoBackupFilesDir(), "assistant-threads-v1"));
        AssistantProject.clear(app);
        File dex = dex(app);

        try (var scenario = ActivityScenario.<DexEditorActivity>launch(launchOn(app, dex))) {
            final String[] before = new String[1];
            scenario.onActivity(a -> {
                View button = a.findViewById(R.id.studio_assistant_button);
                assertNotNull(button);
                assertTrue(button.performClick());
                try {
                    before[0] = targetKey(chatPanel(a));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            settleStore();
            idleMain();
            // Opening a class gives the screen a file identity; the panel stays where it was.
            scenario.onActivity(a -> {
                a.addTab("studio/sample/Counter", "Counter", """
                        .class public Lstudio/sample/Counter;
                        .super Ljava/lang/Object;
                        """, 0);
                View button = a.findViewById(R.id.studio_assistant_button);
                assertTrue(button.performClick());
            });
            settleStore();
            idleMain();
            scenario.onActivity(a -> {
                assertNotNull("the tab gave the screen a file", a.assistantContext());
                try {
                    assertEquals("the panel conversation did not move when the class opened",
                            before[0], targetKey(chatPanel(a)));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    @Test
    public void theFullScreenChatStillUsesItsOwnThread() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        deleteRecursive(new File(app.getNoBackupFilesDir(), "assistant-threads-v1"));
        try (var scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(a -> {
                var chat = a.getSupportFragmentManager().findFragmentById(R.id.studio_assistant_full_host);
                assertNotNull(chat);
                try {
                    assertEquals("the full-screen chat is the same conversation",
                            "studio://assistant/one", targetKey(chat));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }
}
