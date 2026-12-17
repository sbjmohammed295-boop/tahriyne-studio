package io.github.abdurazaaqmohammed.agent;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A readable report on one APK: what it is built with, what it ships, and what it carries.
 *
 * <p>Everything here is read out of the file itself, so the report can be checked: the zip entries,
 * the first bytes of the React Native bundle, the native libraries, the signature block, and the
 * SDK package names found inside the dex files. Nothing is guessed from the package name.</p>
 *
 * <p>This is a report. It does not remove ads, bypass licences or touch protections.</p>
 */
public final class ApkScan {

    /** Hermes bytecode starts with this magic; a plain JS bundle does not. */
    private static final long HERMES_MAGIC = 0xC61FBC03L;

    /** Tracker and ad SDK package prefixes worth naming in a report. */
    private static final String[][] TRACKERS = {
            {"AdMob", "com/google/android/gms/ads"},
            {"Facebook Ads", "com/facebook/ads"},
            {"AppLovin", "com/applovin"},
            {"Unity Ads", "com/unity3d/ads"},
            {"ironSource", "com/ironsource"},
            {"Vungle", "com/vungle"},
            {"Adjust", "com/adjust/sdk"},
            {"AppsFlyer", "com/appsflyer"},
            {"Firebase Analytics", "com/google/firebase/analytics"},
            {"Crashlytics", "com/google/firebase/crashlytics"},
            {"Sentry", "io/sentry"},
            {"OneSignal", "com/onesignal"},
            {"Amplitude", "com/amplitude"},
            {"Mixpanel", "com/mixpanel"},
    };

    public static final class Report {
        public String apkPath = "";
        public long bytes;
        public int entries;
        public int dexFiles;
        public final List<String> abis = new ArrayList<>();
        public final List<String> natives = new ArrayList<>();
        public boolean hermes;
        public String hermesDetail = "";
        public boolean reactNative;
        public boolean flutter;
        public String flutterDetail = "";
        public boolean v1Signed;
        public boolean v2Signed;
        public final List<String> trackers = new ArrayList<>();
        public boolean obfuscated;
        public String obfuscatedDetail = "";
        public final List<String> notes = new ArrayList<>();
    }

    private ApkScan() {
    }

