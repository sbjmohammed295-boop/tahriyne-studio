package io.github.abdurazaaqmohammed.agent;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.util.ArrayDeque;
import java.util.List;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * Smali Max: one screen for reading and changing a decoded project.
 *
 * <p>Search by class, method, string or resource id; open a hit at its line; jump to the definition
 * of a class or method and come back with a back stack; list the methods of a class and read one
 * whole; find the files that use a symbol; and rebuild and sign from here through the path that is
 * already verified. Editing is handed to the project browser, which keeps the original and shows
 * the diff.</p>
 *
 * <p>Nothing here removes ads, bypasses licences or touches protections: this is navigation and
 * editing of a project the user opened himself.</p>
 */
public class SmaliMaxActivity extends AppCompatActivity {

    private static final int BG = 0xFF0A0A0E;
    private static final int SURFACE = 0xFF16171E;
    private static final int LINE = 0xFF262833;
    private static final int TEXT = 0xFFEDEEF3;
    private static final int MUTED = 0xFF9AA3AF;
    private static final int ACCENT = 0xFF8B7CFF;

    private SmaliIndex index;
    private String kind = "any";

    private TextView projectLine;
    private EditText query;
    private LinearLayout body;
    private final ArrayDeque<String[]> backStack = new ArrayDeque<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String dir = AssistantProject.dir(this);
        if (dir == null || dir.isEmpty()) {
            Toast.makeText(this, R.string.smalimax_no_project, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (!new File(dir).isDirectory()) {
            // The remembered project can be gone: a cleared cache, a deleted folder, a moved app.
            // Saying so beats opening an empty screen that looks like the app is broken.
            Toast.makeText(this, getString(R.string.smalimax_project_gone, dir), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        index = new SmaliIndex(new File(dir));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);

        root.addView(header(dir), new LinearLayout.LayoutParams(-1, -2));
        root.addView(searchRow(), new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        body.setPadding(pad, dp(4), pad, dp(24));
        scroll.addView(body, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        showWelcome();
    }

    // ------------------------------------------------------------------ chrome

    private View header(String dir) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(14), dp(12), dp(14), dp(6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText(R.string.smalimax_title);
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        MaterialButton scan = small(getString(R.string.scan_title), v ->
                startActivity(new Intent(SmaliMaxActivity.this, ScanReportActivity.class)));
        top.addView(scan);
        MaterialButton back = small(getString(R.string.smalimax_back), v -> goBack());
        top.addView(back);
        header.addView(top);

        projectLine = new TextView(this);
        projectLine.setText(dir);
        projectLine.setTextSize(11f);
        projectLine.setTypeface(Typeface.MONOSPACE);
        projectLine.setTextColor(MUTED);
        projectLine.setPadding(0, dp(4), 0, 0);
        header.addView(projectLine);
        return header;
    }

    private View searchRow() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(12), dp(4), dp(12), dp(6));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        query = new EditText(this);
        query.setHint(R.string.smalimax_hint);
        query.setSingleLine(true);
        query.setTextSize(13f);
        query.setTextColor(TEXT);
        query.setHintTextColor(MUTED);
        row.addView(query, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(small(getString(R.string.smalimax_search), v -> runSearch()), new LinearLayout.LayoutParams(-2, -2));
        wrap.addView(row);

        LinearLayout kinds = new LinearLayout(this);
        kinds.setOrientation(LinearLayout.HORIZONTAL);
        String[][] all = {
                {"any", getString(R.string.smalimax_kind_any)},
                {"class", getString(R.string.smalimax_kind_class)},
                {"method", getString(R.string.smalimax_kind_method)},
                {"string", getString(R.string.smalimax_kind_string)},
                {"resource", getString(R.string.smalimax_kind_resource)},
        };
        for (String[] k : all) {
            MaterialButton b = small(k[1], v -> {
                kind = k[0];
                if (!query.getText().toString().trim().isEmpty()) runSearch();
            });
            b.setAlpha("any".equals(k[0]) ? 1f : 0.7f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(dp(6));
            kinds.addView(b, lp);
        }
        wrap.addView(kinds);
        return wrap;
    }

    private MaterialButton small(String text, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setTextSize(11.5f);
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setStrokeColor(android.content.res.ColorStateList.valueOf(LINE));
        b.setMinimumHeight(dp(36));
        b.setOnClickListener(l);
        return b;
    }

    // ------------------------------------------------------------------ actions

    private void showWelcome() {
        body.removeAllViews();
        body.addView(card(getString(R.string.smalimax_welcome), MUTED));
        File dir = index == null ? null : index.root();
        if (dir == null) return;
        java.util.List<File> files = new java.util.ArrayList<>();
        SmaliIndex.walk(dir, files, 400);
        int smali = 0;
        for (File f : files) if (f.getName().endsWith(".smali")) smali++;
        body.addView(card(getString(R.string.smalimax_counts, smali, files.size()), MUTED));
    }

    private void runSearch() {
        String q = query.getText().toString().trim();
        if (q.isEmpty()) return;
        body.removeAllViews();
        List<SmaliIndex.Hit> hits = index.search(q, kind, 120);
        body.addView(card(getString(R.string.smalimax_hits, hits.size()), MUTED));
        for (SmaliIndex.Hit hit : hits) {
            body.addView(hitRow(hit, () -> openFile(hit.file, hit.line)));
        }
    }

    private void openFile(File file, int line) {
        if (file == null) return;
        backStack.push(new String[]{String.valueOf(file.getPath()), String.valueOf(line)});
        renderFile(file, line);
    }

    private void renderFile(File file, int line) {
        body.removeAllViews();
        String text;
        try {
            text = SmaliIndex.read(file);
        } catch (Throwable error) {
            body.addView(card(getString(R.string.smalimax_read_failed, error.toString()), MUTED));
            return;
        }
        String[] lines = text.split("\n", -1);
        int from = Math.max(0, line - 1 - 60);
        int to = Math.min(lines.length, Math.max(line + 220, from + 40));
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            sb.append(i + 1).append("  ").append(lines[i]).append('\n');
        }
        if (to < lines.length) sb.append(getString(R.string.smalimax_more, to + 1, lines.length));

        body.addView(card(file.getName() + "  \u00b7  " + line, MUTED));

        TextView code = new TextView(this);
        code.setText(sb.toString());
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextSize(11.5f);
        code.setTextColor(TEXT);
        code.setTextIsSelectable(true);
        code.setBackground(rounded(SURFACE, LINE));
        code.setPadding(dp(10), dp(8), dp(10), dp(8));
        body.addView(code);

        body.addView(actions(file, line));
        body.addView(symbols(file));
    }

    private View actions(File file, int line) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(4));

        row.addView(small(getString(R.string.smalimax_definition), v -> {
            String symbol = symbolAt(file, line);
            if (symbol == null) {
                toast(getString(R.string.smalimax_no_symbol));
                return;
            }
            SmaliIndex.Hit def = index.definition(symbol);
            if (def == null) {
                toast(getString(R.string.smalimax_no_definition, symbol));
                return;
            }
            openFile(def.file, def.line);
        }));
        row.addView(small(getString(R.string.smalimax_usages), v -> {
            String symbol = symbolAt(file, line);
            if (symbol == null) {
                toast(getString(R.string.smalimax_no_symbol));
                return;
            }
            body.removeAllViews();
            List<SmaliIndex.Hit> uses = index.usages(symbol, 200);
            body.addView(card(getString(R.string.smalimax_usages_of, symbol, uses.size()), MUTED));
            for (SmaliIndex.Hit hit : uses) body.addView(hitRow(hit, () -> openFile(hit.file, hit.line)));
        }));
        row.addView(small(getString(R.string.smalimax_methods), v -> showMethods(file)));
        row.addView(small(getString(R.string.smalimax_edit), v -> openEditor(file)));
        row.addView(small(getString(R.string.smalimax_rebuild), v -> rebuild()));
        return row;
    }

    private View symbols(File file) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(card(getString(R.string.smalimax_jump), MUTED));
        for (String cls : index.classReferences(file, 40)) {
            wrap.addView(hitRow(new SmaliIndex.Hit(file, 0, cls), () -> {
                SmaliIndex.Hit def = index.definition(cls);
                if (def == null) toast(getString(R.string.smalimax_no_definition, cls));
                else openFile(def.file, def.line);
            }));
        }
        for (String method : index.methodReferences(file, 30)) {
            wrap.addView(hitRow(new SmaliIndex.Hit(file, 0, "->" + method + "("), () -> {
                SmaliIndex.Hit def = index.definition("->" + method + "(");
                if (def == null) toast(getString(R.string.smalimax_no_definition, method));
                else openFile(def.file, def.line);
            }));
        }
        return wrap;
    }

