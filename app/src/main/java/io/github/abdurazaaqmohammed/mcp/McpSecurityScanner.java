package io.github.abdurazaaqmohammed.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Static, read-only analysis of an APK for signs of malware: permissions, suspicious API calls,
 * dynamic code loading, embedded payloads and network endpoints. It reports risk in plain language.
 * It never modifies the APK. Heuristics only: a clean report is not proof of safety.
 */
public final class McpSecurityScanner {

    private McpSecurityScanner() {
    }

    /** Collected raw facts from the APK; filled by the caller. */
    public static final class Facts {
        public String manifest = "";
        public final Set<String> methodRefs = new LinkedHashSet<>();   // "Lpkg/Cls;->name"
        public final Set<String> strings = new LinkedHashSet<>();
        public final List<String> entries = new ArrayList<>();         // zip entry names
        public int dexCount;
    }

    private static final class Perm {
        final String name; final int weight; final String why;
        Perm(String n, int w, String why) { name = n; weight = w; this.why = why; }
    }

    private static final Perm[] PERMS = {
            new Perm("READ_SMS", 12, "Can read your text messages, including login codes sent by banks and apps."),
            new Perm("RECEIVE_SMS", 10, "Can intercept incoming text messages as they arrive."),
            new Perm("SEND_SMS", 12, "Can send text messages from your number, which can cost money or spread the app."),
            new Perm("READ_CONTACTS", 6, "Can read your contacts list."),
            new Perm("READ_CALL_LOG", 8, "Can read who you called and who called you."),
            new Perm("RECORD_AUDIO", 7, "Can record audio from the microphone."),
            new Perm("CAMERA", 3, "Can use the camera."),
            new Perm("ACCESS_BACKGROUND_LOCATION", 8, "Can track your location even when the app is closed."),
            new Perm("ACCESS_FINE_LOCATION", 3, "Can read your precise location."),
            new Perm("MANAGE_EXTERNAL_STORAGE", 6, "Can access all files on the phone."),
            new Perm("SYSTEM_ALERT_WINDOW", 8, "Can draw over other apps, a common trick for fake login screens."),
            new Perm("BIND_ACCESSIBILITY_SERVICE", 14, "Accessibility access lets an app read the screen and tap for you. Abused by banking trojans."),
            new Perm("BIND_DEVICE_ADMIN", 12, "Device admin can lock the phone and makes the app hard to uninstall."),
            new Perm("REQUEST_INSTALL_PACKAGES", 8, "Can ask to install other apps, which is how droppers deliver more malware."),
            new Perm("BIND_NOTIFICATION_LISTENER_SERVICE", 9, "Can read all your notifications, including codes and messages."),
            new Perm("RECEIVE_BOOT_COMPLETED", 2, "Starts itself when the phone boots."),
            new Perm("QUERY_ALL_PACKAGES", 3, "Can list every app you have installed."),
            new Perm("READ_PHONE_STATE", 3, "Can read phone number and device identifiers."),
            new Perm("WRITE_SETTINGS", 3, "Can change system settings."),
            new Perm("USE_FULL_SCREEN_INTENT", 2, "Can take over the whole screen."),
    };

    private static final class Api {
        final String needle; final int weight; final String category; final String title; final String why;
        Api(String n, int w, String c, String t, String why) { needle = n; weight = w; category = c; title = t; this.why = why; }
    }

