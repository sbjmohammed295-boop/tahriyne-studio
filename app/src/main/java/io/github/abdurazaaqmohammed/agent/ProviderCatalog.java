package io.github.abdurazaaqmohammed.agent;

import java.util.List;

/**
 * The AI providers this build knows how to talk to, with the facts the settings screen needs.
 *
 * Plain data, so it can be read and tested without a phone: the base URL each provider expects, whether
 * it needs a key at all, and which of its models are free. Nothing here contacts anything.
 */
public final class ProviderCatalog {

    /** The documented chat-completions base. Other OpenCode routes are not what Studio speaks. */
    public static final String OPENCODE_BASE = "https://opencode.ai/inference/openai/v1";

    /**
     * The models the official Zen page lists on the OpenAI-compatible chat-completions endpoint.
     * Anything else is documented on /responses, /messages or /models/<id>, which Studio does not
     * speak, so it is refused with that reason instead of being sent and failing obscurely.
     */
    private static final String[] OPENCODE_CHAT_MODELS = {
            "deepseek-v4.1-flash", "deepseek-v4.1-flash-fast", "deepseek-v4.1-flash-ultra-fast",
            "deepseek-v4-pro", "qwen3.8-max", "qwen3.8-omni-flash", "minimax-m3", "minimax-m2.7",
            "minimax-m2.5", "glm-5.3", "glm-5.3-flash", "kimi-k2.5", "kimi-k2.6", "kimi-k3",
            "kimi-k3.1-pro", "mistral-large-4", "amazon-ergo-1.0", "big-pickle"
    };

    /**
     * Models the official page ties to the OpenCode client, not to other clients. They are kept out
     * of the selectable list for that documented reason, not because of how their ids are spelled.
     */
    private static final String[] OPENCODE_CLIENT_ONLY = {"tidepool-alpha-free", "iceman-free"};

    /** True when the model id is one the documented chat-completions route serves. */
    public static boolean isOpenCodeChatModel(String modelId) {
        if (modelId == null) return false;
        for (String id : OPENCODE_CHAT_MODELS) if (id.equals(modelId.trim())) return true;
        return false;
    }

    /** The models he may select: documented chat-completions models that are not client-only. */
    public static java.util.List<String> openCodeChatModels() {
        return java.util.List.of(OPENCODE_CHAT_MODELS);
    }

    public static boolean isOpenCodeClientOnly(String modelId) {
        if (modelId == null) return false;
        for (String id : OPENCODE_CLIENT_ONLY) if (id.equals(modelId.trim())) return true;
        return false;
    }

    /** True when a saved setting points at the old OpenCode path, which is not where models live. */
    public static boolean isLegacyOpenCodeUrl(String baseUrl) {
        return baseUrl != null && baseUrl.contains("opencode.ai/zen/");
    }

    /**
     * What to tell him when an OpenCode model cannot be used from Studio. The free tier is tied to
     * the OpenCode client by the vendor's own documentation, so it is not promised here.
     */
    public static String openCodeRefusal(String modelId) {
        String id = modelId == null ? "" : modelId.trim();
        if (id.isEmpty()) {
            return "OpenCode is billed per request, so Studio will not choose a model for you or send"
                    + " anything until you select a supported paid model in the agent settings. Pick one of: "
                    + String.join(", ", OPENCODE_CHAT_MODELS);
        }
        if (isOpenCodeClientOnly(id)) {
            return id + " is listed by opencode.ai/docs/zen as a free model for the OpenCode client,"
                    + " not for other clients, so Studio does not offer it. Pick one of: "
                    + String.join(", ", OPENCODE_CHAT_MODELS);
        }
        return id + " is served on a different OpenCode API route (responses, messages or models/<id>),"
                + " which Studio does not speak. Studio speaks chat completions; use one of: "
                + String.join(", ", OPENCODE_CHAT_MODELS);
    }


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
            // Every keyless provider below was called for real on 2026-12-17 from this machine with a
            // plain POST and answered 200 with a completion. A provider that stops answering is meant
            // to be dropped, not left as a button that fails.
            //
            // FLM: model is ignored, "auto" is right; the reply carries rate_limit with per-IP
            // minute, day and token allowance, which is what the app shows as remaining allowance.
            new Provider("flm", "FLM (stonech.at)", "https://flm.stonech.at/v1", false, true, "auto"),
            // apiaifree: no key, answers as "free-ai".
            new Provider("apiaifree", "API AI Free", "https://api.apiaifree.com/v1", false, true, "free-ai"),
            // Pollinations: only the anonymous tier is wired. /models lists openai-fast with
            // tier anonymous and tools true; the base URL already ends in /openai.
            new Provider("pollinations", "Pollinations", "https://text.pollinations.ai/openai", false, true, "openai-fast"),
            // BlockRun: 123 models, 9 of them free with no key. The paid ones answer 402 (x402), so the
            // free ids are the only ones offered by default. Checked 2026-12-17: the free ids below
            // answer 200 with no key, and two of them take images.
            // nemotron-3.5-lightning refuses edits and fills in placeholder paths, so it is no longer
            // the default. nemotron-3-super-120b was tested live on 2026-12-17 with a tools array and
            // an edit request: it answered with a real mp_project_write_text call on the absolute path.
            new Provider("blockrun", "BlockRun (free models)", "https://blockrun.ai/api/v1", false, true,
                    "nvidia/nemotron-3-super-120b", "nvidia/nemotron-3.5-bolt"),
            new Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1", true, false, "deepseek-chat"),
            new Provider("gemini", "Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta/openai", true, false, ""),
            // Documented OpenAI-compatible chat-completions route (opencode.ai/docs/zen): the old
            // /zen/v1 path is not where these models are served, and an empty model id never goes out.
            // No default on purpose: every Zen model is billed per request, so Studio refuses to pick
            // one for him and refuses to send anything until he selects a supported paid model.
            new Provider("opencode", "OpenCode Zen (paid, per request)", OPENCODE_BASE, true, false, ""),
            new Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", true, false, ""),
            new Provider("openai", "OpenAI", "https://api.openai.com/v1", true, false, "gpt-4o-mini"),
            new Provider("groq", "Groq", "https://api.groq.com/openai/v1", true, false, ""),
            // Anthropic is not OpenAI-compatible at /chat/completions: AnthropicAdapter translates
            // the request to /v1/messages, the system field, tool_use blocks and tool_result blocks.
            new Provider("anthropic", "Anthropic (Claude)", "https://api.anthropic.com", true, false,
                    "claude-sonnet-4-5"));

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
