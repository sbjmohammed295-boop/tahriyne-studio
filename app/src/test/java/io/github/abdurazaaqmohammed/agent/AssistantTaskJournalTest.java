package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The four things that used to go wrong when the screen was rebuilt: the task was forgotten, an
 * approval could land on another project, a write could be repeated, and a process that died
 * mid-write could look like it had finished. Each one is pinned here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantTaskJournalTest {

    private static final String ORIGINAL =
            "<resources><string name=\"app_name\">Fixture</string></resources>";

    private File home;
    private AssistantTaskJournal journal;

    @Before
    public void setUp() throws Exception {
        AssistantApproval.clear();
        home = Files.createTempDirectory("task-journal").toFile();
        journal = new AssistantTaskJournal(home);
    }

    private static File projectWith(String content) throws Exception {
        File project = Files.createTempDirectory("journal-project").toFile();
        File res = new File(project, "res/values");
        assertTrue(res.mkdirs());
        Files.writeString(new File(res, "strings.xml").toPath(), content, StandardCharsets.UTF_8);
        return project;
    }

    private static AssistantApproval.Pending offered(File project, String key, String value) {
        AssistantApprovalFlow.Offered offer = AssistantApprovalFlow.offer(
                "{\"studio_project_edit\":\"STRING_RESOURCE\",\"key\":\"" + key + "\",\"value\":\"" + value + "\"}",
                project.getAbsolutePath());
        assertTrue("an offer was derived", offer.offered());
        AssistantApproval.Pending call = AssistantApproval.peek();
        assertNotNull(call);
        return call;
    }

    private static AssistantTaskJournal.Entry entryOf(AssistantApproval.Pending call,
                                                      AssistantTaskJournal.Phase phase, String result) {
        return new AssistantTaskJournal.Entry(call.projectDir, call.fileRel, call.preview,
                call.expectedSha256, call.newContent, phase.name(), call.createdAt,
                System.currentTimeMillis(), result);
    }

    private static AssistantApproval.Writer writingTo(File project, AtomicInteger writes) {
        return (rel, content) -> {
            writes.incrementAndGet();
            Files.writeString(new File(project, rel).toPath(), content, StandardCharsets.UTF_8);
        };
    }

    @Test
    public void anOfferIsOnDiskAndStillAppliesOnceAfterARestart() throws Exception {
        File project = projectWith(ORIGINAL);
        AssistantApproval.Pending call = offered(project, "app_name", "Tahriyne");
        assertTrue(journal.write(entryOf(call, AssistantTaskJournal.Phase.OFFERED, null)));

        // The process went away: nothing of the in-memory pending survives, only the journal.
        AssistantApproval.clear();
        assertNull(AssistantApproval.peek());

        AssistantApproval.Pending back = journal.pending();
        assertNotNull("the waiting change comes back from disk", back);
        assertEquals(call.fileRel, back.fileRel);
        assertEquals(call.expectedSha256, back.expectedSha256);
        AssistantApproval.restore(back);

        AtomicInteger writes = new AtomicInteger();
        assertEquals(AssistantApproval.Outcome.APPLIED,
                AssistantApproval.applyIfApproved("نعم", project.getAbsolutePath(), writingTo(project, writes)));
        assertEquals("one yes, one write", 1, writes.get());

        // The same yes again, and any later one, finds nothing waiting.
        assertEquals(AssistantApproval.Outcome.NONE,
                AssistantApproval.applyIfApproved("نعم", project.getAbsolutePath(), writingTo(project, writes)));
        assertEquals("a duplicate approval writes nothing", 1, writes.get());
    }

    @Test
    public void aProcessThatDiedMidWriteIsMarkedAndNeverReplayed() throws Exception {
        File project = projectWith(ORIGINAL);
        AssistantApproval.Pending call = offered(project, "app_name", "Tahriyne");
        journal.write(entryOf(call, AssistantTaskJournal.Phase.APPLYING, null));
        AssistantApproval.clear();

        assertNull("an interrupted write is never offered again", journal.pending());
        AssistantTaskJournal.Entry entry = journal.read();
        assertNotNull(entry);
        assertEquals(AssistantTaskJournal.Phase.APPLYING, entry.phaseOr(AssistantTaskJournal.Phase.INTERRUPTED));

        // What the screen does on start-up: record it as interrupted, so it is never reported as done.
        journal.write(entry.withPhase(AssistantTaskJournal.Phase.INTERRUPTED, null));
        assertEquals("INTERRUPTED", journal.read().phase());
        assertNull(journal.pending());
        assertEquals("nothing was written", ORIGINAL,
                Files.readString(new File(project, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void aChangeOfferedOnOneProjectDoesNotLandOnAnother() throws Exception {
        File first = projectWith(ORIGINAL);
        File second = projectWith(ORIGINAL);
        AssistantApproval.Pending call = offered(first, "app_name", "Tahriyne");
        journal.write(entryOf(call, AssistantTaskJournal.Phase.OFFERED, null));
        AssistantApproval.clear();
        AssistantApproval.restore(journal.pending());

        AtomicInteger writes = new AtomicInteger();
        assertEquals(AssistantApproval.Outcome.PROJECT_CHANGED,
                AssistantApproval.applyIfApproved("نعم", second.getAbsolutePath(), writingTo(second, writes)));
        assertEquals("the other project was not touched", 0, writes.get());
        assertEquals(ORIGINAL,
                Files.readString(new File(second, "res/values/strings.xml").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void anAppliedOrFailedRecordIsNotAnOffer() throws Exception {
        File project = projectWith(ORIGINAL);
        AssistantApproval.Pending call = offered(project, "app_name", "Tahriyne");

        journal.write(entryOf(call, AssistantTaskJournal.Phase.APPLIED, call.fileRel));
        assertNull("an applied change is not waiting for a yes", journal.pending());

        journal.write(entryOf(call, AssistantTaskJournal.Phase.FAILED, "expired"));
        assertNull(journal.pending());

        journal.clear();
        assertNull(journal.read());
        assertFalse("nothing is left on disk", new File(home, "assistant-task-v1.json").exists());
    }
}
