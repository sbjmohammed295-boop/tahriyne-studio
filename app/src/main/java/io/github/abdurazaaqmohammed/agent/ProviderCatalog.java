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
        /**
         * Every model on this provider runs on a free trial tier with the user's own key. Not the
         * same thing as {@link #free}: that one means a shared endpoint with no key, which this app
         * sends no tools to and paces. This one keeps its tools and is not paced.
         */
        public final boolean freeTier;
        public final String defaultModel;

        Provider(String id, String label, String baseUrl, boolean needsKey, boolean free, String defaultModel) {
            this(id, label, baseUrl, needsKey, free, false, defaultModel);
        }

        Provider(String id, String label, String baseUrl, boolean needsKey, boolean free, boolean freeTier, String defaultModel) {
            this.id = id;
            this.label = label;
            this.baseUrl = baseUrl;
            this.needsKey = needsKey;
            this.free = free;
            this.freeTier = freeTier;
            this.defaultModel = defaultModel == null ? "" : defaultModel;
        }

        public String display() {
            return free ? label + " - free" : needsKey ? label : label + " - no key";
        }
    }

    private static final List<Provider> ALL = List.of(
            // opencode inside the Linux on this phone: a loopback endpoint this app serves itself
            // (LinuxBridge), which runs the real opencode CLI. No key, no account, and no third
            // party sees the conversation.
            new Provider("opencode-linux", "opencode on this phone", "http://127.0.0.1:47821/v1", false, false, "opencode/big-pickle"),
            new Provider("pollinations", "Pollinations", "https://text.pollinations.ai/openai", false, true, "openai-fast"),
            new Provider("flm", "FLM (stonech.at)", "https://flm.stonech.at/v1", false, true, "auto"),
            new Provider("blockrun", "BlockRun", "https://blockrun.ai/api/v1", false, true, "nvidia/nemotron-3.5-lightning"),
            new Provider("gemini", "Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta/openai", true, false, ""),
            new Provider("opencode", "OpenCode Zen", "https://opencode.ai/zen/v1", true, false, ""),
            new Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", true, false, ""),
            new Provider("openai", "OpenAI", "https://api.openai.com/v1", true, false, "gpt-4o-mini"),
            new Provider("groq", "Groq", "https://api.groq.com/openai/v1", true, false, ""),
            // NVIDIA's NIM catalog: OpenAI-compatible chat completions at integrate.api.nvidia.com,
            // the user's own nvapi- key, and a free trial tier on every model, no card. Deliberately
            // not marked "free": a free entry here means a shared keyless endpoint, which this app
            // sends no tools to and paces at one reply every 45 seconds. The default model is one of
            // the two that GET /v1/models lists as supporting tool calls, which the agent loop needs.
            new Provider("nvidia", "NVIDIA (build.nvidia.com)", "https://integrate.api.nvidia.com/v1",
                    true, false, true, "moonshotai/kimi-k3.1-pro"));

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

    /** True when this provider's models all run on a free trial with the user's own key. */
    public static boolean isFreeTier(String id) {
        Provider p = byId(id);
        return p != null && p.freeTier;
    }

    /** The free providers, in the order the settings screen offers them. */
    public static List<Provider> freeOnes() {
        java.util.ArrayList<Provider> out = new java.util.ArrayList<>();
        for (Provider p : ALL) if (p.free) out.add(p);
        return out;
    }
}
