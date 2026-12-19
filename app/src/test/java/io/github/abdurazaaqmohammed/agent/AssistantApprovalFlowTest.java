package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The two turns he hit: the assistant offers a change, he says "نعم", and the same change lands on
 * the same project, once. And when the offer is not a supported change, no approval is offered at
 * all, so a "yes" can never produce a false confirmation.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
public class AssistantApprovalFlowTest {

    @Before
    public void reset() {
        AssistantApproval.clear();
    }

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private static File projectWith(String content) throws Exception {
        File project = Files.createTempDirectory("approval-flow").toFile();
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), content, StandardCharsets.UTF_8);
        return project;
    }

    private static String proposal(String key, String value) {
        return "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"" + key + "\",\"value\":\"" + value + "\"}";
    }

    @Test
    public void shortApprovalsCountAndLongMessagesDoNot() {
        for (String yes : new String[]{"نعم", "صافي", "ديرها", "واخا", "نعم كمل", "ok", "yes",
                "go ahead", "do it", "تمام"}) {
            assertTrue("approval: " + yes, AssistantApproval.isApproval(yes));
        }
        for (String no : new String[]{"", "   ", "لا", "عدل تطبيق واتساب", "نعم ولكن بدل اللون للأحمر",
                "what do you mean", "شكرا", "كمل", "اكمل", "continue"}) {
            assertFalse("not an approval: " + no, AssistantApproval.isApproval(no));
        }
    }

    @Test
    public void theAppDerivesThePreviewAndOneYesAppliesItOnce() throws Exception {
        File project = projectWith(ORIGINAL);
        AssistantApprovalFlow.Offered offered = AssistantApprovalFlow.offer(
                proposal("app_name", "Tahriyne"), project.getAbsolutePath());
        assertTrue("a preview was offered", offered.offered());
        assertTrue("the preview is the app's own read: " + offered.preview,
                offered.preview.contains("res/values/strings.xml")
                        && offered.preview.contains("Fixture")
                        && offered.preview.contains("Tahriyne"));
        assertEquals("nothing is written before the approval", ORIGINAL,
                Files.readString(new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));

        AtomicInteger writes = new AtomicInteger();
        AssistantApproval.Outcome first = AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                (rel, content) -> {
                    writes.incrementAndGet();
                    Files.writeString(new File(project, rel).toPath(), content, StandardCharsets.UTF_8);
                });
        assertEquals(AssistantApproval.Outcome.APPLIED, first);
        assertEquals(1, writes.get());
        assertTrue("the change landed", Files.readString(
                new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8)
                .contains("Tahriyne"));

        AssistantApproval.Outcome again = AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                (rel, content) -> writes.incrementAndGet());
        assertEquals(AssistantApproval.Outcome.NONE, again);
        assertEquals("a duplicate approval is not another edit", 1, writes.get());
        assertNull(AssistantApproval.peek());
    }

    @Test
    public void proseOffersNothingSoNoFalseConfirmation() throws Exception {
        File project = projectWith(ORIGINAL);
        AssistantApprovalFlow.Offered offered = AssistantApprovalFlow.offer(
                "أنا ما عنديش أدوات هنا، عطيني اسم الحزمة.", project.getAbsolutePath());
        assertFalse("no preview from prose", offered.offered());
        assertNull("no refusal either: there was no proposal", offered.refusal);
        assertNull("nothing pending", AssistantApproval.peek());
        AtomicInteger writes = new AtomicInteger();
        assertEquals(AssistantApproval.Outcome.NONE,
                AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                        (rel, content) -> writes.incrementAndGet()));
        assertEquals("a yes with nothing pending writes nothing", 0, writes.get());
    }

    @Test
    public void aProposalThatDoesNotFitTheProjectIsRefusedInWords() throws Exception {
        File project = projectWith(ORIGINAL);
        AssistantApprovalFlow.Offered missingKey = AssistantApprovalFlow.offer(
                proposal("no_such_key", "x"), project.getAbsolutePath());
        assertFalse(missingKey.offered());
        assertNotNull(missingKey.refusal);
        assertTrue(missingKey.refusal, missingKey.refusal.contains("no string resource named no_such_key"));
        assertNull(AssistantApproval.peek());

        AssistantApprovalFlow.Offered badName = AssistantApprovalFlow.offer(
                proposal("App Name", "x"), project.getAbsolutePath());
        assertFalse(badName.offered());
        assertTrue(badName.refusal, badName.refusal.contains("not a string resource name"));

        AssistantApprovalFlow.Offered noProject = AssistantApprovalFlow.offer(proposal("app_name", "x"), "");
        assertFalse(noProject.offered());
        assertTrue(noProject.refusal, noProject.refusal.contains("no project is open"));
    }

    @Test
    public void aFileThatChangedAfterThePreviewIsNotOverwritten() throws Exception {
        File project = projectWith(ORIGINAL);
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());
        // Someone edited the file after the preview.
        Files.writeString(new File(project, "res/values/strings.xml").toPath(),
                "<resources><string name=\"app_name\">Someone else</string></resources>",
                StandardCharsets.UTF_8);
        AtomicInteger writes = new AtomicInteger();
        assertEquals(AssistantApproval.Outcome.CHANGED,
                AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                        (rel, content) -> writes.incrementAndGet()));
        assertEquals("nothing written over the newer file", 0, writes.get());
        assertTrue(Files.readString(new File(project, "res/values/strings.xml").toPath(),
                StandardCharsets.UTF_8).contains("Someone else"));
    }

    @Test
    public void aDifferentProjectIsNotApproved() throws Exception {
        File project = projectWith(ORIGINAL);
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());
        AtomicInteger writes = new AtomicInteger();
        assertEquals(AssistantApproval.Outcome.PROJECT_CHANGED,
                AssistantApprovalFlow.approve("نعم", project.getAbsolutePath() + "-other",
                        (rel, content) -> writes.incrementAndGet()));
        assertEquals(0, writes.get());
        assertNull(AssistantApproval.peek());
    }

    @Test
    public void anOrdinaryMessageDropsTheOffer() throws Exception {
        File project = projectWith(ORIGINAL);
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());
        AtomicInteger writes = new AtomicInteger();
        assertEquals(AssistantApproval.Outcome.NONE,
                AssistantApprovalFlow.approve("بدل اللون للأحمر", project.getAbsolutePath(),
                        (rel, content) -> writes.incrementAndGet()));
        assertEquals(0, writes.get());
        assertNull(AssistantApproval.peek());
    }

    @Test
    public void theApprovalPathCarriesNoProviderAndNoModelPreview() {
        for (java.lang.reflect.Method method : AssistantApproval.class.getDeclaredMethods()) {
            for (Class<?> type : method.getParameterTypes()) {
                assertFalse("no provider type in the approval path: " + method.getName(),
                        type.getName().contains("AgentClient"));
            }
        }
        // The preview is built from the file, so a model-supplied preview cannot reach the user.
        for (java.lang.reflect.Field field : AssistantApproval.Pending.class.getDeclaredFields()) {
            assertFalse("the pending change holds no model prose: " + field.getName(),
                    field.getName().toLowerCase(java.util.Locale.ROOT).contains("modelsaid"));
        }
    }

    /**
     * The same two turns, but the write goes through the real project tool, so the permission checks,
     * the backup and the diff are the ones the app actually uses.
     */
    @Test
    public void theApprovedWriteGoesThroughTheRealProjectTool() throws Exception {
        File project = projectWith(ORIGINAL);
        io.github.abdurazaaqmohammed.agent.AssistantProject.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                project, project.getPath(), 3);
        io.github.abdurazaaqmohammed.mcp.McpToolRegistry registry =
                new io.github.abdurazaaqmohammed.mcp.McpToolRegistry(
                        new io.github.abdurazaaqmohammed.mcp.McpToolContext(
                                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                                new io.github.abdurazaaqmohammed.mcp.McpPathPolicy(
                                        io.github.abdurazaaqmohammed.mcp.McpPrefs.getHome(
                                                androidx.test.core.app.ApplicationProvider.getApplicationContext()),
                                        io.github.abdurazaaqmohammed.mcp.McpPrefs.getRulesJson(
                                                androidx.test.core.app.ApplicationProvider.getApplicationContext()))));
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());
        assertEquals("nothing written before approval", ORIGINAL, Files.readString(
                new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));
        AssistantApproval.Outcome outcome = AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                (rel, content) -> {
                    com.google.gson.JsonObject write = new com.google.gson.JsonObject();
                    write.addProperty("path", rel);
                    write.addProperty("content", content);
                    registry.call("mp_project_write_text", write);
                });
        assertEquals(AssistantApproval.Outcome.APPLIED, outcome);
        assertTrue("the project tool made the change", Files.readString(
                new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8)
                .contains("Tahriyne"));
    }

    /** Metacharacters and Arabic must round-trip: written safely, read back as the same text. */
    @Test
    public void theWriterRoundTripsXmlMetacharactersAndArabic() throws Exception {
        File project = projectWith(ORIGINAL);
        String value = "دفتر & ملاحظات <جديد> \"نعم\" 'ok'";
        // Build the proposal as JSON, not by pasting quotes into a string.
        com.google.gson.JsonObject typed = new com.google.gson.JsonObject();
        typed.addProperty("studio_project_edit", "STRING_RESOURCE");
        typed.addProperty("key", "app_name");
        typed.addProperty("value", value);
        AssistantApprovalFlow.Offered offered = AssistantApprovalFlow.offer(typed.toString(),
                project.getAbsolutePath());
        assertTrue("the proposal is usable: " + offered.refusal, offered.offered());
        assertEquals(AssistantApproval.Outcome.APPLIED,
                AssistantApprovalFlow.approve("نعم", project.getAbsolutePath(),
                        (rel, content) -> Files.writeString(new File(project, rel).toPath(), content,
                                StandardCharsets.UTF_8)));
        String written = Files.readString(new File(project, "res/values/strings.xml").toPath(),
                StandardCharsets.UTF_8);
        // The file is well-formed XML and the resource reads back as the exact text.
        javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        org.w3c.dom.Document parsed = factory.newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(written.getBytes(StandardCharsets.UTF_8)));
        String readBack = parsed.getElementsByTagName("string").item(0).getTextContent();
        assertEquals("the value round-trips exactly", value, readBack);
        assertFalse("no raw ampersand leaked into the file", written.contains("& ")
                || written.contains(" <"));
    }

    @Test
    public void aYesWithNothingPendingIsAnsweredLocally() throws Exception {
        File project = projectWith(ORIGINAL);
        assertTrue(AssistantApprovalFlow.approvalWithNothingPending("نعم"));
        assertTrue(AssistantApprovalFlow.approvalWithNothingPending("ok"));
        assertFalse(AssistantApprovalFlow.approvalWithNothingPending("بدل الاسم"));
        // With a real preview waiting, the same word is an approval, not a no-op.
        assertTrue(AssistantApprovalFlow.offer(proposal("app_name", "Tahriyne"), project.getAbsolutePath())
                .offered());
        assertFalse(AssistantApprovalFlow.approvalWithNothingPending("نعم"));
    }
}
