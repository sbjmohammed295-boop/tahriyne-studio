package io.github.abdurazaaqmohammed.agent;

import java.util.List;

/**
 * What each kind of provider is allowed to receive.
 *
 * <p>A keyless endpoint is a public endpoint: there is no account, no agreement and no invoice tying
 * whoever runs it to anything. So a keyless provider gets typed text and nothing else - no tools, no
 * project files, no decoded smali, no screenshots, no chat history, no tool output. A provider the
 * user has a key for is a provider the user chose and pays for, and it gets the full turn.</p>
 *
 * <p>Pure decisions on plain data, so the rules can be tested without a phone or a network.</p>
 */
public final class ProviderPolicy {

    private ProviderPolicy() {
    }

    /** True when this provider answers without a key, which makes it a public endpoint. */
    public static boolean textOnly(ProviderCatalog.Provider provider) {
        return provider != null && !provider.needsKey;
    }

    /** Tools go only to a provider the user has a key for. */
    public static boolean allowsTools(ProviderCatalog.Provider provider) {
        return !textOnly(provider);
    }

    /** Earlier turns in the thread go only to a provider the user has a key for. */
    public static boolean allowsHistory(ProviderCatalog.Provider provider) {
        return !textOnly(provider);
    }

    /** Attachments - files, pictures, decoded smali, tool output - go only to a keyed provider. */
    public static boolean allowsAttachments(ProviderCatalog.Provider provider) {
        return !textOnly(provider);
    }

    /**
     * Project context is never sent to a keyless provider, and to a keyed one only after the user
     * has ticked that provider's own box for it.
     */
    public static boolean allowsProjectContext(ProviderCatalog.Provider provider, boolean optedIn) {
        return optedIn && !textOnly(provider);
    }

    /**
     * The providers a council turn may actually ask, keeping the order the user picked them in.
     * A keyless provider that needs a key and has none is still asked: it will answer with its own
     * error, which is the honest thing to show.
     */
    public static List<ProviderCatalog.Provider> panel(List<String> ids) {
        java.util.ArrayList<ProviderCatalog.Provider> out = new java.util.ArrayList<>();
        if (ids == null) return out;
        for (String id : ids) {
            ProviderCatalog.Provider p = ProviderCatalog.byId(id);
            if (p != null && !out.contains(p)) out.add(p);
        }
        return out;
    }

    /**
     * Whether a council question may carry the open project's context to this provider. Keyless
     * providers never get it, whatever the user ticked, and the screen says why.
     */
    public static String contextRefusal(ProviderCatalog.Provider provider) {
        if (provider == null) return "";
        if (textOnly(provider)) {
            return "لا يُرسل سياق المشروع إلى مزوّد بلا مفتاح";
        }
        return "";
    }
}
