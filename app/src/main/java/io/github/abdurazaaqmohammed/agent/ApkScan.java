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
        public String minSdk = "";
        public String targetSdk = "";
        public boolean debuggable;
        public boolean allowBackup = true;
        public boolean cleartextTraffic;
        public final List<String> permissions = new ArrayList<>();
        public final List<String> exported = new ArrayList<>();
        public final List<String> certificates = new ArrayList<>();
        public String hermesHeader = "";
        public final List<String> hermesStrings = new ArrayList<>();
        public String dartDetail = "";
        public final List<String> dartStrings = new ArrayList<>();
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
                    if (report.hermes) {
                        byte[] bundle = readAll(zip, entry, 8 * 1024 * 1024);
                        readHermes(report, bundle, bundle);
                    }
                }
                if (lower.endsWith("libflutter.so")) report.flutter = true;
                if (lower.endsWith("libapp.so")) {
                    report.flutter = true;
                    report.flutterDetail = name + " (" + entry.getSize() + " bytes)";
                    byte[] libapp = readAll(zip, entry, 8 * 1024 * 1024);
                    readDart(report, libapp);
                }
                if (lower.startsWith("meta-inf/") && (lower.endsWith(".rsa") || lower.endsWith(".dsa") || lower.endsWith(".ec"))) {
                    report.v1Signed = true;
                    for (String fingerprint : certificateFingerprints(readAll(zip, entry, 1024 * 1024))) {
                        if (!report.certificates.contains(fingerprint)) report.certificates.add(fingerprint);
                    }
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


    // ------------------------------------------------------------------ manifest facts

    /** What the manifest says, read from the decoded XML text the APK parser produces. */
    public static void readManifest(Report report, String xml) {
        if (report == null || xml == null || xml.isEmpty()) return;
        try {
            javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            org.w3c.dom.Document doc = factory.newDocumentBuilder()
                    .parse(new java.io.ByteArrayInputStream(xml.getBytes("UTF-8")));
            org.w3c.dom.Element root = doc.getDocumentElement();

            org.w3c.dom.NodeList sdk = root.getElementsByTagName("uses-sdk");
            if (sdk.getLength() > 0) {
                org.w3c.dom.Element element = (org.w3c.dom.Element) sdk.item(0);
                report.minSdk = element.getAttribute("android:minSdkVersion");
                report.targetSdk = element.getAttribute("android:targetSdkVersion");
            }
            org.w3c.dom.NodeList perms = root.getElementsByTagName("uses-permission");
            for (int i = 0; i < perms.getLength(); i++) {
                org.w3c.dom.Element element = (org.w3c.dom.Element) perms.item(i);
                String name = element.getAttribute("android:name");
                if (!name.isEmpty() && !report.permissions.contains(name)) report.permissions.add(name);
            }
            org.w3c.dom.NodeList app = root.getElementsByTagName("application");
            if (app.getLength() > 0) {
                org.w3c.dom.Element element = (org.w3c.dom.Element) app.item(0);
                report.debuggable = "true".equals(element.getAttribute("android:debuggable"));
                if (element.hasAttribute("android:allowBackup")) {
                    report.allowBackup = !"false".equals(element.getAttribute("android:allowBackup"));
                }
                report.cleartextTraffic = "true".equals(element.getAttribute("android:usesCleartextTraffic"));
                for (String tag : new String[]{"activity", "service", "receiver", "provider"}) {
                    org.w3c.dom.NodeList list = element.getElementsByTagName(tag);
                    for (int i = 0; i < list.getLength(); i++) {
                        org.w3c.dom.Element component = (org.w3c.dom.Element) list.item(i);
                        if (!"true".equals(component.getAttribute("android:exported"))) continue;
                        String name = component.getAttribute("android:name");
                        if (!name.isEmpty()) report.exported.add(tag + " " + name);
                    }
                }
            }
        } catch (Throwable error) {
            report.notes.add("Manifest could not be parsed: " + error.getClass().getSimpleName());
        }
    }

    /** The SHA-256 of every certificate in a PKCS#7 signature file, uppercase hex with colons. */
    public static List<String> certificateFingerprints(byte[] pkcs7) {
        List<String> out = new ArrayList<>();
        if (pkcs7 == null || pkcs7.length == 0) return out;
        try {
            java.security.cert.CertificateFactory factory =
                    java.security.cert.CertificateFactory.getInstance("X.509");
            java.util.Collection<? extends java.security.cert.Certificate> certs =
                    factory.generateCertificates(new java.io.ByteArrayInputStream(pkcs7));
            for (java.security.cert.Certificate cert : certs) {
                byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
                out.add(hex(digest));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format("%02X", bytes[i]));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ hermes and dart

    /** Hermes bytecode header facts: version, function count, string count, string storage. */
    public static void readHermes(Report report, byte[] head, byte[] file) {
        if (report == null || head == null || head.length < 64) return;
        long magic = u32(head, 0);
        if (magic != HERMES_MAGIC) return;
        long version = u32(head, 4);
        long fileLength = u32(head, 28);
        long functionCount = u32(head, 36);
        long stringCount = u32(head, 48);
        long stringStorage = u32(head, 56);
        report.hermes = true;
        report.hermesHeader = "Hermes bytecode v" + version + ", " + fileLength + " bytes, "
                + functionCount + " functions, " + stringCount + " strings, "
                + stringStorage + " bytes of string storage";
        if (file != null) {
            for (String candidate : printableStrings(file, 6, 48, 40)) {
                if (report.hermesStrings.size() >= 40) break;
                report.hermesStrings.add(candidate);
            }
        }
    }

    /** What the Dart snapshot says about itself, plus readable strings from libapp.so. */
    public static void readDart(Report report, byte[] libapp) {
        if (report == null || libapp == null || libapp.length < 32) return;
        String text = new String(libapp, java.nio.charset.StandardCharsets.ISO_8859_1);
        java.util.regex.Matcher version = java.util.regex.Pattern
                .compile("dart:[0-9][0-9A-Za-z.\\-+ ]{0,40}").matcher(text);
        String found = version.find() ? version.group().trim() : "";
        java.util.regex.Matcher hash = java.util.regex.Pattern
                .compile("[0-9a-f]{32}").matcher(text);
        String engine = hash.find() ? hash.group() : "";
        report.dartDetail = (found.isEmpty() ? "no dart version string found" : "snapshot says " + found)
                + (engine.isEmpty() ? "" : ", engine hash candidate " + engine);
        // The snapshot stores long runs of printable text, so split them into words worth reading.
        for (String candidate : printableStrings(libapp, 8, 400, 80)) {
            for (String token : candidate.split("\\s+")) {
                if (token.length() < 8) continue;
                if (report.dartStrings.size() >= 30) break;
                if (!report.dartStrings.contains(token)) report.dartStrings.add(token);
            }
            if (report.dartStrings.size() >= 30) break;
        }
    }

    private static long u32(byte[] bytes, int at) {
        if (bytes == null || at + 4 > bytes.length) return -1;
        return ((long) (bytes[at] & 0xFF))
                | ((long) (bytes[at + 1] & 0xFF) << 8)
                | ((long) (bytes[at + 2] & 0xFF) << 16)
                | ((long) (bytes[at + 3] & 0xFF) << 24);
    }

    /** Readable runs of characters, which is what a string table looks like from the outside. */
    static List<String> printableStrings(byte[] bytes, int min, int max, int limit) {
        List<String> out = new ArrayList<>();
        if (bytes == null) return out;
        StringBuilder current = new StringBuilder();
        for (byte value : bytes) {
            int c = value & 0xFF;
            boolean ok = (c >= 32 && c < 127);
            if (ok) {
                current.append((char) c);
            } else {
                if (current.length() >= min) {
                    String text = current.toString().trim();
                    if (text.length() >= min && text.length() <= max && looksLikeName(text)) {
                        out.add(text);
                        if (out.size() >= limit) return out;
                    }
                }
                current.setLength(0);
            }
        }
        // The file can end inside a run; that last run is still a string.
        if (current.length() >= min) {
            String text = current.toString().trim();
            if (text.length() >= min && text.length() <= max && looksLikeName(text) && out.size() < limit) {
                out.add(text);
            }
        }
        return out;
    }

    private static boolean looksLikeName(String text) {
        int letters = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i))) letters++;
        }
        return letters >= Math.max(3, text.length() / 2);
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
        out.add("minSdk " + report.minSdk + ", targetSdk " + report.targetSdk
                + ", debuggable " + report.debuggable + ", allowBackup " + report.allowBackup
                + ", cleartext " + report.cleartextTraffic);
        out.add("Permissions (" + report.permissions.size() + "): "
                + (report.permissions.isEmpty() ? "none" : String.join(", ", report.permissions)));
        out.add("Exported components (" + report.exported.size() + "): "
                + (report.exported.isEmpty() ? "none" : String.join(", ", report.exported)));
        out.add("Certificates: " + (report.certificates.isEmpty() ? "none read" : String.join(", ", report.certificates)));
        if (!report.hermesHeader.isEmpty()) {
            out.add("Hermes: " + report.hermesHeader);
            if (!report.hermesStrings.isEmpty()) out.add("  strings: " + String.join(" | ", report.hermesStrings));
        }
        if (report.flutter) {
            out.add("Dart: " + report.dartDetail);
            if (!report.dartStrings.isEmpty()) out.add("  strings: " + String.join(" | ", report.dartStrings));
        }
        for (String note : report.notes) out.add(note);
        return out;
    }
}
