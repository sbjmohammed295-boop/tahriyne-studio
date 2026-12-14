package modder.hub.dexeditor.GraphDot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An exact control-flow chart for one smali method, plus a written explanation
 * of it that needs no AI.
 *
 * <p>The old chart joined instructions in file order and drew every jump as a
 * side edge, so a method with a loop or a switch came out as a chain with
 * loose arrows. This one builds real basic blocks: a block starts at the first
 * instruction, at every jump target, at every switch case and catch handler,
 * and after every instruction that ends a path (branch, goto, return, throw,
 * switch). Edges are the paths the program can actually take, each one named
 * with the condition that selects it.
 *
 * <p>Everything here is read from the method's own smali: labels, switch
 * payloads, catch directives and .line numbers. No network, no model.
 */
public final class SmaliFlowChart {

    /** Which language the explanation is written in. */
    public enum Lang { AR, EN }

    /** One smali instruction, with where it came from. */
    private static final class Ins {
        final int index;
        final int line;
        int javaLine = -1;
        final String op;
        final String operands;
        final String text;

        Ins(int index, int line, String op, String operands, String text) {
            this.index = index;
            this.line = line;
            this.op = op;
            this.operands = operands;
            this.text = text;
        }
    }

    /** Why one block can reach another. */
    private enum Kind { FALL, TRUE, FALSE, GOTO, CASE, DEFAULT, CATCH }

    private static final class Edge {
        final int from;
        final int to;
        final Kind kind;
        final String label;

        Edge(int from, int to, Kind kind, String label) {
            this.from = from;
            this.to = to;
            this.kind = kind;
            this.label = label;
        }
    }

    /** A run of instructions with one entry and one exit path. */
    private static final class Block {
        final int id;
        final int firstIns;
        int lastIns;
        final List<Ins> ins = new ArrayList<>();

        Block(int id, int firstIns) {
            this.id = id;
            this.firstIns = firstIns;
            this.lastIns = firstIns;
        }

        int firstLine() {
            return ins.isEmpty() ? 0 : ins.get(0).line;
        }

        int lastLine() {
            return ins.isEmpty() ? 0 : ins.get(ins.size() - 1).line;
        }

        int firstJavaLine() {
            for (Ins i : ins) if (i.javaLine > 0) return i.javaLine;
            return -1;
        }

        int lastJavaLine() {
            for (int k = ins.size() - 1; k >= 0; k--) if (ins.get(k).javaLine > 0) return ins.get(k).javaLine;
            return -1;
        }
    }

    /** A catch directive: which blocks it covers and where it goes. */
    private static final class Catch {
        final String type;
        final int startIns;
        final int endIns;
        final int handlerIns;

        Catch(String type, int startIns, int endIns, int handlerIns) {
            this.type = type;
            this.startIns = startIns;
            this.endIns = endIns;
            this.handlerIns = handlerIns;
        }
    }

    /** Detail budget for the written explanation; a very large method keeps its
     *  full chart and a per-block summary so a low-RAM phone never has to lay
     *  out tens of thousands of text nodes. */
    private static final int MAX_DETAILED_INSTRUCTIONS = 600;

    /** Above this many blocks the impact sections are left out of the page so a
     *  very large method stays responsive; the chart still shows every block. */
    private static final int MAX_IMPACT_BLOCKS = 60;

    /** Bidi isolates: keep a smali run LTR and an Arabic run RTL inside one label. */
    private static final char LRI = '\u2066';
    private static final char PDI = '\u2069';

    private final String signature;
    private final String className;
    private String source = "";
    private final String registers;
    private final int methodLine;
    private final int lastLine;
    private int methodEndLine;
    private final List<Ins> instructions = new ArrayList<>();
    private final List<Block> blocks = new ArrayList<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<Catch> catches = new ArrayList<>();
    private final Map<Integer, Integer> blockOfInstruction = new HashMap<>();
    private int loopCount;

    private SmaliFlowChart(String signature, String className, String registers,
                           int methodLine, int lastLine) {
        this.signature = signature;
        this.className = className;
        this.registers = registers;
        this.methodLine = methodLine;
        this.lastLine = lastLine;
    }

    // ---------------------------------------------------------------- parsing

    /** Builds the chart for one method. Returns null when the method is absent. */
    public static SmaliFlowChart forMethod(String smali, String methodName) {
        if (smali == null || methodName == null) return null;
        String[] lines = smali.split("\n", -1);
        int start = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (!t.startsWith(".method")) continue;
            int sp = t.lastIndexOf(' ');
            String name = sp < 0 ? t : t.substring(sp + 1);
            if (name.equals(methodName) || name.startsWith(methodName + "(")
                    || simpleName(name).equals(simpleName(methodName))) {
                start = i;
                break;
            }
        }
        if (start < 0) return null;
        int end = lines.length;
        for (int i = start + 1; i < lines.length; i++) {
            if (lines[i].trim().startsWith(".end method")) {
                end = i;
                break;
            }
        }

        String sig = lines[start].trim();
        String className = "";
        String registers = "";
        for (int i = 0; i < start; i++) {
            String t = lines[i].trim();
            if (t.startsWith(".class")) {
                int sp = t.lastIndexOf(' ');
                if (sp > 0) className = t.substring(sp + 1);
            }
        }
        for (int i = start + 1; i < end; i++) {
            String t = lines[i].trim();
            if (t.startsWith(".registers") || t.startsWith(".locals")) {
                registers = t;
                break;
            }
        }

