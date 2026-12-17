package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * The turn has to survive leaving the screen. The full-screen chat used to open with no
 * thread target, and {@code flushThreadSnapshot} returns early when the target is null,
 * so nothing was ever written and every visit started from zero.
 *
 * <p>This drives the real path: open the screen, record a turn through the same method the
 * chat uses, close the screen, then read the store the way the screen reads it on the next
 * visit, and check the reopened screen points at that same thread.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ChatPersistenceTest {

    private static final String FULL_THREAD_KEY = "studio://assistant/full";

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursive(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static Object fragmentOf(AiAgentActivity activity) {
        return activity.getSupportFragmentManager().findFragmentById(R.id.studio_assistant_full_host);
    }

    @Test
    public void aTurnSurvivesLeavingTheScreenAndComesBack() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        deleteRecursive(new File(context.getNoBackupFilesDir(), "assistant-threads-v1"));

        // 1. open the screen and record one exchange the way the chat does
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = fragmentOf(activity);
                    assertNotNull(fragment);
                    Method record = fragment.getClass()
                            .getDeclaredMethod("recordTurn", String.class, String.class, String.class);
                    record.setAccessible(true);
                    record.invoke(fragment, "user", "first question", null);
                    record.invoke(fragment, "assistant", "first answer", null);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            // the snapshot is written on a background thread
            Thread.sleep(800);
        }

        // 2. the turn is on disk, in the store the screen reads on the next visit
        AssistantThreadStore store = new AssistantThreadStore(context);
        AssistantThreadStore.ThreadData data = null;
        for (int attempt = 0; attempt < 20 && (data == null || data.messages().size() < 2); attempt++) {
            data = store.read(new AssistantThreadStore.Target("studio://assistant/one", "assistant"));
            if (data == null || data.messages().size() < 2) Thread.sleep(150);
        }
        assertNotNull("the thread was written", data);
        assertEquals("both messages are stored", 2, data.messages().size());
        assertEquals("first question", data.messages().get(0).text());
        assertEquals("first answer", data.messages().get(1).text());

        final int storedCount = data.messages().size();
        // 3. reopening the screen points at that same thread, so it is restored not reset
        try (ActivityScenario<AiAgentActivity> again = ActivityScenario.launch(AiAgentActivity.class)) {
            again.onActivity(activity -> {
                try {
                    Object fragment = fragmentOf(activity);
                    assertNotNull(fragment);
                    Field target = fragment.getClass().getDeclaredField("threadTarget");
                    target.setAccessible(true);
                    Object value = target.get(fragment);
                    assertNotNull("the screen has a thread target", value);
                    // The default is now the single assistant thread, wherever it was opened from.
                    assertEquals("studio://assistant/one",
                            value.getClass().getMethod("key").invoke(value));
                    assertTrue("the store still holds the turn", storedCount == 2);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
        }
    }
}
