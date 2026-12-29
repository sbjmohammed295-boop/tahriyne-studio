package io.github.abdurazaaqmohammed.util.io;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;

/**
 * One answer to "may this app read and write the phone's shared storage", for both storage models.
 *
 * <p>Studio targets SDK 28 because proot cannot exec a guest binary from app data at 29+. That puts
 * the app on Android's legacy storage path: READ/WRITE_EXTERNAL_STORAGE, requested at runtime, gives
 * broad /sdcard access - the same reach MANAGE_EXTERNAL_STORAGE gave it at target 30+.
 * MANAGE_EXTERNAL_STORAGE can only be granted at target 30 or higher, so isExternalStorageManager()
 * is permanently false here and must not be used as the gate on its own. Ask this class instead.
 */
public final class StorageAccess {

    private StorageAccess() {
    }

    /** True when this build runs on the legacy storage model (targetSdk below 30). */
    public static boolean usesLegacyModel(Context c) {
        return c != null && c.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.R;
    }

    /** The runtime permission the legacy model needs. Always granted below API 23. */
    public static boolean hasLegacyPermission(Context c) {
        if (c == null) return false;
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.LOLLIPOP_MR1) return true;
        return c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Broad shared-storage access: the legacy permission on the legacy model, all-files access on
     * the scoped model. Everything that used to ask isExternalStorageManager() asks this.
     */
    public static boolean hasBroadAccess(Context c) {
        if (c == null) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return hasLegacyPermission(c);
        if (usesLegacyModel(c)) return hasLegacyPermission(c);
        return Environment.isExternalStorageManager();
    }
}
