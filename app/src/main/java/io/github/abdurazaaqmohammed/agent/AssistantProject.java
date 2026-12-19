package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import java.io.File;

/**
 * The decompiled project the assistant is currently pointed at. Set whenever a decompile runs,
 * whether the assistant started it or the user did it from the file browser, so the next question
 * does not need the path again.
 */
public final class AssistantProject {

    private static final String P_DIR = "assistant_project_dir";
    private static final String P_SOURCE = "assistant_project_source";
    private static final String P_KIND = "assistant_project_kind";
    private static final String P_COUNT = "assistant_project_count";
    private static final String P_TIME = "assistant_project_time";
    private static final String P_FILE = "assistant_project_open_file";

    private AssistantProject() {
    }

    private static SharedPreferences prefs(Context c) {
        return PreferenceManager.getDefaultSharedPreferences(c);
    }

    public static void set(Context c, File target, String source, int classCount) {
        boolean zip = target != null && target.getName().toLowerCase().endsWith(".zip");
        prefs(c).edit()
                .putString(P_DIR, target == null ? "" : target.getPath())
                .putString(P_SOURCE, source == null ? "" : source)
                .putString(P_KIND, zip ? "java zip" : "java folder")
                .putInt(P_COUNT, classCount)
                .putLong(P_TIME, System.currentTimeMillis())
                .apply();
    }

    /** Marks which file of the project is open in the project screen. */
    public static void setOpenFile(Context c, String path) {
        prefs(c).edit().putString(P_FILE, path == null ? "" : path).apply();
    }

    public static String openFile(Context c) {
        return prefs(c).getString(P_FILE, "");
    }

    public static void setKind(Context c, String kind) {
        prefs(c).edit().putString(P_KIND, kind == null ? "" : kind).apply();
    }

    public static void clear(Context c) {
        prefs(c).edit().remove(P_DIR).remove(P_SOURCE).remove(P_KIND).remove(P_COUNT).remove(P_TIME).remove(P_FILE).apply();
    }

    public static String describe(Context c) {
        String dir = prefs(c).getString(P_DIR, "");
        if (dir == null || dir.isEmpty()) return "";
        String source = prefs(c).getString(P_SOURCE, "");
        String kind = prefs(c).getString(P_KIND, "");
        int count = prefs(c).getInt(P_COUNT, 0);
        String open = openFile(c);
        return "Current project: " + dir + " (" + kind + ", " + count + " files)"
                + (source.isEmpty() ? "" : ", decompiled from " + source)
                + (open.isEmpty() ? "" : ". The user has this file open right now: " + open);
    }

    /** "java folder", "smali project" and so on, empty when unknown. */
    public static String kind(Context c) {
        return prefs(c).getString(P_KIND, "");
    }

    /** How many files the project was last seen with. */
    public static int count(Context c) {
        return prefs(c).getInt(P_COUNT, 0);
    }

    /** The APK or dex the current project came from, empty when unknown. */
    public static String source(Context c) {
        return prefs(c).getString(P_SOURCE, "");
    }

    public static String dir(Context c) {
        return prefs(c).getString(P_DIR, "");
    }
}
