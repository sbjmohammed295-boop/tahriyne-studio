package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.util.AtomicFile;

import com.google.gson.Gson;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * What the assistant was doing, kept on disk.
 *
 * <p>The pending change used to live only in memory. Leaving the screen and coming back lost it,
 * so the next question went to a model that had never heard of the task and came back with "you
 * have not given me any task" while the file was still waiting to be changed. This journal is the
 * app's own record: written when a change is offered, marked before it is applied, and marked
 * again when it is done, so a restart can say truthfully where things stand.</p>
 *
 * <p>Nothing here is sent anywhere. It holds the text of one pending change and its outcome, in
 * the app's private no-backup storage. A phase of APPLYING found at start-up means the process
 * died while writing: it becomes INTERRUPTED and is never replayed.</p>
 */
final class AssistantTaskJournal {

    /** How long an offer stays good. The same window the approval itself uses. */
    static final long WINDOW_MS = 10L * 60L * 1000L;

    enum Phase { OFFERED, APPLYING, APPLIED, FAILED, INTERRUPTED }

    record Entry(String projectDir, String fileRel, String preview, String expectedSha256,
                 String newContent, String phase, long createdAt, long updatedAt, String result) {

        Phase phaseOr(Phase fallback) {
            try {
                return Phase.valueOf(phase);
            } catch (RuntimeException wrong) {
                return fallback;
            }
        }

        boolean fresh(long now) {
            return now - createdAt <= WINDOW_MS;
        }

        Entry withPhase(Phase next, String note) {
            return new Entry(projectDir, fileRel, preview, expectedSha256, newContent, next.name(),
                    createdAt, System.currentTimeMillis(), note);
        }
    }

    private static final String FILE_NAME = "assistant-task-v1.json";
    private static final Gson GSON = new Gson();
    private final File file;

    AssistantTaskJournal(Context context) {
        this(context.getNoBackupFilesDir());
    }

    AssistantTaskJournal(File dir) {
        this.file = new File(dir, FILE_NAME);
    }

    Entry read() {
        if (!file.isFile()) return null;
        try {
            byte[] bytes = new AtomicFile(file).readFully();
            if (bytes.length == 0 || bytes.length > 512 * 1024) return null;
            Entry entry = GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Entry.class);
            if (entry == null || entry.projectDir() == null || entry.fileRel() == null) return null;
            return entry;
        } catch (IOException | RuntimeException wrong) {
            return null;
        }
    }

    boolean write(Entry entry) {
        if (entry == null) return false;
        AtomicFile target = new AtomicFile(file);
        FileOutputStream stream = null;
        try {
            byte[] bytes = GSON.toJson(entry).getBytes(StandardCharsets.UTF_8);
            stream = target.startWrite();
            stream.write(bytes);
            target.finishWrite(stream);
            return true;
        } catch (IOException | RuntimeException wrong) {
            if (stream != null) target.failWrite(stream);
            return false;
        }
    }

    void clear() {
        if (!file.exists()) return;
        AtomicFile target = new AtomicFile(file);
        try {
            target.delete();
        } catch (RuntimeException ignored) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    /** What the file on disk actually says now, for a write that was interrupted. */
    enum Verdict { LANDED, UNCHANGED, DIFFERENT, MISSING }

    /**
     * Compares the file with the two states the journal knows: the content that was about to be
     * written and the content it was read from. A process that died mid-write leaves neither
     * "done" nor "untouched" as a safe assumption, so the file itself is asked.
     */
    static Verdict reconcile(Entry entry) {
        if (entry == null || entry.projectDir() == null || entry.fileRel() == null) return Verdict.MISSING;
        File file = new File(entry.projectDir(), entry.fileRel());
        if (!file.isFile()) return Verdict.MISSING;
        String now = sha256Of(file);
        if (now == null) return Verdict.MISSING;
        if (entry.newContent() != null
                && now.equals(sha256Of(entry.newContent().getBytes(StandardCharsets.UTF_8)))) {
            return Verdict.LANDED;
        }
        if (entry.expectedSha256() != null && now.equals(entry.expectedSha256())) return Verdict.UNCHANGED;
        return Verdict.DIFFERENT;
    }

    private static String sha256Of(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            return null;
        }
    }

    private static String sha256Of(File file) {
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            byte[] result = digest.digest();
            StringBuilder hex = new StringBuilder(64);
            for (byte b : result) hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return hex.toString();
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException wrong) {
            return null;
        }
    }

    /**
     * The pending change this entry describes, rebuilt for the approval path. Null when the entry
     * is not a live offer, so an applied, failed or interrupted record can never be approved again.
     */
    AssistantApproval.Pending pending() {
        Entry entry = read();
        if (entry == null) return null;
        if (entry.phaseOr(Phase.INTERRUPTED) != Phase.OFFERED) return null;
        if (entry.newContent() == null || entry.expectedSha256() == null) return null;
        return AssistantApproval.rebuild(entry.projectDir(), entry.fileRel(), entry.newContent(),
                entry.preview(), entry.expectedSha256(), entry.createdAt());
    }
}