    private static final Api[] APIS = {
            new Api("Landroid/telephony/SmsManager;->sendTextMessage", 12, "SMS", "Sends text messages", "The code can send SMS silently. Malware uses this for premium-rate fraud and spreading."),
            new Api("Landroid/telephony/SmsManager;->sendMultipartTextMessage", 12, "SMS", "Sends long text messages", "Same as above for multi-part SMS."),
            new Api("abortBroadcast", 8, "SMS", "Blocks a broadcast from reaching other apps", "Used to hide incoming SMS from you after stealing them."),
            new Api("Ldalvik/system/DexClassLoader;->", 14, "Payload", "Loads extra code at runtime (DexClassLoader)", "The app can download or unpack new code after install, so what you see here may not be all it does."),
            new Api("Ldalvik/system/InMemoryDexClassLoader;->", 14, "Payload", "Loads code from memory at runtime", "Hides extra code from scanners."),
            new Api("Ldalvik/system/PathClassLoader;->", 4, "Payload", "Custom class loader", "Often normal, sometimes used to load hidden code."),
            new Api("Ljava/lang/Runtime;->exec", 8, "Execution", "Runs shell commands", "Can run system commands, sometimes with root, to hide or persist."),
            new Api("Ljava/lang/ProcessBuilder;->start", 6, "Execution", "Starts system processes", "Can run external commands."),
            new Api("Landroid/app/admin/DevicePolicyManager;->lockNow", 10, "Device admin", "Can lock the screen", "Used by ransomware-style apps."),
            new Api("Landroid/app/admin/DevicePolicyManager;->wipeData", 12, "Device admin", "Can erase the phone", "Destructive capability."),
            new Api("Landroid/app/admin/DevicePolicyManager;->resetPassword", 12, "Device admin", "Can change the lock password", "Ransomware behavior."),
            new Api("Landroid/accessibilityservice/AccessibilityService;->performGlobalAction", 10, "Accessibility", "Performs taps/gestures for you", "Can press buttons and approve prompts without you."),
            new Api("dispatchGesture", 10, "Accessibility", "Injects touch gestures", "Banking trojans use this to move money or grant themselves permissions."),
            new Api("Landroid/media/AudioRecord;->startRecording", 7, "Surveillance", "Records audio", "Check that recording is an obvious feature of the app."),
            new Api("Landroid/media/MediaRecorder;->start", 6, "Surveillance", "Records audio/video", "Check that recording is an obvious feature of the app."),
            new Api("Landroid/telephony/TelephonyManager;->getDeviceId", 6, "Identifiers", "Reads device ID (IMEI)", "Used to track or fingerprint the device."),
            new Api("Landroid/telephony/TelephonyManager;->getImei", 6, "Identifiers", "Reads IMEI", "Used to track or fingerprint the device."),
            new Api("Landroid/telephony/TelephonyManager;->getLine1Number", 6, "Identifiers", "Reads your phone number", "Can be sent to a server."),
            new Api("Landroid/content/pm/PackageInstaller;->", 6, "Dropper", "Installs apps", "Droppers install the real malware after you trust the first app."),
            new Api("Landroid/content/pm/PackageManager;->setComponentEnabledSetting", 6, "Hiding", "Enables/disables app components", "Often used to hide the app icon so it is hard to find and remove."),
            new Api("addJavascriptInterface", 5, "WebView", "Exposes app code to web pages", "Risky if the page is not trusted."),
            new Api("Landroid/webkit/WebView;->loadUrl", 2, "WebView", "Loads web pages", "Normal, but worth checking which sites."),
            new Api("Ljavax/crypto/Cipher;->doFinal", 2, "Crypto", "Uses encryption", "Normal in many apps. Ransomware and payload loaders also use it."),
    };

    private static final String[][] STRING_RULES = {
            {"content://sms", "8", "SMS", "Reads the SMS database", "Direct access to stored text messages."},
            {"content://contacts", "5", "Contacts", "Reads the contacts database", "Direct access to your contacts."},
            {"content://call_log", "6", "Contacts", "Reads the call log", "Direct access to call history."},
            {"api.telegram.org", "9", "Exfiltration", "Talks to the Telegram Bot API", "Stealers often send stolen data to a Telegram bot because it is free and hard to block."},
            {"discord.com/api/webhooks", "9", "Exfiltration", "Posts to a Discord webhook", "Stealers often send stolen data to Discord webhooks."},
            {"discordapp.com/api/webhooks", "9", "Exfiltration", "Posts to a Discord webhook", "Same as above."},
            {"pastebin.com", "5", "Command and control", "Uses Pastebin", "Malware sometimes fetches its server address or commands from Pastebin."},
            {".onion", "8", "Command and control", "Mentions a Tor address", "Hidden services are used to hide servers."},
            {"/system/bin/su", "6", "Root", "Looks for or uses root (su)", "Root tools can give an app full control."},
            {"/system/xbin/su", "6", "Root", "Looks for or uses root (su)", "Root tools can give an app full control."},
            {"ngrok.io", "5", "Command and control", "Uses an ngrok tunnel", "Temporary tunnels are often used for attacker servers."},
            {"ngrok-free.app", "5", "Command and control", "Uses an ngrok tunnel", "Temporary tunnels are often used for attacker servers."},
    };