    public static Report scan(File apk) throws Exception {
        Report report = new Report();
        if (apk == null || !apk.isFile()) {
            report.notes.add("No APK to read.");
            return report;
        }
        report.apkPath = apk.getPath();
        report.bytes = apk.length();

        Set<String> abis = new LinkedHashSet<>();
        boolean v2 = false;
        List<String> dexNames = new ArrayList<>();

        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                report.entries++;
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("lib/") && lower.endsWith(".so")) {
                    String[] parts = name.split("/");
                    if (parts.length > 1) abis.add(parts[1]);
                    report.natives.add(name);
                }
                if (lower.startsWith("classes") && lower.endsWith(".dex")) dexNames.add(name);
                if (lower.equals("assets/index.android.bundle")) {
                    report.reactNative = true;
                    report.hermes = isHermes(zip, entry);
                    report.hermesDetail = report.hermes
                            ? "assets/index.android.bundle is Hermes bytecode"
                            : "assets/index.android.bundle is plain JavaScript";
                }
                if (lower.endsWith("libflutter.so")) report.flutter = true;
                if (lower.endsWith("libapp.so")) {
                    report.flutter = true;
                    report.flutterDetail = name + " (" + entry.getSize() + " bytes)";
                }
                if (lower.startsWith("meta-inf/") && (lower.endsWith(".rsa") || lower.endsWith(".dsa") || lower.endsWith(".ec"))) {
                    report.v1Signed = true;
                }
            }
            report.dexFiles = dexNames.size();
            report.abis.addAll(abis);
            if (report.flutter && report.flutterDetail.isEmpty()) report.flutterDetail = "libflutter.so present";
            if (report.flutter && report.flutterDetail.isEmpty()) report.flutterDetail = "Flutter engine present";

            // Trackers and obfuscation, read out of the dex bytes themselves.
            Set<String> found = new LinkedHashSet<>();
            int shortNames = 0;
            int classDefs = 0;
            for (String dex : dexNames) {
                ZipEntry entry = zip.getEntry(dex);
                if (entry == null) continue;
                byte[] bytes = readAll(zip, entry, 40 * 1024 * 1024);
                String text = new String(bytes, "ISO-8859-1");
                for (String[] tracker : TRACKERS) {
                    if (text.contains(tracker[1])) found.add(tracker[0]);
                }
                // Obfuscation: a class name of one or two letters is the usual R8/proguard result.
                int from = 0;
                while (true) {
                    int at = text.indexOf("Landroid/", from);
                    if (at < 0) break;
                    from = at + 1;
                }
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("L([a-z]{1,2}/){1,2}[a-z]{1,2};").matcher(text);
                while (m.find()) shortNames++;
                classDefs += countOccurrences(text, ".class");
            }
            report.trackers.addAll(found);
            if (shortNames >= 50) {
                report.obfuscated = true;
                report.obfuscatedDetail = shortNames + " short class names found (R8 or ProGuard renaming)";
            } else {
                report.obfuscatedDetail = shortNames == 0
                        ? "no renamed class names found"
                        : shortNames + " short class names found, below the threshold for renamed code";
            }
        }

        // The v2 signature block sits just before the zip central directory and carries this magic.
        report.v2Signed = containsBytes(apk, "APK Sig Block 42".getBytes("US-ASCII"));
        return report;
    }

    private static boolean isHermes(ZipFile zip, ZipEntry entry) {
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] head = new byte[8];
            int read = in.read(head);
            if (read < 8) return false;
            long magic = ((long) (head[0] & 0xFF) << 24) | ((head[1] & 0xFF) << 16)
                    | ((head[2] & 0xFF) << 8) | (head[3] & 0xFF);
            return magic == HERMES_MAGIC;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static byte[] readAll(ZipFile zip, ZipEntry entry, int cap) {
        try (InputStream in = zip.getInputStream(entry)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() >= cap) break;
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return new byte[0];
        }
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) return count;
            count++;
            from = at + needle.length();
        }
    }

    /** Whether a byte sequence appears anywhere in the file, read in windows. */
    static boolean containsBytes(File file, byte[] needle) {
        if (file == null || !file.isFile() || needle.length == 0) return false;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            byte[] window = new byte[256 * 1024];
            long position = 0;
            long length = raf.length();
            while (position < length) {
                raf.seek(position);
                int read = raf.read(window);
                if (read <= 0) break;
                if (indexOf(window, read, needle) >= 0) return true;
                position += Math.max(1, read - needle.length + 1);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static int indexOf(byte[] haystack, int length, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** The report as lines a person can read. */
    public static List<String> lines(Report report) {
        List<String> out = new ArrayList<>();
        out.add("APK: " + report.apkPath);
        out.add("Size: " + report.bytes + " bytes, " + report.entries + " entries, " + report.dexFiles + " dex");
        out.add("ABIs: " + (report.abis.isEmpty() ? "none (no native code)" : String.join(", ", report.abis)));
        out.add("React Native: " + (report.reactNative ? "yes" : "no"));
        if (report.reactNative) out.add("  " + report.hermesDetail);
        out.add("Flutter: " + (report.flutter ? "yes" : "no"));
        if (report.flutter) out.add("  " + report.flutterDetail);
        out.add("Signed: v1 " + (report.v1Signed ? "yes" : "no") + ", v2 " + (report.v2Signed ? "yes" : "no"));
        out.add("Obfuscated: " + (report.obfuscated ? "yes" : "no") + " (" + report.obfuscatedDetail + ")");
        out.add("Trackers: " + (report.trackers.isEmpty() ? "none of the known ones" : String.join(", ", report.trackers)));
        for (String note : report.notes) out.add(note);
        return out;
    }
}
