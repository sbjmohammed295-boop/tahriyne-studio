package io.github.abdurazaaqmohammed.studio;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/** Read-only layout structure. Does not inflate classes or resolve resources. */
final class LayoutXml {
    static final int MAX_BYTES = 160_000;
    static final int MAX_ELEMENTS = 400;
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    record Element(String name, String id, int depth, int startLine, int endLine, boolean placeholder, boolean horizontal, String include) { }

    static List<Element> parse(String source) throws IOException, XmlPullParserException {
        if (source.length() > MAX_BYTES) throw new IOException("Size limit");
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        parser.setInput(new StringReader(source));
        List<Element> rows = new ArrayList<>();
        List<Tag> tags = openingTags(source);
        String root = null;
        for (int event; (event = parser.nextToken()) != XmlPullParser.END_DOCUMENT;) {
            if (event == XmlPullParser.DOCDECL) throw new XmlPullParserException("DOCTYPE not supported");
            if (event != XmlPullParser.START_TAG) continue;
            if (rows.size() == MAX_ELEMENTS || parser.getDepth() > 40) throw new IOException("Structure limit");
            if (parser.getDepth() == 1) {
                if (root != null) throw new XmlPullParserException("Multiple roots");
                root = parser.getName();
                if ("resources".equals(root) || "manifest".equals(root) || "menu".equals(root)) {
                    throw new XmlPullParserException("Not a layout");
                }
            }
            String prefix = parser.getPrefix();
            String name = prefix == null || prefix.isEmpty() ? parser.getName() : prefix + ":" + parser.getName();
            if (rows.size() >= tags.size() || !tags.get(rows.size()).name().equals(name)) {
                throw new XmlPullParserException("Could not verify source location");
            }
            Tag tag = tags.get(rows.size());
            boolean placeholder = name.contains(".") || name.contains(":") || switch (name) {
                case "layout", "data", "include", "merge", "fragment", "ViewStub", "view", "WebView",
                        "SurfaceView", "TextureView", "ListView", "GridView", "ExpandableListView", "Spinner" -> true;
                default -> false;
            };
            rows.add(new Element(name, parser.getAttributeValue(ANDROID, "id"),
                    parser.getDepth() - 1, tag.line(), parser.getLineNumber(), placeholder, "LinearLayout".equals(name)
                            && "horizontal".equals(parser.getAttributeValue(ANDROID, "orientation")),
                    "include".equals(name) ? parser.getAttributeValue(null, "layout") : null));
        }
        if (rows.isEmpty() || rows.size() != tags.size()) throw new XmlPullParserException("Empty layout");
        return List.copyOf(rows);
    }
    private record Tag(String name, int line) { }

    // XmlPullParser reports the end of an opening tag. Track its beginning in
    // the original source, then verify the result against every parsed name.
    private static List<Tag> openingTags(String text) throws XmlPullParserException {
        List<Tag> tags = new ArrayList<>();
        int next = 0, line = 1;
        for (int start; (start = text.indexOf('<', next)) >= 0;) {
            for (int j = next; j < start; j++) if (isNewline(text, j)) line++;
            String ending = text.startsWith("<!--", start) ? "-->"
                    : text.startsWith("<![CDATA[", start) ? "]]>"
                    : text.startsWith("<?", start) ? "?>" : null;
            int end;
            if (ending != null) {
                end = text.indexOf(ending, start + 1);
                if (end < 0) throw new XmlPullParserException("Unclosed XML markup");
                end += ending.length();
            } else {
                if (text.startsWith("<!", start)) throw new XmlPullParserException("DOCTYPE not supported");
                int nameEnd = start + 1;
                while (nameEnd < text.length() && !Character.isWhitespace(text.charAt(nameEnd))
                        && text.charAt(nameEnd) != '/' && text.charAt(nameEnd) != '>') nameEnd++;
                if (!text.startsWith("</", start)) {
                    if (tags.size() == MAX_ELEMENTS) throw new XmlPullParserException("Element limit");
                    tags.add(new Tag(text.substring(start + 1, nameEnd), line));
                }
                char quote = 0;
                int j = start + 1;
                for (; j < text.length(); j++) {
                    char c = text.charAt(j);
                    if (quote != 0) {
                        if (c == quote) quote = 0;
                    } else if (c == 34 || c == 39) quote = c;
                    else if (c == '>') break;
                }
                if (j == text.length()) throw new XmlPullParserException("Unclosed XML tag");
                end = j + 1;
            }
            for (int j = start; j < end; j++) if (isNewline(text, j)) line++;
            next = end;
        }
        return tags;
    }

    private static boolean isNewline(String s, int i) {
        return s.charAt(i) == '\r' || (s.charAt(i) == '\n' && (i == 0 || s.charAt(i - 1) != '\r'));
    }
}
