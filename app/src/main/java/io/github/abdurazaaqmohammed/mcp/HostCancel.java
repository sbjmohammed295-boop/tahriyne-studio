package io.github.abdurazaaqmohammed.mcp;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stopping a host tool call that is already running.
 *
 * <p>A JSON-RPC client sends {@code notifications/cancelled} with the id of the call it wants
 * stopped. That is too late to un-send the request, so the honest contract is: the call is marked
 * cancelled at once, and every loop that can check does check and stops at its next step. A tool
 * that is inside an external process cannot be stopped by a flag; it is marked cancelled and the
 * work it already started finishes. Saying that plainly is better than implying a stop that does
 * not happen.</p>
 */
public final class HostCancel {

    /** The token for one call. */
    public static final class Token {
        private volatile boolean cancelled;
        private volatile String reason = "";

        public boolean isCancelled() {
            return cancelled;
        }

        public String reason() {
            return reason;
        }

        void cancel(String why) {
            reason = why == null ? "" : why;
            cancelled = true;
        }
    }

    /** Thrown at a checkpoint so a running tool unwinds instead of finishing work nobody wants. */
    public static final class Cancelled extends RuntimeException {
        public Cancelled(String message) {
            super(message);
        }
    }

    private static final Map<String, Token> RUNNING = new ConcurrentHashMap<>();
    private static final ThreadLocal<Token> CURRENT = new ThreadLocal<>();

    private HostCancel() {
    }

    /** Registers a call and makes its token visible to the thread that runs it. */
    public static Token begin(String requestId) {
        Token token = new Token();
        if (requestId != null && !requestId.isEmpty()) RUNNING.put(requestId, token);
        CURRENT.set(token);
        return token;
    }

    public static void end(String requestId) {
        if (requestId != null && !requestId.isEmpty()) RUNNING.remove(requestId);
        CURRENT.remove();
    }

    /** Marks a running call cancelled. Returns false when nothing with that id is running. */
    public static boolean cancel(String requestId, String reason) {
        if (requestId == null) return false;
        Token token = RUNNING.get(requestId);
        if (token == null) return false;
        token.cancel(reason);
        return true;
    }

    /** The token of the call running on this thread, or null. */
    public static Token current() {
        return CURRENT.get();
    }

    /** Called by a tool at a safe point: throws when the user cancelled the call it is part of. */
    public static void check() {
        Token token = CURRENT.get();
        if (token != null && token.isCancelled()) {
            throw new Cancelled(token.reason().isEmpty()
                    ? "cancelled by the user"
                    : "cancelled by the user: " + token.reason());
        }
    }

    /** How many calls are running, for a test or a status line. */
    public static int running() {
        return RUNNING.size();
    }
}
