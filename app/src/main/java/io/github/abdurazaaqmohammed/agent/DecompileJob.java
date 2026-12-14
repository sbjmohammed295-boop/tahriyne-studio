package io.github.abdurazaaqmohammed.agent;

/**
 * One switch the heavy Java decompile checks between classes, so a Cancel button can actually stop it.
 */
public final class DecompileJob {

    private static volatile boolean cancelled;

    private DecompileJob() {
    }

    public static void reset() {
        cancelled = false;
    }

    public static void cancel() {
        cancelled = true;
    }

    public static boolean isCancelled() {
        return cancelled;
    }
}
