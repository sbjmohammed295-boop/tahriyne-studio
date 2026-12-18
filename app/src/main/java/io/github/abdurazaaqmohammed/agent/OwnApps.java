package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * A local list of his own apps, so Studio can say "this is yours" when one is opened.
 *
 * <p>Name, package id and the SHA-256 of the signing certificate, kept in the app's own
 * preferences. No network, no cloud lookup, nothing sent anywhere: the match is a string compare
 * against what is already on the phone.</p>
 */
public final class OwnApps {

    private static final String P_APPS = "own_apps";

    private OwnApps() {
    }

    /** One app of his: a name he recognises, a package id, and the certificate it is signed with. */
    public static final class App {
        public String name = "";
        public String packageName = "";
        public String certificate = "";
        public String note = "";

        public App() {
        }

        public App(String name, String packageName, String certificate) {
            this.name = name == null ? "" : name.trim();
            this.packageName = packageName == null ? "" : packageName.trim();
            this.certificate = normalizeCertificate(certificate);
        }

        public boolean isEmpty() {
            return name.isEmpty() && packageName.isEmpty() && certificate.isEmpty();
        }

        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("name", name);
            json.addProperty("package", packageName);
            json.addProperty("certificate", certificate);
            if (!note.isEmpty()) json.addProperty("note", note);
            return json;
        }
    }

    /** Upper case, colons kept, whitespace and lower case folded: so two spellings compare equal. */
    public static String normalizeCertificate(String certificate) {
        if (certificate == null) return "";
        String clean = certificate.replace(" ", "").trim().toUpperCase(java.util.Locale.ROOT);
        return clean;
    }

    private static SharedPreferences prefs(Context context) {
        return AgentStore.prefs(context);
    }

    public static List<App> all(Context context) {
        List<App> out = new ArrayList<>();
        if (context == null) return out;
        String raw = prefs(context).getString(P_APPS, "[]");
        try {
            JsonElement parsed = JsonParser.parseString(raw == null ? "[]" : raw);
            if (!parsed.isJsonArray()) return out;
            for (JsonElement element : parsed.getAsJsonArray()) {
                if (element == null || !element.isJsonObject()) continue;
                JsonObject json = element.getAsJsonObject();
                App app = new App(
                        json.has("name") ? json.get("name").getAsString() : "",
                        json.has("package") ? json.get("package").getAsString() : "",
                        json.has("certificate") ? json.get("certificate").getAsString() : "");
                if (json.has("note")) app.note = json.get("note").getAsString();
                if (!app.isEmpty()) out.add(app);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void save(Context context, List<App> apps) {
        JsonArray array = new JsonArray();
        for (App app : apps) array.add(app.toJson());
        prefs(context).edit().putString(P_APPS, array.toString()).apply();
    }

    /** Adds an app, or replaces the entry with the same package id. Returns true when it was added. */
    public static boolean add(Context context, App app) {
        if (context == null || app == null || app.isEmpty()) return false;
        List<App> apps = all(context);
        boolean replaced = false;
        for (int i = 0; i < apps.size(); i++) {
            App existing = apps.get(i);
            if (!app.packageName.isEmpty() && app.packageName.equals(existing.packageName)) {
                apps.set(i, app);
                replaced = true;
                break;
            }
        }
        if (!replaced) apps.add(app);
        save(context, apps);
        return !replaced;
    }

    public static boolean remove(Context context, String packageName) {
        if (context == null || packageName == null) return false;
        List<App> apps = all(context);
        List<App> keep = new ArrayList<>();
        boolean removed = false;
        for (App app : apps) {
            if (packageName.equals(app.packageName)) {
                removed = true;
                continue;
            }
            keep.add(app);
        }
        if (removed) save(context, keep);
        return removed;
    }

    /**
     * Which of his apps this APK is, by certificate first and package second.
     *
     * <p>The certificate is the stronger claim: a package id can be reused by anyone, while the
     * signing certificate is the identity. When both match the same entry it says so; when they
     * point at different entries the certificate wins and the answer says why.</p>
     */
    public static App match(Context context, String packageName, String certificateSha256) {
        List<App> apps = all(context);
        String cert = normalizeCertificate(certificateSha256);
        String pkg = packageName == null ? "" : packageName.trim();
        App byPackage = null;
        for (App app : apps) {
            if (!cert.isEmpty() && cert.equals(app.certificate)) return app;
            if (byPackage == null && !pkg.isEmpty() && pkg.equals(app.packageName)) byPackage = app;
        }
        return byPackage;
    }

    /** The sentence the scan report shows. Empty when the APK is not one of his. */
    public static String describeMatch(Context context, String packageName, String certificateSha256) {
        App app = match(context, packageName, certificateSha256);
        if (app == null) {
            return "ليس في قائمة تطبيقاتك (" + all(context).size() + " في القائمة)";
        }
        String cert = normalizeCertificate(certificateSha256);
        boolean certMatches = !cert.isEmpty() && cert.equals(app.certificate);
        return "من تطبيقاتك: " + (app.name.isEmpty() ? app.packageName : app.name)
                + (certMatches ? " · الشهادة مطابقة" : " · تطابق بالاسم فقط، الشهادة مختلفة");
    }
}