    private void showMethods(File file) {
        body.removeAllViews();
        List<SmaliIndex.Symbol> methods = index.methods(file);
        body.addView(card(getString(R.string.smalimax_methods_of, file.getName(), methods.size()), MUTED));
        for (SmaliIndex.Symbol symbol : methods) {
            body.addView(hitRow(new SmaliIndex.Hit(file, symbol.line, symbol.name + symbol.descriptor), () -> {
                body.removeAllViews();
                TextView code = new TextView(this);
                code.setText(index.methodBody(file, symbol.line));
                code.setTypeface(Typeface.MONOSPACE);
                code.setTextSize(11.5f);
                code.setTextColor(TEXT);
                code.setTextIsSelectable(true);
                code.setBackground(rounded(SURFACE, LINE));
                code.setPadding(dp(10), dp(8), dp(10), dp(8));
                body.addView(card(file.getName() + "  \u00b7  " + symbol.name, MUTED));
                body.addView(code);
            }));
        }
    }

    private void openEditor(File file) {
        AssistantProject.setOpenFile(this, file.getPath());
        Intent intent = new Intent(this, ProjectBrowserActivity.class);
        intent.putExtra("dir", index.root().getPath());
        intent.putExtra("open_file", file.getPath());
        startActivity(intent);
    }

