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
        /** A model on this provider that accepts images, or "" when none of its free models do. */
        public final String visionModel;

        Provider(String id, String label, String baseUrl, boolean needsKey, boolean free, String defaultModel) {
            this(id, label, baseUrl, needsKey, free, defaultModel, "");
        }

        Provider(String id, String label, String baseUrl, boolean needsKey, boolean free, String defaultModel,
                 String visionModel) {
            this.id = id;
            this.label = label;
            this.baseUrl = baseUrl;
            this.needsKey = needsKey;
            this.free = free;
            this.defaultModel = defaultModel == null ? "" : defaultModel;
            this.visionModel = visionModel == null ? "" : visionModel;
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
            // Pollinations answers for "openai"; the old "openai-fast" id is an alias the service
            // sometimes refuses. Checked 2026-12-17: 200 OK, one anonymous model in /models.
            new Provider("pollinations", "Pollinations", "https://text.pollinations.ai/openai", false, true, "openai"),
            // BlockRun: 123 models, 9 of them free with no key. The paid ones answer 402 (x402), so the
            // free ids are the only ones offered by default. Checked 2026-12-17: the free ids below
            // answer 200 with no key, and two of them take images.
            // nemotron-3.5-lightning refuses edits and fills in placeholder paths, so it is no longer
            // the default. nemotron-3-super-120b was tested live on 2026-12-17 with a tools array and
            // an edit request: it answered with a real mp_project_write_text call on the absolute path.
            new Provider("blockrun", "BlockRun (free models)", "https://blockrun.ai/api/v1", false, true,
                    "nvidia/nemotron-3-super-120b", "nvidia/nemotron-3.5-bolt"),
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
        Provider pollinations = byId("pollinations");
        if (pollinations != null) return pollinations;
        Provider flm = byId("flm");
        if (flm != null) return flm;
        List<Provider> free = freeOnes();
        return free.isEmpty() ? ALL.get(0) : free.get(0);
    }

    /**
     * The provider and model to use when the user shows the assistant a picture of the screen: the
     * one keyless provider whose free models accept images. Without this the screen feature only
     * works for someone who already has a vision-capable key.
     */
    public static Provider visionDefault() {
        for (Provider p : ALL) {
            if (p.free && !p.visionModel.isEmpty()) return p;
        }
        return null;
    }

    /** The free model ids of the keyless vision provider, in the order it lists them. */
    public static List<String> visionModels() {
        return List.of("nvidia/nemotron-3.5-bolt", "nvidia/nemotron-3-super-120b",
                "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", "stepfun/step-5-preview",
                "thinkingmachines/inkling-2-small");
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
