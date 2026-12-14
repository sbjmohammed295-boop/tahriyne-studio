package io.github.abdurazaaqmohammed.agent;

import io.github.rosemoe.sora.widget.CodeEditor;
import java.util.ArrayList;
import java.util.List;

/** Literal, single-buffer changes. A preview binds to the same buffer and exact before text. */
final class AssistantEditReview {
    private AssistantEditReview() { }
    static final int MAX_MATCHES = 30;
    record Hit(int line, int column, String before) { }
    record Preview(CodeEditor editor, Object buffer, String identity, Hit hit, String query, String after) { }

    static List<Hit> find(CodeEditor editor, String query) {
        if (editor == null || !singleLine(query, 160) || query.isBlank()) return List.of();
        var text = editor.getText();
        List<Hit> matches = new ArrayList<>();
        for (int line = 0; line < Math.min(12000, text.getLineCount()) && matches.size() < MAX_MATCHES; line++) {
            if (text.getColumnCount(line) > 2400) continue;
            String source = text.getLineString(line);
            for (int at = source.indexOf(query); at >= 0 && matches.size() < MAX_MATCHES; at = source.indexOf(query, at + query.length())) {
                matches.add(new Hit(line + 1, at, source));
            }
        }
        return List.copyOf(matches);
    }

    static Preview render(CodeEditor editor, String identity, Hit hit, String query, String replacement) {
        if (editor == null || identity == null || !editor.isEditable() || hit == null || !singleLine(query, 160)
                || query.isBlank() || !singleLine(replacement, 400) || replacement.equals(query)
                || !hit.before().startsWith(query, hit.column())) return null;
        var text = editor.getText();
        if (hit.line() < 1 || hit.line() > text.getLineCount() || !hit.before().equals(text.getLineString(hit.line() - 1))) return null;
        String after = hit.before().substring(0, hit.column()) + replacement + hit.before().substring(hit.column() + query.length());
        return new Preview(editor, text, identity, hit, query, after);
    }

    static boolean apply(AssistantContext.Navigation source, Preview proposal) {
        if (proposal == null) return false;
        CodeEditor current = source.assistantOpenEditor(proposal.identity());
        if (current != proposal.editor() || !current.isEditable() || current.getText() != proposal.buffer()) return false;
        var text = current.getText();
        int line = proposal.hit().line() - 1;
        if (line < 0 || line >= text.getLineCount() || !proposal.hit().before().equals(text.getLineString(line))) return false;
        text.beginBatchEdit();
        try { text.replace(line, 0, line, text.getColumnCount(line), proposal.after()); }
        finally { text.endBatchEdit(); }
        current.setSelection(line, proposal.hit().column());
        current.ensurePositionVisible(line, proposal.hit().column());
        return true;
    }

    private static boolean singleLine(String text, int limit) {
        if (text == null || text.length() > limit) return false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isISOControl(ch) || Character.getType(ch) == Character.FORMAT) return false;
        }
        return true;
    }
}
