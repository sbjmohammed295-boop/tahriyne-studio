package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.widget.Toast;

import java.io.File;

/**
 * The last catch before a background thread takes the app down with it.
 *
 * <p>An exception on a background thread kills the whole process, and these screens do their file
 * work on background threads. The app already records every crash through its own handler, but a
 * recorded crash is still a crash: what is wanted is a readable line and a screen that stays open.
 * So every thread in the tools screens runs its body through here, and anything that escapes is
 * written to the error log and shown once, in words, instead of killing the app.</p>
 */
public final class Guard {

    private Guard() {
    }

    /** Runs a body, and turns anything that escapes into a log line and one readable message. */
    public static void run(Context context, String where, Runnable body) {
        if (body == null) return;
        try {
            body.run();
        } catch (Throwable error) {
            failed(context, where, error);
        }
    }

    /** A background thread whose body cannot take the process down with it. Started at once. */
    public static Thread thread(Context context, String where, Runnable body) {
        Thread thread = new Thread(() -> run(context, where, body));
        thread.start();
        return thread;
    }

    /** Records the failure and shows one short line. Never throws itself. */
    public static void failed(Context context, String where, Throwable error) {
        try {
            AgentLog.logThrowable(context, where, error);
        } catch (Throwable ignored) {
        }
        String line = message(where, error);
        try {
            if (context != null) {
                Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
                Toast.makeText(app, line, Toast.LENGTH_LONG).show();
            }
        } catch (Throwable ignored) {
            // A toast needs a main thread and a live process; neither is guaranteed here.
        }
    }

    /** The sentence a person reads. Short, and it names the step that failed. */
    public static String message(String where, Throwable error) {
        String step = where == null || where.isEmpty() ? "this step" : where;
        String kind = error == null ? "unknown" : error.getClass().getSimpleName();
        String detail = error == null || error.getMessage() == null ? "" : error.getMessage().trim();
        if (detail.length() > 160) detail = detail.substring(0, 160) + "…";
        String line = "تعذّر إكمال " + step + " (" + kind + ")";
        if (!detail.isEmpty()) line = line + ": " + detail;
        return line + ". سُجّل في سجلّ الأخطاء، ولم يتغيّر شيء في الملفات.";
    }

    /** A whole number from user input, or the fallback when it is not one. */
    public static int intOr(String raw, int fallback) {
        if (raw == null) return fallback;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    /** A path that exists as a file, or null. */
    public static File fileOrNull(String path) {
        if (path == null || path.trim().isEmpty()) return null;
        try {
            File file = new File(path.trim());
            return file.isFile() ? file : null;
        } catch (Throwable error) {
            return null;
        }
    }

    /** True when the path names an existing file whose name ends in .apk. */
    public static boolean isApk(String path) {
        File file = fileOrNull(path);
        return file != null && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".apk");
    }

    /** The text of a view's content, never null. */
    public static String textOr(CharSequence value, String fallback) {
        if (value == null) return fallback;
        String text = value.toString().trim();
        return text.isEmpty() ? fallback : text;
    }
}
