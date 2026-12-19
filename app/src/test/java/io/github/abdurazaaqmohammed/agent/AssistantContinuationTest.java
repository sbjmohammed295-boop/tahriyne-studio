package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
 * "اكمل" is a continuation, not a yes. It has to reach the saved task and the last verified
 * checkpoint, never authorize a write, and never go to a provider as a bare word with no context.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantContinuationTest {

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private Context context;
    private File project;
    private File target;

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
        project = new File(Files.createTempDirectory("continue-fixture").toFile(), "DemoApp");
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        target = new File(res, "strings.xml");
        Files.writeString(target.toPath(), ORIGINAL, StandardCharsets.UTF_8);
    }

    private AssistantTaskJournal.Entry seed(AssistantTaskJournal.Phase phase) {
        AssistantApprovalFlow.Offered offer = AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"app_name\",\"value\":\"Tahriyne\"}",
                project.getAbsolutePath());
        assertTrue(offer.offered());
        AssistantApproval.Pending call = AssistantApproval.peek();
        assertNotNull(call);
        AssistantTaskJournal.Entry entry = new AssistantTaskJournal.Entry(call.projectDir, call.fileRel,
                call.preview, call.expectedSha256, call.newContent, phase.name(), call.createdAt,
                System.currentTimeMillis(), null);
        new AssistantTaskJournal(context).write(entry);
        AssistantApproval.clear();
        return entry;
    }

    @Test
    public void aContinuationIsNeverAnApproval() {
        for (String go : new String[]{"اكمل", "كمل", "كمّل", "أكمل", "واصل", "continue", "resume"}) {
            assertTrue(go, AssistantApproval.isContinue(go));
            assertFalse("never a yes: " + go, AssistantApproval.isApproval(go));
        }
        assertFalse(AssistantApproval.isContinue("نعم"));
        assertFalse(AssistantApproval.isContinue("كمل التعديل على strings.xml"));
    }

    @Test
    public void aBareContinueShowsTheWaitingChangeAndWritesNothing() throws Exception {
        seed(AssistantTaskJournal.Phase.OFFERED);
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    assertNotNull("the offer was restored on open", AssistantApproval.peek());
                    answer[0] = typeAndSend(activity, "اكمل");
                    assertNotNull("still waiting for an explicit yes", AssistantApproval.peek());
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(ORIGINAL, Files.readString(target.toPath(), StandardCharsets.UTF_8));
        assertEquals(context.getString(R.string.studio_continue_waiting, "res/values/strings.xml"), answer[0]);
    }

    @Test
    public void aContinueAfterAnInterruptedWriteReportsWhatTheFileSays() throws Exception {
        AssistantTaskJournal.Entry entry = seed(AssistantTaskJournal.Phase.APPLYING);
        // The write had landed before the process died: the file already holds the new content.
        Files.writeString(target.toPath(), entry.newContent(), StandardCharsets.UTF_8);
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    assertEquals("the interrupted phase is recorded truthfully", "INTERRUPTED",
                            new AssistantTaskJournal(activity).read().phase());
                    answer[0] = typeAndSend(activity, "اكمل");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_continue_interrupted_landed, "res/values/strings.xml"),
                answer[0]);
        assertNull("nothing is waiting to be approved after an interrupted write",
                AssistantApproval.peek());
    }

    @Test
    public void aContinueWithNothingSavedSaysSoLocally() throws Exception {
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "اكمل");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_continue_nothing), answer[0]);
    }

    @Test
    public void changingTheModelKeepsTheSavedTask() throws Exception {
        seed(AssistantTaskJournal.Phase.OFFERED);
        // He switched the model between visits: the saved task is keyed by the project, not by it.
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString("agent_model", "another/provider-model").commit();
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    assertNotNull("the change is still waiting after a model change",
                            AssistantApproval.peek());
                    assertEquals("OFFERED", new AssistantTaskJournal(activity).read().phase());
                    answer[0] = typeAndSend(activity, "اكمل");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_continue_waiting, "res/values/strings.xml"), answer[0]);
        assertEquals("the file was not touched", ORIGINAL,
                Files.readString(target.toPath(), StandardCharsets.UTF_8));
    }

    /** Types the message, sends it through the real path, and returns the assistant's answer. */
    private static String typeAndSend(AiAgentActivity activity, String message) throws Exception {
        Object fragment = activity.getSupportFragmentManager()
                .findFragmentById(R.id.studio_assistant_full_host);
        assertNotNull(fragment);
        Field inputField = fragment.getClass().getDeclaredField("input");
        inputField.setAccessible(true);
        ((EditText) inputField.get(fragment)).setText(message);
        Method send = fragment.getClass().getDeclaredMethod("onSend");
        send.setAccessible(true);
        send.invoke(fragment);
        Field turnsField = fragment.getClass().getDeclaredField("turns");
        turnsField.setAccessible(true);
        java.util.List<?> turns = (java.util.List<?>) turnsField.get(fragment);
        String last = null;
        for (Object turn : turns) {
            AssistantThreadStore.Message stored = (AssistantThreadStore.Message) turn;
            if ("assistant".equals(stored.role())) last = stored.text();
        }
        return last;
    }
}
