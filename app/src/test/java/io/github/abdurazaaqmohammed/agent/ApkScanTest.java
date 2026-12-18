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

    /** A signing block with one v2 signer whose certificate is these bytes, built the way the spec says. */
    private static byte[] signingBlock(byte[] certificate) {
        java.io.ByteArrayOutputStream signed = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream digests = new java.io.ByteArrayOutputStream();
        // one digest: length-prefixed algorithm id and digest
        byte[] digestValue = new byte[] {1, 2, 3, 4};
        writeLe(digests, 4 + digestValue.length);
        writeLe(digests, 0x0103);
        digests.write(digestValue, 0, digestValue.length);
        writeLe(signed, digests.size());
        signed.write(digests.toByteArray(), 0, digests.size());
        writeLe(signed, 4 + certificate.length);
        writeLe(signed, certificate.length);
        signed.write(certificate, 0, certificate.length);
        writeLe(signed, 0);

        java.io.ByteArrayOutputStream signer = new java.io.ByteArrayOutputStream();
        writeLe(signer, signed.size());
        signer.write(signed.toByteArray(), 0, signed.size());
        writeLe(signer, 0);
        writeLe(signer, 4);
        signer.write(new byte[] {0, 0, 0, 0}, 0, 4);

        java.io.ByteArrayOutputStream value = new java.io.ByteArrayOutputStream();
        writeLe(value, 4 + signer.size());
        writeLe(value, signer.size());
        value.write(signer.toByteArray(), 0, signer.size());

        java.io.ByteArrayOutputStream block = new java.io.ByteArrayOutputStream();
        long pairSize = 4L + value.size();
        byte[] pair = new byte[8 + 4 + value.size()];
        writeLeAt(pair, 0, pairSize);
        writeLeAt(pair, 8, 0x7109871aL);
        System.arraycopy(value.toByteArray(), 0, pair, 12, value.size());
        long blockSize = pair.length + 8L + 16L;
        byte[] out = new byte[8 + pair.length + 8 + 16];
        writeLeAt(out, 0, blockSize);
        System.arraycopy(pair, 0, out, 8, pair.length);
        writeLeAt(out, 8 + pair.length, blockSize);
        byte[] magic = "APK Sig Block 42".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(magic, 0, out, 8 + pair.length + 8, 16);
        block.write(out, 0, out.length);
        return block.toByteArray();
    }

    private static void writeLe(java.io.ByteArrayOutputStream out, long value) {
        for (int i = 0; i < 4; i++) out.write((int) ((value >> (8 * i)) & 0xFF));
    }

    private static void writeLeAt(byte[] target, int at, long value) {
        for (int i = 0; i < 8; i++) target[at + i] = (byte) ((value >> (8 * i)) & 0xFF);
    }

    @Test
    public void readsTheV2SignerCertificateFromTheSigningBlock() throws Exception {
        byte[] certificate = new byte[] {0x30, (byte) 0x82, 0x01, 0x0A, 9, 8, 7, 6, 5, 4, 3, 2, 1};
        byte[] block = signingBlock(certificate);
        java.util.List<String> found = ApkScan.v2Fingerprints(block);
        assertEquals(1, found.size());
        byte[] expected = java.security.MessageDigest.getInstance("SHA-256").digest(certificate);
        assertEquals(ApkScan.hex(expected), found.get(0));
    }

    @Test
    public void aBlockWithoutTheV2IdYieldsNothing() {
        byte[] block = signingBlock(new byte[] {1, 2, 3});
        block[8 + 8] = 0x1a;
        block[8 + 9] = 0x71;
        assertEquals(0, ApkScan.v2Fingerprints(block).size());
        assertEquals(0, ApkScan.v2Fingerprints((byte[]) null).size());
    }

    /**
     * The reader against a real APK: Tahriyne-Fixture.apk is signed v2 and v3, and its signer
     * certificate digest was printed by apksigner (build-tools 36.0.0) as a104c6bd...1023d3.
     */
    @Test
    public void readsTheSignerCertificateOfARealApk() throws Exception {
        java.io.File apk = new java.io.File("src/test/resources/fixture-v2.apk");
        if (!apk.isFile()) return;
        List<String> found = ApkScan.v2Fingerprints(apk);
        assertEquals(1, found.size());
        assertEquals("A1:04:C6:BD:86:45:E0:FB:E3:CB:25:B9:C3:E8:9B:7A:61:38:17:98:E0:53:EF:13:53:B1:78:BE:DF:10:23:D3",
                found.get(0));
    }
}
