package io.github.abdurazaaqmohammed.agent;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The index behind Smali Max: searching a decoded project, finding a definition, finding usages,
 * and cutting one method out of a class.
 *
 * <p>Plain Java over files, no Android types, so every rule here can be tested without a device.
 * The project layout the decompiler writes is {@code smali/classes/com/x/Y.smali} plus resource XML,
 * so a hit is always reported as the path and the line it was found on, and a definition is looked
 * up by the exact smali name rather than by guessing a path from a Java-style name.</p>
 */
public final class SmaliIndex {

    /** One search result: where it is, what line, and the text of that line. */
    public static final class Hit {
        public final File file;
        public final int line;
        public final String text;

        public Hit(File file, int line, String text) {
            this.file = file;
            this.line = line;
            this.text = text == null ? "" : text.trim();
        }

        public String where() {
            return file == null ? "" : file.getName();
        }
    }

    /** A method or field name found in a smali file, with the line it starts on. */
    public static final class Symbol {
        public final String name;
        public final String descriptor;
        public final int line;

        public Symbol(String name, String descriptor, int line) {
            this.name = name == null ? "" : name;
            this.descriptor = descriptor == null ? "" : descriptor;
            this.line = line;
        }
    }

    private final File root;

    public SmaliIndex(File projectDir) {
        this.root = projectDir;
    }

    public File root() {
        return root;
    }

    public boolean ready() {
        return root != null && root.isDirectory();
    }

    // ------------------------------------------------------------------ searching

    /**
     * Searches smali and resource files.
     *
     * @param query what to look for, matched case-insensitively as a substring
     * @param kind  class, method, string, resource or any
     */
    public List<Hit> search(String query, String kind, int limit) {
        List<Hit> hits = new ArrayList<>();
        if (!ready() || query == null || query.trim().isEmpty()) return hits;
        final String needle = query.trim();
        final String lower = needle.toLowerCase(Locale.ROOT);
        final String mode = kind == null ? "any" : kind.toLowerCase(Locale.ROOT);
        List<File> files = new ArrayList<>();
        walk(root, files, 20000);
        for (File file : files) {
            if (hits.size() >= limit) break;
            String name = file.getName().toLowerCase(Locale.ROOT);
            boolean smali = name.endsWith(".smali");
            boolean xml = name.endsWith(".xml");
            if (!smali && !xml) continue;
            if (!matchesKind(mode, name, needle)) continue;
            String text;
            try {
                text = read(file);
            } catch (Throwable ignored) {
                continue;
            }
            String[] lines = text.split("\n", -1);
            for (int i = 0; i < lines.length && hits.size() < limit; i++) {
                String line = lines[i];
                if (line.toLowerCase(Locale.ROOT).contains(lower)) {
                    if (!lineMatchesKind(mode, line, needle)) continue;
                    hits.add(new Hit(file, i + 1, line));
                }
            }
        }
        return hits;
    }

    private static boolean matchesKind(String mode, String fileName, String needle) {
        switch (mode) {
            case "class":
                return true;
            case "method":
                return true;
            case "string":
                return true;
            case "resource":
                return fileName.endsWith(".xml");
            default:
                return true;
        }
    }

    private static boolean lineMatchesKind(String mode, String line, String needle) {
        String l = line.trim();
        switch (mode) {
            case "class":
                return l.startsWith(".class") || l.contains("L" + needle) || l.contains(needle + ";");
            case "method":
                return l.startsWith(".method") || l.contains("->" + needle) || l.contains(needle + "(");
            case "string":
                return l.contains("\"") && l.contains(needle);
            case "resource":
                return l.contains(needle);
            default:
                return true;
        }
    }

    // ------------------------------------------------------------------ definitions

    /**
     * Finds the definition of a class or method.
     *
     * <p>{@code symbol} may be {@code Lcom/x/Y;}, {@code com.x.Y}, {@code Y}, or a method name with
     * or without a {@code ->} prefix. A class is found by its {@code .class} line; a method by its
     * {@code .method} line in the file that declares it.</p>
     */
    public Hit definition(String symbol) {
        if (!ready() || symbol == null || symbol.trim().isEmpty()) return null;
        String needle = symbol.trim();
        if (needle.startsWith("L")) needle = needle.substring(1);
        String method = null;
        int arrow = needle.indexOf("->");
        if (arrow >= 0) {
            method = needle.substring(arrow + 2);
            needle = needle.substring(0, arrow);
        }
        if (method != null) {
            int paren = method.indexOf('(');
            if (paren >= 0) method = method.substring(0, paren);
        }
        if (needle.endsWith(";")) needle = needle.substring(0, needle.length() - 1);
        needle = needle.replace('.', '/');
        String simple = needle.contains("/") ? needle.substring(needle.lastIndexOf('/') + 1) : needle;

        List<File> files = new ArrayList<>();
        walk(root, files, 20000);

        if (method != null) {
            // A method: the file that declares the class when the class is named, otherwise the
            // first file that declares a method with that name.
            for (File file : files) {
                if (!file.getName().endsWith(".smali")) continue;
                boolean sameClass = file.getName().equals(simple + ".smali")
                        || file.getPath().replace('\\', '/').endsWith("/" + needle + ".smali");
                if (!simple.isEmpty() && !sameClass) continue;
                int line = methodLine(file, method);
                if (line > 0) return new Hit(file, line, lineAt(file, line));
            }
            return null;
        }

        for (File file : files) {
            if (!file.getName().endsWith(".smali")) continue;
            if (file.getName().equals(simple + ".smali")
                    || file.getPath().replace('\\', '/').endsWith("/" + needle + ".smali")) {
                int line = classLine(file);
                if (line > 0) return new Hit(file, line, lineAt(file, line));
            }
        }
        for (File file : files) {
            if (!file.getName().endsWith(".smali")) continue;
            String text;
            try {
                text = read(file);
            } catch (Throwable ignored) {
                continue;
            }
            if (text.contains(".class") && text.contains("L" + needle + ";")) {
                int line = classLine(file);
                if (line > 0) return new Hit(file, line, lineAt(file, line));
            }
        }
        return null;
    }

