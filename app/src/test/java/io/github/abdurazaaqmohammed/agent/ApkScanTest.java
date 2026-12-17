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

    @Test
    public void readsTheManifestFactsOutOfTheDecodedXml() {
        String xml = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"com.example\">"
                + "<uses-sdk android:minSdkVersion=\"23\" android:targetSdkVersion=\"34\"/>"
                + "<uses-permission android:name=\"android.permission.INTERNET\"/>"
                + "<uses-permission android:name=\"android.permission.CAMERA\"/>"
                + "<application android:debuggable=\"true\" android:allowBackup=\"false\""
                + " android:usesCleartextTraffic=\"true\">"
                + "<activity android:name=\".MainActivity\" android:exported=\"true\"/>"
                + "<service android:name=\".Hidden\" android:exported=\"false\"/>"
                + "</application></manifest>";
        ApkScan.Report report = new ApkScan.Report();
        ApkScan.readManifest(report, xml);
        assertEquals("23", report.minSdk);
        assertEquals("34", report.targetSdk);
        assertTrue("debuggable is read", report.debuggable);
        assertFalse("allowBackup false is read", report.allowBackup);
        assertTrue("cleartext is read", report.cleartextTraffic);
        assertEquals(2, report.permissions.size());
        assertEquals(1, report.exported.size());
        assertTrue(report.exported.get(0).startsWith("activity"));
    }

    @Test
    public void readsTheHermesHeaderAndItsStrings() {
        byte[] file = new byte[256];
        putLe(file, 0, 0xC61FBC03L);
        putLe(file, 4, 96);
        putLe(file, 28, 4096);
        putLe(file, 36, 812);
        putLe(file, 48, 340);
        putLe(file, 56, 9000);
        byte[] names = "global initApp renderScreen handlePress".getBytes();
        System.arraycopy(names, 0, file, 128, names.length);
        ApkScan.Report report = new ApkScan.Report();
        ApkScan.readHermes(report, file, file);
        assertTrue(report.hermes);
        assertTrue(report.hermesHeader.contains("v96"));
        assertTrue(report.hermesHeader.contains("812 functions"));
        assertTrue(report.hermesHeader.contains("340 strings"));
        assertTrue(String.join(" ", report.hermesStrings).contains("initApp"));
    }

    @Test
    public void readsTheDartVersionAndStrings() {
        byte[] libapp = ("dart:3.4.0 (stable) abcdef0123456789abcdef0123456789 "
                + "package:flutter/src/widgets/framework.dart").getBytes();
        ApkScan.Report report = new ApkScan.Report();
        ApkScan.readDart(report, libapp);
        assertTrue(report.dartDetail.contains("dart:3.4.0"));
        assertTrue(report.dartDetail.contains("engine hash candidate"));
        assertFalse(report.dartStrings.isEmpty());
    }

    @Test
    public void fingerprintsArePrintedTheWayPeopleCompareThem() {
        byte[] digest = new byte[]{0x01, 0x0A, (byte) 0xFF};
        assertEquals("01:0A:FF", ApkScan.hex(digest));
    }

    private static void putLe(byte[] target, int at, long value) {
        target[at] = (byte) (value & 0xFF);
        target[at + 1] = (byte) ((value >> 8) & 0xFF);
        target[at + 2] = (byte) ((value >> 16) & 0xFF);
        target[at + 3] = (byte) ((value >> 24) & 0xFF);
    }
}
