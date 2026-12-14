package io.github.abdurazaaqmohammed.studio;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Resolves only explicit local sibling XML files. No runtime resource selection. */
final class LayoutDiagram {
    private static final Pattern INCLUDE = Pattern.compile("@layout/([a-z0-9_]+)");
    record Document(String source, List<LayoutXml.Element> elements) { }
    record Row(LayoutXml.Element element, String filename, String source, int depth, String includedFile) { }

    static List<Row> expand(String filename, Document main, Map<String, Document> siblings) {
        List<Row> rows = new ArrayList<>();
        Set<String> trail = new HashSet<>();
        append(filename, main, siblings, trail, rows, 0, 0, LayoutXml.MAX_ELEMENTS);
        return rows;
    }

    private static void append(String filename, Document document, Map<String, Document> files,
                               Set<String> trail, List<Row> rows, int base, int hops, int limit) {
        trail.add(filename);
        int remaining = document.elements.size();
        for (LayoutXml.Element element : document.elements) {
            remaining--;
            if (rows.size() >= limit) break;
            String include = null;
            Document target = null;
            if (hops < 6 && base + element.depth() < 28 && element.include() != null) {
                var match = INCLUDE.matcher(element.include());
                if (match.matches()) {
                    String name = match.group(1) + ".xml";
                    Document candidate = files.get(name);
                    if (candidate != null && !trail.contains(name)
                            && candidate.elements.size() <= limit - rows.size() - remaining - 1) {
                        include = name;
                        target = candidate;
                    }
                }
            }
            rows.add(new Row(element, filename, document.source, base + element.depth(), include));
            if (target != null) append(include, target, files, trail, rows,
                    base + element.depth() + 1, hops + 1, limit - remaining);
        }
        trail.remove(filename);
    }
}
