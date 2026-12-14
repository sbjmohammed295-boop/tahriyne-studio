package io.github.abdurazaaqmohammed.agent;

import io.github.rosemoe.sora.widget.CodeEditor;

/** A bounded snapshot. Never holds an Activity, editor, document, or log buffer. */
public record AssistantContext(String file, String owner, String method, int line, int first, int last, String screen, String excerpt, String sourceIdentity) {
    public AssistantContext(String file, String owner, String method, int line, int first, int last) {
        this(file, owner, method, line, first, last, null, null, null);
    }
    public AssistantContext(String file, String owner, String method, int line, int first, int last, String screen, String excerpt) {
        this(file, owner, method, line, first, last, screen, excerpt, null);
    }
    public AssistantContext withSource(String key) { return new AssistantContext(file, owner, method, line, first, last, screen, excerpt, key); }
    public static String canonicalPath(String path) {
        if (path == null || path.isBlank()) return null;
        var file = new java.io.File(path);
        try { return file.getCanonicalPath(); }
        catch (java.io.IOException e) { return file.getAbsolutePath(); }
    }
    public static String documentIdentity(android.net.Uri uri) {
        if (uri == null) return null;
        if ("file".equals(uri.getScheme())) return canonicalPath(uri.getPath());
        try {
            return "content://" + uri.getAuthority() + "/document/" + android.net.Uri.encode(android.provider.DocumentsContract.getDocumentId(uri));
        } catch (IllegalArgumentException e) { return uri.normalizeScheme().toString(); }
    }
    public AssistantContext withScreen(String name) { return new AssistantContext(file, owner, method, line, first, last, limit(name), excerpt, sourceIdentity); }
    public interface Source { AssistantContext assistantContext(); }
    public interface Navigation extends Source {
        CodeEditor assistantOpenEditor(String sourceIdentity);
        default Boolean assistantDarkSurface() {
            AssistantContext context = assistantContext();
            CodeEditor editor = context == null ? null : assistantOpenEditor(context.sourceIdentity());
            if (editor == null) return null;
            int background = editor.getColorScheme().getColor(io.github.rosemoe.sora.widget.schemes.EditorColorScheme.WHOLE_BACKGROUND);
            return android.graphics.Color.alpha(background) == 255 ? dark(background) : null;
        }
        default boolean jumpToSourceLine(String sourceIdentity, int oneBasedLine) {
            CodeEditor editor = assistantOpenEditor(sourceIdentity);
            if (editor == null || oneBasedLine < 1 || oneBasedLine > editor.getText().getLineCount()) return false;
            editor.setSelection(oneBasedLine - 1, 0);
            editor.ensurePositionVisible(oneBasedLine - 1, 0);
            return true;
        }
    }

    static boolean dark(int background) {
        return androidx.core.graphics.ColorUtils.calculateLuminance(background | 0xFF000000) < .35;
    }
    public static AssistantContext captureText(String file, CharSequence text, int selectionStart, int selectionEnd) {
        if (selectionStart < 0 || selectionEnd < 0) selectionStart = selectionEnd = 0;
        int a = Math.max(0, Math.min(text.length(), Math.min(selectionStart, selectionEnd)));
        int b = Math.max(a, Math.min(text.length(), Math.max(selectionStart, selectionEnd)));
        int line = 1, from = 0;
        for (int i = 0; i < a; i++) if (text.charAt(i) == '\n') { line++; from = i + 1; }
        int last = line;
        for (int i = a; i < b - 1; i++) if (text.charAt(i) == '\n') last++;
        int end = b;
        if (a == b) {
            end = from;
            while (end < text.length() && text.charAt(end) != '\n' && end - from < 1800) end++;
        }
        else from = a;
        return new AssistantContext(file, null, null, line, a == b ? 0 : line, a == b ? 0 : last, null,
                text.subSequence(from, Math.min(end, from + 1800)).toString());
    }
    public static AssistantContext capture(String file, String owner, String method,
                                           CodeEditor editor, boolean smali) {
        if (editor == null) return file == null && owner == null && method == null ? null
                : new AssistantContext(file, owner, method, 0, 0, 0);
        var cursor = editor.getCursor();
        var text = editor.getText();
        int left = cursor.getLeftLine(), right = cursor.getRightLine();
        int line = left; // For a selection use the first selected line; the range is shown separately.
        if (smali) method = findSmaliMethod(line, text::getLineString);
        int first = cursor.isSelected() ? left + 1 : 0;
        int last = cursor.isSelected() ? Math.max(left, right - (cursor.getRightColumn() == 0 ? 1 : 0)) + 1 : 0;
        StringBuilder excerpt = new StringBuilder();
        for (int row = left; row <= (cursor.isSelected() ? right : left) && excerpt.length() < 1800; row++) {
            int from = cursor.isSelected() && row == left ? cursor.getLeftColumn() : 0;
            int to = cursor.isSelected() && row == right ? cursor.getRightColumn() : text.getColumnCount(row);
            int take = Math.min(Math.max(0, to - from), 1800 - excerpt.length());
            if (take > 0) excerpt.append(text.subContent(row, from, row, from + take));
            if (row < right && excerpt.length() < 1800) excerpt.append('\n');
        }
        return new AssistantContext(limit(file), limit(owner), limit(method), line + 1, first, last, null,
                excerpt.length() == 0 ? null : excerpt.toString());
    }

    // Walk at most 2048 lines and stop at a method boundary. Never guess across a boundary.
    static String findSmaliMethod(int line, java.util.function.IntFunction<String> readLine) {
        for (int i = line; i >= Math.max(0, line - 2048); i--) {
            String text = readLine.apply(i).trim();
            if (text.matches("^\\.end\\s+method(?:\\s.*)?$")) return null;
            if (text.matches("^\\.method\\s+.*")) {
                int comment = text.indexOf('#');
                String decl = (comment < 0 ? text : text.substring(0, comment)).trim();
                String[] tokens = decl.split("\\s+");
                String sig = tokens[tokens.length - 1];
                return sig.contains("(") && sig.contains(")") ? limit(sig) : null;
            }
        }
        return null;
    }

    private static String limit(String value) {
        return value == null ? null : value.substring(0, Math.min(value.length(), 384));
    }
}
