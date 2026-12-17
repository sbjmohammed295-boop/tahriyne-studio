package io.github.abdurazaaqmohammed.agent;

import java.util.List;

/**
 * The AI providers this build knows how to talk to, with the facts the settings screen needs.
 *
 * Plain data, so it can be read and tested without a phone: the base URL each provider expects, whether
 * it needs a key at all, and which of its models are free. Nothing here contacts anything.
 */
public final class ProviderCatalog {

    public static final class Provider {
        public final String id;
        public final String label;
        public final String baseUrl;
        public final boolean needsKey;
        public final boolean free;
        public final String defaultModel;

        Provider(String id, String label, String baseUrl, boolean needsKey, boolean free, String defaultModel) {
            this.id = id;
            this.label = label;
            this.baseUrl = baseUrl;
            this.needsKey = needsKey;
            this.free = free;
            this.defaultModel = defaultModel == null ? "" : defaultModel;
        }

        public String display() {
            return free ? label + " - free" : needsKey ? label : label + " - no key";
        }
    }

    private static final List<Provider> ALL = List.of(
            // The keyless default first: this is what answers with nothing configured. Checked against
            // the live endpoint on 2026-12-17 - it answers, and its own headers say 60 requests a minute
            // and 20000 a day per address.
            new Provider("flm", "FLM (stonech.at)", "https://flm.stonech.at/v1", false, true, "auto"),
            // Pollinations answers only for its real model ids. "openai-fast" is an alias that now
            // resolves to a model the service no longer serves, and it answers 400 for it.
            new Provider("pollinations", "Pollinations", "https://text.pollinations.ai/openai", false, true, "openai"),
            // BlockRun answers 402 Payment Required (x402) for every chat call now, so it is not a
            // free provider any more and must never be offered as one.
            new Provider("blockrun", "BlockRun (paid)", "https://blockrun.ai/api/v1", true, false, ""),
            new Provider("gemini", "Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta/openai", true, false, ""),
            new Provider("opencode", "OpenCode Zen", "https://opencode.ai/zen/v1", true, false, ""),
            new Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", true, false, ""),
            new Provider("openai", "OpenAI", "https://api.openai.com/v1", true, false, "gpt-4o-mini"),
            new Provider("groq", "Groq", "https://api.groq.com/openai/v1", true, false, ""));

    /**
     * The provider to fall back to when nothing is configured. It has to answer with no key, so the
     * app is never dead on first run, and it has to be one that actually answers today.
     */
    public static Provider defaultFree() {
        Provider flm = byId("flm");
        if (flm != null) return flm;
        List<Provider> free = freeOnes();
        return free.isEmpty() ? ALL.get(0) : free.get(0);
    }

    private ProviderCatalog() {
    }

    public static List<Provider> all() {
        return ALL;
    }

    /** The provider whose base URL matches, or null: used to restore a saved key when switching back. */
    public static Provider byUrl(String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        for (Provider p : ALL) if (p.baseUrl.equalsIgnoreCase(trimmed)) return p;
        return null;
    }

    public static Provider byId(String id) {
        if (id == null) return null;
        for (Provider p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    /** The free providers, in the order the settings screen offers them. */
    public static List<Provider> freeOnes() {
        java.util.ArrayList<Provider> out = new java.util.ArrayList<>();
        for (Provider p : ALL) if (p.free) out.add(p);
        return out;
    }
}
