package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.util.ArrayList;
import java.util.List;

/**
 * The app's own record of what it actually did, so a follow-up question about earlier work is
 * answered from facts instead of from a model's guess.
 *
 * <p>Every entry is written by the code that performed or refused the step: a change offered, a
 * change applied, a write that failed, a write that was interrupted. Nothing here is inferred, and
 * nothing here is sent to a provider. When the ledger is empty the honest answer is that there is no
 * record, not that something was forgotten or deleted.</p>
 */
final class AssistantActionLedger {

    /**
     * One verified step. {@code projectKey} is the project directory the step happened in: two
     * projects that share a name are still two different projects, and their history never mixes.
     * The key is internal and is never shown or sent.
     */
    record Action(long at, String kind, String projectName, String fileRel, String outcome,
                  String projectKey) { }

    private static final String KEY = "assistant_action_ledger_v1";
    private static final int MAX = 20;
    private static final Gson GSON = new Gson();

    private AssistantActionLedger() {
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    static synchronized void add(Context context, Action action) {
        if (context == null || action == null) return;
        List<Action> all = new ArrayList<>(all(context));
        all.add(0, action);
        while (all.size() > MAX) all.remove(all.size() - 1);
        prefs(context).edit().putString(KEY, GSON.toJson(all)).apply();
    }

    /** The steps recorded for one project, newest first. A different project never matches. */
    static synchronized List<Action> recent(Context context, int limit, String projectKey) {
        String raw = prefs(context).getString(KEY, "");
        if (raw == null || raw.isEmpty()) return List.of();
        String wanted = projectKey == null ? "" : projectKey;
        try {
            List<Action> parsed = GSON.fromJson(raw, new TypeToken<List<Action>>() { }.getType());
            if (parsed == null) return List.of();
            List<Action> mine = new ArrayList<>();
            for (Action action : parsed) {
                if (action != null && wanted.equals(action.projectKey() == null ? "" : action.projectKey())) {
                    mine.add(action);
                }
            }
            // Newest first by the time it happened, not by the order it was written: the label he
            // reads says "newest to oldest", so the list has to be that.
            mine.sort((left, right) -> Long.compare(right.at(), left.at()));
            return mine.size() > limit ? List.copyOf(mine.subList(0, limit)) : List.copyOf(mine);
        } catch (RuntimeException wrong) {
            return List.of();
        }
    }

    /** Everything, for a test or a diagnostic. Never shown to him. */
    static synchronized List<Action> all(Context context) {
        String raw = prefs(context).getString(KEY, "");
        if (raw == null || raw.isEmpty()) return List.of();
        try {
            List<Action> parsed = GSON.fromJson(raw, new TypeToken<List<Action>>() { }.getType());
            return parsed == null ? List.of() : List.copyOf(parsed);
        } catch (RuntimeException wrong) {
            return List.of();
        }
    }

    static void clear(Context context) {
        prefs(context).edit().remove(KEY).apply();
    }

    /** True when he is asking about work that already happened, not asking for new work. */
    static boolean isFollowUpQuestion(String text) {
        String asked = AssistantStatus.strip(text);
        if (asked.isEmpty() || asked.length() > 64) return false;
        return normalizedPhrases().contains(asked);
    }

    /** The phrases in the same shape strip() produces, so an alef maqsura cannot slip past. */
    private static volatile java.util.Set<String> normalizedPhrases;

    private static java.util.Set<String> normalizedPhrases() {
        java.util.Set<String> local = normalizedPhrases;
        if (local == null) {
            java.util.Set<String> all = new java.util.HashSet<>();
            for (String phrase : PHRASES) all.add(AssistantStatus.strip(phrase));
            local = java.util.Set.copyOf(all);
            normalizedPhrases = local;
        }
        return local;
    }

    private static final String[] PHRASES = {
            // Darija and Moroccan Arabic
            "علاش كتنسى", "علاش نسيتي", "علاش كتنسى كل شي", "واش نسيتي", "واش كتنسى",
            "شنو درتي قبل", "شنو درتي", "شنو كان", "شنو دار", "شنو اخر حاجه درتي",
            "اخر حاجه درتي", "شنو خدمتي", "واش درتي شي حاجه", "واش عدلتي شي حاجه",
            "واش بدلتي شي حاجه", "واش كملتي شي حاجه", "شنو صرا قبل", "واش كاين شي حاجه",
            // Modern Standard Arabic
            "ماذا فعلت", "ماذا فعلت سابقا", "هل فعلت شيئا", "لماذا تنسى",
            // English
            "what did you do before", "what did you do", "why do you forget",
            "did you do anything", "what was the last thing", "what have you done"
    };
}
