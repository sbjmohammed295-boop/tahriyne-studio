package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import io.github.abdurazaaqmohammed.util.misc.AppLogs;

/**
 * Writes assistant and network failures into the same logs folder the app already uses for crash
 * reports, so the Error log screen lists everything in one place.
 */
public final class AgentLog {

    private AgentLog() {
    }

    public static File log(Context context, String tag, String body) {
        try {
            String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
            File out = new File(AppLogs.getLogsDir(), "ai_" + tag + "_" + stamp + ".txt");
            try (FileWriter fw = new FileWriter(out, false)) {
                fw.write("Tahriyne Studio assistant\n");
                fw.write(new Date().toString());
                fw.write("\nkind ");
                fw.write(tag);
                fw.write("\n\n");
                fw.write(body == null ? "" : body);
                fw.write("\n");
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    public static File logThrowable(Context context, String tag, Throwable t) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        Throwable cause = t.getCause();
        while (cause != null) {
            pw.println("Caused by:");
            cause.printStackTrace(pw);
            cause = cause.getCause();
        }
        pw.flush();
        return log(context, tag, sw.toString());
    }
}
