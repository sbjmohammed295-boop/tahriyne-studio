package io.github.abdurazaaqmohammed.agent;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The one piece of work that outlives the screen: the write he already approved.
 *
 * <p>Everything else stays where it was. The model's turn, its tool calls and anything not yet
 * approved are still owned by the chat screen and stop when it goes, because continuing them in the
 * background would mean the app taking actions he is not watching. What continues here is a single
 * local write to a file of his own project that he answered "yes" to, with the project and the
 * file's exact revision already recorded.</p>
 *
 * <p>The executor belongs to the process, not to a fragment, so a screen that is destroyed while
 * the write runs does not cancel it. The outcome is written to the journal by this thread, not by
 * the screen, so the record is truthful even when nobody is looking.</p>
 */
final class AssistantApprovedWork {

    private AssistantApprovedWork() {
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "studio-approved-write");
        thread.setDaemon(false);
        return thread;
    });

    /** True while an approved write is running, so the screen can say so instead of guessing. */
    private static volatile boolean running;

    static boolean busy() {
        return running;
    }

    /**
     * Runs the approved write on the app's executor and waits at most {@code waitMs} for it. A null
     * result means the write is still running: it finishes on the app's executor and records its own
     * outcome, and the caller must not treat that as done or as failed.
     */
    static AssistantApproval.Outcome applyAndWait(AssistantTaskJournal journal, String text,
                                                  String projectDir, AssistantApproval.Writer writer,
                                                  long waitMs) throws InterruptedException {
        running = true;
        Future<AssistantApproval.Outcome> future;
        try {
            future = EXEC.submit(() -> {
                AssistantApproval.Outcome outcome;
                try {
                    outcome = AssistantApproval.applyIfApproved(text, projectDir, writer);
                } catch (Throwable failed) {
                    record(journal, AssistantApproval.Outcome.NONE, String.valueOf(failed));
                    return AssistantApproval.Outcome.NONE;
                }
                record(journal, outcome, null);
                return outcome;
            });
        } catch (RuntimeException refused) {
            running = false;
            throw refused;
        }
        try {
            return future.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException stillRunning) {
            return null;
        } catch (ExecutionException failed) {
            return null;
        }
    }

    /** The journal is written by the thread that did the work, whatever happened to the screen. */
    private static void record(AssistantTaskJournal journal, AssistantApproval.Outcome outcome, String note) {
        try {
            if (journal != null) {
                AssistantTaskJournal.Entry entry = journal.read();
                if (entry != null) {
                    switch (outcome) {
                        case APPLIED -> journal.write(entry.withPhase(
                                AssistantTaskJournal.Phase.APPLIED, entry.fileRel()));
                        case STALE, CHANGED, PROJECT_CHANGED -> journal.write(entry.withPhase(
                                AssistantTaskJournal.Phase.FAILED, outcome.name()));
                        default -> {
                            if (note != null) {
                                journal.write(entry.withPhase(AssistantTaskJournal.Phase.FAILED, note));
                            }
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // A record that could not be written must not turn a finished write into a failure.
        } finally {
            running = false;
        }
    }
}
