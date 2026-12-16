package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * What the phone has for building, found once and remembered.
 *
 * <p>Building a project needs Termux with a JDK inside it, and Gradle unless the project carries
 * its own wrapper. None of that is required for the app to work, so nothing here runs at startup
 * and nothing here touches the UI thread: the presence of Termux is asked once per process, the
 * JDK and Gradle answer is kept for a few minutes, and a missing toolchain becomes one sentence
 * instead of a build that dies halfway.
 */
public final class Toolchain {

    /** How long a JDK/Gradle answer is trusted before asking Termux again. */
    private static final long PROBE_TTL_MS = 10L * 60L * 1000L;
    private static final long PROBE_WAIT_MS = 6000L;
    private static final String JAVA_YES = "STUDIO_JAVA:yes";
    private static final String JAVA_NO = "STUDIO_JAVA:no";
    private static final String GRADLE_YES = "STUDIO_GRADLE:yes";
    private static final String GRADLE_NO = "STUDIO_GRADLE:no";

    /** The answer for one project: what exists, and what to tell the user when it is not enough. */
    public static final class State {
        public final boolean termux;
        public final boolean java;
        public final boolean gradle;
        public final boolean answered;
        /** True when a build can be attempted for a project that may or may not carry gradlew. */
        public final boolean ready;

        State(boolean termux, boolean java, boolean gradle, boolean answered, boolean ready) {
            this.termux = termux;
            this.java = java;
            this.gradle = gradle;
            this.answered = answered;
            this.ready = ready;
        }
    }

    private static volatile Boolean termuxCached;
    private static volatile long probedAt;
    private static volatile boolean javaCached;
    private static volatile boolean gradleCached;

    private Toolchain() {
    }

    /** Termux installed, asked once per process: the package manager is not consulted again. */
    public static boolean termuxInstalled(Context context) {
        Boolean cached = termuxCached;
        if (cached != null) return cached;
        boolean found;
        try {
            context.getPackageManager().getPackageInfo("com.termux", 0);
            found = true;
        } catch (PackageManager.NameNotFoundException notInstalled) {
            found = false;
        } catch (Throwable other) {
            found = false;
        }
        termuxCached = found;
        return found;
    }

    /**
     * Checks the toolchain for a project that has (or lacks) its own wrapper.
     *
     * @param hasWrapper true when the project carries gradlew, which makes a system Gradle unnecessary
     */
    public static State check(Context context, boolean hasWrapper) {
        boolean termux = termuxInstalled(context);
        if (!termux) return new State(false, false, false, true, false);
        boolean fresh = System.currentTimeMillis() - probedAt < PROBE_TTL_MS;
        if (!fresh) {
            probeInsideTermux(context);
        }
        boolean ready = javaCached && (hasWrapper || gradleCached);
        return new State(true, javaCached, gradleCached, true, ready);
    }

    /** Forgets the JDK/Gradle answer so the next check asks again, after the user installs something. */
    public static void invalidate() {
        probedAt = 0L;
    }

    private static void probeInsideTermux(Context context) {
        File log;
        try {
            File dir = new File(context.getFilesDir(), "builds");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            log = new File(dir, "toolchain-" + System.currentTimeMillis() + ".log");
        } catch (Throwable ignored) {
            return;
        }
        String command = "command -v java >/dev/null 2>&1 && echo " + JAVA_YES + " || echo " + JAVA_NO
                + "; command -v gradle >/dev/null 2>&1 && echo " + GRADLE_YES + " || echo " + GRADLE_NO;
        try {
            var launched = TermuxBridge.run(context, command, null, log);
            if (launched.has("error")) return;
        } catch (Throwable ignored) {
            return;
        }
        long deadline = System.currentTimeMillis() + PROBE_WAIT_MS;
        boolean sawJava = false, sawGradle = false;
        while (System.currentTimeMillis() < deadline) {
            String text = readAll(log);
            if (text.contains(JAVA_YES) || text.contains(JAVA_NO)) {
                javaCached = text.contains(JAVA_YES);
                sawJava = true;
            }
            if (text.contains(GRADLE_YES) || text.contains(GRADLE_NO)) {
                gradleCached = text.contains(GRADLE_YES);
                sawGradle = true;
            }
            if (sawJava && sawGradle) break;
            try {
                Thread.sleep(200L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        // No answer in time is not a yes: the build would only fail later and slower.
        if (sawJava || sawGradle) {
            probedAt = System.currentTimeMillis();
        } else {
            javaCached = false;
            gradleCached = false;
        }
        try {
            //noinspection ResultOfMethodCallIgnored
            log.delete();
        } catch (Throwable ignored) {
        }
    }

    private static String readAll(File file) {
        if (file == null || !file.isFile()) return "";
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length <= 0) return "";
            byte[] bytes = new byte[(int) Math.min(length, 8192L)];
            raf.readFully(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }
}
