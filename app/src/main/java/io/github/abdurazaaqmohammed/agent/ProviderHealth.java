package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * A health check that names the provider which actually answered.
 *
 * <p>It asks the configured provider one trivial question, then - if that fails - the keyless
 * providers in the catalog's order, and reports which one answered, with the model and the
 * allowance that provider itself returned. A provider is only ever described as answering this one
 * trivial prompt; that is all a check can prove.</p>
 */
public final class ProviderHealth {

    /** What one provider did when asked. */
    public static final class Attempt {
        public final String providerId;
        public final String label;
        public final String model;
        public final boolean ok;
        public final String error;
        public final String allowance;

        Attempt(String providerId, String label, String model, boolean ok, String error, String allowance) {
            this.providerId = providerId == null ? "" : providerId;
            this.label = label == null ? "" : label;
            this.model = model == null ? "" : model;
            this.ok = ok;
            this.error = error == null ? "" : error;
            this.allowance = allowance == null ? "" : allowance;
        }
    }

    /** The outcome of a check: every attempt in order, and the first one that answered. */
    public static final class Result {
        public final List<Attempt> attempts;
        public final Attempt answered;

        Result(List<Attempt> attempts) {
            this.attempts = attempts;
            Attempt first = null;
            for (Attempt a : attempts) {
                if (a.ok) {
                    first = a;
                    break;
                }
            }
            this.answered = first;
        }

        /** One line for the settings screen. */
        public String summary() {
            if (answered != null) {
                StringBuilder sb = new StringBuilder("أجاب ").append(answered.label);
                if (!answered.model.isEmpty()) sb.append(" · ").append(answered.model);
                if (!answered.allowance.isEmpty()) sb.append("\n").append(answered.allowance);
                int failed = attempts.indexOf(answered);
                if (failed > 0) sb.append("\nلم يُجب ").append(attempts.get(0).label).append(": ")
                        .append(attempts.get(0).error);
                sb.append("\nهذا يثبت أنه ردّ على سؤال بسيط واحد، لا أكثر.");
                return sb.toString();
            }
            StringBuilder sb = new StringBuilder("لم يُجب أي مزوّد:");
            for (Attempt a : attempts) {
                sb.append("\n").append(a.label).append(": ").append(a.error);
            }
            return sb.toString();
        }
    }

    private ProviderHealth() {
    }

    /** Asks the configured provider, then the keyless ones. Never throws. */
    public static Result check(Context c) {
        List<Attempt> attempts = new ArrayList<>();
        android.content.SharedPreferences prefs = AgentStore.prefs(c);
        String baseUrl = prefs.getString(AgentStore.P_URL, "");
        String key = AgentStore.key(c);
        String model = prefs.getString(AgentStore.P_MODEL, "");
        if (baseUrl == null || baseUrl.isEmpty()) {
            ProviderCatalog.Provider free = ProviderCatalog.defaultFree();
            baseUrl = free.baseUrl;
            key = "";
            if (model == null || model.isEmpty()) model = free.defaultModel;
        }
        if (model == null || model.isEmpty()) {
            ProviderCatalog.Provider known = ProviderCatalog.byUrl(baseUrl);
            model = known == null ? "" : known.defaultModel;
        }
        ProviderCatalog.Provider known = ProviderCatalog.byUrl(baseUrl);
        attempts.add(ask(known, baseUrl, key, model));

        for (ProviderCatalog.Provider free : ProviderCatalog.freeOnes()) {
            if (known != null && known.id.equals(free.id)) continue;
            attempts.add(ask(free, free.baseUrl, "", free.defaultModel));
            if (attempts.get(attempts.size() - 1).ok) break;
        }
        return new Result(attempts);
    }

    private static Attempt ask(ProviderCatalog.Provider known, String baseUrl, String key, String model) {
        String label = known != null ? known.label : (baseUrl == null || baseUrl.isEmpty() ? "?" : baseUrl);
        try {
            AgentClient client = new AgentClient(baseUrl, key, model);
            String error = client.test(model);
            if (error != null) {
                return new Attempt(known == null ? "" : known.id, label, model, false, error, "");
            }
            return new Attempt(known == null ? "" : known.id, label, model, true, "",
                    Allowance.line(client.lastRoot()));
        } catch (Throwable error) {
            String message = error.getMessage();
            return new Attempt(known == null ? "" : known.id, label, model, false,
                    error.getClass().getSimpleName() + (message == null ? "" : ": " + message), "");
        }
    }
}
