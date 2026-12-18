package io.github.abdurazaaqmohammed.mcp;

/**
 * Progress for a call that is still running.
 *
 * <p>Only the opt-in stream endpoint binds a sink; every other path leaves it empty and every call
 * to {@link #report} is a no-op, so nothing changes for the endpoint that exists today. A tool that
 * never calls this is not a bug: the stream says plainly that the tool reports no progress, rather
 * than leaving a client watching a silent connection.</p>
 */
public final class HostProgress {

    /** Where a stream endpoint writes its frames. */
    public interface Sink {
        void progress(String stage, String message, int percent);
    }

    private static final ThreadLocal<Sink> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> USED = new ThreadLocal<>();

    private HostProgress() {
    }

    static void bind(Sink sink) {
        CURRENT.set(sink);
        USED.set(Boolean.FALSE);
    }

    static void unbind() {
        CURRENT.remove();
        USED.remove();
    }

    /** True when the call running on this thread wrote at least one progress frame. */
    static boolean usedOnThisThread() {
        return Boolean.TRUE.equals(USED.get());
    }

    /** Reports one step. Silent when no stream is listening. */
    public static void report(String stage, String message, int percent) {
        Sink sink = CURRENT.get();
        if (sink == null) return;
        USED.set(Boolean.TRUE);
        try {
            sink.progress(stage == null ? "" : stage, message == null ? "" : message,
                    Math.max(0, Math.min(100, percent)));
        } catch (Throwable ignored) {
            // A client that went away must not fail the work it asked for.
        }
    }

    /** One SSE frame, exactly as the stream endpoint writes it. */
    public static String frame(String stage, String message, int percent) {
        String payload = "{\"stage\":" + quote(stage) + ",\"message\":" + quote(message)
                + ",\"percent\":" + Math.max(0, Math.min(100, percent)) + "}";
        return "event: progress\ndata: " + payload + "\n\n";
    }

    /** The frame written when a tool finished without reporting anything. */
    public static String noProgressFrame() {
        return "event: note\ndata: {\"note\":\"this tool reports no progress; it answers once when it is done\"}\n\n";
    }

    private static String quote(String value) {
        String text = value == null ? "" : value;
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "") + "\"";
    }
}
