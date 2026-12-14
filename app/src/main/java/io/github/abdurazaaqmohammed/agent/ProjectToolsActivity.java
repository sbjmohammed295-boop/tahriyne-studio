package io.github.abdurazaaqmohammed.agent;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * Read-only analysis tools for the open decompiled project: stats, find usages,
 * go to definition, outline, diff against the last save, obfuscation report and
 * update-gate report. Nothing here edits an APK.
 */
public class ProjectToolsActivity extends BaseActivity {

    private static final int MAX_FILES = 20000;
    private static final int MAX_HITS = 120;
    private static final long MAX_TEXT = 2L * 1024 * 1024;

    private File project;
    private EditText symbolField;
    private TextView status;
    private LinearLayout results;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String dir = AssistantProject.dir(this);
        project = dir == null || dir.isEmpty() ? null : new File(dir);

        LinearLayout rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setFitsSystemWindows(true);
        int p = dp(12);

        TextView title = new TextView(this);
        title.setText(R.string.tools_title);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(p, dp(10), p, 0);
        rootView.addView(title);

        TextView sub = new TextView(this);
        sub.setText(project == null ? getString(R.string.tools_no_project) : project.getAbsolutePath());
        sub.setTextSize(11f);
        sub.setAlpha(0.8f);
        sub.setPadding(p, dp(2), p, dp(6));
        rootView.addView(sub);

        symbolField = new EditText(this);
        symbolField.setHint(R.string.tools_symbol_hint);
        symbolField.setTextSize(13f);
        symbolField.setSingleLine(true);
        symbolField.setInputType(InputType.TYPE_CLASS_TEXT);
        symbolField.setPadding(dp(8), 0, dp(8), 0);
        rootView.addView(symbolField, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout grid1 = row();
        grid1.addView(btn(R.string.tools_find_usages, v -> findUsages()), weight());
        grid1.addView(btn(R.string.tools_definition, v -> goToDefinition()), weight());
        rootView.addView(grid1);

        LinearLayout grid2 = row();
        grid2.addView(btn(R.string.tools_outline, v -> outline()), weight());
        grid2.addView(btn(R.string.tools_diff, v -> diff()), weight());
        rootView.addView(grid2);

        LinearLayout grid3 = row();
        grid3.addView(btn(R.string.tools_stats, v -> stats()), weight());
        grid3.addView(btn(R.string.tools_obf, v -> obfuscation()), weight());
        rootView.addView(grid3);

        LinearLayout grid4 = row();
        grid4.addView(btn(R.string.tools_update_gate, v -> updateGate()), weight());
        grid4.addView(btn(R.string.tools_clear, v -> clear()), weight());
        rootView.addView(grid4);

        LinearLayout grid5 = row();
        grid5.addView(btn(R.string.tools_rename, v -> askRename()), weight());
        grid5.addView(btn(R.string.tools_undo_rename, v -> undoRename()), weight());
        rootView.addView(grid5);

        status = new TextView(this);
        status.setTextSize(11f);
        status.setPadding(p, dp(4), p, dp(2));
        rootView.addView(status);

        ScrollView sv = new ScrollView(this);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setPadding(p, 0, p, dp(12));
        sv.addView(results, new LinearLayout.LayoutParams(-1, -2));
        rootView.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(rootView);
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        l.setPadding(0, dp(4), 0, 0);
        return l;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.rightMargin = dp(6);
        return lp;
    }

    private MaterialButton btn(int text, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(11.5f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setOnClickListener(l);
        return b;
    }

    private void clear() {
        results.removeAllViews();
        status.setText("");
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12f);
        t.setTextIsSelectable(true);
        t.setPadding(0, dp(4), 0, dp(4));
        results.addView(t);
    }

