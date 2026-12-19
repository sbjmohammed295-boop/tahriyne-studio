package io.github.abdurazaaqmohammed.agent;

import java.io.File;

/**
 * One supported edit, approved once, applied once, on the project it was previewed against.
 *
 * <p>The assistant used to ask "shall I?" and then, on the next turn, have no idea what it had asked
 * about: a keyless endpoint gets no earlier turns by policy, and a keyed one re-derives the request
 * from scratch. So the app keeps the exact change itself, derived from the file on disk, and an
 * approval applies that change instead of starting the conversation over.</p>
 *
 * <p>Nothing here talks to a provider. The pending change is local state: it is never serialised
 * into a request and never sent to a keyless endpoint.</p>
 */
public final class AssistantApproval {

    /** An approval a few minutes later is not approval of this. */
    private static final long WINDOW_MS = 10L * 60L * 1000L;

    /**
     * Short words that mean "yes, do the change you just showed me".
     *
     * <p>"كمل" and "اكمل" are deliberately not here. A bare continuation means "carry on with what
     * you were doing", which is not the same as "write this file". Approval of a mutation is its own
     * word, and a continuation is answered from the saved task instead of being read as a yes.</p>
     */
    private static final String[] APPROVALS = {
            "نعم", "ايوا", "إيوا", "ايه", "أيه", "صافي", "ديرها", "دير", "طبق", "طبّق",
            "واخا", "مزيان", "تمام", "تم", "ok", "okay", "yes", "yep", "yeah", "go ahead",
            "do it", "apply", "sure"
    };

    /** Words that mean "carry on", never "write this file". */
    private static final String[] CONTINUATIONS = {
            "كمل", "كمّل", "اكمل", "أكمل", "كمل من بعد", "واصل", "كمل العمل", "اكمل العمل",
            "continue", "carry on", "resume", "go on", "keep going"
    };

    private static volatile Pending pending;

    /** Set while the app is applying the approved change, so the write guard lets that one through. */
    private static volatile boolean applying;

    /** The exact file and content the app itself is writing, while it writes it. */
    private static volatile String applyingFile;
    private static volatile String applyingContent;

    /**
     * The project whose edit flow is in play: set when a turn starts on an attached project, so no
     * mutation of that project can happen between the request and the review.
     */
    private static volatile String editingProject;

    public static final class Pending {
        public final String projectDir;
        public final String fileRel;
        public final String newContent;
        public final String preview;
        public final String expectedSha256;
        public final long createdAt;

        Pending(String projectDir, String fileRel, String newContent, String preview, String expectedSha256,
                long createdAt) {
            this.projectDir = projectDir;
            this.fileRel = fileRel;
            this.newContent = newContent;
            this.preview = preview;
            this.expectedSha256 = expectedSha256;
            this.createdAt = createdAt;
        }

        public boolean isFresh(long now) {
            return now - createdAt <= WINDOW_MS;
        }
    }

    private AssistantApproval() {
    }

    /**
     * Records the change the app derived, at the moment it asks. Replaces any earlier pending change.
     * Returns null when there is no project to bind to.
     */
    public static synchronized Pending record(String projectDir, ProjectEditProposal change) {
        if (projectDir == null || change == null) {
            pending = null;
            return null;
        }
        pending = new Pending(projectDir, change.fileRel, change.after, change.preview(), change.expectedSha256,
                System.currentTimeMillis());
        return pending;
    }

    public static synchronized Pending peek() {
        return pending;
    }

    /**
     * Puts a change back in place after the screen was rebuilt, so his yes still applies the change
     * he was shown instead of starting the conversation over. Only an offer the journal still holds
     * as OFFERED reaches here.
     */
    static synchronized void restore(Pending call) {
        pending = call;
    }

    /** Rebuilds a pending change from the journal on disk. */
    static Pending rebuild(String projectDir, String fileRel, String newContent, String preview,
                           String expectedSha256, long createdAt) {
        return new Pending(projectDir, fileRel, newContent, preview, expectedSha256, createdAt);
    }

    public static synchronized void clear() {
        pending = null;
    }

    /**
     * True when this message is an approval and nothing else. A long message that happens to contain
     * "نعم" is a new request, not an approval of the old one.
     */
    public static boolean isApproval(String text) {
        String cleaned = tidy(text);
        if (cleaned.isEmpty() || cleaned.length() > 24) return false;
        // A continuation is never an approval, whatever else it contains.
        for (String word : CONTINUATIONS) {
            if (cleaned.equals(word)) return false;
        }
        for (String word : APPROVALS) {
            if (cleaned.equals(word)) return true;
        }
        for (String word : APPROVALS) {
            if (cleaned.startsWith(word + " ") || cleaned.endsWith(" " + word)) return true;
        }
        return false;
    }

