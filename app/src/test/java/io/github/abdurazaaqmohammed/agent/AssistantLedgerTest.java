package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
 * "Why do you forget?" must never be answered by a model. It is answered from the app's own ledger
 * of verified steps: the last thing it actually did, or the plain truth that there is no record.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantLedgerTest {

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
        new AssistantTaskJournal(context).clear();
        AssistantActionLedger.clear(context);
        deleteRecursive(new File(context.getNoBackupFilesDir(), "assistant-threads-v1"));
        project = new File(Files.createTempDirectory("ledger-fixture").toFile(), "DemoApp");
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), ORIGINAL, StandardCharsets.UTF_8);
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);
        AssistantProject.setKind(context, "java folder");
    }

    @Test
    public void theQuestionsAboutEarlierWorkAreRecognised() {
        for (String asked : new String[]{"علاش كتنسى كل شي", "شنو درتي قبل", "واش درتي شي حاجة",
                "why do you forget", "what did you do before"}) {
            assertTrue(asked, AssistantActionLedger.isFollowUpQuestion(asked));
        }
        for (String other : new String[]{"بدل ليا اسم التطبيق", "شنو المشروع", "اكمل", ""}) {
            assertFalse(other, AssistantActionLedger.isFollowUpQuestion(other));
        }
    }

    @Test
    public void anEmptyLedgerSaysThereIsNoRecord() throws Exception {
        String answer = ask("علاش كتنسى كل شي");
        assertEquals(context.getString(R.string.studio_ledger_empty), answer);
    }

    @Test
    public void theLastVerifiedStepIsShownFromTheLedger() throws Exception {
        AssistantApprovalFlow.Offered offer = AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"app_name\",\"value\":\"Tahriyne\"}",
                project.getAbsolutePath());
        assertTrue(offer.offered());
        AssistantApproval.Pending call = AssistantApproval.peek();
        assertNotNull(call);
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis(), "APPLIED", "DemoApp", call.fileRel, null,
                project.getAbsolutePath()));

        String answer = ask("شنو درتي قبل");
        assertNotNull(answer);
        assertTrue("names the step: " + answer, answer.contains("تطبّق") || answer.contains("applied"));
        assertTrue("names the file: " + answer, answer.contains("res/values/strings.xml"));
        AssistantApproval.clear();
    }

    @Test
    public void theMiniPanelAnswersTheSameWay() throws Exception {
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis(), "APPLIED", "DemoApp", "res/values/strings.xml", null,
                project.getAbsolutePath()));
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    answer[0] = typeAndSend(fragment, "علاش كتنسى");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertNotNull(answer[0]);
        assertTrue("answered from the ledger: " + answer[0],
                answer[0].contains("res/values/strings.xml"));
    }

    @Test
    public void twoProjectsWithTheSameNameDoNotShareHistory() throws Exception {
        File otherParent = Files.createTempDirectory("ledger-other").toFile();
        File otherProject = new File(otherParent, "DemoApp");
        File otherRes = new File(otherProject, "res/values");
        assertTrue(otherRes.mkdirs());
        Files.writeString(new File(otherRes, "strings.xml").toPath(), ORIGINAL, StandardCharsets.UTF_8);

        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                System.currentTimeMillis(), "APPLIED", "DemoApp", "res/values/strings.xml", null,
                project.getAbsolutePath()));

        // Same name, different folder: the history of the first project must not follow him.
        AssistantProject.set(context, otherProject, "/sdcard/Download/other.apk", 3);
        String answer = ask("شنو درتي قبل");
        assertEquals(context.getString(R.string.studio_ledger_empty), answer);

        // Back on the first project, the step is there again.
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 12);
        String back = ask("شنو درتي قبل");
        assertTrue("the first project still has its own step: " + back,
                back.contains("res/values/strings.xml"));
    }

    @Test
    public void theNewestStepComesFirstWhateverOrderItWasWrittenIn() {
        long now = System.currentTimeMillis();
        AssistantActionLedger.clear(context);
        // Written oldest last: the list still has to read newest first, as the label says.
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                now - 300_000, "OFFERED", "DemoApp", "res/values/strings.xml", null,
                project.getAbsolutePath()));
        AssistantActionLedger.add(context, new AssistantActionLedger.Action(
                now - 60_000, "APPLIED", "DemoApp", "res/values/strings.xml", null,
                project.getAbsolutePath()));

        var recent = AssistantActionLedger.recent(context, 3, project.getAbsolutePath());
        assertEquals(2, recent.size());
        assertTrue("newest first: " + recent.get(0).at() + " then " + recent.get(1).at(),
                recent.get(0).at() > recent.get(1).at());
        assertEquals("APPLIED", recent.get(0).kind());
        assertEquals("OFFERED", recent.get(1).kind());
    }

    private String ask(String message) throws Exception {
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    answer[0] = typeAndSend(fragment, message);
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        return answer[0];
    }

    private static String typeAndSend(Object fragment, String message) throws Exception {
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