    /** Every file and line that mentions the symbol, definitions included. */
    public List<Hit> usages(String symbol, int limit) {
        return search(symbol, "any", limit);
    }

    // ------------------------------------------------------------------ methods in one file

    /** The methods declared in one smali file, in order. */
    public List<Symbol> methods(File file) {
        List<Symbol> out = new ArrayList<>();
        if (file == null || !file.isFile()) return out;
        String text;
        try {
            text = read(file);
        } catch (Throwable ignored) {
            return out;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (!line.startsWith(".method")) continue;
            String sig = line.substring(".method".length()).trim();
            int paren = sig.indexOf('(');
            int space = sig.lastIndexOf(' ', paren < 0 ? sig.length() - 1 : paren);
            String name = space >= 0 && paren > space ? sig.substring(space + 1, paren) : sig;
            String desc = paren >= 0 ? sig.substring(paren) : "";
            out.add(new Symbol(name, desc, i + 1));
        }
        return out;
    }

    /** One method, whole, from its .method line to its .end method line. */
    public String methodBody(File file, int startLine) {
        if (file == null || !file.isFile() || startLine < 1) return "";
        String text;
        try {
            text = read(file);
        } catch (Throwable ignored) {
            return "";
        }
        String[] lines = text.split("\n", -1);
        if (startLine > lines.length) return "";
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (int i = startLine - 1; i < lines.length; i++) {
            String line = lines[i];
            sb.append(line).append('\n');
            String trimmed = line.trim();
            if (trimmed.startsWith(".method")) depth++;
            if (trimmed.startsWith(".end method")) {
                depth--;
                if (depth <= 0) break;
            }
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ file helpers

    public static String read(File file) throws java.io.IOException {
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        return new String(bytes, "UTF-8");
    }

    public static String lineAt(File file, int line) {
        try {
            String[] lines = read(file).split("\n", -1);
            if (line >= 1 && line <= lines.length) return lines[line - 1].trim();
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static int classLine(File file) {
        return firstLineStarting(file, ".class");
    }

    private static int methodLine(File file, String method) {
        try {
            String[] lines = read(file).split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (!line.startsWith(".method")) continue;
                if (line.contains(" " + method + "(") || line.endsWith(" " + method)) return i + 1;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static int firstLineStarting(File file, String prefix) {
        try {
            String[] lines = read(file).split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].trim().startsWith(prefix)) return i + 1;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    static void walk(File dir, List<File> out, int cap) {
        if (dir == null || out.size() >= cap) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (out.size() >= cap) return;
            if (child.isDirectory()) {
                String name = child.getName();
                if (name.startsWith(".")) continue;
                walk(child, out, cap);
            } else {
                out.add(child);
            }
        }
    }

    /** The class names a smali file references, so the screen can offer them as jumps. */
    public List<String> classReferences(File file, int limit) {
        Set<String> out = new LinkedHashSet<>();
        if (file == null || !file.isFile()) return new ArrayList<>(out);
        String text;
        try {
            text = read(file);
        } catch (Throwable ignored) {
            return new ArrayList<>(out);
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("L[a-zA-Z0-9_$/]+;").matcher(text);
        while (m.find() && out.size() < limit) out.add(m.group());
        return new ArrayList<>(out);
    }

    /** The method names a smali file invokes, so the screen can offer them as jumps. */
    public List<String> methodReferences(File file, int limit) {
        Set<String> out = new LinkedHashSet<>();
        if (file == null || !file.isFile()) return new ArrayList<>(out);
        String text;
        try {
            text = read(file);
        } catch (Throwable ignored) {
            return new ArrayList<>(out);
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("->([a-zA-Z0-9_$<>]+)\\(").matcher(text);
        while (m.find() && out.size() < limit) out.add(m.group(1));
        return new ArrayList<>(out);
    }
}
