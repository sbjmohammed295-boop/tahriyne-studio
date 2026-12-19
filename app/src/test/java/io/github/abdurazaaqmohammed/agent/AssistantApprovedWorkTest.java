package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The approved write must not die with the screen. He leaves the chat while the change he said yes
 * to is being written; the write finishes on the app's executor and records its own outcome, and
 * the screen that stopped waiting does not get to call it done or failed.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantApprovedWorkTest {

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private File project;
    private AssistantTaskJournal journal;

    @Before
    public void setUp() throws Exception {
        AssistantApproval.clear();
        project = Files.createTempDirectory("approved-work").toFile();
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), ORIGINAL, StandardCharsets.UTF_8);
        journal = new AssistantTaskJournal(Files.createTempDirectory("approved-journal").toFile());
    }

    @Test
    public void theWriteFinishesEvenWhenNothingWaitsForIt() throws Exception {
        AssistantApprovalFlow.Offered offer = AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"app_name\",\"value\":\"Tahriyne\"}",
                project.getAbsolutePath());
        assertTrue(offer.offered());
        AssistantApproval.Pending call = AssistantApproval.peek();
        assertNotNull(call);
        journal.write(new AssistantTaskJournal.Entry(call.projectDir, call.fileRel, call.preview,
                call.expectedSha256, call.newContent, AssistantTaskJournal.Phase.APPLYING.name(),
                call.createdAt, System.currentTimeMillis(), null));

        // Nothing waits: this is the screen being destroyed while the write is in flight.
        AssistantApproval.Outcome waited = AssistantApprovedWork.applyAndWait(journal, "نعم",
                project.getAbsolutePath(),
                (rel, content) -> Files.writeString(new File(project, rel).toPath(), content,
                        StandardCharsets.UTF_8),
                0L);

        File target = new File(project, "res/values/strings.xml");
        for (int attempt = 0; attempt < 100 && ORIGINAL.equals(Files.readString(target.toPath(),
                StandardCharsets.UTF_8)); attempt++) {
            Thread.sleep(50);
        }
        assertTrue("the approved write landed without the screen", Files.readString(target.toPath(),
                StandardCharsets.UTF_8).contains("Tahriyne"));

        for (int attempt = 0; attempt < 100; attempt++) {
            AssistantTaskJournal.Entry entry = journal.read();
            if (entry != null && "APPLIED".equals(entry.phase())) break;
            Thread.sleep(50);
        }
        assertEquals("the record is truthful even with nobody watching", "APPLIED",
                journal.read().phase());
        assertTrue(waited == null || waited == AssistantApproval.Outcome.APPLIED);
    }

    @Test
    public void aSecondApprovalAfterTheWriteWritesNothing() throws Exception {
        AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"app_name\",\"value\":\"Tahriyne\"}",
                project.getAbsolutePath());
        AssistantApproval.Pending call = AssistantApproval.peek();
        journal.write(new AssistantTaskJournal.Entry(call.projectDir, call.fileRel, call.preview,
                call.expectedSha256, call.newContent, AssistantTaskJournal.Phase.OFFERED.name(),
                call.createdAt, System.currentTimeMillis(), null));

        java.util.concurrent.atomic.AtomicInteger writes = new java.util.concurrent.atomic.AtomicInteger();
        AssistantApproval.Writer writer = (rel, content) -> {
            writes.incrementAndGet();
            Files.writeString(new File(project, rel).toPath(), content, StandardCharsets.UTF_8);
        };
        AssistantApprovedWork.applyAndWait(journal, "نعم", project.getAbsolutePath(), writer, 5000L);
        AssistantApprovedWork.applyAndWait(journal, "نعم", project.getAbsolutePath(), writer, 5000L);
        assertEquals("one yes, one write", 1, writes.get());
    }
}
