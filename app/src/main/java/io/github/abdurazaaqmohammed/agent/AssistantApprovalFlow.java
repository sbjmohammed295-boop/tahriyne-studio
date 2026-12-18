package io.github.abdurazaaqmohammed.agent;

import java.io.File;

/**
 * The two turns of an approved edit, in one place so both can be driven and tested without a phone.
 *
 * <p>Turn one: the model's reply is a typed proposal, never prose and never a preview. The app finds
 * the file, reads the current value itself, builds the before and after, records that exact change
 * and returns the one line he sees. If the reply is not a supported proposal, nothing is recorded
 * and no approval is offered: he gets a plain answer instead of a yes/no that would do nothing.</p>
 *
 * <p>Turn two: a short approval applies the recorded change, once, on the same project, and only
 * while the file on disk is still the one the preview was built from.</p>
 */
public final class AssistantApprovalFlow {

    private AssistantApprovalFlow() {
    }

    /** What turn one produced. */
    public static final class Offered {
        /** The line to show him, derived from the file. Null when nothing was offered. */
        public final String preview;
        /** Why a proposal that was present could not be used. Null when there was no proposal. */
        public final String refusal;

        private Offered(String preview, String refusal) {
            this.preview = preview;
            this.refusal = refusal;
        }

        public boolean offered() {
            return preview != null;
        }
    }

    /**
     * Turn one: read a reply, and if it is a supported proposal for the project that is open, derive
     * it from the file and record it. Records nothing when the reply is prose.
     */
    public static Offered offer(String reply, String projectDir) {
        com.google.gson.JsonObject proposal = ProjectEditProposal.parse(reply);
        if (proposal == null) return new Offered(null, null);
        if (projectDir == null || projectDir.isEmpty()) {
            return new Offered(null, "no project is open, so there is nothing to change");
        }
        ProjectEditProposal.Result derived = ProjectEditProposal.derive(new File(projectDir), proposal);
        if (!derived.accepted()) return new Offered(null, derived.refusal);
        AssistantApproval.record(projectDir, derived.change);
        return new Offered(derived.change.preview(), null);
    }

    /**
     * True when this message is an approval but no change is waiting for it.
     *
     * <p>Sending a bare "نعم" to a model with nothing attached is exactly what started the loop he
     * saw: the endpoint gets one word and no context. The honest answer is local: say that nothing is
     * waiting, and let him ask for the change in his own words.</p>
     */
    public static boolean approvalWithNothingPending(String text) {
        return AssistantApproval.isApproval(text) && AssistantApproval.peek() == null;
    }

    /**
     * Turn two: apply the recorded change when this message approves it. Nothing is written by a
     * prose message, a duplicate approval, a stale change, a different project or a changed file.
     */
    public static AssistantApproval.Outcome approve(String text, String projectDir,
                                                    AssistantApproval.Writer writer) throws Exception {
        return AssistantApproval.applyIfApproved(text, projectDir, writer);
    }
}
