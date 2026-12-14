package io.github.abdurazaaqmohammed.studio;

import android.content.Context;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.feature.system.LogcatService;
import io.github.abdurazaaqmohammed.util.misc.AppExecutors;
import io.github.abdurazaaqmohammed.util.misc.LogcatReader;

/**
 * Streams logcat through whichever path is available and copies every crash
 * or ANR it sees into {@link ProblemLog}.
 *
 * <p>Path selection is the upstream {@link LogcatService#determineMode(Context)}:
 * root when the user is on the root working mode and root answers, Shizuku when
 * Shizuku runs and the permission is granted, otherwise this app's own uid only.
 * The reader is the upstream one, so no new shell plumbing is added.
 */
public final class CrashCapture {

    private static final Object LOCK = new Object();

    private static LogcatReader reader;
    private static boolean running;
    private static LogcatReader.Mode mode = LogcatReader.Mode.OWN_APP;
    private static int captured;

    private CrashCapture() {
    }

    public static boolean isRunning() {
        synchronized (LOCK) {
            return running;
        }
    }

    public static LogcatReader.Mode mode() {
        synchronized (LOCK) {
            return mode;
        }
    }

    public static int captured() {
        synchronized (LOCK) {
            return captured;
        }
    }

    public static boolean privileged() {
        LogcatReader.Mode m = mode();
        return m == LogcatReader.Mode.ROOT || m == LogcatReader.Mode.SHIZUKU;
    }

    /** Short human label for the active path, shown in the UI. */
    public static String modeLabel(Context context) {
        switch (mode()) {
            case ROOT:
                return context.getString(R.string.studio_mode_root);
            case SHIZUKU:
                return context.getString(R.string.studio_mode_shizuku);
            default:
                return context.getString(R.string.studio_mode_own);
        }
    }

    public static void start(final Context context) {
        final Context app = context.getApplicationContext();
        AppExecutors.io().execute(() -> {
            synchronized (LOCK) {
                if (running) return;
                mode = LogcatService.determineMode(app);
                LogcatReader fresh = new LogcatReader(app, mode);
                reader = fresh;
                running = true;
                try {
                    fresh.start(new Sink(app));
                    ProblemLog.log(app, "CAPTURE",
                            "started, mode " + mode.name().toLowerCase(Locale.US));
                } catch (IOException | RuntimeException e) {
                    running = false;
                    reader = null;
                    ProblemLog.logThrowable(app, "CAPTURE", "could not start capture", e);
                }
            }
        });
    }

    public static void stop() {
        synchronized (LOCK) {
            if (reader != null) {
                try {
                    reader.stop();
                } catch (RuntimeException ignored) {
                    // The stream is already gone; nothing left to release.
                }
            }
            reader = null;
            running = false;
        }
    }

    /** Filters the log stream for crash and ANR markers and writes them out. */
    private static final class Sink implements LogcatReader.Listener {

        private static final int TRAIL_LINES = 40;

        private final Context app;
        private int trail;
        private String trailPackage;

        Sink(Context app) {
            this.app = app;
        }

        @Override
        public void onLines(List<LogcatReader.LogLine> lines) {
            if (lines == null) return;
            for (LogcatReader.LogLine line : lines) {
                String content = line.content == null ? "" : line.content;
                String tag = line.tag == null ? "" : line.tag;
                boolean marker = line.level == 'F'
                        || "AndroidRuntime".equals(tag)
                        || content.contains("FATAL EXCEPTION")
                        || content.contains("ANR in ")
                        || content.contains("Force finishing")
                        || content.contains("has died");
                if (marker) {
                    String owner = line.packageName;
                    if (owner == null || owner.isEmpty()) {
                        owner = trailPackage != null ? trailPackage : "unknown";
                    }
                    ProblemLog.recordCrash(app, owner, format(line, owner));
                    trailPackage = owner;
                    trail = TRAIL_LINES;
                    synchronized (LOCK) {
                        captured++;
                    }
                } else if (trail > 0) {
                    ProblemLog.write(app, "      " + tag + ": " + content);
                    trail--;
                }
            }
        }

        @Override
        public void onEof(String error) {
            synchronized (LOCK) {
                running = false;
            }
            ProblemLog.log(app, "CAPTURE", error == null
                    ? "log stream ended" : "log stream ended: " + error);
        }

        private String format(LogcatReader.LogLine line, String owner) {
            return "[" + ProblemLog.stamp() + "] [" + line.level + "] " + owner
                    + " " + (line.tag == null ? "" : line.tag) + ": " + line.content;
        }
    }
}
