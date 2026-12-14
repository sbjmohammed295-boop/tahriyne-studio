package io.github.abdurazaaqmohammed.studio;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local text matching only; matches are not runtime provenance. */
final class LayoutReferences {
    private static final Pattern LOCAL_ID = Pattern.compile("@\\+?id/([A-Za-z_][A-Za-z0-9_]*)");

    static String name(String id) {
        if (id == null) return null;
        var m = LOCAL_ID.matcher(id);
        return m.matches() ? m.group(1) : null;
    }

    static String numeric(String table, String name) throws IOException, XmlPullParserException {
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        parser.setInput(new StringReader(table));
        String result = null;
        boolean resources = false;
        for (int event; (event = parser.nextToken()) != XmlPullParser.END_DOCUMENT;) {
            if (event == XmlPullParser.DOCDECL) throw new XmlPullParserException("DOCTYPE not supported");
            if (event != XmlPullParser.START_TAG) continue;
            if (parser.getDepth() == 1) {
                if (resources || !"resources".equals(parser.getName())) throw new XmlPullParserException("Not public.xml");
                resources = true;
            }
            if (parser.getDepth() != 2 || !"public".equals(parser.getName())
                    || !"id".equals(parser.getAttributeValue(null, "type"))
                    || !name.equals(parser.getAttributeValue(null, "name"))) continue;
            String candidate = parser.getAttributeValue(null, "id");
            if (candidate == null || !candidate.matches("0x[0-9a-fA-F]{8}")) continue;
            candidate = candidate.toLowerCase(Locale.ROOT);
            if (result != null && !result.equals(candidate)) throw new XmlPullParserException("Ambiguous ID");
            result = candidate;
        }
        if (!resources) throw new XmlPullParserException("Empty public.xml");
        return result;
    }

    static List<String> candidates(String text, String name, String numeric) {
        Pattern symbol = Pattern.compile("L[^;\\s]+/R\\$id;->" + Pattern.quote(name) + ":I(?=\\s|$)");
        Pattern number = numeric == null ? null : Pattern.compile("(?i)(?<![A-Za-z0-9_])" + Pattern.quote(numeric) + "(?![A-Za-z0-9_])");
        String[] lines = text.split("\\r\\n|\\r|\\n", -1);
        List<String> hits = new ArrayList<>();
        for (int i = 0; i < lines.length && hits.size() < 50; i++) {
            String code = stripNonCode(lines[i]);
            if (symbol.matcher(code).find() || (number != null && number.matcher(code).find())) {
                String original = lines[i].trim();
                hits.add((i + 1) + "  " + original.substring(0, Math.min(240, original.length())));
            }
        }
        return hits;
    }

    private static String stripNonCode(String line) {
        StringBuilder out = new StringBuilder(line.length());
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted && c == '\\' && i + 1 < line.length()) { out.append("  "); i++; continue; }
            if (c == '"') { quoted = !quoted; out.append(' '); }
            else if (!quoted && c == '#') break;
            else out.append(quoted ? ' ' : c);
        }
        return out.toString();
    }
}
