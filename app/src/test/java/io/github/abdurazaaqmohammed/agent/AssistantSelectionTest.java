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
import java.nio.file.Files;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * "Which project are you working on?" has to be answered by the app that is already pointed at the
 * project, not by a model that has never seen it. And what the app can actually do has to be said
 * before it offers anything.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantSelectionTest {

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
        deleteRecursive(new File(context.getNoBackupFilesDir(), "assistant-threads-v1"));
        project = new File(Files.createTempDirectory("selection-fixture").toFile(), "DemoApp");
        assertTrue(project.mkdirs());
    }

    @Test
    public void theQuestionsAreRecognisedAndRequestsAreNot() {
        assertEquals(AssistantSelection.Kind.PROJECT, AssistantSelection.question("شنو المشروع؟"));
        assertEquals(AssistantSelection.Kind.PROJECT, AssistantSelection.question("which file"));
        assertEquals(AssistantSelection.Kind.CAPABILITY, AssistantSelection.question("شنو تقدر تدير"));
        assertEquals(AssistantSelection.Kind.CAPABILITY, AssistantSelection.question("what can you do here?"));
        assertEquals(AssistantSelection.Kind.NONE, AssistantSelection.question("بدل ليا اسم التطبيق"));
        assertEquals(AssistantSelection.Kind.NONE, AssistantSelection.question("شنو كدير"));
        assertEquals(AssistantSelection.Kind.NONE, AssistantSelection.question(""));
    }

    @Test
    public void thePromptLineNamesTheProjectAndNeverItsPath() {
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 42);
        AssistantProject.setKind(context, "java folder");
        String line = AssistantSelection.promptLine(context);
        assertNotNull(line);
        assertTrue("says a selection exists: " + line, line.contains("selection"));
        assertFalse("no project name: " + line, line.contains("DemoApp"));
        assertFalse("no path: " + line, line.contains(project.getAbsolutePath()));
        assertFalse("no source apk path: " + line, line.contains("/sdcard/Download"));

        AssistantProject.clear(context);
        assertNull("nothing to say when nothing is selected", AssistantSelection.promptLine(context));
    }

    @Test
    public void askingWhichProjectIsAnsweredLocallyAfterReopenAndModelSwitch() throws Exception {
        AssistantProject.set(context, project, "/sdcard/Download/demo.apk", 42);
        AssistantProject.setKind(context, "java folder");
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString("agent_model", "another/provider-model").commit();

        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو المشروع؟");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_selection_project, "DemoApp", "java folder", 42),
                answer[0]);
        AssistantProject.clear(context);
    }

    @Test
    public void theCapabilityAnswerSaysWhatIsSupportedAndWhatIsNot() throws Exception {
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو تقدر تدير");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertNotNull(answer[0]);
        assertTrue("names the supported edit: " + answer[0], answer[0].contains("strings.xml"));
        assertTrue("says upload does not exist: " + answer[0],
                answer[0].contains("no upload") || answer[0].contains("ما كاينش"));
        assertTrue("separates manual tools from the chat: " + answer[0],
                answer[0].contains("manual tools") || answer[0].contains("اليدوية"));
    }

    @Test
    public void aPlainPickIsAnsweredWithoutDecompiling() throws Exception {
        File picked = new File(project, "notes.txt");
        java.nio.file.Files.writeString(picked.toPath(), "hello", java.nio.charset.StandardCharsets.UTF_8);
        AssistantProject.clear(context);
        AssistantSelectionStore.record(context, android.net.Uri.fromFile(picked), "notes.txt", false);

        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو الملف");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_selection_picked, "notes.txt"), answer[0]);
        AssistantSelectionStore.clear(context);
    }

    @Test
    public void aRevokedGrantIsReportedAndForgotten() throws Exception {
        File picked = new File(project, "gone.txt");
        java.nio.file.Files.writeString(picked.toPath(), "bye", java.nio.charset.StandardCharsets.UTF_8);
        AssistantProject.clear(context);
        AssistantSelectionStore.record(context, android.net.Uri.fromFile(picked), "gone.txt", false);
        assertTrue("the pick is readable at first", AssistantSelectionStore.usable(context) != null);
        //noinspection ResultOfMethodCallIgnored
        picked.delete();

        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو الملف");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_selection_revoked, "gone.txt"), answer[0]);
        assertNull("the dead selection is forgotten", AssistantSelectionStore.read(context));
    }

    @Test
    public void noSelectionAtAllSaysSo() throws Exception {
        AssistantProject.clear(context);
        AssistantSelectionStore.clear(context);
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو الملف");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_selection_none), answer[0]);
    }

    @Test
    public void aKeylessProviderIsToldItCannotEditAndNothingIsSent() throws Exception {
        // A real keyless entry from the catalog: text only, no tools, no earlier turns.
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString("agent_base_url", "https://text.pollinations.ai/openai")
                .putString("agent_model", "openai-fast").commit();
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو تقدر تدير");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertNotNull(answer[0]);
        assertTrue("says it is text only: " + answer[0],
                answer[0].contains("text only") || answer[0].contains("نص فقط"));
        assertTrue("says there are no tools: " + answer[0],
                answer[0].contains("no tools") || answer[0].contains("بلا أدوات"));
        assertNull("a keyless provider never leaves a change waiting", AssistantApproval.peek());
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("agent_base_url").remove("agent_model").commit();
    }

    @Test
    public void aFolderPickIsRecordedAsAFolderAndNeverSent() throws Exception {
        File folder = new File(project, "sources");
        assertTrue(folder.mkdirs());
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    Object fragment = activity.getSupportFragmentManager()
                            .findFragmentById(R.id.studio_assistant_full_host);
                    assertNotNull(fragment);
                    Method record = fragment.getClass().getDeclaredMethod("recordSelection",
                            android.net.Uri.class, boolean.class);
                    record.setAccessible(true);
                    record.invoke(fragment, android.net.Uri.fromFile(folder), true);
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        AssistantSelectionStore.Selection saved = AssistantSelectionStore.read(context);
        assertNotNull("the folder pick is remembered", saved);
        assertTrue("and it is marked as a folder", saved.tree());
        assertEquals("sources", AssistantSelectionStore.displayName(saved));
        assertNull("a SAF pick never reaches a provider prompt", AssistantSelection.promptLine(context));
        AssistantSelectionStore.clear(context);
    }

    @Test
    public void aSafePickIsNotMistakenForAProject() throws Exception {
        File picked = new File(project, "notes.txt");
        java.nio.file.Files.writeString(picked.toPath(), "hello", java.nio.charset.StandardCharsets.UTF_8);
        AssistantProject.clear(context);
        AssistantSelectionStore.record(context, android.net.Uri.fromFile(picked), "notes.txt", false);
        final String[] answer = new String[1];
        try (ActivityScenario<AiAgentActivity> scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    answer[0] = typeAndSend(activity, "شنو المشروع");
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
        }
        assertEquals(context.getString(R.string.studio_selection_picked, "notes.txt"), answer[0]);
        assertFalse("it does not claim a project: " + answer[0], answer[0].contains("java folder"));
        AssistantSelectionStore.clear(context);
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