    private void head(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(10), 0, dp(4));
        results.addView(t);
    }

    private void hitRow(final String path, final int line, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(11.5f);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(dp(6), dp(6), dp(6), dp(6));
        t.setOnClickListener(v -> openAt(path, line));
        results.addView(t);
        View sep = new View(this);
        sep.setBackgroundColor(0x14808080);
        results.addView(sep, new LinearLayout.LayoutParams(-1, 1));
    }

    private void openAt(String path, int line) {
        Intent i = new Intent(this, ProjectBrowserActivity.class);
        i.putExtra("dir", project == null ? null : project.getAbsolutePath());
        i.putExtra("open_file", path);
        i.putExtra("open_line", line);
        startActivity(i);
    }

    private boolean ready() {
        if (project == null || !project.isDirectory()) {
            status.setText(R.string.tools_no_project);
            return false;
        }
        return true;
    }

    // ---------- tools ----------

    private void stats() {
        if (!ready()) return;
        clear();
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            int java = 0, smali = 0, xml = 0, png = 0, dex = 0;
            int classes = 0, methods = 0, strings = 0;
            long bytes = 0;
            for (File f : files) {
                bytes += f.length();
                String n = f.getName().toLowerCase();
                if (n.endsWith(".java")) java++;
                else if (n.endsWith(".smali")) smali++;
                else if (n.endsWith(".xml")) xml++;
                else if (n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".jpg")) png++;
                else if (n.endsWith(".dex")) dex++;
            }
            for (File f : files) {
                String n = f.getName().toLowerCase();
                if (!(n.endsWith(".java") || n.endsWith(".smali") || n.endsWith(".xml"))) continue;
                String text = read(f);
                if (text == null) continue;
                if (n.endsWith(".java") || n.endsWith(".smali")) {
                    classes += count(text, CLASS_RE);
                    methods += count(text, METHOD_RE);
                }
                if (n.equals("strings.xml")) strings += count(text, STRING_RE);
            }
            final String out = getString(R.string.tools_stats_body, files.size(), java, smali, xml, png, dex,
                    human(bytes), classes, methods, strings);
            runOnUiThread(() -> {
                status.setText("");
                head(getString(R.string.tools_stats));
                note(out);
            });
        }).start();
    }

    private void findUsages() {
        if (!ready()) return;
        final String q = symbolField.getText().toString().trim();
        if (q.isEmpty()) {
            status.setText(R.string.tools_need_symbol);
            return;
        }
        clear();
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            final List<String[]> hits = new ArrayList<>();
            for (File f : files) {
                if (hits.size() >= MAX_HITS) break;
                if (!isText(f)) continue;
                String text = read(f);
                if (text == null || !text.contains(q)) continue;
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length && hits.size() < MAX_HITS; i++) {
                    if (lines[i].contains(q)) {
                        String trimmed = lines[i].trim();
                        if (trimmed.length() > 160) trimmed = trimmed.substring(0, 160) + "...";
                        hits.add(new String[]{f.getPath(), String.valueOf(i + 1),
                                rel(f) + ":" + (i + 1) + "  " + trimmed});
                    }
                }
            }
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_hits, hits.size()));
                head(getString(R.string.tools_find_usages) + ": " + q);
                if (hits.isEmpty()) note(getString(R.string.tools_no_hits));
                for (String[] h : hits) hitRow(h[0], Integer.parseInt(h[1]), h[2]);
            });
        }).start();
    }

    private void goToDefinition() {
        if (!ready()) return;
        final String q = symbolField.getText().toString().trim();
        if (q.isEmpty()) {
            status.setText(R.string.tools_need_symbol);
            return;
        }
        clear();
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            final List<String[]> hits = new ArrayList<>();
            Pattern decl = Pattern.compile(
                    "(class|interface|enum|record)\\s+" + Pattern.quote(q) + "\\b"
                            + "|\\.class\\s+[^\\n]*/" + Pattern.quote(q) + ";");
            for (File f : files) {
                if (hits.size() >= 20) break;
                if (!isText(f)) continue;
                String text = read(f);
                if (text == null) continue;
                if (!decl.matcher(text).find()) continue;
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length && hits.size() < 20; i++) {
                    if (decl.matcher(lines[i]).find()) {
                        hits.add(new String[]{f.getPath(), String.valueOf(i + 1),
                                rel(f) + ":" + (i + 1) + "  " + lines[i].trim()});
                    }
                }
            }
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_hits, hits.size()));
                head(getString(R.string.tools_definition) + ": " + q);
                if (hits.isEmpty()) note(getString(R.string.tools_no_def));
                for (String[] h : hits) hitRow(h[0], Integer.parseInt(h[1]), h[2]);
            });
        }).start();
    }

    private void outline() {
        if (!ready()) return;
        final String open = AssistantProject.openFile(this);
        if (open == null || open.isEmpty()) {
            status.setText(R.string.tools_no_open_file);
            return;
        }
        clear();
        final File f = new File(open);
        new Thread(() -> {
            String text = read(f);
            if (text == null) {
                runOnUiThread(() -> status.setText(R.string.tools_read_failed));
                return;
            }
            final List<String[]> items = new ArrayList<>();
            String[] lines = text.split("\n", -1);
            Pattern p = Pattern.compile(
                    "^\\s*(?:(?:public|private|protected|static|final|abstract|synchronized|native)\\s+)*"
                            + "(?:class|interface|enum)\\s+(\\w+)"
                            + "|^\\s*(?:(?:public|private|protected|static|final|abstract|synchronized|native)\\s+)+"
                            + "[\\w<>\\[\\],. ]+\\s+(\\w+)\\s*\\([^;]*$"
                            + "|^\\s*\\.method\\s+[^\\n]*?([\\w$<>]+)\\([^\\n]*$");
            for (int i = 0; i < lines.length && items.size() < 300; i++) {
                Matcher m = p.matcher(lines[i]);
                if (m.find()) {
                    String name = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
                    if (name == null || name.isEmpty()) continue;
                    items.add(new String[]{String.valueOf(i + 1), name + "   (line " + (i + 1) + ")"});
                }
            }
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_items, items.size()));
                head(getString(R.string.tools_outline) + ": " + rel(f));
                if (items.isEmpty()) note(getString(R.string.tools_no_outline));
                for (String[] it : items) hitRow(f.getPath(), Integer.parseInt(it[0]), it[1]);
            });
        }).start();
    }

    private void diff() {
        final String open = AssistantProject.openFile(this);
        if (open == null || open.isEmpty()) {
            status.setText(R.string.tools_no_open_file);
            return;
        }
        clear();
        final File f = new File(open);
        final File bak = new File(open + ".bak");
        new Thread(() -> {
            String now = read(f);
            String before = bak.isFile() ? read(bak) : null;
            runOnUiThread(() -> {
                head(getString(R.string.tools_diff) + ": " + rel(f));
                if (before == null) {
                    note(getString(R.string.tools_no_backup));
                    return;
                }
                String d = lineDiff(before, now == null ? "" : now);
                note(d);
            });
        }).start();
    }

    private void obfuscation() {
        if (!ready()) return;
        clear();
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            int classes = 0, shortNames = 0, encryptedCandidates = 0;
            List<String> shortSample = new ArrayList<>();
            List<String> decryptors = new ArrayList<>();
            Pattern cls = Pattern.compile("(?m)^\\s*(?:public\\s+)?(?:final\\s+)?class\\s+(\\w+)");
            Pattern smaliCls = Pattern.compile("(?m)^\\.class\\s+[^\\n]*/([\\w$]+);");
            Pattern shortName = Pattern.compile("^[a-z]{1,2}$|^[a-zA-Z]{1,2}\\d?$");
            Pattern xorish = Pattern.compile("\\^|Base64|decode|decrypt|charAt\\(\\s*\\w+\\s*\\)", Pattern.CASE_INSENSITIVE);
            for (File f : files) {
                String n = f.getName().toLowerCase();
                if (!(n.endsWith(".java") || n.endsWith(".smali"))) continue;
                String text = read(f);
                if (text == null) continue;
                Matcher m = n.endsWith(".java") ? cls.matcher(text) : smaliCls.matcher(text);
                while (m.find()) {
                    classes++;
                    String name = m.group(1);
                    if (shortName.matcher(name).matches()) {
                        shortNames++;
                        if (shortSample.size() < 12) shortSample.add(name);
                    }
                }
                if (n.endsWith(".java")) {
                    String[] lines = text.split("\n", -1);
                    for (int i = 0; i < lines.length; i++) {
                        String l = lines[i];
                        if (!l.contains("static") || !l.contains("(")) continue;
                        if (!xorish.matcher(l).find()) continue;
                        String low = l.toLowerCase();
                        if (low.contains("decrypt") || low.contains("decode")) {
                            encryptedCandidates++;
                            if (decryptors.size() < 10) {
                                decryptors.add(rel(f) + ":" + (i + 1) + "  " + l.trim());
                            }
                        }
                    }
                }
            }
            final String body = getString(R.string.tools_obf_body, classes, shortNames, encryptedCandidates);
            runOnUiThread(() -> {
                status.setText("");
                head(getString(R.string.tools_obf));
                note(body);
                if (!shortSample.isEmpty()) note(getString(R.string.tools_obf_sample, String.join(", ", shortSample)));
                if (!decryptors.isEmpty()) {
                    head(getString(R.string.tools_obf_decryptors));
                    for (String d : decryptors) note(d);
                }
                note(getString(R.string.tools_obf_note));
            });
        }).start();
    }

    private void updateGate() {
        if (!ready()) return;
        clear();
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            final List<String> hits = new ArrayList<>();
            Pattern gate = Pattern.compile(
                    "AppUpdateManager|inAppUpdate|updateApp|forceUpdate|ForceUpdate|UPDATE_REQUIRED"
                            + "|PlayCore|appUpdateManager|minimumVersion|versionCode\\s*[<>]",
                    Pattern.CASE_INSENSITIVE);
            for (File f : files) {
                if (hits.size() >= 40) break;
                String n = f.getName().toLowerCase();
                if (!(n.endsWith(".java") || n.endsWith(".smali") || n.endsWith(".xml"))) continue;
                String text = read(f);
                if (text == null) continue;
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length && hits.size() < 40; i++) {
                    if (gate.matcher(lines[i]).find()) {
                        String t = lines[i].trim();
                        if (t.length() > 140) t = t.substring(0, 140) + "...";
                        hits.add(rel(f) + ":" + (i + 1) + "  " + t);
                    }
                }
            }
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_hits, hits.size()));
                head(getString(R.string.tools_update_gate));
                if (hits.isEmpty()) note(getString(R.string.tools_no_gate));
                for (String h : hits) note(h);
                note(getString(R.string.tools_gate_scope));
            });
        }).start();
    }

    /** Renames a class or string inside the project copy: preview first, backups kept, undo available. */
    private void askRename() {
        if (!ready()) return;
        final String from = symbolField.getText().toString().trim();
        if (from.isEmpty()) {
            status.setText(R.string.tools_need_symbol);
            return;
        }
        final EditText in = new EditText(this);
        in.setText(from);
        in.setTextSize(13f);
        in.setSingleLine(true);
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.tools_rename_title, from))
                .setView(in)
                .setPositiveButton(R.string.tools_rename_preview, (d, w) -> {
                    String to = in.getText().toString().trim();
                    if (!to.matches("[A-Za-z_$][\\w$]*")) {
                        status.setText(R.string.tools_rename_bad);
                        return;
                    }
                    previewRename(from, to);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void previewRename(final String from, final String to) {
        clear();
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            final List<File> affected = new ArrayList<>();
            int total = 0;
            Pattern word = Pattern.compile("\\b" + Pattern.quote(from) + "\\b");
            for (File f : files) {
                if (!isText(f)) continue;
                String text = read(f);
                if (text == null) continue;
                Matcher m = word.matcher(text);
                int n = 0;
                while (m.find()) n++;
                if (n > 0) {
                    affected.add(f);
                    total += n;
                }
            }
            final int hits = total;
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_hits, hits));
                head(getString(R.string.tools_rename_title, from) + " -> " + to);
                if (hits == 0) {
                    note(getString(R.string.tools_no_hits));
                    return;
                }
                for (File f : affected) note(rel(f));
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.tools_rename)
                        .setMessage(getString(R.string.tools_rename_msg, hits, affected.size()))
                        .setPositiveButton(R.string.tools_rename_apply, (d, w) -> applyRename(affected, from, to))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        }).start();
    }

    private void applyRename(final List<File> affected, final String from, final String to) {
        status.setText(R.string.tools_working);
        new Thread(() -> {
            int changed = 0;
            Pattern word = Pattern.compile("\\b" + Pattern.quote(from) + "\\b");
            for (File f : affected) {
                String text = read(f);
                if (text == null) continue;
                String out = word.matcher(text).replaceAll(Matcher.quoteReplacement(to));
                if (out.equals(text)) continue;
                if (!backup(f)) continue;
                write(f, out);
                changed++;
                File renamed = new File(f.getParentFile(), f.getName().equals(from + ".java") ? to + ".java"
                        : f.getName().equals(from + ".smali") ? to + ".smali" : f.getName());
                if (!renamed.equals(f) && !renamed.exists()) {
                    if (f.renameTo(renamed)) backup(renamed);
                }
            }
            final int n = changed;
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_rename_done, n));
                note(getString(R.string.tools_rename_done, n));
                note(getString(R.string.tools_rename_undo_hint));
            });
        }).start();
    }

    private void undoRename() {
        if (!ready()) return;
        status.setText(R.string.tools_working);
        new Thread(() -> {
            List<File> files = new ArrayList<>();
            walk(project, files);
            int restored = 0;
            for (File f : files) {
                if (!f.getName().endsWith(".bak2")) continue;
                File original = new File(f.getPath().substring(0, f.getPath().length() - 5));
                String text = read(f);
                if (text == null) continue;
                write(original, text);
                f.delete();
                restored++;
            }
            final int n = restored;
            runOnUiThread(() -> {
                status.setText(getString(R.string.tools_undo_done, n));
                note(getString(R.string.tools_undo_done, n));
            });
        }).start();
    }

    private static boolean backup(File f) {
        File bak = new File(f.getPath() + ".bak2");
        try (FileInputStream in = new FileInputStream(f);
             FileOutputStream out = new FileOutputStream(bak)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void write(File f, String text) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    // ---------- helpers ----------

    private static final Pattern CLASS_RE = Pattern.compile("(?m)^\\s*(?:public\\s+)?(?:final\\s+)?(?:class|interface|enum)\\s+\\w+");
    private static final Pattern METHOD_RE = Pattern.compile("(?m)^\\s*(?:public|private|protected|static|final|abstract|synchronized|native|\\s)+[\\w<>\\[\\],.]+\\s+\\w+\\s*\\([^;]*\\)\\s*\\{");
    private static final Pattern STRING_RE = Pattern.compile("<string\\s+name=");

    private static int count(String text, Pattern p) {
        Matcher m = p.matcher(text);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    private void walk(File dir, List<File> out) {
        if (out.size() >= MAX_FILES) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (out.size() >= MAX_FILES) return;
            if (k.isDirectory()) walk(k, out);
            else out.add(k);
        }
    }

    private static boolean isText(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".java") || n.endsWith(".smali") || n.endsWith(".xml") || n.endsWith(".json")
                || n.endsWith(".txt") || n.endsWith(".gradle") || n.endsWith(".properties") || n.endsWith(".kt");
    }

    private static String read(File f) {
        if (!f.isFile() || f.length() > MAX_TEXT) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = 0;
            while (n < buf.length) {
                int r = in.read(buf, n, buf.length - n);
                if (r <= 0) break;
                n += r;
            }
            return new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private String rel(File f) {
        String base = project == null ? "" : project.getAbsolutePath();
        String p = f.getAbsolutePath();
        return p.startsWith(base) ? p.substring(Math.min(base.length() + 1, p.length())) : p;
    }

    /** Simple line diff: common lines kept, changed blocks shown with - and +. */
    private static String lineDiff(String before, String after) {
        String[] a = before.split("\n", -1);
        String[] b = after.split("\n", -1);
        int n = Math.min(a.length, 1200), m = Math.min(b.length, 1200);
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a[i].equals(b[j]) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        StringBuilder sb = new StringBuilder();
        int i = 0, j = 0, shown = 0;
        while (i < n && j < m && shown < 400) {
            if (a[i].equals(b[j])) {
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                sb.append("- ").append(a[i]).append('\n');
                i++;
                shown++;
            } else {
                sb.append("+ ").append(b[j]).append('\n');
                j++;
                shown++;
            }
        }
        while (i < n && shown < 400) {
            sb.append("- ").append(a[i++]).append('\n');
            shown++;
        }
        while (j < m && shown < 400) {
            sb.append("+ ").append(b[j++]).append('\n');
            shown++;
        }
        return sb.length() == 0 ? "(no differences)" : sb.toString();
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
