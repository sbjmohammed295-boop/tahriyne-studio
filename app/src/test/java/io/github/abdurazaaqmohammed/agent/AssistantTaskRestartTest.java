package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.widget.EditText;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * Leaving the screen and coming back. The pending change has to survive the rebuild, an interrupted
 * write has to be told apart from a finished one, and "what are you doing?" has to be answered from
 * what the app saved rather than by a model that never heard of the task.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantTaskRestartTest {

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private Context context;
    private File project;

    private static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursive(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    @Before
    public void setUp() throws Exception {
        context = ApplicationProvider.getApplicationContext();
        AssistantApproval.clear();
        deleteRecursive(new File(context.getNoBackupFilesDir(), "assistant-threads-v1"));
        new AssistantTaskJournal(context).clear();
        project = Files.createTempDirectory("restart-project").toFile();
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), ORIGINAL, StandardCharsets.UTF_8);
    }

    /** Puts a journal entry on disk the way the screen does, then forgets the in-memory pending. */
    private void seed(AssistantTaskJournal.Phase phase) {
        AssistantApprovalFlow.Offered offer = AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"app_name\",\"value\":\"Tahriyne\"}",
                project.getAbsolutePath());
        assertTrue("an offer was derived", offer.offered());
        AssistantApproval.Pending call = AssistantApproval.peek();
        assertNotNull(call);
        new AssistantTaskJournal(context).write(new AssistantTaskJournal.Entry(call.projectDir,
                call.fileRel, call.preview, call.expectedSha256, call.newContent, phase.name(),
                call.createdAt, System.currentTimeMillis(), null));
        AssistantApproval.clear();
        assertNull("the rebuild starts with nothing in memory", AssistantApproval.peek());
    }

    @Test
    public void aWaitingChangeIsBackAfterTheScreenIsRebuilt() {
        seed(AssistantTaskJournal.Phase.OFFERED);
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                AssistantApproval.Pending restored = AssistantApproval.peek();
                assertNotNull("the waiting change was restored on screen open", restored);
                assertEquals(project.getAbsolutePath(), restored.projectDir);
                assertEquals("res/values/strings.xml", restored.fileRel);
            });
        }
    }

    @Test
    public void anInterruptedWriteIsMarkedAndNotOffered() {
        seed(AssistantTaskJournal.Phase.APPLYING);
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                assertNull("an interrupted write is never offered again", AssistantApproval.peek());
                AssistantTaskJournal.Entry entry = new AssistantTaskJournal(activity).read();
                assertNotNull(entry);
                assertEquals("INTERRUPTED", entry.phase());
            });
        }
    }

    @Test
    public void aStatusQuestionIsAnsweredLocallyWithoutAskingTheModel() throws Exception {
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            final String[] answered = new String[1];
            scenario.onActivity(activity -> {
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    Field inputField = fragment.getClass().getDeclaredField("input");
                    inputField.setAccessible(true);
                    EditText input = (EditText) inputField.get(fragment);
                    input.setText("شنو كدير؟");
                    Method send = fragment.getClass().getDeclaredMethod("onSend");
                    send.setAccessible(true);
                    send.invoke(fragment);
                    Field turnsField = fragment.getClass().getDeclaredField("turns");
                    turnsField.setAccessible(true);
                    java.util.List<?> turns = (java.util.List<?>) turnsField.get(fragment);
                    for (Object turn : turns) {
                        AssistantThreadStore.Message message = (AssistantThreadStore.Message) turn;
                        if ("assistant".equals(message.role())) answered[0] = message.text();
                    }
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
            assertNotNull("the question was answered without a model", answered[0]);
            assertEquals(context.getString(R.string.studio_status_idle), answered[0]);
        }
    }
}