    private static final String[] TRACKERS = {
            "app-measurement.com", "graph.facebook.com", "adjust.com", "appsflyer.com", "mixpanel.com",
            "branch.io", "flurry.com", "crashlytics", "onesignal.com", "unity3d.com", "applovin.com", "admob", "adcolony"};

    private static final Pattern URL = Pattern.compile("https?://[\\w.-]+(?::\\d+)?(?:/[\\w./?%&=#:@+~-]*)?");
    private static final Pattern IPV4 = Pattern.compile("\\bhttps?://(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d+)?[^\\s\"']*");
    private static final Pattern TG_TOKEN = Pattern.compile("\\b\\d{8,10}:AA[\\w-]{33}\\b");
    private static final Pattern PERM = Pattern.compile("android\\.permission\\.([A-Z_]+)");

    public static JsonObject scan(Facts f, String apkName) {
        List<JsonObject> findings = new ArrayList<>();
        int score = 0;
        Set<String> declared = new LinkedHashSet<>();
        Matcher pm = PERM.matcher(f.manifest);
        while (pm.find()) declared.add(pm.group(1));

        // Permission findings (cap their total so a normal big app is not flagged as malware).
        int permScore = 0;
        List<String> permHits = new ArrayList<>();
        for (Perm p : PERMS) {
            if (declared.contains(p.name) || f.manifest.contains(p.name)) {
                permScore += p.weight;
                permHits.add(p.name);
                findings.add(finding(p.weight >= 10 ? "high" : p.weight >= 6 ? "medium" : "low",
                        "Permission", p.name, p.why, null));
            }
        }
        score += Math.min(permScore, 40);

        // API findings.
        for (Api a : APIS) {
            List<String> hits = new ArrayList<>();
            for (String m : f.methodRefs) {
                if (m.contains(a.needle)) {
                    hits.add(m);
                    if (hits.size() >= 3) break;
                }
            }
            if (!hits.isEmpty()) {
                score += a.weight;
                findings.add(finding(a.weight >= 10 ? "high" : a.weight >= 6 ? "medium" : "low",
                        a.category, a.title, a.why, hits));
            }
        }

        // String findings and endpoints.
        Set<String> urls = new LinkedHashSet<>();
        Set<String> trackersFound = new LinkedHashSet<>();
        Map<String, List<String>> strHits = new LinkedHashMap<>();
        for (String s : f.strings) {
            if (s.length() < 4 || s.length() > 400) continue;
            String low = s.toLowerCase(Locale.ROOT);
            Matcher um = URL.matcher(s);
            while (um.find() && urls.size() < 80) urls.add(um.group());
            for (String t : TRACKERS) if (low.contains(t)) trackersFound.add(t);
            for (String[] r : STRING_RULES) {
                if (low.contains(r[0])) {
                    List<String> l = strHits.get(r[0]);
                    if (l == null) { l = new ArrayList<>(); strHits.put(r[0], l); }
                    if (l.size() < 2) l.add(trim(s));
                }
            }
            if (TG_TOKEN.matcher(s).find()) {
                score += 12;
                findings.add(finding("high", "Exfiltration", "Hard-coded Telegram bot token",
                        "A bot token is embedded in the app. Stolen data is likely sent to that bot.", null));
            }
        }
        for (String[] r : STRING_RULES) {
            List<String> l = strHits.get(r[0]);
            if (l != null) {
                int w = Integer.parseInt(r[1]);
                score += w;
                findings.add(finding(w >= 8 ? "high" : "medium", r[2], r[3], r[4], l));
            }
        }
        int rawIp = 0;
        for (String u : urls) if (IPV4.matcher(u).find()) rawIp++;
        if (rawIp > 0) {
            score += 6;
            findings.add(finding("medium", "Network", "Connects to raw IP addresses",
                    "Legit apps almost always use domain names. Raw IPs are common for attacker servers.", null));
        }
        if (!trackersFound.isEmpty()) {
            findings.add(finding("info", "Trackers", "Known ad/analytics services: " + String.join(", ", trackersFound),
                    "These collect usage data. Common and not malware by themselves.", null));
        }

        // Embedded payload files.
        List<String> payloads = new ArrayList<>();
        for (String e : f.entries) {
            String l = e.toLowerCase(Locale.ROOT);
            boolean inAssets = l.startsWith("assets/") || l.startsWith("res/raw/");
            if (inAssets && (l.endsWith(".apk") || l.endsWith(".dex") || l.endsWith(".jar") || l.endsWith(".so")
                    || l.endsWith(".bin") || l.endsWith(".dat") || l.endsWith(".enc"))) {
                payloads.add(e);
            }
        }
        if (!payloads.isEmpty()) {
            score += 10;
            findings.add(finding("medium", "Payload", "Executable-looking files hidden in assets/raw",
                    "An app can carry a second program inside its resources and load it later. Worth inspecting each file.",
                    payloads.size() > 6 ? payloads.subList(0, 6) : payloads));
        }
        if (f.dexCount > 8) {
            findings.add(finding("info", "Structure", "Large app (" + f.dexCount + " dex files)",
                    "Big apps are normal. Analysis may be incomplete for very large code bases.", null));
        }

        score = Math.min(score, 100);
        String level = score >= 60 ? "HIGH" : score >= 30 ? "MEDIUM" : score >= 12 ? "LOW" : "MINIMAL";

        JsonObject out = new JsonObject();
        out.addProperty("apk", apkName);
        out.addProperty("risk_level", level);
        out.addProperty("risk_score", score);
        out.addProperty("summary", summaryFor(level, permHits.size(), findings.size()));
        JsonArray fa = new JsonArray();
        findings.sort((a, b) -> sevRank(b.get("severity").getAsString()) - sevRank(a.get("severity").getAsString()));
        for (JsonObject o : findings) fa.add(o);
        out.add("findings", fa);
        JsonArray ua = new JsonArray();
        int n = 0;
        for (String u : urls) { if (n++ >= 40) break; ua.add(u); }
        out.add("urls", ua);
        out.addProperty("disclaimer", "Static heuristics only. A LOW or MINIMAL result does not prove an app is safe, and a HIGH result"
                + " does not prove it is malware. Cleaning or editing an app cannot guarantee it is safe. Do not install untrusted apps"
                + " on a phone with banking or important accounts. For a second opinion use VirusTotal or MobSF.");
        return out;
    }

