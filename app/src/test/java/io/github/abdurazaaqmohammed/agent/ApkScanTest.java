package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The scan report, on a synthetic APK built the way a React Native app with an ad SDK looks. */
public class ApkScanTest {

    private File buildApk(boolean hermes) throws Exception {
        File apk = new File(Files.createTempDirectory("apkscan").toFile(), "app.apk");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
            zip.putNextEntry(new ZipEntry("classes.dex"));
            zip.write(("dex\n035\u0000Lcom/google/android/gms/ads/AdView; La/a; Lb/c; "
                    + "La/a; La/b; Lc/d; .class .class .class").getBytes("ISO-8859-1"));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("assets/index.android.bundle"));
            if (hermes) {
                zip.write(new byte[]{(byte) 0xC6, 0x1F, (byte) 0xBC, 0x03, 0, 0, 0, 0});
            } else {
                zip.write("var x = 1;".getBytes("UTF-8"));
            }
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/arm64-v8a/libapp.so"));
            zip.write(new byte[]{1, 2, 3, 4});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/arm64-v8a/libflutter.so"));
            zip.write(new byte[]{5, 6, 7});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("META-INF/CERT.RSA"));
            zip.write(new byte[]{9, 9, 9});
            zip.closeEntry();
        }
        return apk;
    }

    @Test
    public void reportsHermesFlutterTrackersAndSignature() throws Exception {
        ApkScan.Report report = ApkScan.scan(buildApk(true));
        assertTrue("react native detected", report.reactNative);
        assertTrue("hermes magic read from the bundle", report.hermes);
        assertTrue("flutter detected from libapp.so", report.flutter);
        assertTrue("v1 signature present", report.v1Signed);
        assertTrue("admob found in the dex", report.trackers.contains("AdMob"));
        assertEquals(1, report.dexFiles);
        assertTrue(report.abis.contains("arm64-v8a"));
        List<String> lines = ApkScan.lines(report);
        assertTrue(lines.get(0).startsWith("APK: "));
        assertTrue(String.join("\n", lines).contains("Hermes bytecode"));
    }

    @Test
    public void plainJavaScriptBundleIsNotCalledHermes() throws Exception {
        ApkScan.Report report = ApkScan.scan(buildApk(false));
        assertTrue(report.reactNative);
        assertFalse("a plain bundle is not hermes", report.hermes);
        assertTrue(report.hermesDetail.contains("plain JavaScript"));
    }

    @Test
    public void aMissingFileIsReportedRatherThanThrown() throws Exception {
        ApkScan.Report report = ApkScan.scan(new File("/tmp/does-not-exist-12345.apk"));
        assertFalse(report.notes.isEmpty());
    }
}