    /**
     * True when this message only asks to carry on, in the same shape the approval check uses: the
     * whole message, short, nothing else. A long message that mentions "كمل" is a new request.
     */
    public static boolean isContinue(String text) {
        String cleaned = tidy(text);
        if (cleaned.isEmpty() || cleaned.length() > 24) return false;
        for (String word : CONTINUATIONS) {
            if (cleaned.equals(word)) return true;
        }
        return false;
    }

    /** The shared clean-up: trimmed, lower case, no trailing punctuation, single spaces. */
    private static String tidy(String text) {
        if (text == null) return "";
        String cleaned = text.trim().toLowerCase(java.util.Locale.ROOT)
                .replace("!", "").replace("؟", "").replace("?", "")
                .replace("،", " ").replace(",", " ").replace(".", " ").replace("…", " ");
        while (cleaned.contains("  ")) cleaned = cleaned.replace("  ", " ");
        return cleaned.trim();
    }

    /** What happened to an approval. */
    public enum Outcome {
        /** No pending change, so this is an ordinary message. */
        NONE,
        /** The pending change was applied. */
        APPLIED,
        /** The project open now is not the project the change was previewed on. */
        PROJECT_CHANGED,
        /** The change is older than the window. */
        STALE,
        /** The file changed on disk since the preview, so the preview no longer describes it. */
        CHANGED
    }

    /** Writes the change. Implemented by the caller so this class stays free of Android and network. */
    public interface Writer {
        void write(String fileRel, String newContent) throws Exception;
    }

    /**
     * Applies the pending change when this message approves it, exactly once: the pending change is
     * cleared before the writer runs, so a duplicate approval cannot repeat the edit.
     */
    public static synchronized Outcome applyIfApproved(String text, String currentProjectDir, Writer writer)
            throws Exception {
        Pending call = pending;
        if (call == null) return Outcome.NONE;
        if (!isApproval(text)) {
            // Anything that is not an approval replaces the pending change: he has moved on.
            pending = null;
            return Outcome.NONE;
        }
        pending = null;
        if (!call.isFresh(System.currentTimeMillis())) return Outcome.STALE;
        if (currentProjectDir == null || !currentProjectDir.equals(call.projectDir)) {
            return Outcome.PROJECT_CHANGED;
        }
        File project = new File(call.projectDir);
        ProjectEditProposal.Result check = ProjectEditProposal.derive(project, proposalFor(call));
        if (!check.accepted() || !check.change.expectedSha256.equals(call.expectedSha256)) {
            return Outcome.CHANGED;
        }
        applying = true;
        applyingFile = call.fileRel;
        applyingContent = call.newContent;
        editingProject = null;
        try {
            writer.write(call.fileRel, call.newContent);
        } finally {
            applying = false;
            applyingFile = null;
            applyingContent = null;
        }
        return Outcome.APPLIED;
    }

    /** True while the app itself is applying the approved change. */
    public static boolean isApplying() {
        return applying;
    }

    /** The file the app is writing right now, or null. */
    public static String applyingFile() {
        return applyingFile;
    }

    /** The content the app is writing right now, or null. */
    public static String applyingContent() {
        return applyingContent;
    }

    /** Marks that a turn on this project is in play, so the whole flow is covered, not just a preview. */
    public static void beginEditing(String projectDir) {
        editingProject = projectDir == null || projectDir.isEmpty() ? null : projectDir;
    }

    /** The project whose edit flow is in play, or null. */
    public static String editingProject() {
        return editingProject;
    }

    /** Called when the turn ends without a pending change, so the next turn is not restricted. */
    public static void endEditing() {
        editingProject = null;
    }

    /**
     * The file a change is waiting on, or null. While this is set, a model's own write to that same
     * file is refused: it would sidestep the preview he is being shown.
     */
    public static String waitingOnFile() {
        Pending call = pending;
        return call == null ? null : call.fileRel;
    }

    /** The typed proposal the pending change came from, rebuilt so the same validation runs again. */
    private static com.google.gson.JsonObject proposalFor(Pending call) {
        com.google.gson.JsonObject item = new com.google.gson.JsonObject();
        item.addProperty("studio_project_edit", ProjectEditProposal.STRING_RESOURCE);
        item.addProperty("key", keyOf(call));
        item.addProperty("value", newValueOf(call));
        return item;
    }

    private static String keyOf(Pending call) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("<string\\s+name=\"([a-z][a-z0-9_]{0,63})\"\\s*>").matcher(call.newContent);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String newValueOf(Pending call) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("<string\\s+name=\"[a-z][a-z0-9_]{0,63}\"\\s*>([^<]*)</string>").matcher(call.newContent);
        return matcher.find() ? matcher.group(1) : "";
    }
}