    private static String summaryFor(String level, int perms, int findings) {
        switch (level) {
            case "HIGH": return "High risk: several strong malware signs were found. Do not install this on your main phone.";
            case "MEDIUM": return "Medium risk: some suspicious capabilities. Check each finding and only install if you trust the source.";
            case "LOW": return "Low risk: a few sensitive capabilities, which many normal apps also have.";
            default: return "Minimal risk found by this scan. This does not guarantee safety.";
        }
    }

    private static int sevRank(String s) {
        switch (s) { case "high": return 3; case "medium": return 2; case "low": return 1; default: return 0; }
    }

    private static String trim(String s) {
        return s.length() > 120 ? s.substring(0, 120) + "..." : s;
    }

    private static JsonObject finding(String sev, String cat, String title, String why, List<String> evidence) {
        JsonObject o = new JsonObject();
        o.addProperty("severity", sev);
        o.addProperty("category", cat);
        o.addProperty("title", title);
        o.addProperty("explanation", why);
        if (evidence != null && !evidence.isEmpty()) {
            JsonArray ev = new JsonArray();
            for (String e : evidence) ev.add(e);
            o.add("evidence", ev);
        }
        return o;
    }

    /** Human-readable Markdown version of the report. */
    public static String toMarkdown(JsonObject r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Security report: ").append(r.get("apk").getAsString()).append("\n\n");
        sb.append("Risk: **").append(r.get("risk_level").getAsString()).append("** (")
                .append(r.get("risk_score").getAsInt()).append("/100)\n\n");
        sb.append(r.get("summary").getAsString()).append("\n\n## Findings\n");
        for (com.google.gson.JsonElement e : r.getAsJsonArray("findings")) {
            JsonObject o = e.getAsJsonObject();
            sb.append("\n- [").append(o.get("severity").getAsString()).append("] ")
                    .append(o.get("category").getAsString()).append(": ").append(o.get("title").getAsString())
                    .append("\n  ").append(o.get("explanation").getAsString());
            if (o.has("evidence")) {
                for (com.google.gson.JsonElement ev : o.getAsJsonArray("evidence"))
                    sb.append("\n  evidence: ").append(ev.getAsString());
            }
        }
        sb.append("\n\n## Network endpoints seen in the code\n");
        for (com.google.gson.JsonElement u : r.getAsJsonArray("urls")) sb.append("- ").append(u.getAsString()).append("\n");
        sb.append("\n").append(r.get("disclaimer").getAsString()).append("\n");
        return sb.toString();
    }
}
