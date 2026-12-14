package io.github.abdurazaaqmohammed.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Non-executable proposal vocabulary. The model supplies no code, path, or line numbers. */
final class AssistantMaintenance {
    enum Kind { APP_LABEL, CONTENT_DESCRIPTION, LABEL_TEXT, PLACEHOLDER, TOOLTIP }
    record Suggestion(Kind kind, String value) {
        String query() {
            return switch (kind) {
                case APP_LABEL -> "android:label=\"";
                case CONTENT_DESCRIPTION -> "android:contentDescription=\"";
                case LABEL_TEXT -> "android:text=\"";
                case PLACEHOLDER -> "android:hint=\"";
                case TOOLTIP -> "android:tooltipText=\"";
            };
        }
        String replacement() { return query() + escapeXml(value) + '"'; }
    }

    static Suggestion parse(String proposal) {
        if (proposal == null || proposal.length() > 700) return null;
        String json = proposal.strip();
        if (!json.startsWith("{")) return null;
        try {
            JsonObject item = JsonParser.parseString(json).getAsJsonObject();
            if (item.size() != 2 || !item.has("studio_maintenance") || !item.has("value")) return null;
            if (!item.getAsJsonPrimitive("studio_maintenance").isString() || !item.getAsJsonPrimitive("value").isString()) return null;
            Kind kind = Kind.valueOf(item.get("studio_maintenance").getAsString());
            String value = item.get("value").getAsString();
            if (value.isBlank() || value.length() > 96 || value.charAt(0) == '@' || value.charAt(0) == '?') return null;
            for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i)) || Character.getType(value.charAt(i)) == Character.FORMAT) return null;
            return new Suggestion(kind, value);
        } catch (RuntimeException e) { return null; }
    }

    static String matchedAttribute(Suggestion proposal, AssistantEditReview.Hit hit, CharSequence document) {
        if (document.length() > 512 * 1024 || !insideStartTag(document, hit.line(), hit.column())) return null;
        String before = hit.before();
        int start = hit.column();
        if (start <= 0 || !Character.isWhitespace(before.charAt(start - 1))) return null;
        // Accept attributes only within a same-line start tag, never raw text,
        // a quoted value, processing instruction, comment, or CDATA.
        int tag = before.lastIndexOf('<', start);
        if (tag < 0 || tag + 1 >= start || !Character.isLetter(before.charAt(tag + 1))) return null;
        int afterName = tag + 2;
        while (afterName < start && !Character.isWhitespace(before.charAt(afterName))) afterName++;
        String element = before.substring(tag + 1, afterName);
        if (proposal.kind() == Kind.APP_LABEL && !element.equals("application") && !element.equals("activity")) return null;
        if (proposal.kind() != Kind.APP_LABEL && !element.matches("(?:TextView|EditText|Button|ImageView|ImageButton|androidx\\.appcompat\\.widget\\.AppCompat(?:TextView|EditText|Button|ImageView|ImageButton))")) return null;
        char quote = 0;
        for (int i = afterName; i < start; i++) {
            char ch = before.charAt(i);
            if (quote != 0) { if (ch == quote) quote = 0; }
            else if (ch == '\'' || ch == '"') quote = ch;
            else if (ch == '>') return null;
        }
        if (quote != 0) return null;
        int value = start + proposal.query().length();
        int end = before.indexOf('"', value);
        if (end < value || end - start > 160 || before.substring(value, end).matches("[@?].*")) return null;
        return before.substring(start, end + 1);
    }

    private static boolean insideStartTag(CharSequence input, int line, int column) {
        String xml = input.toString();
        int offset = 0;
        for (int row = 1; row < line; row++) {
            while (offset < xml.length() && xml.charAt(offset) != '\r' && xml.charAt(offset) != '\n') offset++;
            if (offset == xml.length()) return false;
            if (xml.charAt(offset++) == '\r' && offset < xml.length() && xml.charAt(offset) == '\n') offset++;
        }
        offset += column;
        for (int start = xml.indexOf('<'); start >= 0 && start < offset; ) {
            String closing = xml.startsWith("<!--", start) ? "-->" : xml.startsWith("<![CDATA[", start) ? "]]>"
                    : xml.startsWith("<?", start) ? "?>" : null;
            int next;
            if (closing != null) {
                int end = xml.indexOf(closing, start + closing.length());
                if (end < 0 || offset < end + closing.length()) return false;
                next = end + closing.length();
            } else {
                if (xml.startsWith("<!", start)) return false;
                char quote = 0;
                next = start + 1;
                for (; next < xml.length(); next++) {
                    char ch = xml.charAt(next);
                    if (next == offset) return quote == 0 && Character.isLetter(xml.charAt(start + 1));
                    if (quote != 0) { if (ch == quote) quote = 0; }
                    else if (ch == '\'' || ch == '"') quote = ch;
                    else if (ch == '>') { next++; break; }
                    else if (ch == '<') return false;
                }
            }
            start = xml.indexOf('<', next);
        }
        return false;
    }

    private static String escapeXml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
