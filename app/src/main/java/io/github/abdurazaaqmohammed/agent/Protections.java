package io.github.abdurazaaqmohammed.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What protections an APK carries, read from its own strings.
 *
 * <p>This reports; it does not defeat anything. Each line says what was found and how many times it
 * appeared, so the reader can tell a real integrity check from a word that happens to appear in a
 * library. Nothing here patches, hooks, bypasses or removes a protection, and nothing is written to
 * the APK being scanned.</p>
 */
public final class Protections {

    /** One family of protection, with the words that indicate it. */
    private static final String[][] FAMILIES = {
            {"Play Integrity / SafetyNet", "integritytokenrequest", "playintegrity", "safetynet", "attestation"},
            {"signature check", "getsignatures", "getpackagesignature", "signatureinfo", "apksignature"},
            {"root detection", "/system/bin/su", "/system/xbin/su", "superuser.apk", "isrooted", "rootbeer",
                    "busybox", "magisk"},
            {"emulator detection", "goldfish", "ranchu", "qemu", "genymotion", "isemulator", "ro.kernel.qemu"},
            {"debugger / hook detection", "frida", "xposed", "ptrace", "debug.isdebuggerconnected", "substrate"},
            {"certificate pinning", "certificatepinner", "pin-set", "pinsha256", "network_security_config",
                    "okhttp3.certificatepinner"},
            {"tamper check on the dex", "crc32", "dexchecksum", "tamper"},
    };

    private Protections() {
    }

    /**
     * Every family found in the text, with the words that matched and how many times. The text is
     * the app's own strings, lowercased by the caller or not: this lowercases a copy.
     */
    public static List<String> find(String haystack) {
        List<String> out = new ArrayList<>();
        if (haystack == null || haystack.isEmpty()) return out;
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String[] family : FAMILIES) {
            Map<String, Integer> hits = new LinkedHashMap<>();
            for (int i = 1; i < family.length; i++) {
                int count = count(lower, family[i]);
                if (count > 0) hits.put(family[i], count);
            }
            if (hits.isEmpty()) continue;
            StringBuilder line = new StringBuilder(family[0]).append(":");
            for (Map.Entry<String, Integer> hit : hits.entrySet()) {
                line.append(' ').append(hit.getKey()).append(" ×").append(hit.getValue());
            }
            out.add(line.toString());
        }
        return out;
    }

    /** True when any family matched at all. */
    public static boolean any(String haystack) {
        return !find(haystack).isEmpty();
    }

    /** The one line that says what this list is, so nobody reads it as a vulnerability verdict. */
    public static String disclaimer() {
        return "هذه إشارات من نصوص التطبيق نفسه: وجودها لا يعني أنها فعّالة، وغيابها لا يعني أنها غائبة. "
                + "التقرير لا يعطّل أي حماية.";
    }

    private static int count(String haystack, String needle) {
        int count = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0 && count < 99) {
            count++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return count;
    }

    /**
     * What can honestly be said about Dart obfuscation from a snapshot alone.
     *
     * <p>Flutter's AOT snapshot keeps no class or method names to look at, so a build made with
     * --obfuscate and one made without look the same from the outside. This says that instead of
     * guessing: a short answer that is true beats a confident one that is not.</p>
     */
    public static String dartObfuscation(List<String> snapshotStrings) {
        if (snapshotStrings == null || snapshotStrings.isEmpty()) {
            return "لا نصوص مقروءة من libapp.so، فلا يمكن الحكم على تشويش Dart من اللقطة وحدها";
        }
        return "تشويش Dart لا يُقرأ من اللقطة: النسخة المشوّشة وغير المشوّشة تبدوان متطابقتين من الخارج. "
                + "المقروء من libapp.so: " + snapshotStrings.size() + " نصًّا";
    }
}
