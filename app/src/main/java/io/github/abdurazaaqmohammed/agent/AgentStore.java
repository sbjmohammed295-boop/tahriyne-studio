package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** Persistent provider settings and the saved model list (id, selected, test status). */
public final class AgentStore {

    public static final String P_URL = "agent_base_url";
    public static final String P_KEY = "agent_api_key";
    public static final String P_MODEL = "agent_model";
    /** His own words about himself, sent with every turn and editable from the assistant. */
    public static final String P_PROFILE = "agent_profile";
    private static final String P_MODELS = "agent_models";

    public static final int ST_UNKNOWN = 0, ST_OK = 1, ST_FAIL = 2;

    public static final class Entry {
        public String id;
        public boolean selected;
        public int status;
        public String error = "";
    }

    private AgentStore() {
    }

    /** The saved API key, decrypted. Empty when there is none. */
    public static String key(Context c) {
        String stored = prefs(c).getString(P_KEY, "");
        if (stored == null || stored.isEmpty()) return "";
        String plain = AgentKeys.decrypt(c, stored);
        if (plain == null) return "";
        if (!AgentKeys.isEncrypted(stored) && !plain.isEmpty()) {
            // A key from an older build: keep it working and store it encrypted from now on.
            setKey(c, plain);
        }
        return plain;
    }

    /** Saves a key encrypted with the Keystore, falling back to what it was given. */
    public static void setKey(Context c, String key) {
        String clean = normalizeKey(key);
        if (clean.isEmpty()) {
            prefs(c).edit().putString(P_KEY, "").apply();
            return;
        }
        String encrypted = AgentKeys.encrypt(c, clean);
        prefs(c).edit().putString(P_KEY, encrypted == null ? clean : encrypted).apply();
    }

    /** Whether the saved key is stored encrypted, for the settings screen to say so honestly. */
    public static boolean keyEncrypted(Context c) {
        return AgentKeys.isEncrypted(prefs(c).getString(P_KEY, ""));
    }

    /** The starting content for the about-me section; he can edit or replace any line of it. */
    public static final String DEFAULT_PROFILE =
            "- Name: Mohammed (محمد).\n"
            + "- Age: 31.\n"
            + "- From eastern Morocco, lives in Morocco.\n"
            + "- Loves programming; builds Android apps.\n"
            + "- Has channels on YouTube, Telegram, Facebook and WhatsApp.\n"
            + "- Loves travel.\n"
            + "- Company: Tahriyne Studio.\n"
            + "- Writes in Arabic and Darija; answer in the language he writes in.";

    /** His about-me text, or the starting content when he has never edited it. */
    public static String profile(Context c) {
        String saved = prefs(c).getString(P_PROFILE, "");
        return saved == null || saved.trim().isEmpty() ? DEFAULT_PROFILE : saved;
    }

    public static void setProfile(Context c, String text) {
        prefs(c).edit().putString(P_PROFILE, text == null ? "" : text.trim()).apply();
    }

    public static SharedPreferences prefs(Context c) {
        return PreferenceManager.getDefaultSharedPreferences(c);
    }

    /**
     * The client for the saved settings, with a working fallback instead of a dead one.
     *
     * <p>The chat used to fall back to Gemini with an empty key when no base URL was set, which can
     * only ever answer 401, so a fresh install looked like every model was broken. Nothing configured
     * now means the keyless default provider, and a missing model name means that provider's own
     * default instead of an empty string in the request body.</p>
     */
    private static final String P_MODEL_MIGRATED = "agent_model_migrated_3_3_5";

    /**
     * One-time move off the model that refused his edits.
     *
     * <p>The default only applies when nothing is saved, and his phone had nemotron-3.5-lightning
     * saved from an earlier build, so every new build kept talking to the model that says it has no
     * decompiler. A saved selection is his, so this only moves that one known id, only on the
     * BlockRun endpoint, and only once.</p>
     */
    public static void migrateModelOnce(Context c) {
        try {
            SharedPreferences p = prefs(c);
            if (p.getBoolean(P_MODEL_MIGRATED, false)) return;
            String model = p.getString(P_MODEL, "");
            String url = p.getString(P_URL, "");
            boolean onBlockRun = url != null && url.contains("blockrun");
            if (onBlockRun && "nvidia/nemotron-3.5-lightning".equals(model)) {
                p.edit().putString(P_MODEL, "nvidia/nemotron-3-super-120b")
                        .putBoolean(P_MODEL_MIGRATED, true).apply();
            } else {
                p.edit().putBoolean(P_MODEL_MIGRATED, true).apply();
            }
        } catch (Throwable ignored) {
        }
    }

