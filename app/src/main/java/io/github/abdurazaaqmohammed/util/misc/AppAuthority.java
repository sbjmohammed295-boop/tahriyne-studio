package io.github.abdurazaaqmohammed.util.misc;

import android.content.Context;

/**
 * The FileProvider authority this build actually registered.
 *
 * <p>It is derived from the package name instead of being a literal, because the manifest declares
 * {@code ${applicationId}.provider}. A build with a different applicationId (a diagnostic copy
 * installed next to the real app) would otherwise ask for an authority it never registered and
 * crash the share and install paths.</p>
 */
public final class AppAuthority {

    private AppAuthority() {
    }

    public static String provider(Context context) {
        return context.getPackageName() + ".provider";
    }
}
