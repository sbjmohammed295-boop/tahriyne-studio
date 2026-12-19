package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.preference.PreferenceManager;

import java.io.File;

/**
 * The one file or folder he picked with the system picker, remembered locally.
 *
 * <p>Only the selection itself is kept: the URI the system gave us, the name it showed, and whether
 * it is a folder. Read-only, and nothing else. The URI never leaves the app: no provider prompt
 * gets it, and no answer prints it. A grant that has been revoked, or a file that has gone, is
 * treated as no selection at all, so the assistant never claims to see something it cannot.</p>
 */
final class AssistantSelectionStore {

    private static final String P_URI = "assistant_selection_uri";
    private static final String P_NAME = "assistant_selection_name";
    private static final String P_TREE = "assistant_selection_tree";
    private static final String P_AT = "assistant_selection_at";

    record Selection(String uri, String name, boolean tree, long at) { }

    private AssistantSelectionStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    /**
     * Remembers what he picked. Asks for a durable read grant when the picker offered one, and
     * ignores a refusal: the selection still works for this session, and reachable() will tell the
     * truth once it does not.
     */
    static void record(Context context, Uri uri, String name, boolean tree) {
        if (context == null || uri == null) return;
        try {
            context.getContentResolver().takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException noDurableGrant) {
            // A one-shot grant is still a valid selection; it simply does not outlive the process.
        }
        prefs(context).edit()
                .putString(P_URI, uri.toString())
                .putString(P_NAME, name == null ? "" : name)
                .putBoolean(P_TREE, tree)
                .putLong(P_AT, System.currentTimeMillis())
                .apply();
    }

    static Selection read(Context context) {
        SharedPreferences prefs = prefs(context);
        String uri = prefs.getString(P_URI, "");
        if (uri == null || uri.isEmpty()) return null;
        return new Selection(uri, prefs.getString(P_NAME, ""), prefs.getBoolean(P_TREE, false),
                prefs.getLong(P_AT, 0L));
    }

    static void clear(Context context) {
        prefs(context).edit().remove(P_URI).remove(P_NAME).remove(P_TREE).remove(P_AT).apply();
    }

    /**
     * True while the selection can still be read. A revoked grant, an uninstalled provider or a
     * deleted file all answer false, and the caller must then say the selection is gone instead of
     * pretending it is there.
     */
    static boolean reachable(Context context, Selection selection) {
        if (context == null || selection == null || selection.uri().isEmpty()) return false;
        Uri uri;
        try {
            uri = Uri.parse(selection.uri());
        } catch (RuntimeException broken) {
            return false;
        }
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            return path != null && new File(path).exists();
        }
        try (android.content.res.AssetFileDescriptor ignored =
                     context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            return true;
        } catch (Exception gone) {
            // A revoked grant, a provider that went away, a deleted file: all of it means the
            // selection can no longer be read, and the answer has to say so.
            return false;
        }
    }

    /** The selection if it is still readable, otherwise null. */
    static Selection usable(Context context) {
        Selection selection = read(context);
        return reachable(context, selection) ? selection : null;
    }

    /** A name fit to show him: the picker's own, or the last segment of the URI. */
    static String displayName(Selection selection) {
        if (selection == null) return "";
        String name = selection.name();
        if (name != null && !name.isEmpty()) return name;
        String uri = selection.uri();
        int cut = Math.max(uri.lastIndexOf('/'), uri.lastIndexOf("%2F"));
        return cut >= 0 && cut + 1 < uri.length() ? uri.substring(cut + 1) : uri;
    }
}
