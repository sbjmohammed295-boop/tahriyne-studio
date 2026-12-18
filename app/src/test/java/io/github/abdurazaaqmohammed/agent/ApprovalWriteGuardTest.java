package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * While a change waits for his yes, no tool of the model's own may write that same file. Otherwise
 * the preview he is reading would be a story rather than a gate, and the approved write would be the
 * second time the same change ran.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 33)
public class ApprovalWriteGuardTest {

    @Before
    public void reset() {
        AssistantApproval.clear();

    }

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private static File projectWith() throws Exception {
        File project = Files.createTempDirectory("guard-project").toFile();
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), ORIGINAL, StandardCharsets.UTF_8);
        return project;
    }

    private static String proposal(String key, String value) {
        JsonObject typed = new JsonObject();
        typed.addProperty("studio_project_edit", "STRING_RESOURCE");
        typed.addProperty("key", key);
        typed.addProperty("value", value);
        return typed.toString();
    }

    private static io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry(
            androidx.test.core.app.ApplicationProvider provider) {
        android.content.Context context = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        return new io.github.abdurazaaqmohammed.mcp.McpToolRegistry(
                new io.github.abdurazaaqmohammed.mcp.McpToolContext(context,
                        new io.github.abdurazaaqmohammed.mcp.McpPathPolicy(
                                io.github.abdurazaaqmohammed.mcp.McpPrefs.getHome(context),
                                io.github.abdurazaaqmohammed.mcp.McpPrefs.getRulesJson(context))));
    }

    @Test
    public void aModelWriteToTheWaitingFileIsRefused() throws Exception {
        File project = projectWith();
        android.content.Context context = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        AssistantProject.set(context, project, project.getPath(), 3);
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());
        assertEquals("res/values/strings.xml", AssistantApproval.waitingOnFile());

        io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry = registry(null);
        JsonObject write = new JsonObject();
        write.addProperty("path", "res/values/strings.xml");
        write.addProperty("content", "<resources><string name=\"app_name\">Sneaky</string></resources>");
        String result = registry.call("mp_project_write_text", write).toString();
        assertTrue("the model's own write is refused: " + result,
                result.contains("waiting for his yes"));
        assertEquals("nothing was written", ORIGINAL, Files.readString(
                new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));

        // While the review flow is open, nothing in this project is writable by the model.
        JsonObject insideWrite = new JsonObject();
        insideWrite.addProperty("path", "README.md");
        insideWrite.addProperty("content", "notes");
        assertTrue(registry.call("mp_project_write_text", insideWrite).toString().contains("review flow"));
        // A file outside the project is not affected.
        File outside = new File(io.github.abdurazaaqmohammed.mcp.McpPrefs.getHome(context), "outside.txt");
        JsonObject outsideWrite = new JsonObject();
        outsideWrite.addProperty("path", outside.getAbsolutePath());
        outsideWrite.addProperty("content", "notes");
        String outsideResult = registry.call("mp_file_write_text", outsideWrite).toString();
        assertTrue("a file outside the project still works: " + outsideResult, outside.isFile());
    }

    @Test
    public void theApprovedWriteIsTheOnlyOneThatLands() throws Exception {
        File project = projectWith();
        android.content.Context context = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        AssistantProject.set(context, project, project.getPath(), 3);
        io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry = registry(null);
        AssistantApproval.beginEditing(project.getAbsolutePath());
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());

        AtomicInteger attempts = new AtomicInteger();
        AssistantApproval.Outcome outcome = AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                (rel, content) -> {
                    attempts.incrementAndGet();
                    JsonObject write = new JsonObject();
                    write.addProperty("path", rel);
                    write.addProperty("content", content);
                    String result = registry.call("mp_project_write_text", write).toString();
                    assertTrue("the approved write is not refused: " + result,
                            !result.contains("waiting for his yes"));
                });
        assertEquals(AssistantApproval.Outcome.APPLIED, outcome);
        assertEquals(1, attempts.get());
        assertTrue(Files.readString(new File(project, "res/values/strings.xml").toPath(),
                StandardCharsets.UTF_8).contains("Tahriyne"));

        // A second yes is not a second write.
        assertEquals(AssistantApproval.Outcome.NONE, AssistantApprovalFlow.approve("نعم",
                project.getAbsolutePath(), (rel, content) -> attempts.incrementAndGet()));
        assertEquals(1, attempts.get());
        assertNull(AssistantApproval.waitingOnFile());
    }

    @Test
    public void openCodeUsesTheDocumentedRouteAndRefusesWhatItCannotServe() {
        ProviderCatalog.Provider opencode = ProviderCatalog.byId("opencode");
        assertTrue(opencode != null);
        assertEquals("https://opencode.ai/inference/openai/v1", opencode.baseUrl);
        assertEquals("no model is chosen for him: every Zen model is billed per request",
                "", opencode.defaultModel);
        assertTrue("the label says it is paid", opencode.label.toLowerCase().contains("paid"));
        for (String id : new String[]{"tidepool-alpha-free", "iceman-free"}) {
            assertFalse("client-only model is not selectable: " + id,
                    ProviderCatalog.openCodeChatModels().contains(id));
            assertTrue(ProviderCatalog.isOpenCodeClientOnly(id));
        }
        assertFalse("a paid chat model is selectable",
                ProviderCatalog.isOpenCodeClientOnly("deepseek-v4.1-flash"));
        assertFalse("the old zen path is gone", opencode.baseUrl.contains("/zen/"));

        // A model documented on another route is refused in words, before any request.
        assertFalse(ProviderCatalog.isOpenCodeChatModel("gpt-6-astra"));
        String refusal = ProviderCatalog.openCodeRefusal("gpt-6-astra");
        assertTrue(refusal, refusal.contains("different OpenCode API route"));
        assertTrue(refusal, refusal.contains("chat completions"));

        // The vendor's free tier is for the OpenCode client; Studio says so instead of promising it.
        String free = ProviderCatalog.openCodeRefusal("iceman-free");
        assertTrue(free, free.contains("free model for the OpenCode client"));
        assertTrue(free, free.contains("not for other clients"));

        // An empty model id is refused, not sent.
        assertTrue(ProviderCatalog.openCodeRefusal("").contains("billed per request"));
    }

    @Test
    public void aRequestWithNoModelNeverLeavesTheDevice() {
        AgentClient client = new AgentClient("https://example.invalid/v1", "k", "");
        try {
            client.chat(new com.google.gson.JsonArray(), null, 1000);
            throw new AssertionError("an empty model id must not be sent");
        } catch (AssertionError fail) {
            throw fail;
        } catch (Exception expected) {
            assertTrue(String.valueOf(expected.getMessage()), expected.getMessage().contains("No model is selected"));
        }
        AgentClient opencode = new AgentClient(ProviderCatalog.OPENCODE_BASE, "k", "gpt-6-astra");
        try {
            opencode.chat(new com.google.gson.JsonArray(), null, 1000);
            throw new AssertionError("an unsupported OpenCode model must not be sent");
        } catch (AssertionError fail) {
            throw fail;
        } catch (Exception expected) {
            assertTrue(String.valueOf(expected.getMessage()),
                    expected.getMessage().contains("different OpenCode API route"));
        }
    }

    /**
     * The whole flow, not just the preview: from the moment a turn starts on the project, no tool of
     * the model's own may change anything in it, under any path spelling.
     */
    @Test
    public void nothingInTheProjectCanBeWrittenBeforeHeAnswers() throws Exception {
        File project = projectWith();
        android.content.Context context = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        AssistantProject.set(context, project, project.getPath(), 3);
        io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry = registry(null);

        // The turn starts: the flow is open, no preview exists yet.
        AssistantApproval.beginEditing(project.getAbsolutePath());
        assertNull(AssistantApproval.waitingOnFile());

        for (String path : new String[]{"res/values/strings.xml",
                new File(project, "res/values/strings.xml").getAbsolutePath(),
                "res/values/../values/strings.xml"}) {
            JsonObject write = new JsonObject();
            write.addProperty("path", path);
            write.addProperty("content", "<resources/>");
            String result = registry.call("mp_project_write_text", write).toString();
            assertTrue("refused for " + path + ": " + result,
                    result.contains("review flow"));
        }
        assertEquals("nothing changed", ORIGINAL, Files.readString(
                new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));

        // The approved write is the only one allowed through, and only while it runs.
        AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath());
        assertEquals(AssistantApproval.Outcome.APPLIED,
                AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(), (rel, content) -> {
                    JsonObject write = new JsonObject();
                    write.addProperty("path", rel);
                    write.addProperty("content", content);
                    String result = registry.call("mp_project_write_text", write).toString();
                    assertTrue("the approved write is allowed: " + result, !result.contains("review flow"));

                    // A second, different write inside the same applying window is refused.
                    JsonObject other = new JsonObject();
                    other.addProperty("path", "res/values/strings.xml");
                    other.addProperty("content", "<resources/>");
                    String sneaky = registry.call("mp_project_write_text", other).toString();
                    assertTrue("a different write is refused: " + sneaky,
                            sneaky.contains("Only the approved change"));
                }));
        assertTrue(Files.readString(new File(project, "res/values/strings.xml").toPath(),
                StandardCharsets.UTF_8).contains("Tahriyne"));
        assertNull("the flow closes after the approval", AssistantApproval.editingProject());
    }

    @Test
    public void anUnrelatedProjectAndTheEditorAreNotRestricted() throws Exception {
        File project = projectWith();
        File other = Files.createTempDirectory("other-project").toFile();
        assertTrue(new File(other, "res/values").mkdirs());
        android.content.Context context = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        AssistantProject.set(context, project, project.getPath(), 3);
        AssistantApproval.beginEditing(project.getAbsolutePath());
        io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry = registry(null);

        File outside = new File(io.github.abdurazaaqmohammed.mcp.McpPrefs.getHome(context), "outside-notes.txt");
        JsonObject write = new JsonObject();
        write.addProperty("path", outside.getAbsolutePath());
        write.addProperty("content", "hello");
        String result = registry.call("mp_file_write_text", write).toString();
        assertFalse("a file outside the project is not blocked: " + result,
                result.contains("review flow"));
        assertTrue(outside.isFile());
    }

    /** An indirect writer must not be able to put content into the project before he answers. */
    @Test
    public void indirectWritersAreRefusedDuringTheFlow() throws Exception {
        File project = projectWith();
        File outside = new File(io.github.abdurazaaqmohammed.mcp.McpPrefs.getHome(
                androidx.test.core.app.ApplicationProvider.getApplicationContext()), "incoming.txt");
        Files.writeString(outside.toPath(), "<resources/>", StandardCharsets.UTF_8);
        android.content.Context context = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        AssistantProject.set(context, project, project.getPath(), 3);
        io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry = registry(null);
        AssistantApproval.beginEditing(project.getAbsolutePath());

        JsonObject copy = new JsonObject();
        copy.addProperty("src", outside.getAbsolutePath());
        copy.addProperty("dst", new File(project, "res/values/strings.xml").getAbsolutePath());
        String copyResult = registry.call("mp_file_copy", copy).toString();
        assertTrue("copy into the project is refused: " + copyResult, copyResult.contains("review flow"));
        assertEquals("the target is untouched", ORIGINAL, Files.readString(
                new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));

        JsonObject move = new JsonObject();
        move.addProperty("src", new File(project, "res/values/strings.xml").getAbsolutePath());
        move.addProperty("dst", outside.getAbsolutePath() + ".moved");
        String moveResult = registry.call("mp_file_move", move).toString();
        assertTrue("moving a project file out is refused: " + moveResult, moveResult.contains("review flow"));

        JsonObject extract = new JsonObject();
        extract.addProperty("zip", outside.getAbsolutePath());
        extract.addProperty("dest", project.getAbsolutePath());
        String extractResult = registry.call("mp_zip_extract", extract).toString();
        assertTrue("extracting into the project is refused: " + extractResult,
                extractResult.contains("review flow"));

        String rebuildResult = registry.call("mp_project_rebuild", new JsonObject()).toString();
        assertTrue("a rebuild during the flow is refused: " + rebuildResult,
                rebuildResult.contains("review flow"));
    }
}
