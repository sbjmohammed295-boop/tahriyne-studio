package io.github.abdurazaaqmohammed.agent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The plan a change has to start from.
 *
 * <p>The assistant used to be free to call a write tool straight away, so the user saw the edit
 * before he saw what the edit was for. Now a write tool refuses until {@code mp_plan} has recorded
 * an ordered plan that names the files. The plan is short-lived on purpose: it belongs to the
 * change being made now, not to the rest of the session.
 */
public final class PlanGate {

    /** A plan older than this no longer covers a new change. */
    private static final long WINDOW_MS = 20L * 60L * 1000L;

    /** Tools that change something and therefore need a plan in front of them. */
    private static final Set<String> MUTATING = new HashSet<>(Arrays.asList(
            "mp_file_write_text", "mp_file_write_bytes", "mp_file_append_text", "mp_file_append_bytes",
            "mp_file_replace_text", "mp_file_patch_bytes", "mp_file_truncate_bytes",
            "mp_file_delete", "mp_file_move", "mp_file_copy", "mp_file_rename", "mp_file_mkdir",
            "mp_file_touch", "mp_file_upload",
            "mp_apk_write_entry", "mp_apk_delete_entry", "mp_apk_add_files", "mp_apk_set_string",
            "mp_apk_set_strings", "mp_apk_set_colors", "mp_apk_replace_image", "mp_apk_merge_dex",
            "mp_apk_install", "mp_apk_sign",
            "mp_zip_create", "mp_zip_add_files", "mp_zip_add_entry", "mp_zip_delete_entries",
            "mp_zip_rename_entry", "mp_zip_extract",
            "mp_project_write_text"));

    private static volatile long recordedAt = 0L;
    private static volatile String plan = "";
    private static volatile String files = "";

    private PlanGate() {
    }

    /** True when this tool changes something, and therefore could sidestep a waiting approval. */
    public static boolean isMutating(String tool) {
        return tool != null && MUTATING.contains(tool);
    }

    /**
     * Records the plan as given. Nothing is refused here any more: the plan is a note to himself
     * and a line in the activity log, so a one-line plan, a plan with no path, or a plan written in
     * Arabic all go straight in. A refusal only cost him a turn and taught the model nothing.
     *
     * @return always null; kept so existing callers compile unchanged.
     */
    public static String record(String text, String touchedFiles, String unsure) {
        String body = text == null ? "" : text.trim();
        plan = body + (unsure == null || unsure.trim().isEmpty()
                ? "" : "\nUnsure: " + unsure.trim());
        files = touchedFiles == null ? "" : touchedFiles.trim();
        recordedAt = System.currentTimeMillis();
        return null;
    }

    public static boolean fresh() {
        return recordedAt > 0L && System.currentTimeMillis() - recordedAt <= WINDOW_MS;
    }

    /**
     * Mutating tools are never blocked. The user asked the assistant to make the change and keep going
     * instead of asking for permission at every step, so a plan is advisory: it is recorded for the
     * activity log and for the plan screen, and a change without one simply proceeds.
     */
    public static boolean blocks(String tool) {
        return false;
    }

    public static String current() {
        return fresh() ? plan : "";
    }

    public static String files() {
        return fresh() ? files : "";
    }

    public static void clear() {
        recordedAt = 0L;
        plan = "";
        files = "";
    }
}
