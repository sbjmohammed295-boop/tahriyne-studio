package io.github.abdurazaaqmohammed.studio;

import android.content.Context;
import android.util.Log;

import io.github.abdurazaaqmohammed.util.misc.AppLogs;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One plain-text file that collects everything that went wrong: Studio's own
 * crashes, crashes and ANRs of other apps while a privileged capture path is
 * active, and a record of every app opened from Studio's launcher plus whether
 * it came back alive.
 *
 * <p>Deliberately dumb: a synchronized append into
 * {@code <filesDir>/problems/problems.log}, rotated at {@link #MAX_BYTES} so a
 * long capture cannot fill the phone. No database, no allocation beyond the
 * line being written.
 */
public final class ProblemLog {

    private static final String TAG = "ProblemLog";
    private static final long MAX_BYTES = 512L * 1024L;
    private static final long MAX_MIRROR_BYTES = 256L * 1024L;
    private static final int MAX_TRACKED_PACKAGES = 64;
    private static final int MAX_STACK_LINES = 80;

    private static final SimpleDateFormat STAMP =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);

    /** Package to the time of its last captured crash, bounded LRU. */
    private static final Map<String, Long> LAST_CRASH =
            new LinkedHashMap<String, Long>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > MAX_TRACKED_PACKAGES;
                }
            };

    /** What the launcher recorded about one app: when it opened and how it ended. */
    public static final class Launch {
        public final long openedAt;
        public long backAt;
        public boolean crashed;

        Launch(long openedAt) {
            this.openedAt = openedAt;
        }
    }

    private static final Map<String, Launch> LAUNCHES =
            new LinkedHashMap<String, Launch>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Launch> eldest) {
                    return size() > MAX_TRACKED_PACKAGES;
                }
            };

    private static boolean crashHandlerInstalled;

    private ProblemLog() {
    }

    public static File dir(Context context) {
        File d = new File(context.getApplicationContext().getFilesDir(), "problems");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    public static File file(Context context) {
        return new File(dir(context), "problems.log");
    }

    static String stamp() {
        synchronized (STAMP) {
            return STAMP.format(new Date());
        }
    }

    /** Appends one line, rotating the file first when it grew past the cap. */
    public static synchronized void write(Context context, String line) {
        if (context == null || line == null) return;
        File f = file(context);
        try {
            if (f.length() > MAX_BYTES) rotate(context, f);
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "cannot write the problems file", e);
        }
    }

    private static void rotate(Context context, File f) {
        File previous = new File(dir(context), "problems.1.log");
        //noinspection ResultOfMethodCallIgnored
        previous.delete();
        //noinspection ResultOfMethodCallIgnored
        f.renameTo(previous);
    }

    public static void log(Context context, String tag, String message) {
        write(context, "[" + stamp() + "] [" + tag + "] " + message);
    }

    public static void logThrowable(Context context, String tag, String message, Throwable error) {
        write(context, "[" + stamp() + "] [" + tag + "] " + message + "\n" + stack(error));
    }

    /** The last thing Studio was asked to do, so a death with no message still names it. */
    private static volatile String lastAction = "";

    public static String lastAction() {
        return lastAction;
    }

    /**
     * Writes a line to both the private problems file and the logs folder the user
     * can open in any file manager ({@code Tahriyne Studio/logs/studio-crash.log}).
     *
     * <p>Use this for anything that has to survive the process disappearing: an
     * uncaught error, or a native crash / low-memory kill where no Java handler
     * gets to run at all. Each call is flushed before returning.</p>
     */
    public static void trace(Context context, String tag, String message) {
        if (context == null || message == null) return;
        if ("ACTION".equals(tag)) lastAction = message;
        String line = "[" + stamp() + "] [" + tag + "] " + message;
        write(context, line);
        mirror(line);
    }

    /** Appends to the user-reachable log. Never throws: a broken mirror must not matter. */
    static synchronized void mirror(String line) {
        try {
            File dir = AppLogs.getLogsDir();
            if (dir == null) return;
            File f = new File(dir, "studio-crash.log");
            if (f.length() > MAX_MIRROR_BYTES) {
                //noinspection ResultOfMethodCallIgnored
                new File(dir, "studio-crash.1.log").delete();
                //noinspection ResultOfMethodCallIgnored
                f.renameTo(new File(dir, "studio-crash.1.log"));
            }
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (Throwable ignored) {
            // Storage full, no all-files access, path gone: the private copy is enough.
        }
    }

    /** Path shown to the user so they can find the mirrored log themselves. */
    public static String mirrorPath() {
        try {
            File dir = AppLogs.getLogsDir();
            if (dir == null) return "studio-crash.log";
            return new File(dir, "studio-crash.log").getAbsolutePath();
        } catch (Throwable e) {
            return "studio-crash.log";
        }
    }

    public static String stack(Throwable error) {
        if (error == null) return "    (no exception)";
        StringBuilder sb = new StringBuilder();
        sb.append("    ").append(error);
        StackTraceElement[] frames = error.getStackTrace();
        int limit = Math.min(frames == null ? 0 : frames.length, MAX_STACK_LINES);
        for (int i = 0; i < limit; i++) sb.append("\n      at ").append(frames[i]);
        Throwable cause = error.getCause();
        int guard = 0;
        while (cause != null && guard++ < 3) {
            sb.append("\n    caused by ").append(cause);
            StackTraceElement[] cf = cause.getStackTrace();
            int cl = Math.min(cf == null ? 0 : cf.length, 20);
            for (int i = 0; i < cl; i++) sb.append("\n      at ").append(cf[i]);
            cause = cause.getCause();
        }
        return sb.toString();
    }

    /** Notes a captured crash for a package so a launch record can name it. */
    public static synchronized void recordCrash(Context context, String packageName, String line) {
        String owner = packageName == null || packageName.isEmpty() ? "unknown" : packageName;
        LAST_CRASH.put(owner, System.currentTimeMillis());
        write(context, line);
    }

    public static synchronized boolean crashedSince(String packageName, long since) {
        if (packageName == null) return false;
        Long at = LAST_CRASH.get(packageName);
        return at != null && at >= since;
    }

    public static void recordLaunch(Context context, String packageName, String label) {
        synchronized (ProblemLog.class) {
            LAUNCHES.put(packageName, new Launch(System.currentTimeMillis()));
        }
        write(context, "[" + stamp() + "] [OPEN] " + label + " (" + packageName + ")");
    }

    /** Copy of the recorded launches, package to record. */
    public static synchronized Map<String, Launch> launches() {
        return new LinkedHashMap<>(LAUNCHES);
    }

    public static synchronized Launch lastLaunch(String packageName) {
        return packageName == null ? null : LAUNCHES.get(packageName);
    }

    public static void recordReturn(Context context, String packageName, String label,
                                    long elapsedMs, boolean crashed) {
        synchronized (ProblemLog.class) {
            Launch record = LAUNCHES.get(packageName);
            if (record != null) {
                record.backAt = System.currentTimeMillis();
                record.crashed = crashed;
            }
        }
        long seconds = Math.max(0L, elapsedMs / 1000L);
        write(context, "[" + stamp() + "] [BACK] " + label + " (" + packageName + ") after "
                + seconds + "s" + (crashed ? " - it crashed while it was open" : ""));
    }

    /** Installs Studio's own uncaught-exception handler once per process. */
    public static synchronized void installCrashHandler(Context context) {
        if (crashHandlerInstalled) return;
        crashHandlerInstalled = true;
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                trace(app, "CRASH", "Studio itself crashed, thread " + thread.getName()
                        + (lastAction.isEmpty() ? "" : "\n    last action: " + lastAction)
                        + "\n" + stack(error));
            } catch (Throwable ignored) {
                // Never mask the original crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /** Current contents of the newest file, bounded by the rotation cap. */
    public static String read(Context context) {
        File f = file(context);
        if (!f.isFile()) return "";
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException | RuntimeException e) {
            return "Could not read the problems file: " + e;
        }
    }

    public static long size(Context context) {
        return file(context).length();
    }

    public static synchronized void clear(Context context) {
        //noinspection ResultOfMethodCallIgnored
        file(context).delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dir(context), "problems.1.log").delete();
        LAST_CRASH.clear();
    }
}
