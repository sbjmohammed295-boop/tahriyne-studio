package io.github.abdurazaaqmohammed.studio;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.util.misc.AppExecutors;

/**
 * Runs one Studio action so that a failure shows a message instead of taking the
 * process down, and leaves a line in the crash trail before the work starts.
 *
 * <p>Two different jobs, deliberately kept apart:</p>
 * <ul>
 *   <li>{@link #begin} writes the breadcrumb to disk before anything heavy runs.
 *       If the process is killed by the system, a native library, or an error no
 *       Java handler can catch, that line is what names the action afterwards.</li>
 *   <li>{@link #run} and {@link #failed} catch {@link Throwable} (not Exception:
 *       an OutOfMemoryError or a NoClassDefFoundError is exactly the kind of thing
 *       that kills the app today) and render it as a message with the log path.</li>
 * </ul>
 */
public final class ActionGuard {

    private ActionGuard() {
    }

    /** Runs a tap handler body: breadcrumb first, then the work, failures rendered. */
    public static void run(Context activity, String label, String detail, Runnable work) {
        begin(activity, label, detail);
        try {
            work.run();
        } catch (Throwable error) {
            failed(activity, label, error);
        }
    }

    /** Breadcrumb only. Call before any heavy work so a hard death still names the step. */
    public static void begin(Context context, String label, String detail) {
        if (context == null) return;
        try {
            ProblemLog.trace(context, "ACTION",
                    label + (detail == null || detail.isEmpty() ? "" : " | " + detail));
        } catch (Throwable ignored) {
            // The trail is best effort; the action still runs.
        }
    }

    public static void done(Context context, String label) {
        if (context == null) return;
        try {
            ProblemLog.trace(context, "ACTION", label + " | finished");
        } catch (Throwable ignored) {
        }
    }

    /** Records a failure and renders it. Safe to call from a worker thread. */
    public static void failed(Context context, String label, Throwable error) {
        if (context == null) return;
        try {
            ProblemLog.trace(context, "ACTION-FAILED", label + "\n" + ProblemLog.stack(error));
        } catch (Throwable ignored) {
        }
        if (!(context instanceof Activity)) return;
        final Activity activity = (Activity) context;
        AppExecutors.runOnUiIfAlive(activity, () -> show(activity, label, error));
    }

    private static void show(Activity activity, String label, Throwable error) {
        try {
            String detail = error == null
                    ? activity.getString(R.string.studio_action_failed_unknown)
                    : error.getClass().getSimpleName() + ": " + error.getMessage();
            String body = activity.getString(R.string.studio_action_failed_body,
                    label, detail, ProblemLog.mirrorPath());
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.studio_action_failed)
                    .setMessage(body)
                    .setNegativeButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.copy_log,
                            (d, w) -> copy(activity, label + "\n" + ProblemLog.stack(error)))
                    .show();
        } catch (Throwable ignored) {
            try {
                Toast.makeText(activity, R.string.studio_action_failed, Toast.LENGTH_LONG).show();
            } catch (Throwable ignoredAgain) {
                // Nothing left to render with.
            }
        }
    }

    private static void copy(Context context, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("studio", text));
            Toast.makeText(context, R.string.copy_log, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