    private void rebuild() {
        final File dir = index.root();
        toast(getString(R.string.smalimax_rebuilding));
        new Thread(() -> {
            String message;
            try {
                File out = ProjectRebuild.outputFor(dir);
                ProjectRebuild.build(this, dir, out);
                message = getString(R.string.smalimax_rebuilt, out.getPath(), out.length() / 1024)
                        + "\n" + ProjectRebuild.signerNote(this);
            } catch (Throwable error) {
                message = getString(R.string.smalimax_rebuild_failed, error.toString());
            }
            final String shown = message;
            runOnUiThread(() -> toast(shown));
        }).start();
    }

    private void goBack() {
        if (backStack.isEmpty()) {
            finish();
            return;
        }
        String[] state = backStack.pop();
        renderFile(new File(state[0]), Integer.parseInt(state[1]));
    }

    @Override
    public void onBackPressed() {
        if (!backStack.isEmpty()) {
            goBack();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ small helpers

    /** The class or method token on a line, in a shape the index understands. */
    private String symbolAt(File file, int line) {
        String text = SmaliIndex.lineAt(file, line);
        if (text.isEmpty()) return null;
        java.util.regex.Matcher method = java.util.regex.Pattern
                .compile("L([a-zA-Z0-9_$/]+);->([a-zA-Z0-9_$<>]+)\\(").matcher(text);
        if (method.find()) return "L" + method.group(1) + ";->" + method.group(2) + "(";
        java.util.regex.Matcher cls = java.util.regex.Pattern
                .compile("L([a-zA-Z0-9_$/]+);").matcher(text);
        if (cls.find()) return "L" + cls.group(1) + ";";
        return null;
    }

    private View hitRow(SmaliIndex.Hit hit, Runnable action) {
        TextView row = new TextView(this);
        String where = hit.file == null ? "" : hit.file.getName();
        row.setText(hit.line > 0 ? where + ":" + hit.line + "  " + hit.text : hit.text);
        row.setTextSize(11.5f);
        row.setTypeface(Typeface.MONOSPACE);
        row.setTextColor(TEXT);
        row.setBackground(rounded(SURFACE, LINE));
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        row.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView card(String text, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(11.5f);
        view.setTextColor(color);
        view.setPadding(dp(4), dp(6), dp(4), dp(4));
        return view;
    }

    private android.graphics.drawable.GradientDrawable rounded(int fill, int stroke) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(12));
        shape.setStroke(Math.max(1, dp(1)), stroke);
        return shape;
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
