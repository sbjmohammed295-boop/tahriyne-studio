package io.github.abdurazaaqmohammed.agent;

import java.util.Locale;

/**
 * "What are you doing?" answered from what the app knows, without asking a model.
 *
 * <p>Asking the endpoint that question is what produced "you have not given me any task": a
 * keyless endpoint gets no earlier turns by policy, and a keyed one had nothing to go on once the
 * screen was rebuilt. The state the answer needs is local, so the answer is local too.</p>
 *
 * <p>Only a short message that is entirely a status question is answered here. Anything that
 * carries a request is left to the normal turn, so this can never swallow a real instruction.</p>
 */
final class AssistantStatus {

    private AssistantStatus() {
    }

    /** What the app can say about itself right now. */
    enum Kind {
        /** Not a status question: send it as an ordinary turn. */
        NONE,
        /** A turn is running. */
        RUNNING,
        /** A change is offered and waiting for his yes. */
        WAITING,
        /** The last change was applied. */
        DONE,
        /** The last attempt failed. */
        FAILED,
        /** The process died in the middle of applying a change. */
        INTERRUPTED,
        /** Nothing is running and nothing is waiting. */
        IDLE
    }

    private static final String[] PHRASES = {
            // Darija and Moroccan Arabic
            "شنو كدير", "شنو كتدير", "واش كدير", "واش كتدير", "شنو كديري",
            "شنو كاين", "شنو وقع", "شنو صرا", "شنو كاين دابا",
            "فين وصلنا", "فين وصلتي", "فين كنا", "فين وقفنا", "فين وصلت",
            "واش كملتي", "كملتي", "واش ساليتي", "ساليتي", "واش كملت", "كملت",
            "واش مازال", "مازال خدام", "واش مازال خدام", "باقي خدام", "واش باقي",
            "شنو درتي", "اش درتي", "اخر حاجه", "اخر حاجة", "شنو اخر حاجة",
            "واش خدمتي", "واش خدمت", "واش تبدل شي حاجة",
            // Modern Standard Arabic
            "ماذا تفعل", "هل انتهيت", "اين وصلت", "ما الاخبار", "شنو الاخبار", "هل هناك تقدم",
            // English
            "status", "what are you doing", "whats happening", "what is happening",
            "where were we", "did you finish", "are you done", "what did you do",
            "any progress", "whats the status", "what is the status", "how far did you get",
            "whats next", "what is next"
    };

    /** Filler that can sit around the question without changing it. */
    private static final String[] FILLER = {
            "دابا", "الان", "الآن", "يا ستوديو", "ستوديو", "عافاك", "من فضلك",
            "please", "studio", "now"
    };

    /**
     * True when the whole message is one short status question. A message that also asks for
     * something is not one, so it takes the normal path.
     */
    static boolean isStatusQuestion(String text) {
        String asked = strip(text);
        if (asked.isEmpty() || asked.length() > 64) return false;
        return PHRASES_NORMALIZED.contains(asked);
    }

    /** The phrases in the same shape strip() produces. */
    private static final java.util.Set<String> PHRASES_NORMALIZED = normalize(PHRASES);

    private static java.util.Set<String> normalize(String[] phrases) {
        java.util.Set<String> all = new java.util.HashSet<>();
        for (String phrase : phrases) all.add(strip(phrase));
        return java.util.Set.copyOf(all);
    }

    /** Lower case, no Arabic diacritics, no punctuation, filler removed, single spaces. */
    static String strip(String text) {
        if (text == null) return "";
        String lower = text.trim().toLowerCase(Locale.ROOT);
        StringBuilder plain = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= 0x064B && c <= 0x065F) continue;      // harakat
            if (c == 0x0640) continue;                      // tatweel
            if (c == 0x0622 || c == 0x0623 || c == 0x0625) c = 0x0627; // alef forms
            if (c == 0x0649) c = 0x064A;                    // alef maqsura
            if (c == 0x0629) c = 0x0647;                    // ta marbuta
            if (c == '!' || c == '?' || c == '.' || c == ',' || c == ':' || c == ';'
                    || c == 0x061F || c == 0x060C || c == 0x061B || c == 0x2026) {
                plain.append(' ');
                continue;
            }
            plain.append(c);
        }
        String spaced = plain.toString().replaceAll("\\s+", " ").trim();
        for (String filler : FILLER) {
            if (spaced.startsWith(filler + " ")) spaced = spaced.substring(filler.length() + 1).trim();
            if (spaced.endsWith(" " + filler)) spaced = spaced.substring(0, spaced.length() - filler.length() - 1).trim();
        }
        return spaced;
    }

    /** True when the message only asks to carry on. Never an approval of a write. */
    static boolean isContinue(String text) {
        return AssistantApproval.isContinue(text);
    }

    /**
     * What to say, from the state the app actually holds. {@code phase} is the journal phase or
     * null, and {@code running} is the live turn.
     */
    static Kind kindOf(boolean running, String phase) {
        if (running) return Kind.RUNNING;
        if (phase == null) return Kind.IDLE;
        switch (phase) {
            case "OFFERED":
            case "APPLYING":
                return Kind.WAITING;
            case "APPLIED":
                return Kind.DONE;
            case "FAILED":
                return Kind.FAILED;
            case "INTERRUPTED":
                return Kind.INTERRUPTED;
            default:
                return Kind.IDLE;
        }
    }
}
