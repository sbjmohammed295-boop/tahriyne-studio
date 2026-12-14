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

    public static SharedPreferences prefs(Context c) {
        return PreferenceManager.getDefaultSharedPreferences(c);
    }

    public static AgentClient client(Context c) {
        SharedPreferences p = prefs(c);
        return new AgentClient(p.getString(P_URL, ""), p.getString(P_KEY, ""), p.getString(P_MODEL, ""));
    }

    public static List<Entry> load(Context c) {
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