    public static AgentClient client(Context c) {
        migrateModelOnce(c);
        SharedPreferences p = prefs(c);
        String url = p.getString(P_URL, "");
        String key = key(c);
        String model = p.getString(P_MODEL, "");
        if (url == null || url.isEmpty()) {
            ProviderCatalog.Provider free = ProviderCatalog.defaultFree();
            return new AgentClient(free.baseUrl, "", model == null || model.isEmpty() ? free.defaultModel : model);
        }
        if (model == null || model.isEmpty()) {
            ProviderCatalog.Provider known = ProviderCatalog.byUrl(url);
            if (known != null && !known.defaultModel.isEmpty()) model = known.defaultModel;
        }
        return new AgentClient(url, key == null ? "" : key, model);
    }

    /** The same client, but a named model overrides the saved one (used after a model id is corrected). */
    public static AgentClient clientFor(Context c, String modelId) {
        SharedPreferences p = prefs(c);
        String url = p.getString(P_URL, "");
        String key = key(c);
        if (url == null || url.isEmpty()) {
            ProviderCatalog.Provider free = ProviderCatalog.defaultFree();
            return new AgentClient(free.baseUrl, "", modelId == null || modelId.isEmpty() ? free.defaultModel : modelId);
        }
        return new AgentClient(url, key == null ? "" : key, modelId);
    }

    /**
     * The key exactly as typed, minus the whitespace a paste adds at the ends.
     *
     * <p>Nothing inside the value is touched: no clipping to a length, no case change, no removal of
     * punctuation. Every write and every read goes through here, so the string used for /models is
     * the same string used for chat and the same string the screen reports back.</p>
     */
    public static String normalizeKey(String raw) {
        if (raw == null) return "";
        int start = 0;
        int end = raw.length();
        while (start < end && Character.isWhitespace(raw.charAt(start))) start++;
        while (end > start && Character.isWhitespace(raw.charAt(end - 1))) end--;
        return raw.substring(start, end);
    }

    /**
     * What is stored, in a form a person can compare with the key at the provider: its length and its
     * last four characters. Empty when there is no key. A key that was cut short shows a length that
     * does not match, which a row of dots never could.
     */
    public static String keySummary(String key) {
        String clean = normalizeKey(key);
        if (clean.isEmpty()) return "";
        String tail = clean.length() <= 4 ? clean : clean.substring(clean.length() - 4);
        return clean.length() + "|" + tail;
    }

    /**
     * One provider's own settings. Each provider keeps its key and its model, so switching between
     * them does not wipe the other one: a free provider for everyday use and a keyed one for the
     * hard questions both stay configured.
     */
    public static final class Provider {
        public String id = "";
        public String url = "";
        public String key = "";
        public String model = "";
    }

    private static String providerKey(String id) {
        return "agent_provider_" + (id == null ? "" : id);
    }

    public static String currentProvider(Context c) {
        return prefs(c).getString("agent_provider_current", "");
    }

    public static void setCurrentProvider(Context c, String id) {
        prefs(c).edit().putString("agent_provider_current", id == null ? "" : id).apply();
    }

    /** The saved settings for one provider, or null when it was never configured. */
    public static Provider provider(Context c, String id) {
        if (id == null || id.isEmpty()) return null;
        String raw = prefs(c).getString(providerKey(id), "");
        if (raw == null || raw.isEmpty()) return null;
        try {
            JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
            Provider p = new Provider();
            p.id = id;
            p.url = o.has("url") ? o.get("url").getAsString() : "";
            p.key = o.has("key") ? o.get("key").getAsString() : "";
            p.model = o.has("model") ? o.get("model").getAsString() : "";
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    public static void saveProvider(Context c, Provider p) {
        if (p == null || p.id == null || p.id.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("url", p.url == null ? "" : p.url);
        o.addProperty("key", p.key == null ? "" : p.key);
        o.addProperty("model", p.model == null ? "" : p.model);
        prefs(c).edit().putString(providerKey(p.id), o.toString()).apply();
    }

    public static List<Entry> load(Context c) {
        migrateModelOnce(c);
        List<Entry> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(prefs(c).getString(P_MODELS, "[]"));
            for (JsonElement e : root.getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                Entry en = new Entry();
                en.id = o.get("id").getAsString();
                en.selected = o.has("sel") && o.get("sel").getAsBoolean();
                en.status = o.has("st") ? o.get("st").getAsInt() : 0;
                en.error = o.has("err") ? o.get("err").getAsString() : "";
                out.add(en);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, List<Entry> list) {
        JsonArray a = new JsonArray();
        for (Entry en : list) {
            JsonObject o = new JsonObject();
            o.addProperty("id", en.id);
            o.addProperty("sel", en.selected);
            o.addProperty("st", en.status);
            o.addProperty("err", en.error);
            a.add(o);
        }
        prefs(c).edit().putString(P_MODELS, a.toString()).apply();
    }
}
