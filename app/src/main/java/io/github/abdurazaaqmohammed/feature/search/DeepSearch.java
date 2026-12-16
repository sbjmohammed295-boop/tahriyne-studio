package io.github.abdurazaaqmohammed.feature.search;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Ranked search over a project on disk and over text that only exists in memory.
 *
 * <p>One engine for the project browser, the assistant and the open editor, so a query means the
 * same thing everywhere: file names, class and method names (Java, Kotlin and Smali), and line
 * content, ranked with the strongest signal first and reported with the line to jump to.
 *
 * <p>Everything here is single pass and bounded: a cancelled search stops at the next line, files
 * over {@link #MAX_FILE_BYTES} and binary files are skipped unread, and a file contributes at most
 * {@link #MAX_HITS_PER_FILE} rows so one big source file cannot flood the list. That is what keeps
 * it responsive on a slow phone.
 */
public final class DeepSearch {

    /** A search result: where it is, what matched, and how strongly. */
    public static final class Hit {
        public final String path;
        public final String display;
        public final int line;
        public final int column;
        public final Kind kind;
        public final String context;
        public final int score;

        Hit(String path, String display, int line, int column, Kind kind, String context, int score) {
            this.path = path;
            this.display = display;
            this.line = line;
            this.column = column;
            this.kind = kind;
            this.context = context;
            this.score = score;
        }
    }

    /** Why a hit is in the list; the strongest reasons score highest. */
    public enum Kind {
        FILE_NAME, CLASS, METHOD, CONTENT
    }

    public static final long MAX_FILE_BYTES = 4L * 1024 * 1024;
    public static final int MAX_HITS_PER_FILE = 4;
    private static final int MAX_SCANNED_LINE = 20000;
    private static final int BINARY_SNIFF_BYTES = 8192;

    private static final Set<String> SKIP_DIRS = new HashSet<>(java.util.Arrays.asList(
            ".git", ".gradle", ".idea", "build", "node_modules", "__pycache__", ".cxx", "intermediates"));

    private static final Set<String> BINARY_EXT = new HashSet<>(java.util.Arrays.asList(
            ".apk", ".apks", ".jar", ".aar", ".dex", ".odex", ".vdex", ".art", ".so", ".zip", ".7z", ".rar",
            ".gz", ".tar", ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".ico", ".mp3", ".mp4", ".m4a",
            ".wav", ".ogg", ".ttf", ".otf", ".woff", ".woff2", ".pdf", ".class", ".bin", ".arsc", ".webp"));

    private static final Pattern SMALI_DECL = Pattern.compile("^\\s*\\.(class|super|implements|field|method)\\b");
    private static final Pattern JAVA_TYPE = Pattern.compile(
            "\\b(class|interface|enum|record|object)\\s+[A-Za-z_$][\\w$]*");
    private static final Pattern JAVA_METHOD = Pattern.compile(
            "^\\s*(@\\w+\\s+)*((public|private|protected|static|final|abstract|synchronized|native|default|strictfp|internal|override|open|suspend|inline|operator|external)\\s+)*"
                    + "[\\w$<>\\[\\],.?\\s]+\\s+[A-Za-z_$][\\w$]*\\s*\\(");
    private static final Pattern SMALI_METHOD = Pattern.compile("^\\s*\\.method\\b");
    private static final Pattern SMALI_FIELD = Pattern.compile("^\\s*\\.field\\b");

    private DeepSearch() {
    }

    /** Case-insensitive ranked search under {@code root}. Empty query returns nothing. */
    public static List<Hit> searchProject(File root, String query, int limit, AtomicBoolean cancelled) {
        String needle = normalize(query);
        if (needle.isEmpty() || root == null) return new ArrayList<>();
        List<Hit> hits = new ArrayList<>();
        ArrayDeque<File> queue = new ArrayDeque<>();
        queue.add(root);
        int scanned = 0;
        while (!queue.isEmpty() && hits.size() < limit) {
            if (cancelled != null && cancelled.get()) break;
            File dir = queue.poll();
            File[] children = dir.listFiles();
            if (children == null) continue;
            for (File child : children) {
                if (cancelled != null && cancelled.get()) break;
                if (hits.size() >= limit) break;
                if (child.isDirectory()) {
                    if (!SKIP_DIRS.contains(child.getName())) queue.add(child);
                    continue;
                }
                scanned++;
                hits.addAll(scanFile(root, child, needle, limit - hits.size(), cancelled));
            }
        }
        sort(hits);
        return hits.size() > limit ? new ArrayList<>(hits.subList(0, limit)) : hits;
    }

    /** Same ranking over text held in memory: the open editor buffer, a Smali class with no path. */
    public static List<Hit> searchBuffer(String name, CharSequence text, String query, int limit) {
        String needle = normalize(query);
        List<Hit> hits = new ArrayList<>();
        if (needle.isEmpty() || text == null) return hits;
        String display = name == null || name.isEmpty() ? "(open file)" : name;
        String lowerName = display.toLowerCase(Locale.US);
        if (lowerName.contains(needle)) {
            hits.add(new Hit("", display, 0, 0, Kind.FILE_NAME, display,
                    lowerName.equals(needle) ? 200 : 150));
        }
        int lineNo = 0;
        int from = 0;
        int perFile = 0;
        int length = text.length();
        while (from <= length && perFile < MAX_HITS_PER_FILE && hits.size() < limit) {
            int to = indexOfNewline(text, from);
            String line = text.subSequence(from, to).toString();
            lineNo++;
            int column = normalize(line).indexOf(needle);
            if (column >= 0) {
                Kind kind = classify(line);
                hits.add(new Hit("", display, lineNo, column + 1, kind, line.trim(), scoreFor(kind, column)));
                perFile++;
            }
            if (to >= length) break;
            from = to + 1;
        }
        sort(hits);
        return hits;
    }

    private static List<Hit> scanFile(File root, File file, String needle, int room,
                                      AtomicBoolean cancelled) {
        List<Hit> hits = new ArrayList<>();
        if (room <= 0) return hits;
        String display = relative(root, file);
        String lowerName = display.toLowerCase(Locale.US);
        int nameScore = lowerName.equals(needle) ? 200
                : (lowerName.contains(needle) ? 150 : 0);
        if (nameScore > 0) {
            hits.add(new Hit(file.getPath(), display, 0, 0, Kind.FILE_NAME, display, nameScore));
        }
        if (!isTextFile(file)) return hits;
        if (file.length() > MAX_FILE_BYTES) return hits;
        int perFile = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 8192)) {
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                if (cancelled != null && cancelled.get()) break;
                lineNo++;
                if (perFile >= MAX_HITS_PER_FILE || hits.size() >= room) break;
                if (lineNo > MAX_SCANNED_LINE && perFile == 0) break;
                int column = normalize(line).indexOf(needle);
                if (column < 0) continue;
                Kind kind = classify(line);
                hits.add(new Hit(file.getPath(), display, lineNo, column + 1, kind, line.trim(),
                        scoreFor(kind, column)));
                perFile++;
            }
        } catch (Exception ignored) {
            // Unreadable or not really text: the name hit, if any, still stands.
        }
        return hits;
    }

    /** A declaration line that matches is a stronger hit than a line that merely mentions the word. */
    private static Kind classify(String line) {
        if (SMALI_DECL.matcher(line).find()) {
            if (SMALI_METHOD.matcher(line).find()) return Kind.METHOD;
            if (SMALI_FIELD.matcher(line).find()) return Kind.CONTENT;
            return Kind.CLASS;
        }
        if (JAVA_TYPE.matcher(line).find()) return Kind.CLASS;
        if (JAVA_METHOD.matcher(line).find()) return Kind.METHOD;
        return Kind.CONTENT;
    }

    private static int scoreFor(Kind kind, int column) {
        int base;
        switch (kind) {
            case CLASS: base = 95; break;
            case METHOD: base = 90; break;
            case FILE_NAME: base = 150; break;
            default: base = 40; break;
        }
        // A match at the start of the line is usually the declaration itself.
        if (column <= 8) base += 5;
        return base;
    }

    private static void sort(List<Hit> hits) {
        Collections.sort(hits, (a, b) -> {
            if (a.score != b.score) return Integer.compare(b.score, a.score);
            int byPath = a.display.compareToIgnoreCase(b.display);
            if (byPath != 0) return byPath;
            return Integer.compare(a.line, b.line);
        });
    }

    public static boolean isTextFile(File file) {
        String name = file.getName().toLowerCase(Locale.US);
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && BINARY_EXT.contains(name.substring(dot))) return false;
        if (file.length() == 0) return true;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] head = new byte[(int) Math.min(BINARY_SNIFF_BYTES, Math.max(1, file.length()))];
            int n = in.read(head);
            for (int i = 0; i < n; i++) {
                if (head[i] == 0) return false;
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String relative(File root, File file) {
        String base = root == null ? "" : root.getPath();
        String path = file.getPath();
        if (!base.isEmpty() && path.startsWith(base)) {
            path = path.substring(base.length());
            while (path.startsWith(File.separator)) path = path.substring(1);
        }
        return path;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.US);
    }

    private static int indexOfNewline(CharSequence text, int from) {
        for (int i = from; i < text.length(); i++) {
            if (text.charAt(i) == '\n') return i;
        }
        return text.length();
    }

    /** Human label for a hit's kind, for the rows the UI builds. */
    public static String label(Kind kind) {
        switch (kind) {
            case FILE_NAME: return "name";
            case CLASS: return "class";
            case METHOD: return "method";
            default: return "text";
        }
    }
}
