package io.github.abdurazaaqmohammed.util.io;

import android.content.Context;
import android.os.Environment;

import java.io.File;

/**
 * Where the app keeps its work on shared storage.
 *
 * <p>The folder was named "MP Manager"; it is now "Tahriyne Studio". An existing
 * old folder is renamed once, on first use, so nothing is lost and the user's
 * files stay visible under the new name. If the rename cannot be done, the app
 * keeps working in the old folder instead of hiding the user's files, and
 * {@link #usingLegacy(Context)} says so.
 */
public final class StorageNames {

    public static final String FOLDER = "Tahriyne Studio";
    public static final String LEGACY_FOLDER = "MP Manager";

    private static volatile File resolved;

    private StorageNames() {
    }

    /** The new folder, whether or not it exists yet. */
    public static File base() {
        return new File(Environment.getExternalStorageDirectory(), FOLDER);
    }

    /** The folder this app used before the rename. */
    public static File legacy() {
        return new File(Environment.getExternalStorageDirectory(), LEGACY_FOLDER);
    }

    /** The folder actually in use: the new one when it exists or can be created, else the old one. */
    public static synchronized File activeBase(Context context) {
        File cached = resolved;
        if (cached != null) return cached;
        File target = base();
        if (target.isDirectory()) {
            resolved = target;
            return target;
        }
        File old = legacy();
        if (old.isDirectory()) {
            if (old.renameTo(target)) {
                resolved = target;
                return target;
            }
            // Shared storage refused the rename; the user's work stays where it is.
            resolved = old;
            return old;
        }
        target.mkdirs();
        resolved = target;
        return target;
    }

    public static String activePath(Context context) {
        return activeBase(context).getPath();
    }

    /** True when the app is still working inside the old folder because it could not be renamed. */
    public static boolean usingLegacy(Context context) {
        return LEGACY_FOLDER.equals(activeBase(context).getName());
    }
}
