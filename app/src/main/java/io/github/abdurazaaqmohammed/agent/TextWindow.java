package io.github.abdurazaaqmohammed.agent;

/**
 * Splitting text into explicit, numbered windows so a reader can always ask for the next part.
 *
 * The rule this exists to enforce: never hand out a silent slice. Every window says which lines it
 * holds, how many lines the whole thing has, and the exact argument that fetches the rest.
 */
public final class TextWindow {

    /** Lines in one window when the caller does not ask for a size. */
    public static final int DEFAULT_MAX_LINES = 400;
    /** Characters in one window, so a single very long line cannot flood the turn. */
    public static final int DEFAULT_MAX_CHARS = 24000;

    public static final class Part {
        public final String text;
        public final int firstLine;
        public final int lastLine;
        public final int totalLines;
        public final boolean hasMore;

        Part(String text, int firstLine, int lastLine, int totalLines, boolean hasMore) {
            this.text = text;
            this.firstLine = firstLine;
            this.lastLine = lastLine;
            this.totalLines = totalLines;
            this.hasMore = hasMore;
        }

        /** The next start_line to ask for, or -1 when the window already holds the end. */
        public int nextStartLine() {
            return hasMore ? lastLine + 1 : -1;
        }
    }

    private TextWindow() {
    }

    /** Lines in the text, counting a trailing newline as not starting another line. */
    public static int lineCount(String text) {
        if (text == null || text.isEmpty()) return 0;
        int lines = 1;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
        if (text.charAt(text.length() - 1) == '\n') lines--;
        return Math.max(1, lines);
    }

    /**
     * One window of the text. {@code startLine} is 1-based; a value past the end returns an empty
     * window that says so rather than throwing.
     */
    public static Part of(String text, int startLine, int maxLines, int maxChars) {
        String body = text == null ? "" : text;
        String[] lines = body.split("\n", -1);
        int total = lineCount(body);
        int first = Math.max(1, startLine);
        int limitLines = maxLines > 0 ? maxLines : DEFAULT_MAX_LINES;
        int limitChars = maxChars > 0 ? maxChars : DEFAULT_MAX_CHARS;
        if (first > total) {
            return new Part("", first, total, total, false);
        }
        StringBuilder out = new StringBuilder();
        int line = first;
        while (line <= total && line - first < limitLines) {
            String next = lines[line - 1];
            if (out.length() > 0 && out.length() + next.length() + 1 > limitChars) break;
            if (out.length() > 0) out.append('\n');
            out.append(next);
            line++;
        }
        int last = Math.max(first, line - 1);
        return new Part(out.toString(), first, last, total, last < total);
    }

    /** The window with the header and footer that make it complete in itself. */
    public static String render(Part part, String source) {
        String where = source == null || source.isBlank() ? "open file" : source;
        StringBuilder sb = new StringBuilder();
        sb.append("[").append(where).append(" - lines ").append(part.firstLine).append('-').append(part.lastLine)
                .append(" of ").append(part.totalLines).append(']');
        if (part.hasMore) {
            sb.append(" [more lines follow: call mp_open_file_read with start_line=")
                    .append(part.nextStartLine()).append("]");
        } else {
            sb.append(" [end of file]");
        }
        sb.append('\n').append(part.text);
        return sb.toString();
    }
}
