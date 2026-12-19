package io.github.abdurazaaqmohammed.agent;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import androidx.appcompat.app.AlertDialog;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * Plain, fast browser for a decompiled project: folders and files, open a text file, edit it, save
 * it, search the whole project, and hand the open file to the assistant.
 */
public class ProjectBrowserActivity extends BaseActivity {

    private static final int MAX_SEARCH_HITS = 200;
    private static final long MAX_EDIT_BYTES = 4L * 1024 * 1024;

    private File root;
    private File current;
    private String query = "";

    private TextView pathLabel;
    private LinearLayout list;
    private ScrollView listScroll;
    private LinearLayout searchResults;
    private ScrollView searchScroll;
    private EditText searchField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String dir = getIntent().getStringExtra("dir");
        if (dir == null || dir.isEmpty()) dir = AssistantProject.dir(this);
        root = dir == null || dir.isEmpty() ? null : new File(dir);

        LinearLayout rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setFitsSystemWindows(true);
        int p = dp(12);

        TextView title = new TextView(this);
        title.setText(R.string.agent_project_title);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(p, dp(10), p, 0);
        rootView.addView(title);

        pathLabel = new TextView(this);
        // The project name sits on the same reading edge as the rows; the path text stays LTR.
        pathLabel.setTextDirection(View.TEXT_DIRECTION_LTR);
        pathLabel.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        pathLabel.setTextSize(12f);
        pathLabel.setAlpha(0.8f);
        pathLabel.setPadding(p, dp(2), p, dp(6));
        rootView.addView(pathLabel);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(p, 0, p, dp(6));
        // The row of buttons follows the screen: in Arabic the first one sits on the right.
        tools.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        tools.addView(small(getString(R.string.agent_project_up), v -> up()),
                new LinearLayout.LayoutParams(0, dp(42), 1f));
        MaterialButton askBtn = small(getString(R.string.agent_project_ask), v -> askAboutOpenFile());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        alp.leftMargin = dp(6);
        tools.addView(askBtn, alp);
        MaterialButton javaBtn = small(getString(R.string.agent_project_java), v -> explainHeavy());
        LinearLayout.LayoutParams jlp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        jlp.leftMargin = dp(6);
        tools.addView(javaBtn, jlp);
        rootView.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        searchField = new EditText(this);
        searchField.setHint(R.string.agent_project_search_hint);
        searchField.setTextSize(13f);
        searchField.setSingleLine(true);
        searchField.setInputType(InputType.TYPE_CLASS_TEXT);
        searchField.setPadding(dp(8), 0, dp(8), 0);
        rootView.addView(searchField, new LinearLayout.LayoutParams(-1, -2));

        listScroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(p, dp(4), p, dp(12));
        listScroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        rootView.addView(listScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        searchScroll = new ScrollView(this);
        searchResults = new LinearLayout(this);
        searchResults.setOrientation(LinearLayout.VERTICAL);
        searchResults.setPadding(p, dp(4), p, dp(12));
        searchScroll.addView(searchResults, new ViewGroup.LayoutParams(-1, -2));
        searchScroll.setVisibility(View.GONE);
        rootView.addView(searchScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(rootView);

        searchField.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                if (query.isEmpty()) {
                    searchScroll.setVisibility(View.GONE);
                    listScroll.setVisibility(View.VISIBLE);
                } else {
                    runSearch();
                }
            }

            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }
        });

        String openPath = getIntent() == null ? null : getIntent().getStringExtra("open_file");
        int openLine = getIntent() == null ? 0 : getIntent().getIntExtra("open_line", 0);
        if (openPath != null && !openPath.isEmpty()) {
            File of = new File(openPath);
            if (of.isFile()) {
                openFile(of, openLine);
                return;
            }
        }

        if (root == null || !root.isDirectory()) {
            pathLabel.setText(R.string.agent_project_none);
            MaterialButton open = small(getString(R.string.agent_project_open_apk), v -> finish());
            list.addView(open);
            return;
        }
        current = root;
        showDir();
    }

    private MaterialButton small(String text, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setOnClickListener(l);
        return b;
    }

    private void up() {
        if (current == null || root == null) return;
        File parent = current.getParentFile();
        if (parent != null && parent.getPath().startsWith(root.getPath())) {
            current = parent;
            showDir();
        } else {
            finish();
        }
    }

    private void showDir() {
        listScroll.setVisibility(View.VISIBLE);
        searchScroll.setVisibility(View.GONE);
        list.removeAllViews();
        if (current == null) return;
        pathLabel.setText(relative(current));

        File[] files = current.listFiles();
        List<File> dirs = new ArrayList<>();
        List<File> plain = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) dirs.add(f);
                else plain.add(f);
            }
        }
        dirs.sort(Comparator.comparing(f -> f.getName().toLowerCase(Locale.US)));
        plain.sort(Comparator.comparing(f -> f.getName().toLowerCase(Locale.US)));

        for (File d : dirs) list.addView(row(d.getName() + "/", getString(R.string.folder), v -> {
            current = d;
            showDir();
        }));
        for (File f : plain) {
            list.addView(row(f.getName(), human(f.length()) + "  " + getString(R.string.agent_project_tap_open), v -> openFile(f)));
        }
        if (dirs.isEmpty() && plain.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.agent_project_empty);
            empty.setTextSize(13f);
            empty.setPadding(dp(4), dp(12), dp(4), dp(4));
            list.addView(empty);
        }
    }

    private View row(String name, String sub, View.OnClickListener click) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(10), dp(4), dp(10));
        box.setMinimumHeight(dp(52));
        TextView n = new TextView(this);
        n.setText(name);
        // The row mirrors with the screen, the name itself stays left to right.
        n.setTextDirection(View.TEXT_DIRECTION_LTR);
        n.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        n.setTextSize(13f);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        box.addView(n);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextDirection(View.TEXT_DIRECTION_LTR);
        s.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        s.setTextSize(11f);
        s.setAlpha(0.7f);
        box.addView(s);
        box.setOnClickListener(click);
        return box;
    }

    /** The search currently walking the project; a newer keystroke cancels it. */
    private volatile java.util.concurrent.atomic.AtomicBoolean activeSearch;

    private void runSearch() {
        listScroll.setVisibility(View.GONE);
        searchScroll.setVisibility(View.VISIBLE);
        searchResults.removeAllViews();
        if (root == null) return;
        final String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return;
        java.util.concurrent.atomic.AtomicBoolean previous = activeSearch;
        if (previous != null) previous.set(true);
        final java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean(false);
        activeSearch = cancel;
        TextView working = new TextView(this);
        working.setText(R.string.agent_project_searching);
        working.setTextSize(12f);
        searchResults.addView(working);

        Guard.thread(this, "متصفّح المشروع", () -> {
            long started = android.os.SystemClock.elapsedRealtime();
            final java.util.List<io.github.abdurazaaqmohammed.feature.search.DeepSearch.Hit> hits =
                    io.github.abdurazaaqmohammed.feature.search.DeepSearch.searchProject(root, q, MAX_SEARCH_HITS, cancel);
            final long elapsed = android.os.SystemClock.elapsedRealtime() - started;
            if (cancel.get()) return;
            runOnUiThread(() -> {
                if (cancel.get()) return;
                searchResults.removeAllViews();
                TextView head = new TextView(this);
                head.setText(getString(R.string.agent_project_hits_ranked, hits.size(), elapsed));
                head.setTextSize(12f);
                head.setAlpha(0.8f);
                searchResults.addView(head);
                for (io.github.abdurazaaqmohammed.feature.search.DeepSearch.Hit hit : hits) {
                    String title = hit.line > 0 ? hit.display + ":" + hit.line : hit.display;
                    String sub = io.github.abdurazaaqmohammed.feature.search.DeepSearch.label(hit.kind)
                            + "  " + hit.context;
                    searchResults.addView(row(title, sub, v -> openFile(new File(hit.path), hit.line)));
                }
                if (hits.isEmpty()) {
                    TextView none = new TextView(this);
                    none.setText(R.string.agent_project_no_hits);
                    none.setTextSize(13f);
                    none.setPadding(dp(4), dp(12), dp(4), dp(4));
                    searchResults.addView(none);
                }
            });
        });
    }

    private String relative(File f) {
        if (root == null) return "";
        try {
            String rel = root.toPath().relativize(f.toPath()).toString();
            return rel.isEmpty() ? root.getName() : rel;
        } catch (Exception e) {
            return f.getName();
        }
    }

    private void openFile(File f) {
        openFile(f, 0);
    }

    private void openFile(File f, int gotoLine) {
        if (f.length() > MAX_EDIT_BYTES) {
            Toast.makeText(this, R.string.agent_project_too_big, Toast.LENGTH_LONG).show();
            return;
        }
        final String text;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = 0;
            while (n < buf.length) {
                int r = in.read(buf, n, buf.length - n);
                if (r <= 0) break;
                n += r;
            }
            text = new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        AssistantProject.setOpenFile(this, f.getPath());
        // The assistant reads what he is looking at through this bridge. Without it, a file open in the
        // project browser looked like "no file is open" and the assistant asked him to open one.
        OpenFileBridge.publish(f.getPath(), text);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        final TextView gutter = new TextView(this);
        gutter.setTypeface(Typeface.MONOSPACE);
        gutter.setTextSize(11f);
        gutter.setTextColor(0xFF9E9E9E);
        gutter.setGravity(Gravity.TOP | Gravity.END);
        gutter.setPadding(dp(4), dp(8), dp(6), dp(8));
        final ScrollView gutterScroll = new ScrollView(this);
        gutterScroll.setVerticalScrollBarEnabled(false);
        gutterScroll.setFocusable(false);
        gutterScroll.addView(gutter);

        final EditText editor = new EditText(this);
        editor.setText(text);
        editor.setTextSize(11f);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setPadding(dp(6), dp(8), dp(6), dp(8));
        editor.setBackground(null);

        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        codeRow.addView(gutterScroll, new LinearLayout.LayoutParams(dp(46), dp(360)));
        codeRow.addView(editor, new LinearLayout.LayoutParams(0, dp(360), 1f));
        box.addView(codeRow);

        final boolean[] wrapped = {true};
        updateGutter(gutter, editor.getText());
        editor.setOnScrollChangeListener((v, sx, sy, ox, oy) -> gutterScroll.scrollTo(0, sy));
        highlight(editor.getText());

        final Runnable[] hi = new Runnable[1];
        hi[0] = () -> {
            highlight(editor.getText());
            updateGutter(gutter, editor.getText());
        };
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                editor.removeCallbacks(hi[0]);
                editor.postDelayed(hi[0], 350);
            }
        });

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        MaterialButton wrapBtn = smallButton(wrapped[0] ? R.string.agent_project_nowrap : R.string.agent_project_wrap);
        wrapBtn.setOnClickListener(v -> {
            wrapped[0] = !wrapped[0];
            editor.setHorizontallyScrolling(!wrapped[0]);
            wrapBtn.setText(wrapped[0] ? R.string.agent_project_nowrap : R.string.agent_project_wrap);
        });
        MaterialButton gotoBtn = smallButton(R.string.agent_project_goto);
        gotoBtn.setOnClickListener(v -> askLine(editor));
        tools.addView(wrapBtn);
        tools.addView(gotoBtn);
        box.addView(tools);

        MaterialButton ask = new MaterialButton(this);
        ask.setText(R.string.agent_project_ask_file);
        ask.setAllCaps(false);
        ask.setTextSize(12f);
        // Leaving the dialog for the assistant used to drop the edit: the text lived only in
        // this EditText and nothing wrote it back unless the Save button was tapped. Write it
        // first, so asking about the code the user just changed asks about the changed code.
        final boolean[] committed = {false};
        final Runnable commit = () -> {
            if (committed[0]) return;
            committed[0] = true;
            String now = editor.getText().toString();
            if (!now.equals(text)) save(f, now);
        };
        ask.setOnClickListener(v -> {
            commit.run();
            askAboutFile(f);
        });
        box.addView(ask);

        if (gotoLine > 0) {
            Editable e = editor.getText();
            int off = 0;
            for (int i = 1; i < gotoLine; i++) {
                int nl = android.text.TextUtils.indexOf(e, '\n', off);
                if (nl < 0) break;
                off = nl + 1;
            }
            editor.setSelection(Math.min(off, e.length()));
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(relative(f))
                .setView(box)
                .setPositiveButton(R.string.agent_project_save, (d, w) -> {
                    committed[0] = true;
                    save(f, editor.getText().toString());
                })
                .setNeutralButton(R.string.agent_project_ask_file, (d, w) -> {
                    commit.run();
                    askAboutFile(f);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        // Back, a tap outside, or Cancel: keep the edit instead of throwing it away.
        dialog.setOnDismissListener(d -> commit.run());
        dialog.show();
    }

    private void askAboutFile(File f) {
        AssistantProject.setOpenFile(this, f.getPath());
        android.content.Intent i = new android.content.Intent(this, AiAgentActivity.class);
        i.putExtra(AiAgentActivity.EXTRA_ATTACH_FILE, f.getPath());
        startActivity(i);
    }

    private MaterialButton smallButton(int text) {
        MaterialButton b = new MaterialButton(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(11f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(2), dp(10), dp(2));
        return b;
    }

    private void askLine(EditText editor) {
        final EditText num = new EditText(this);
        num.setInputType(InputType.TYPE_CLASS_NUMBER);
        num.setHint(R.string.agent_project_goto_hint);
        num.setTextSize(13f);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.agent_project_goto)
                .setView(num)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    int line;
                    try {
                        line = Integer.parseInt(num.getText().toString().trim());
                    } catch (Exception e) {
                        return;
                    }
                    Editable e = editor.getText();
                    int off = 0;
                    for (int i = 1; i < line; i++) {
                        int nl = android.text.TextUtils.indexOf(e, '\n', off);
                        if (nl < 0) break;
                        off = nl + 1;
                    }
                    editor.setSelection(Math.min(off, e.length()));
                    editor.requestFocus();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateGutter(TextView gutter, Editable e) {
        int lines = 1;
        for (int i = 0; i < e.length(); i++) if (e.charAt(i) == '\n') lines++;
        StringBuilder sb = new StringBuilder(lines * 3);
        for (int i = 1; i <= lines; i++) {
            sb.append(i);
            if (i < lines) sb.append('\n');
        }
        gutter.setText(sb);
    }

    private void highlight(Editable e) {
        if (e == null || e.length() > 200000) return;
        for (android.text.style.ForegroundColorSpan s
                : e.getSpans(0, e.length(), android.text.style.ForegroundColorSpan.class)) {
            e.removeSpan(s);
        }
        String t = e.toString();
        applySpans(e, t, java.util.regex.Pattern.compile("(?m)(//[^\n]*|/\\*[\\s\\S]*?\\*/)"), 0xFF8A8A8A);
        applySpans(e, t, java.util.regex.Pattern.compile("\"[^\"\n]*\""), 0xFF2E7D32);
        applySpans(e, t, java.util.regex.Pattern.compile(
                "\\b(public|private|protected|static|final|class|interface|extends|implements|return|new|if|else|for|while|try|catch|import|package|void|int|boolean|true|false|null)\\b"),
                0xFF1565C0);
    }

    private void applySpans(Editable e, String text, java.util.regex.Pattern p, int color) {
        java.util.regex.Matcher m = p.matcher(text);
        int n = 0;
        while (m.find() && n++ < 3000) {
            e.setSpan(new android.text.style.ForegroundColorSpan(color), m.start(), m.end(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private void save(File f, String content) {
        try {
            if (f.isFile()) {
                File bak = new File(f.getPath() + ".bak");
                try (FileInputStream in = new FileInputStream(f);
                     FileOutputStream out = new FileOutputStream(bak)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
        } catch (Exception ignored) {
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            OpenFileBridge.publish(f.getPath(), content);
            Toast.makeText(this, getString(R.string.agent_project_saved, relative(f)), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            AgentLog.logThrowable(this, "project_save", e);
        }
    }

    private void askAboutOpenFile() {
        String open = AssistantProject.openFile(this);
        android.content.Intent i = new android.content.Intent(this, AiAgentActivity.class);
        if (open != null && !open.isEmpty()) i.putExtra(AiAgentActivity.EXTRA_ATTACH_FILE, open);
        startActivity(i);
    }

    private void explainHeavy() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.agent_project_java)
                .setMessage(R.string.agent_project_java_msg)
                .setPositiveButton(R.string.agent_project_java_start, (d, w) -> {
                    android.content.Intent i = new android.content.Intent(this, AiAgentActivity.class);
                    i.putExtra(AiAgentActivity.EXTRA_HEAVY_JAVA, true);
                    startActivity(i);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