        SmaliFlowChart chart = new SmaliFlowChart(sig, className, registers, start + 1, end + 1);
        chart.source = smali;
        chart.methodEndLine = end + 1;
        chart.parse(lines, start + 1, end);
        chart.buildBlocks();
        return chart;
    }

    private static String simpleName(String method) {
        int paren = method.indexOf('(');
        return paren < 0 ? method : method.substring(0, paren);
    }

    private void parse(String[] lines, int from, int to) {
        Map<String, Integer> labels = new LinkedHashMap<>();
        Map<String, List<String[]>> packedPayloads = new LinkedHashMap<>();
        Map<String, List<String[]>> sparsePayloads = new LinkedHashMap<>();
        List<String[]> rawCatches = new ArrayList<>();
        int pendingJavaLine = -1;
        int annotationDepth = 0;
        String lastSeenLabel = null;
        int i = from;
        while (i < to) {
            String raw = lines[i];
            String t = stripComment(raw).trim();
            int lineNo = i + 1;
            if (t.isEmpty()) {
                i++;
                continue;
            }
            if (annotationDepth > 0) {
                if (t.startsWith(".annotation")) annotationDepth++;
                else if (t.startsWith(".end annotation")) annotationDepth--;
                i++;
                continue;
            }
            if (t.startsWith(":")) {
                String label = t.split("\\s+")[0];
                labels.put(label, instructions.size());
                lastSeenLabel = label;
                i++;
                continue;
            }
            if (t.startsWith(".annotation") || t.startsWith(".subannotation")) {
                annotationDepth = 1;
                i++;
                continue;
            }
            if (t.startsWith(".line")) {
                String[] parts = t.split("\\s+");
                if (parts.length > 1) {
                    try {
                        pendingJavaLine = Integer.parseInt(parts[1]);
                    } catch (NumberFormatException ignored) {
                        pendingJavaLine = -1;
                    }
                }
                i++;
                continue;
            }
            if (t.startsWith(".packed-switch") || t.startsWith(".sparse-switch")) {
                boolean packed = t.startsWith(".packed-switch");
                String endDirective = packed ? ".end packed-switch" : ".end sparse-switch";
                // A packed payload lists bare labels in order from the base value;
                // a sparse payload lists "0x64 -> :label" pairs.
                long base = 0L;
                if (packed) {
                    String[] head = t.split("\\s+");
                    if (head.length > 1) {
                        try {
                            base = Long.decode(head[1]);
                        } catch (NumberFormatException ignored) {
                            base = 0L;
                        }
                    }
                }
                List<String[]> targets = new ArrayList<>();
                int caseIndex = 0;
                i++;
                while (i < to && !stripComment(lines[i]).trim().startsWith(endDirective)) {
                    String row = stripComment(lines[i]).trim();
                    if (!row.isEmpty()) {
                        if (packed) {
                            if (row.startsWith(":")) {
                                targets.add(new String[]{String.valueOf(base + caseIndex), row});
                                caseIndex++;
                            }
                        } else {
                            int arrow = row.indexOf("->");
                            if (arrow >= 0) {
                                String value = row.substring(0, arrow).trim();
                                String label = row.substring(arrow + 2).trim();
                                if (label.startsWith(":")) targets.add(new String[]{value, label});
                            }
                        }
                    }
                    i++;
                }
                i++; // skip .end
                // The payload's own label is the last label before its
                // .packed-switch / .sparse-switch line; the case labels inside
                // the payload must not be mistaken for it.
                String label = lastSeenLabel;
                if (label != null) {
                    if (packed) packedPayloads.put(label, targets);
                    else sparsePayloads.put(label, targets);
                }
                continue;
            }
            if (t.startsWith(".catch")) {
                rawCatches.add(new String[]{t, String.valueOf(instructions.size())});
                i++;
                continue;
            }
            if (t.startsWith(".array-data")) {
                while (i < to && !stripComment(lines[i]).trim().startsWith(".end array-data")) i++;
                i++;
                continue;
            }
            if (t.startsWith(".")) {
                i++;
                continue;
            }
            int sp = t.indexOf(' ');
            String op = sp < 0 ? t : t.substring(0, sp);
            String operands = sp < 0 ? "" : t.substring(sp + 1).trim();
            Ins ins = new Ins(instructions.size(), lineNo, op, operands, t);
            ins.javaLine = pendingJavaLine;
            instructions.add(ins);
            i++;
        }
        if (instructions.isEmpty()) return;

        // Labels point at the instruction that follows them; a label at the very
        // end points past the last instruction and is not a real target.
        resolveCatch(rawCatches, labels);
        buildEdges(labels, packedPayloads, sparsePayloads);
    }

    private void resolveCatch(List<String[]> rawCatches, Map<String, Integer> labels) {
        for (String[] raw : rawCatches) {
            String t = raw[0];
            int brace = t.indexOf('{');
            int close = t.indexOf('}', brace + 1);
            if (brace < 0 || close < 0) continue;
            String inside = t.substring(brace + 1, close);
            String[] range = inside.split("\\.\\.");
            if (range.length < 2) continue;
            Integer start = labels.get(range[0].trim());
            Integer endIns = labels.get(range[1].trim());
            String tail = t.substring(close + 1).trim();
            Integer handler = labels.get(tail);
            if (start == null || endIns == null || handler == null) continue;
            String type = t.startsWith(".catchall") ? null : t.substring(6, brace).trim();
            catches.add(new Catch(type, start, endIns, handler));
        }
    }

    private void buildEdges(Map<String, Integer> labels, Map<String, List<String[]>> packed,
                            Map<String, List<String[]>> sparse) {
        for (Ins ins : instructions) {
            String op = ins.op;
            if (op.startsWith("if-")) {
                String[] parts = ins.operands.split(",");
                String target = parts[parts.length - 1].trim();
                jump(ins, labels, target, Kind.TRUE);
            } else if (op.startsWith("goto")) {
                jump(ins, labels, ins.operands.trim(), Kind.GOTO);
            } else if (op.equals("packed-switch") || op.equals("sparse-switch")) {
                String[] parts = ins.operands.split(",");
                if (parts.length < 2) continue;
                String payloadLabel = parts[1].trim();
                List<String[]> targets = packed.get(payloadLabel);
                if (targets == null) targets = sparse.get(payloadLabel);
                if (targets == null) continue;
                List<String> seen = new ArrayList<>();
                for (String[] pair : targets) {
                    String value = pair[0];
                    String target = pair[1];
                    // Two case values can share one target; draw one edge per
                    // target and keep every value it answers to.
                    String key = target;
                    Integer at = labels.get(target);
                    if (at == null) continue;
                    if (seen.contains(key)) {
                        for (int i = 0; i < edges.size(); i++) {
                            Edge e = edges.get(i);
                            if (e.from == ins.index && e.to == at && e.kind == Kind.CASE) {
                                edges.set(i, new Edge(e.from, e.to, Kind.CASE, e.label + ", " + value));
                                break;
                            }
                        }
                        continue;
                    }
                    seen.add(key);
                    edges.add(new Edge(ins.index, at, Kind.CASE, value));
                }
                // The default path is the next instruction; buildBlocks adds it.
            }
        }
    }

    private void jump(Ins ins, Map<String, Integer> labels, String target, Kind kind) {
        Integer at = labels.get(target);
        if (at == null) return;
        edges.add(new Edge(ins.index, at, kind, target));
    }

    private void buildBlocks() {
        int n = instructions.size();
        if (n == 0) return;
        boolean[] leader = new boolean[n];
        leader[0] = true;
        for (Edge e : edges) {
            if (e.to >= 0 && e.to < n) leader[e.to] = true;
        }
        for (Catch c : catches) {
            if (c.handlerIns >= 0 && c.handlerIns < n) leader[c.handlerIns] = true;
        }
        for (int i = 0; i < n; i++) {
            Ins ins = instructions.get(i);
            boolean ends = endsPath(ins.op);
            if (ends && i + 1 < n) leader[i + 1] = true;
        }
        int id = 1;
        Block current = null;
        for (int i = 0; i < n; i++) {
            if (leader[i] || current == null) {
                current = new Block(id++, i);
                blocks.add(current);
            }
            current.ins.add(instructions.get(i));
            current.lastIns = i;
            blockOfInstruction.put(i, current.id);
        }

        // Fall-through and default edges, then catch edges, now that blocks exist.
        List<Edge> all = new ArrayList<>(edges);
        for (Block b : blocks) {
            Ins last = instructions.get(b.lastIns);
            boolean conditional = last.op.startsWith("if-");
            boolean multi = last.op.equals("packed-switch") || last.op.equals("sparse-switch");
            boolean terminal = endsPath(last.op);
            if ((conditional || multi || !terminal) && b.lastIns + 1 < n) {
                all.add(new Edge(b.lastIns, b.lastIns + 1, multi ? Kind.DEFAULT : Kind.FALL, ""));
            }
        }
        for (Catch c : catches) {
            Integer handlerBlock = blockOfInstruction.get(c.handlerIns);
            if (handlerBlock == null) continue;
            for (Block b : blocks) {
                boolean covered = b.lastIns >= c.startIns && b.firstIns < c.endIns;
                if (covered) {
                    all.add(new Edge(b.firstIns, c.handlerIns, Kind.CATCH, c.type == null ? "" : c.type));
                }
            }
        }
        edges.clear();
        edges.addAll(all);
        countLoops();
    }

    private void countLoops() {
        loopCount = 0;
        for (Edge e : edges) {
            if (e.kind == Kind.CATCH) continue;
            Integer from = blockOfInstruction.get(e.from);
            Integer to = blockOfInstruction.get(e.to);
            if (from != null && to != null && to <= from) loopCount++;
        }
    }

    private static boolean endsPath(String op) {
        return op.startsWith("return") || op.equals("throw")
                || op.startsWith("goto") || op.startsWith("if-")
                || op.equals("packed-switch") || op.equals("sparse-switch");
    }

    private static String stripComment(String line) {
        boolean inString = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && (i == 0 || line.charAt(i - 1) != '\\')) inString = !inString;
            if (c == '#' && !inString) return line.substring(0, i);
        }
        return line;
    }

    // ------------------------------------------------------------- statistics

    public String signature() {
        return signature;
    }

    public String className() {
        return className;
    }

    public int instructionCount() {
        return instructions.size();
    }

    public int blockCount() {
        return blocks.size();
    }

    public int branchCount() {
        int count = 0;
        for (Ins ins : instructions) {
            if (ins.op.startsWith("if-") || ins.op.startsWith("goto")
                    || ins.op.equals("packed-switch") || ins.op.equals("sparse-switch")) count++;
        }
        return count;
    }

    public int loopCount() {
        return loopCount;
    }

    public int returnCount() {
        int count = 0;
        for (Ins ins : instructions) if (ins.op.startsWith("return") || ins.op.equals("throw")) count++;
        return count;
    }

    public int firstLine() {
        return methodLine;
    }

    public int lastLine() {
        return lastLine;
    }

    public int methodLine() {
        return methodLine;
    }

    // -------------------------------------------------------------------- dot

    /**
     * Graphviz source. Block nodes carry their smali line range and text; every
     * edge is labelled with the condition that selects it, so the picture reads
     * the same way the explanation does.
     */
    public String dot(Lang lang) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("digraph flow {\n");
        sb.append("  graph [rankdir=TB, nodesep=0.22, ranksep=0.34, splines=spline, bgcolor=\"transparent\"];\n");
        // Monospace, because a monospaced glyph advance is the same number in
        // Graphviz's metrics table and in the browser (0.6 em per character), so
        // the box Graphviz sizes is the box the text actually needs. A
        // proportional font measured one way and drawn another was what pushed
        // labels outside their nodes.
        //
        // Plain box, not rounded: the viewer replaces this polygon with a
        // rounded rect sized to the text it measures at render time, and that
        // swap needs a rectangle to start from. The rounded corners are drawn
        // by the viewer.
        sb.append("  node [shape=box, style=\"filled\", fillcolor=\"#161C2B\", color=\"#3A3F52\", ")
                .append("fontcolor=\"#E6E1E5\", fontname=\"Courier\", fontsize=10, margin=\"0.14,0.07\"];\n");
        // Edge labels carry Arabic, which Graphviz cannot measure at all; they
        // get a sans font and a size that matches the node text by eye, and the
        // viewer paints a background patch behind each one so it never sits on
        // the line.
        sb.append("  edge [color=\"#6F6F74\", fontcolor=\"#A9AFC4\", fontname=\"sans-serif\", fontsize=")
                .append(lang == Lang.AR ? "11" : "10").append(", arrowsize=0.6];\n");

        for (Block b : blocks) {
            // Escape the text first, then turn its line breaks into Graphviz's
            // left-justified newline, so instruction lines stay separate and a
            // quote or backslash inside smali cannot break the label.
            String label = escape(nodeLabel(b, lang)).replace("\n", "\\l");
            sb.append("  B").append(b.id).append(" [label=\"").append(label).append("\"];\n");
        }
        for (Edge e : edges) {
            Integer from = blockOfInstruction.get(e.from);
            Integer to = blockOfInstruction.get(e.to);
            if (from == null || to == null || from.equals(to)) continue;
            sb.append("  B").append(from).append(" -> B").append(to).append(" [");
            switch (e.kind) {
                case TRUE:
                    sb.append("color=\"#8B7CFF\", fontcolor=\"#B3A6FF\", label=\"").append(t(lang, "نعم", "yes")).append("\"");
                    break;
                case FALSE:
                    sb.append("color=\"#5A6072\", style=dashed, label=\"").append(t(lang, "لا", "no")).append("\"");
                    break;
                case GOTO:
                    sb.append("color=\"#8B7CFF\", label=\"").append(t(lang, "انتقال", "goto")).append("\"");
                    break;
                case CASE:
                    sb.append("color=\"#38E1C6\", label=\"").append(t(lang, "حالة ", "case ")).append(escape(e.label)).append("\"");
                    break;
                case DEFAULT:
                    // Pushed further along the edge than the other labels: this
                    // one is long, and at the default distance it crowded the
                    // case labels next to it.
                    sb.append("color=\"#38E1C6\", style=dashed, labeldistance=2.6, label=\"")
                            .append(t(lang, "الحالة الافتراضية", "default")).append("\"");
                    break;
                case CATCH:
                    sb.append("color=\"#FFB86B\", style=dashed, label=\"")
                            .append(e.label.isEmpty() ? t(lang, "استثناء عام", "any exception") : escape(e.label));
                    sb.append("\"");
                    break;
                default:
                    break;
            }
            sb.append("];\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private String nodeLabel(Block b, Lang lang) {
        // Graphviz measures a label with its own font metrics and cannot measure
        // Arabic, so an Arabic header comes out wider than the box it was sized
        // for and the text spills over the edge. The node header is therefore
        // ASCII: block number, smali line range, java line. The Arabic words for
        // the same blocks are in the explanation tab and on the edges.
        StringBuilder header = new StringBuilder("B").append(b.id).append(" · ");
        if (b.firstLine() == b.lastLine()) {
            header.append(t(lang, "line ", "line ")).append(b.firstLine());
        } else {
            header.append(b.firstLine()).append("-").append(b.lastLine());
        }
        int firstJava = b.firstJavaLine();
        if (firstJava > 0) {
            int lastJava = b.lastJavaLine();
            header.append(" · src ").append(firstJava);
            if (lastJava > firstJava) header.append("-").append(lastJava);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(header).append('\n');
        int shown = 0;
        for (Ins ins : b.ins) {
            if (shown >= 16) {
                sb.append("… +").append(b.ins.size() - shown).append('\n');
                break;
            }
            // No line number inside the label: the block header already carries
            // the range, and "goto :end :14" reads like corruption.
            sb.append(ins.text).append('\n');
            shown++;
        }
        return sb.toString();
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '"': out.append("\\\""); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    private static String t(Lang lang, String ar, String en) {
        return lang == Lang.AR ? ar : en;
    }

    // ------------------------------------------------------------ explanation

    /** HTML fragment for the viewer: summary, then every block in order. */
    public String explainHtml(Lang lang) {
        StringBuilder sb = new StringBuilder(16384);
        boolean ar = lang == Lang.AR;
        sb.append("<section class=\"explain\" dir=\"").append(ar ? "rtl" : "ltr").append("\">");
        sb.append("<h2>").append(ar ? "شرح المخطط" : "What this chart shows").append("</h2>");
        sb.append("<p class=\"sig\" dir=\"ltr\">").append(escapeHtml(signature)).append("</p>");
        sb.append("<div class=\"facts\">");
        fact(sb, ar ? "الملف" : "Class", className.isEmpty() ? "?" : className);
        fact(sb, ar ? "السجلات" : "Registers", registers.isEmpty() ? "?"
                : registers.replaceFirst("^\\.(registers|locals)\\s*", ""));
        fact(sb, ar ? "بداية الدالة" : "Method starts", (ar ? "السطر " : "line ") + methodLine);
        fact(sb, ar ? "نهاية الدالة" : "Method ends", (ar ? "السطر " : "line ") + lastLine);
        fact(sb, ar ? "عدد التعليمات" : "Instructions", String.valueOf(instructionCount()));
        fact(sb, ar ? "عدد المقاطع" : "Blocks", String.valueOf(blockCount()));
        fact(sb, ar ? "عدد الفروع" : "Branches", String.valueOf(branchCount()));
        fact(sb, ar ? "عدد الحلقات" : "Loops", String.valueOf(loopCount()));
        fact(sb, ar ? "نقاط الخروج" : "Exits", String.valueOf(returnCount()));
        sb.append("</div>");

        sb.append("<p class=\"lead\">").append(runs(summarySentence(lang))).append("</p>");

        if (!catches.isEmpty()) {
            sb.append("<h3>").append(ar ? "معالجات الاستثناء" : "Exception handlers").append("</h3><ul>");
            for (Catch c : catches) {
                Integer handler = blockOfInstruction.get(c.handlerIns);
                sb.append("<li>")
                        .append(ar ? "إذا رمى أي مقطع داخل السطور " : "If anything in lines ")
                        .append(lineOf(c.startIns)).append("–").append(lineOf(c.endIns - 1))
                        .append(ar ? " استثناءً " : " throws ")
                        .append(c.type == null ? (ar ? "من أي نوع" : "of any type") : ltr(prettyType(c.type)))
                        .append(ar ? "، ينتقل التنفيذ إلى المقطع " : ", control goes to block ")
                        .append(handler == null ? "?" : String.valueOf(handler))
                        .append(ar ? " (السطر " : " (line ").append(lineOf(c.handlerIns)).append(")</li>");
            }
            sb.append("</ul>");
        }

        boolean truncated = instructionCount() > MAX_DETAILED_INSTRUCTIONS;
        if (truncated) {
            sb.append("<p class=\"lead\">").append(ar
                    ? "هذه الدالة طويلة، فالشرح يعرض ملخص كل مقطع مع تعليمات المقاطع الأولى فقط. المخطط في التبويب الآخر يعرض كل التعليمات."
                    : "This method is long, so the explanation gives every block's summary and the first blocks' instructions. The chart tab still shows every instruction.")
                    .append("</p>");
        }
        sb.append("<h3>").append(ar ? "المقاطع بالترتيب" : "Blocks in order").append("</h3>");
        sb.append("<ol class=\"blocks\">");
        int detailed = 0;
        for (Block b : blocks) {
            sb.append("<li value=\"").append(b.id).append("\">");
            sb.append("<div class=\"bhead\"><span class=\"bid\">")
                    .append(ar ? "المقطع " : "Block ").append(b.id).append("</span>");
            sb.append("<span class=\"brange\">")
                    .append(b.firstLine() == b.lastLine()
                            ? (ar ? "السطر " : "line ") + b.firstLine()
                            : (ar ? "السطور " : "lines ") + b.firstLine() + "–" + b.lastLine())
                    .append("</span>");
            int jf = b.firstJavaLine();
            if (jf > 0) {
                int jl = b.lastJavaLine();
                sb.append("<span class=\"brange\">")
                        .append(ar ? (jl > jf ? "أسطر المصدر " : "سطر المصدر ") : (jl > jf ? "source lines " : "source line "))
                        .append(jf);
                if (jl > jf) sb.append("–").append(jl);
                sb.append("</span>");
            }
            sb.append("</div>");
            sb.append("<p class=\"bwhat\">").append(runs(blockSummary(b, lang))).append("</p>");
            if (!truncated || detailed < MAX_DETAILED_INSTRUCTIONS) {
                sb.append("<ul class=\"ins\">");
                for (Ins ins : b.ins) {
                    if (truncated && detailed >= MAX_DETAILED_INSTRUCTIONS) break;
                    sb.append("<li><code dir=\"ltr\">").append(escapeHtml(oneLine(ins.text))).append("</code><br>")
                            .append("<span class=\"why\">").append(runs(describe(ins, lang))).append("</span></li>");
                    detailed++;
                }
                sb.append("</ul>");
            }
            for (Edge e : edges) {
                if (blockOfInstruction.get(e.from) == null) continue;
                if (blockOfInstruction.get(e.from) != b.id) continue;
                Integer to = blockOfInstruction.get(e.to);
                if (to == null) continue;
                sb.append("<p class=\"next\">").append(runs(edgeSentence(e, to, lang))).append("</p>");
            }
            if (blocks.size() <= MAX_IMPACT_BLOCKS) {
                sb.append("<details class=\"impactbox\"><summary>")
                        .append(ar ? "ما الذي يتغير إذا عدّلت هذا المقطع" : "What changes if you edit this block")
                        .append("</summary>").append(impactHtml(b.id, lang)).append("</details>");
            }
            sb.append("</li>");
        }
        sb.append("</ol>");
        sb.append("</section>");
        return sb.toString();
    }

    /** The same explanation as plain text, for copying or for the AI button. */
    public String explainText(Lang lang) {
        StringBuilder sb = new StringBuilder(8192);
        boolean ar = lang == Lang.AR;
        sb.append(signature).append('\n');
        sb.append(ar ? "السطور: " : "Lines: ").append(methodLine).append('-').append(lastLine).append('\n');
        sb.append(ar ? "التعليمات: " : "Instructions: ").append(instructionCount())
                .append(ar ? " · المقاطع: " : " · Blocks: ").append(blockCount())
                .append(ar ? " · الفروع: " : " · Branches: ").append(branchCount())
                .append(ar ? " · الحلقات: " : " · Loops: ").append(loopCount()).append('\n');
        for (Block b : blocks) {
            sb.append('\n').append(ar ? "المقطع " : "Block ").append(b.id)
                    .append(" (").append(b.firstLine()).append('-').append(b.lastLine()).append(")\n");
            for (Ins ins : b.ins) {
                sb.append("  ").append(ins.line).append(": ").append(ins.text).append('\n');
                sb.append("      ").append(describe(ins, lang)).append('\n');
            }
        }
        return sb.toString();
    }

    private int lineOf(int instructionIndex) {
        if (instructionIndex < 0 || instructionIndex >= instructions.size()) return lastLine;
        return instructions.get(instructionIndex).line;
    }

    private String summarySentence(Lang lang) {
        boolean ar = lang == Lang.AR;
        StringBuilder sb = new StringBuilder();
        if (ar) {
            sb.append("هذه الدالة مقسّمة إلى ").append(blockCount())
                    .append(" مقطعًا، فيها ").append(branchCount()).append(" فرعًا");
            if (loopCount() == 1) sb.append(" وحلقة واحدة");
            else if (loopCount() > 1) sb.append(" و").append(loopCount()).append(" حلقات");
            if (returnCount() == 1) sb.append("، وتخرج من نقطة واحدة.");
            else sb.append("، وتخرج من ").append(returnCount()).append(" نقاط.");
            if (!catches.isEmpty()) sb.append(" ولها ").append(catches.size()).append(" معالج استثناء.");
        } else {
            sb.append("This method is ").append(blockCount()).append(" blocks with ")
                    .append(branchCount()).append(" branches");
            if (loopCount() > 0) sb.append(" and ").append(loopCount()).append(" loops");
            sb.append(", and it leaves from ").append(returnCount()).append(" exits.");
            if (!catches.isEmpty()) sb.append(" It has ").append(catches.size()).append(" exception handlers.");
        }
        return sb.toString();
    }

    private String edgeSentence(Edge e, int toBlock, Lang lang) {
        boolean ar = lang == Lang.AR;
        switch (e.kind) {
            case TRUE:
                return ar ? "إذا تحقق الشرط ينتقل التنفيذ إلى المقطع " + toBlock + "."
                        : "When the condition holds, control goes to block " + toBlock + ".";
            case FALSE:
                return ar ? "وإذا لم يتحقق، يكمل إلى المقطع " + toBlock + "."
                        : "Otherwise it continues to block " + toBlock + ".";
            case GOTO:
                return ar ? "قفزة مباشرة إلى المقطع " + toBlock + "."
                        : "Unconditional jump to block " + toBlock + ".";
            case CASE:
                return ar ? "الحالة " + e.label + " تنتقل إلى المقطع " + toBlock + "."
                        : "Case " + e.label + " goes to block " + toBlock + ".";
            case DEFAULT:
                return ar ? "أي قيمة أخرى تنتقل إلى المقطع " + toBlock + "."
                        : "Any other value goes to block " + toBlock + ".";
            case CATCH:
                return ar ? "إذا رمى هذا المقطع استثناءً، ينتقل إلى المقطع " + toBlock + "."
                        : "If this block throws, control goes to block " + toBlock + ".";
            default:
                return ar ? "يكمل إلى المقطع " + toBlock + "." : "Falls through to block " + toBlock + ".";
        }
    }

    private String blockSummary(Block b, Lang lang) {
        boolean ar = lang == Lang.AR;
        int calls = 0, fields = 0, compares = 0, returns = 0;
        for (Ins ins : b.ins) {
            if (ins.op.startsWith("invoke")) calls++;
            else if (ins.op.startsWith("iget") || ins.op.startsWith("iput")
                    || ins.op.startsWith("sget") || ins.op.startsWith("sput")) fields++;
            else if (ins.op.startsWith("if-") || ins.op.startsWith("cmp")) compares++;
            else if (ins.op.startsWith("return") || ins.op.equals("throw")) returns++;
        }
        List<String> parts = new ArrayList<>();
        if (ar) {
            if (fields > 0) parts.add(fields == 1 ? "يقرأ أو يكتب حقلًا" : "يتعامل مع " + fields + " حقول");
            if (calls > 0) parts.add(calls == 1 ? "يستدعي دالة واحدة" : "يستدعي " + calls + " دوال");
            if (compares > 0) parts.add(compares == 1 ? "يقارن قيمة" : "يقارن " + compares + " مرات");
            if (returns > 0) parts.add("ينهي التنفيذ");
            if (parts.isEmpty()) return "تعليمات تحضيرية: تجهيز قيم ومتغيرات.";
            return "هذا المقطع " + String.join("، و", parts) + ".";
        }
        if (fields > 0) parts.add(fields == 1 ? "reads or writes one field" : "touches " + fields + " fields");
        if (calls > 0) parts.add(calls == 1 ? "calls one method" : "calls " + calls + " methods");
        if (compares > 0) parts.add(compares == 1 ? "compares once" : "compares " + compares + " times");
        if (returns > 0) parts.add("ends the method");
        if (parts.isEmpty()) return "Setup instructions: values and registers only.";
        return "This block " + String.join(", ", parts) + ".";
    }

    // -------------------------------------------------------- instruction text

    /** Plain-language meaning of one instruction, in the chosen language. */
    private String describe(Ins ins, Lang lang) {
        boolean ar = lang == Lang.AR;
        String op = ins.op;
        String ops = ins.operands;
        String[] a = ops.isEmpty() ? new String[0] : ops.split(",\\s*");

        if (op.startsWith("const-string")) {
            return ar ? "ضع النص " + firstTwo(ops) + " في السجل " + a[0]
                    : "Put the string " + firstTwo(ops) + " into " + a[0];
        }
        if (op.equals("const-class")) {
            return ar ? "ضع مرجع الصنف " + a[1] + " في " + a[0]
                    : "Put a reference to class " + a[1] + " in " + a[0];
        }
        if (op.startsWith("const")) {
            return ar ? "ضع القيمة " + (a.length > 1 ? a[1] : "0") + " في " + a[0]
                    : "Put the value " + (a.length > 1 ? a[1] : "0") + " in " + a[0];
        }
        if (op.startsWith("move-result")) {
            return ar ? "خذ نتيجة الاستدعاء السابق وضعها في " + a[0]
                    : "Take the previous call's result into " + a[0];
        }
        if (op.startsWith("move-exception")) {
            return ar ? "خذ الاستثناء المرمي وضعها في " + a[0]
                    : "Take the caught exception into " + a[0];
        }
        if (op.startsWith("move")) {
            return ar ? "انسخ " + (a.length > 1 ? a[1] : "?") + " إلى " + a[0]
                    : "Copy " + (a.length > 1 ? a[1] : "?") + " into " + a[0];
        }
        if (op.startsWith("iget")) {
            return ar ? "اقرأ الحقل " + fieldOf(a) + " من " + objectOf(a) + " إلى " + a[0]
                    : "Read field " + fieldOf(a) + " from " + objectOf(a) + " into " + a[0];
        }
        if (op.startsWith("iput")) {
            return ar ? "اكتب " + a[0] + " في الحقل " + fieldOf(a) + " داخل " + objectOf(a)
                    : "Write " + a[0] + " into field " + fieldOf(a) + " of " + objectOf(a);
        }
        if (op.startsWith("sget")) {
            return ar ? "اقرأ الحقل الساكن " + fieldOf(a) + " إلى " + a[0]
                    : "Read static field " + fieldOf(a) + " into " + a[0];
        }
        if (op.startsWith("sput")) {
            return ar ? "اكتب " + a[0] + " في الحقل الساكن " + fieldOf(a)
                    : "Write " + a[0] + " into static field " + fieldOf(a);
        }
        if (op.startsWith("invoke")) {
            String target = a.length > 0 ? a[a.length - 1] : "?";
            String who = methodOwner(target);
            String name = methodName(target);
            String args = a.length > 1 ? join(a, 0, a.length - 1) : (ar ? "بلا وسائط" : "no arguments");
            return ar ? "استدعِ " + name + " في " + who + " بالوسائط " + args
                    : "Call " + name + " on " + who + " with " + args;
        }
        if (op.startsWith("if-")) {
            // if-eqz/ne z/lt z/ge z/gt z/le z compare against zero and carry no
            // second register, so the target is the only other operand.
            boolean zeroTest = op.endsWith("z");
            String target = a.length > 0 ? a[a.length - 1] : "?";
            String left = a.length > 1 ? a[0] : "?";
            String right = zeroTest ? "0" : (a.length > 2 ? a[1] : "?");
            String cond = condition(op, ar);
            return ar ? "إذا كان " + left + " " + cond + " " + right + " فانتقل إلى " + target
                    : "If " + left + " " + cond + " " + right + ", jump to " + target;
        }
        if (op.startsWith("goto")) {
            return ar ? "انتقل مباشرة إلى " + ops : "Jump straight to " + ops;
        }
        if (op.equals("packed-switch") || op.equals("sparse-switch")) {
            return ar ? "اختر حسب قيمة " + a[0] + " بين الحالات المسجلة أدناه"
                    : "Branch on the value of " + a[0] + " to the cases listed below";
        }
        if (op.equals("return-void")) {
            return ar ? "أنهِ الدالة بلا قيمة إرجاع" : "End the method without a value";
        }
        if (op.startsWith("return")) {
            return ar ? "أعِد " + a[0] + " واخرج من الدالة" : "Return " + a[0] + " and leave the method";
        }
        if (op.equals("throw")) {
            return ar ? "ارمِ الاستثناء " + a[0] + " وتوقف" : "Throw " + a[0] + " and stop";
        }
        if (op.equals("new-instance")) {
            return ar ? "أنشئ كائنًا من " + (a.length > 1 ? a[1] : "?") + " في " + a[0]
                    : "Create a new " + (a.length > 1 ? a[1] : "?") + " in " + a[0];
        }
        if (op.startsWith("new-array")) {
            return ar ? "أنشئ مصفوفة " + (a.length > 2 ? a[2] : "?") + " بحجم " + (a.length > 1 ? a[1] : "?")
                    : "Create array " + (a.length > 2 ? a[2] : "?") + " of size " + (a.length > 1 ? a[1] : "?");
        }
        if (op.startsWith("array-length")) {
            return ar ? "خذ طول المصفوفة " + (a.length > 1 ? a[1] : "?") + " إلى " + a[0]
                    : "Put the length of " + (a.length > 1 ? a[1] : "?") + " into " + a[0];
        }
        if (op.startsWith("aget")) {
            return ar ? "اقرأ عنصرًا من المصفوفة " + (a.length > 1 ? a[1] : "?") + " إلى " + a[0]
                    : "Read an array element from " + (a.length > 1 ? a[1] : "?") + " into " + a[0];
        }
        if (op.startsWith("aput")) {
            return ar ? "اكتب " + a[0] + " داخل المصفوفة " + (a.length > 1 ? a[1] : "?")
                    : "Write " + a[0] + " into array " + (a.length > 1 ? a[1] : "?");
        }
        if (op.equals("check-cast")) {
            return ar ? "تحقق أن " + a[0] + " من النوع " + (a.length > 1 ? a[1] : "?")
                    : "Check that " + a[0] + " is a " + (a.length > 1 ? a[1] : "?");
        }
        if (op.equals("instance-of")) {
            return ar ? "اختبر هل " + (a.length > 1 ? a[1] : "?") + " من النوع " + (a.length > 2 ? a[2] : "?")
                    : "Test whether " + (a.length > 1 ? a[1] : "?") + " is a " + (a.length > 2 ? a[2] : "?");
        }
        if (op.startsWith("cmp")) {
            return ar ? "قارن " + (a.length > 1 ? a[1] : "?") + " مع " + (a.length > 2 ? a[2] : "?")
                    : "Compare " + (a.length > 1 ? a[1] : "?") + " with " + (a.length > 2 ? a[2] : "?");
        }
        if (op.equals("monitor-enter")) {
            return ar ? "ادخل قفل " + a[0] : "Enter the lock on " + a[0];
        }
        if (op.equals("monitor-exit")) {
            return ar ? "اخرج من قفل " + a[0] : "Leave the lock on " + a[0];
        }
        if (op.equals("fill-array-data")) {
            return ar ? "املأ المصفوفة " + a[0] + " بالقيم المعرّفة في نهاية الملف"
                    : "Fill array " + a[0] + " with the data defined at the end of the file";
        }
        if (op.equals("nop")) {
            return ar ? "لا شيء (حشو)" : "No operation (padding)";
        }
        if (isArithmetic(op)) {
            boolean twoAddr = op.endsWith("/2addr");
            String leftOperand = twoAddr ? a[0] : (a.length > 1 ? a[1] : "?");
            String rightOperand = twoAddr ? (a.length > 1 ? a[1] : "?")
                    : (a.length > 2 ? a[2] : "?");
            return ar ? "احسب " + a[0] + " = " + leftOperand + " " + arithmetic(op, true)
                    + " " + rightOperand
                    : "Compute " + a[0] + " = " + leftOperand + " " + arithmetic(op, false)
                    + " " + rightOperand;
        }
        return ar ? "تعليمة " + op + (ops.isEmpty() ? "" : " على " + ops)
                : "Instruction " + op + (ops.isEmpty() ? "" : " on " + ops);
    }

    private static String firstTwo(String ops) {
        String[] parts = ops.split(",\\s*");
        return parts.length > 1 ? parts[1] : ops;
    }

    private static String fieldOf(String[] a) {
        if (a.length < 2) return "?";
        String f = a[a.length - 1];
        int arrow = f.indexOf("->");
        return arrow >= 0 ? f.substring(arrow + 2) : f;
    }

    private static String objectOf(String[] a) {
        return a.length > 2 ? prettyType(a[a.length - 2]) : "?";
    }

    private static String methodOwner(String ref) {
        int arrow = ref.indexOf("->");
        return arrow > 0 ? prettyType(ref.substring(0, arrow)) : "?";
    }

    /** Lcom/example/Foo; reads as com.example.Foo instead of a smali type token. */
    private static String prettyType(String type) {
        if (type == null) return "?";
        String t = type.trim();
        if (t.length() > 2 && t.charAt(0) == 'L' && t.endsWith(";")) {
            return t.substring(1, t.length() - 1).replace('/', '.');
        }
        return t.replace('/', '.');
    }

    private static String methodName(String ref) {
        int arrow = ref.indexOf("->");
        if (arrow < 0) return ref;
        String rest = ref.substring(arrow + 2);
        int paren = rest.indexOf('(');
        return paren > 0 ? rest.substring(0, paren) : rest;
    }

    private static String join(String[] a, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to && i < a.length; i++) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(a[i]);
        }
        return sb.toString();
    }

    private static String condition(String op, boolean ar) {
        switch (op) {
            case "if-eq": case "if-eqz": return ar ? "يساوي" : "equals";
            case "if-ne": case "if-nez": return ar ? "لا يساوي" : "does not equal";
            case "if-lt": case "if-ltz": return ar ? "أصغر من" : "is less than";
            case "if-ge": case "if-gez": return ar ? "أكبر من أو يساوي" : "is at least";
            case "if-gt": case "if-gtz": return ar ? "أكبر من" : "is greater than";
            case "if-le": case "if-lez": return ar ? "أصغر من أو يساوي" : "is at most";
            default: return ar ? "يطابق شرط " + op : "matches " + op;
        }
    }

    private static boolean isArithmetic(String op) {
        return op.startsWith("add-") || op.startsWith("sub-") || op.startsWith("mul-")
                || op.startsWith("div-") || op.startsWith("rem-") || op.startsWith("and-")
                || op.startsWith("or-") || op.startsWith("xor-") || op.startsWith("shl-")
                || op.startsWith("shr-") || op.startsWith("ushr-") || op.startsWith("neg-")
                || op.startsWith("not-") || op.startsWith("int-to-") || op.startsWith("long-to-")
                || op.startsWith("float-to-") || op.startsWith("double-to-")
                || op.startsWith("add-int") || op.startsWith("rsub-");
    }

    private static String arithmetic(String op, boolean ar) {
        if (op.startsWith("add-")) return ar ? "+" : "+";
        if (op.startsWith("sub-") || op.startsWith("rsub-")) return ar ? "-" : "-";
        if (op.startsWith("mul-")) return ar ? "×" : "*";
        if (op.startsWith("div-")) return ar ? "÷" : "/";
        if (op.startsWith("rem-")) return ar ? "باقي القسمة على" : "%";
        if (op.startsWith("and-")) return ar ? "و" : "&";
        if (op.startsWith("or-")) return ar ? "أو" : "|";
        if (op.startsWith("xor-")) return ar ? "أو الحصري" : "^";
        if (op.startsWith("shl-")) return ar ? "مزاحة يسارًا" : "<<";
        if (op.startsWith("shr-")) return ar ? "مزاحة يمينًا" : ">>";
        if (op.startsWith("ushr-")) return ar ? "مزاحة يمينًا بلا إشارة" : ">>>";
        return ar ? "تحويل" : "conversion";
    }


    // ----------------------------------------------------------------- impact

    /** What one block writes, who reads it afterwards, and what it touches. */
    public static final class Impact {
        public final int blockId;
        public final int firstLine;
        public final int lastLine;
        /** Registers this block defines, in the order they are written. */
        public final List<String> written = new ArrayList<>();
        /** register -> the later instructions that read it, as "line: text". */
        public final Map<String, List<String>> readers = new LinkedHashMap<>();
        /** Branches anywhere in the method whose condition uses a register this block wrote. */
        public final List<String> dependentBranches = new ArrayList<>();
        public final List<String> fields = new ArrayList<>();
        public final List<String> calls = new ArrayList<>();
        public final List<String> strings = new ArrayList<>();
        /** Methods of this same class that call this one, as "method (line)". */
        public final List<String> classCallers = new ArrayList<>();

        Impact(int blockId, int firstLine, int lastLine) {
            this.blockId = blockId;
            this.firstLine = firstLine;
            this.lastLine = lastLine;
        }
    }

    /**
     * Impact of one block. Everything here is read from the same smali that was
     * parsed: registers are matched as whole tokens, callers are real invoke
     * sites found in this class. Nothing about the rest of the app is guessed.
     */
    public Impact impact(int blockId) {
        Block block = null;
        for (Block b : blocks) if (b.id == blockId) block = b;
        if (block == null) return null;
        Impact out = new Impact(block.id, block.firstLine(), block.lastLine());

        for (Ins ins : block.ins) {
            String dest = destinationRegister(ins);
            if (dest != null && !out.written.contains(dest)) out.written.add(dest);
            collectTouches(ins, out);
        }
        // Readers, starting from the instruction that writes the value. A later
        // plain write replaces it, so the old value is dead from there on and
        // saying so is the honest answer to "what breaks if I change this".
        for (String reg : out.written) {
            List<String> reads = new ArrayList<>();
            int from = -1;
            for (Ins ins : block.ins) {
                if (reg.equals(destinationRegister(ins))) from = ins.index;
            }
            if (from < 0) from = block.firstIns;
            for (Ins ins : instructions) {
                if (ins.index <= from) continue;
                boolean writes = reg.equals(destinationRegister(ins));
                boolean used = readsRegister(ins, reg, writes);
                if (!writes && !used) continue;
                if (used) {
                    reads.add(ins.line + ": " + ins.text);
                    if (ins.op.startsWith("if-") || ins.op.equals("packed-switch")
                            || ins.op.equals("sparse-switch")) {
                        String entry = reg + " @ " + ins.line + ": " + ins.text;
                        if (!out.dependentBranches.contains(entry)) out.dependentBranches.add(entry);
                    }
                    if (reads.size() >= 40) break;
                } else if (writes) {
                    reads.add("↻ " + ins.line + ": " + ins.text);
                    break;
                }
            }
            out.readers.put(reg, reads);
        }
        out.classCallers.addAll(callersInClass());
        return out;
    }

    private static String destinationRegister(Ins ins) {
        String op = ins.op;
        if (ins.operands.isEmpty()) return null;
        String first = ins.operands.split(",\\s*")[0].trim();
        boolean writes = op.startsWith("const") || op.startsWith("move")
                || op.startsWith("iget") || op.startsWith("sget")
                || op.startsWith("aget") || op.startsWith("aput")
                || op.equals("new-instance") || op.startsWith("new-array")
                || op.equals("array-length") || op.startsWith("cmp")
                || op.equals("instance-of") || op.equals("check-cast")
                || op.startsWith("add-") || op.startsWith("sub-") || op.startsWith("mul-")
                || op.startsWith("div-") || op.startsWith("rem-") || op.startsWith("and-")
                || op.startsWith("or-") || op.startsWith("xor-") || op.startsWith("shl-")
                || op.startsWith("shr-") || op.startsWith("ushr-") || op.startsWith("neg-")
                || op.startsWith("not-") || op.contains("-to-") || op.startsWith("rsub-")
                || op.startsWith("fill-array-data");
        if (!writes) return null;
        return first.matches("[vp]\\d+") ? first : null;
    }

    /** True when the instruction reads the register, not just writes it. */
    private static boolean readsRegister(Ins ins, String register, boolean writes) {
        String operands = ins.operands;
        if (operands == null || operands.isEmpty()) return false;
        String[] parts = operands.split(",\\s*");
        int start = writes ? 1 : 0;
        for (int i = start; i < parts.length; i++) {
            if (parts[i].trim().equals(register)) return true;
        }
        // A write-only form can still read through its destination slot: the
        // /2addr arithmetic and the value stores use it as an input too.
        if (writes && (ins.op.endsWith("/2addr") || ins.op.startsWith("iput")
                || ins.op.startsWith("aput"))) {
            return parts[0].trim().equals(register);
        }
        return false;
    }

    private static boolean namesRegister(String operands, String register) {
        if (operands == null || operands.isEmpty()) return false;
        String[] parts = operands.split("[,\\s{}]+");
        for (String part : parts) if (part.equals(register)) return true;
        return false;
    }

    private void collectTouches(Ins ins, Impact out) {
        String op = ins.op;
        if (op.startsWith("const-string")) {
            String value = ins.operands;
            int comma = value.indexOf(',');
            if (comma >= 0) value = value.substring(comma + 1).trim();
            if (!out.strings.contains(value)) out.strings.add(value);
        }
        if (op.startsWith("iget") || op.startsWith("iput") || op.startsWith("sget") || op.startsWith("sput")) {
            String[] a = ins.operands.split(",\\s*");
            String ref = a[a.length - 1];
            int arrow = ref.indexOf("->");
            if (arrow > 0) {
                String owner = prettyType(ref.substring(0, arrow));
                String field = ref.substring(arrow + 2);
                String line = owner + "." + field;
                if (!out.fields.contains(line)) out.fields.add(line);
            }
        }
        if (op.startsWith("invoke")) {
            String[] a = ins.operands.split(",\\s*");
            String ref = a[a.length - 1];
            int arrow = ref.indexOf("->");
            if (arrow > 0) {
                String owner = prettyType(ref.substring(0, arrow));
                String rest = ref.substring(arrow + 2);
                int paren = rest.indexOf('(');
                String name = paren > 0 ? rest.substring(0, paren) : rest;
                String sig = paren > 0 ? rest.substring(paren) : "";
                String line = owner + "." + name + sig;
                if (!out.calls.contains(line)) out.calls.add(line);
            }
        }
    }

    /** Invoke sites for this method elsewhere in the same class. Real, not estimated. */
    private List<String> callersInClass() {
        List<String> out = new ArrayList<>();
        if (source == null || source.isEmpty()) return out;
        String name = methodName(signature);
        if (name.isEmpty()) return out;
        String[] lines = source.split("\n", -1);
        String currentMethod = null;
        int currentStart = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = stripComment(lines[i]).trim();
            if (t.startsWith(".method")) {
                int sp = t.lastIndexOf(' ');
                currentMethod = sp < 0 ? t : t.substring(sp + 1);
                currentStart = i + 1;
                continue;
            }
            if (t.startsWith(".end method")) {
                currentMethod = null;
                continue;
            }
            if (currentMethod == null || t.startsWith(".") || t.startsWith(":")) continue;
            if (i + 1 >= methodLine && i + 1 <= methodEndLine) continue;
            int arrow = t.indexOf("->");
            if (arrow < 0) continue;
            String after = t.substring(arrow + 2);
            if (!after.startsWith(name + "(")) continue;
            String entry = currentMethod + " (line " + (i + 1) + ")";
            if (!out.contains(entry)) out.add(entry);
        }
        return out;
    }

    /** The impact of a block as HTML, with the honest scope of each claim. */
    public String impactHtml(int blockId, Lang lang) {
        Impact impact = impact(blockId);
        if (impact == null) return "";
        boolean ar = lang == Lang.AR;
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<div class=\"impact\" dir=\"").append(ar ? "rtl" : "ltr").append("\">");
        sb.append("<h4>").append(ar ? "لو غيّرت المقطع " : "If you change block ").append(blockId)
                .append(ar ? " (السطور " : " (lines ").append(impact.firstLine).append("-")
                .append(impact.lastLine).append(")").append("</h4>");

        if (impact.written.isEmpty()) {
            sb.append("<p class=\"scope\">").append(ar
                    ? "هذا المقطع ما كيسجل حتى شي قيمة جديدة، إذن التغيير فيه كيأثر على التنفيذ اللي من بعدو مباشرة."
                    : "This block defines no new value, so a change here affects the path that follows it directly.")
                    .append("</p>");
        } else {
            sb.append("<p class=\"scope real\">").append(ar
                    ? "مؤكد، من داخل نفس الدالة:" : "Certain, from inside this method:").append("</p>");
            sb.append("<ul>");
            for (String reg : impact.written) {
                List<String> reads = impact.readers.get(reg);
                sb.append("<li><b>").append(reg).append("</b> ");
                if (reads == null || reads.isEmpty()) {
                    sb.append(ar ? "كتبتو وما تقراش من بعد." : "is written and never read afterwards.");
                } else {
                    sb.append(ar ? "كيتقرا " + reads.size() + " مرة من بعد:" : "is read " + reads.size() + " times afterwards:");
                    sb.append("<ul>");
                    for (String read : reads) sb.append("<li><code dir=\"ltr\">").append(escapeHtml(read)).append("</code></li>");
                    sb.append("</ul>");
                }
                sb.append("</li>");
            }
            sb.append("</ul>");
        }

        if (!impact.dependentBranches.isEmpty()) {
            sb.append("<p class=\"scope real\">").append(ar
                    ? "فروع كتعتمد على هاد القيم:" : "Branches that depend on these values:").append("</p><ul>");
            for (String b : impact.dependentBranches) {
                sb.append("<li><code dir=\"ltr\">").append(escapeHtml(b)).append("</code></li>");
            }
            sb.append("</ul>");
        }
        if (!impact.fields.isEmpty()) {
            sb.append("<p class=\"scope real\">").append(ar ? "حقول كتلمس:" : "Fields touched:").append("</p><ul>");
            for (String f : impact.fields) sb.append("<li><code dir=\"ltr\">").append(escapeHtml(f)).append("</code></li>");
            sb.append("</ul>");
        }
        if (!impact.calls.isEmpty()) {
            sb.append("<p class=\"scope real\">").append(ar ? "دوال كتستدعي:" : "Methods called:").append("</p><ul>");
            for (String c : impact.calls) sb.append("<li><code dir=\"ltr\">").append(escapeHtml(c)).append("</code></li>");
            sb.append("</ul>");
        }
        if (!impact.strings.isEmpty()) {
            sb.append("<p class=\"scope real\">").append(ar ? "نصوص كتستعمل:" : "Strings used:").append("</p><ul>");
            for (String str : impact.strings) sb.append("<li><code dir=\"ltr\">").append(escapeHtml(str)).append("</code></li>");
            sb.append("</ul>");
        }
        sb.append("<p class=\"scope real\">").append(ar
                ? "شكون كيستدعي هاد الدالة داخل نفس الكلاس:" : "Who calls this method inside this class:").append("</p>");
        if (impact.classCallers.isEmpty()) {
            sb.append("<p>").append(ar ? "حتى واحد ما كيستدعيها من نفس الكلاس."
                    : "No method in this class calls it.").append("</p>");
        } else {
            sb.append("<ul>");
            for (String c : impact.classCallers) sb.append("<li><code dir=\"ltr\">").append(escapeHtml(c)).append("</code></li>");
            sb.append("</ul>");
        }
        sb.append("<p class=\"scope estimate\">").append(ar
                ? "تقدير، ماشي مؤكد: الاستدعاءات من كلاسات أخرى أو من التطبيق كامل ما تحسباتش هنا. هاد الجزء كيحتاج بحث في الديكس كامل."
                : "Estimate, not certain: callers in other classes, and reachability across the whole app, are not computed here. That needs a search across the whole dex.")
                .append("</p>");
        sb.append("</div>");
        return sb.toString();
    }

    private void fact(StringBuilder sb, String label, String value) {
        sb.append("<span class=\"fact\"><b>").append(escapeHtml(label)).append("</b> ")
                .append(runs(value)).append("</span>");
    }

    /**
     * A run of Latin letters or smali punctuation, escaped and isolated.
     *
     * <p>Left to the paragraph, a neutral character at the edge of a Latin run
     * lands wherever the surrounding direction puts it: the type descriptor
     * {@code Lcom/example/Sample;} rendered as {@code ;Lcom/example/Sample},
     * which is a different and wrong descriptor, and the label {@code :negative}
     * moved its colon to the far end. Isolating the run fixes every case of it,
     * not just the two that were noticed.
     */
    private static final Pattern CODE_RUN =
            Pattern.compile("[A-Za-z0-9_$./:;\\[\\]()<>=,#%&@!+*?~^|\\\\'\"-]+");

    private static String runs(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = CODE_RUN.matcher(text);
        StringBuilder out = new StringBuilder(text.length() + 32);
        int last = 0;
        while (m.find()) {
            String run = m.group();
            out.append(escapeHtml(text.substring(last, m.start())));
            // A bare number reads correctly either way; only a run carrying
            // letters or code punctuation needs a direction of its own.
            if (run.matches(".*[A-Za-z_$/:;<>#@\\\\].*")) {
                out.append("<span class=\"ltr\" dir=\"ltr\">").append(escapeHtml(run)).append("</span>");
            } else {
                out.append(escapeHtml(run));
            }
            last = m.end();
        }
        out.append(escapeHtml(text.substring(last)));
        return out.toString();
    }

    /** A value that is entirely code, isolated from the Arabic around it. */
    private static String ltr(String text) {
        return "<span class=\"ltr\" dir=\"ltr\">" + escapeHtml(text) + "</span>";
    }

    /** One line of smali, with its internal spacing normalised for display. */
    private static String oneLine(String text) {
        return text == null ? "" : text.trim().replaceAll("\\s+", " ");
    }

    private static String escapeHtml(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Language that matches the app locale. */
    public static Lang langFor(Locale locale) {
        if (locale == null) return Lang.EN;
        return "ar".equals(locale.getLanguage()) ? Lang.AR : Lang.EN;
    }

    /** All blocks in order, for callers that want their own rendering. */
    public List<String> blockLabels() {
        List<String> out = new ArrayList<>();
        for (Block b : blocks) out.add(b.id + ":" + b.firstLine() + "-" + b.lastLine());
        return Collections.unmodifiableList(out);
    }
}
