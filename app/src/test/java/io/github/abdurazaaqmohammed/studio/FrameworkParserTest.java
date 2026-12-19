package io.github.abdurazaaqmohammed.studio;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;

/**
 * The last device-equivalent check available without a phone: hand the intact files to the Android
 * 13 framework's own package parser, the one the installer uses, and report what it says. This is
 * the API 33 framework implementation from the Robolectric android-all image that is already on
 * this box; it is not a device and it does not run PackageManagerService's install transaction.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33)
public class FrameworkParserTest {

    @Test
    public void theAndroidThirteenParserReadsBothFiles() {
        Context context = ApplicationProvider.getApplicationContext();
        PackageManager manager = context.getPackageManager();
        for (String path : new String[]{
                "/downloads/Tahriyne-Studio-3.5.4-debug.apk",
                "/downloads/Tahriyne-Studio-3.5.5-candidate-debug.apk",
                "/downloads/Tahriyne-Studio-3.5.6-candidate-debug.apk"}) {
            File file = new File(path);
            assertTrue("the file is here: " + path, file.isFile());
            String outcome;
            try {
                PackageInfo info = manager.getPackageArchiveInfo(path,
                        PackageManager.GET_ACTIVITIES | PackageManager.GET_SIGNING_CERTIFICATES);
                outcome = info == null ? "NULL (parser rejected it)"
                        : info.packageName + " versionCode=" + info.getLongVersionCode()
                        + " versionName=" + info.versionName;
            } catch (Throwable error) {
                outcome = "THREW " + error;
            }
            System.out.println("FRAMEWORK-PARSER " + file.getName() + " -> " + outcome);
        }
    }
}
