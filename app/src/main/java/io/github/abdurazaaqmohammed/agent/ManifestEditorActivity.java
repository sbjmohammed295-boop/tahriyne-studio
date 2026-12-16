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
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.mcp.McpPathPolicy;
import io.github.abdurazaaqmohammed.mcp.McpPrefs;
import io.github.abdurazaaqmohammed.mcp.McpToolContext;
import io.github.abdurazaaqmohammed.mcp.McpToolRegistry;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.util.text.AxmlCodec;
import io.github.abdurazaaqmohammed.util.text.TextDiffEngine;

/** Opens AndroidManifest.xml of an APK as readable XML, shows its key facts, and writes edits back. */
public class ManifestEditorActivity extends BaseActivity implements AssistantContext.Navigation {

    private EditText pathField;
    private EditText editor;
    private TextView info;
    private LinearLayout attrsBox;
    private TextView status;
    private McpToolRegistry registry;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private String session;
    private String openedSource;
    /** The session's working copy of the APK; the original file is never modified. */
    private String workApk;
    private int openRevision;
    /** Non-null when the loaded manifest cannot be written back safely; the reason is shown instead. */
    private String writeBlocked;

    @Override public AssistantContext assistantContext() {
        if (openedSource == null || editor == null) return null;
        return AssistantContext.captureText("AndroidManifest.xml", editor.getText(), editor.getSelectionStart(), editor.getSelectionEnd())
                .withSource(openedSource + "!/AndroidManifest.xml");
    }

    @Override public io.github.rosemoe.sora.widget.CodeEditor assistantOpenEditor(String identity) { return null; }

    @Override public boolean jumpToSourceLine(String identity, int line) {
        if (openedSource == null || !(openedSource + "!/AndroidManifest.xml").equals(identity) || line < 1) return false;
        CharSequence xml = editor.getText();
        int offset = 0;
        for (int row = 1; row < line; row++) {
            while (offset < xml.length() && xml.charAt(offset) != '\n') offset++;
            if (offset == xml.length()) return false;
            offset++;
        }
        editor.setSelection(offset);
        if (editor.getLayout() != null) {
            int top = editor.getLayout().getLineTop(editor.getLayout().getLineForOffset(offset));
            editor.requestRectangleOnScreen(new android.graphics.Rect(0, top, editor.getWidth(), top + editor.getLineHeight()), true);
        }
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        File home = McpPrefs.getHome(this);
        registry = new McpToolRegistry(new McpToolContext(this, new McpPathPolicy(home, McpPrefs.getRulesJson(this))));

        LinearLayout rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setFitsSystemWindows(true);
        int p = dp(12);

        TextView title = new TextView(this);
        title.setText(R.string.manifest_title);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(p, dp(10), p, 0);
        rootView.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.manifest_sub);
        sub.setTextSize(12f);
        sub.setAlpha(0.8f);
        sub.setPadding(p, dp(2), p, dp(6));
        rootView.addView(sub);

        pathField = new EditText(this);
        pathField.setHint(R.string.manifest_hint);
        pathField.setTextSize(12f);
        pathField.setSingleLine(true);
        pathField.setInputType(InputType.TYPE_CLASS_TEXT);
        pathField.setPadding(dp(8), 0, dp(8), 0);
        rootView.addView(pathField, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setPadding(0, dp(6), 0, dp(6));
        MaterialButton pick = small(getString(R.string.manifest_pick), v -> pickApk());
        MaterialButton open = small(getString(R.string.manifest_open), v -> open(pathField.getText().toString().trim()));
        row.addView(pick, new LinearLayout.LayoutParams(0, dp(42), 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.leftMargin = dp(6);
        row.addView(open, lp);
        rootView.addView(row);

        info = new TextView(this);
        info.setTextSize(12f);
        info.setPadding(p, 0, p, dp(4));
        rootView.addView(info);

        attrsBox = new LinearLayout(this);
        attrsBox.setOrientation(LinearLayout.VERTICAL);
        attrsBox.setPadding(0, 0, 0, dp(4));
        rootView.addView(attrsBox);

        ScrollView sv = new ScrollView(this);
        editor = new EditText(this);
        editor.setTextSize(11f);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setPadding(dp(8), dp(8), dp(8), dp(8));
        editor.setHorizontallyScrolling(false);
        sv.addView(editor, new LinearLayout.LayoutParams(-1, -2));
        rootView.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        actions.setPadding(0, dp(6), 0, dp(4));
        MaterialButton save = small(getString(R.string.manifest_save), v -> confirmSave());
        MaterialButton colours = small(getString(R.string.manifest_colours), v -> {
            startActivity(new Intent(this, ResourceEditorActivity.class));
        });
        actions.addView(save, new LinearLayout.LayoutParams(0, dp(42), 1f));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp2.leftMargin = dp(6);
        actions.addView(colours, lp2);
        rootView.addView(actions);

        status = new TextView(this);
        status.setTextSize(12f);
        status.setPadding(p, dp(2), p, dp(10));
        status.setText(R.string.manifest_idle);
        rootView.addView(status);

        setContentView(rootView);

        String preset = getIntent() == null ? null : getIntent().getStringExtra("apk_path");
        if (preset != null && !preset.isEmpty()) {
            pathField.setText(preset);
            open(preset);
        }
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

    private void pickApk() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        startActivityForResult(i, 41);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 41 || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        String p = data.getData().getPath();
        if (p == null) {
            Toast.makeText(this, R.string.manifest_pick_failed, Toast.LENGTH_LONG).show();
            return;
        }
        pathField.setText(p);
        open(p);
    }

    private void open(String path) {
        if (path == null || path.isEmpty()) {
            status.setText(R.string.manifest_need_apk);
            return;
        }
        status.setText(R.string.manifest_opening);
        final int revision = ++openRevision;
        exec.execute(() -> {
            try {
                JsonObject args = new JsonObject();
                args.addProperty("path", path);
                JsonObject r = registry.call("mp_apk_open", args);
                JsonObject s = structured(r);
                final String id = s.get("session").getAsString();
                final String resolvedPath = AssistantContext.canonicalPath(s.get("source").getAsString());
                // The text shown here is printed by the same codec that writes it back, so what is on
                // screen is what gets encoded. The round trip is proven before editing is offered.
                JsonObject readArgs = new JsonObject();
                readArgs.addProperty("session", id);
                readArgs.addProperty("entry", "AndroidManifest.xml");
                JsonObject entryRead = structured(registry.call("mp_apk_read_entry", readArgs));
                if (!entryRead.has("base64")) throw new Exception(getString(R.string.manifest_not_binary));
                byte[] original = android.util.Base64.decode(entryRead.get("base64").getAsString(),
                        android.util.Base64.DEFAULT);
                AxmlCodec.Document doc = AxmlCodec.decode(original);
                final String xml = AxmlCodec.toText(doc);
                final String blocked = selfCheck(xml, doc);
                final String workCopy = s.has("work_apk") ? s.get("work_apk").getAsString() : null;
                final boolean resumed = s.has("resumed") && s.get("resumed").getAsBoolean();
                runOnUiThread(() -> {
                    if (revision != openRevision || isDestroyed()) return;
                    session = id;
                    openedSource = resolvedPath;
                    workApk = workCopy;
                    writeBlocked = blocked;
                    editor.setText(xml);
                    renderAttrs(xml);
                    info.setText(summarise(xml));
                    if (blocked != null) {
                        status.setText(getString(R.string.manifest_blocked, blocked));
                    } else if (resumed) {
                        status.setText(R.string.manifest_resumed);
                    } else {
                        status.setText(getString(R.string.manifest_loaded, xml.length()));
                    }
                });
            } catch (Exception e) {
                final String msg = e.getMessage();
                AgentLog.logThrowable(this, "manifest_open", e);
                runOnUiThread(() -> { if (revision == openRevision && !isDestroyed()) status.setText(getString(R.string.manifest_failed, msg)); });
            }
        });
    }

    private static JsonObject structured(JsonObject r) throws Exception {
        if (r == null) throw new Exception("no result");
        if (r.has("isError") && r.get("isError").getAsBoolean()) {
            String t = "tool error";
            if (r.has("content") && r.getAsJsonArray("content").size() > 0) {
                t = r.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
            }
            throw new Exception(t);
        }
        if (r.has("structuredContent") && r.get("structuredContent").isJsonObject()) {
            return r.getAsJsonObject("structuredContent");
        }
        return r;
    }

    private String summarise(String xml) {
        StringBuilder sb = new StringBuilder();
        String pkg = between(xml, "package=\"", "\"");
        String ver = between(xml, "android:versionName=\"", "\"");
        String code = between(xml, "android:versionCode=\"", "\"");
        int perms = count(xml, "<uses-permission");
        if (pkg != null) sb.append(getString(R.string.manifest_fact_package, pkg)).append('\n');
        if (ver != null) sb.append(getString(R.string.manifest_fact_version, ver, code == null ? "?" : code)).append('\n');
        sb.append(getString(R.string.manifest_fact_perms, perms)).append('\n');
        sb.append(getString(R.string.manifest_fact_tip));
        return sb.toString();
    }

    /** Shows the root element's attributes as a small table; tap a row to change its value. */
    private void renderAttrs(String xml) {
        attrsBox.removeAllViews();
        int i = xml.indexOf("<manifest");
        if (i < 0) return;
        int end = xml.indexOf('>', i);
        if (end < 0) return;
        String head = xml.substring(i, end + 1);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([\\w:.-]+)=\"([^\"]*)\"").matcher(head);
        int rows = 0;
        while (m.find() && rows < 24) {
            final String key = m.group(1);
            final String value = m.group(2);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(4), dp(8), dp(4));
            TextView k = new TextView(this);
            k.setText(key);
            k.setTextSize(11f);
            k.setTypeface(Typeface.MONOSPACE);
            k.setTextColor(themeText());
            TextView v = new TextView(this);
            v.setText(value);
            v.setTextSize(11f);
            v.setSingleLine(true);
            v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            v.setTextColor(themeText());
            v.setAlpha(0.75f);
            row.addView(k, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(v, new LinearLayout.LayoutParams(0, -2, 1.4f));
            row.setOnClickListener(x -> editAttribute(key, value));
            attrsBox.addView(row, new LinearLayout.LayoutParams(-1, -2));
            View line = new View(this);
            line.setBackgroundColor(0x14808080);
            attrsBox.addView(line, new LinearLayout.LayoutParams(-1, 1));
            rows++;
        }
    }

    private int themeText() {
        return com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnSurface, 0xFF000000);
    }

    private void editAttribute(final String key, final String oldValue) {
        final EditText in = new EditText(this);
        in.setText(oldValue);
        in.setTextSize(13f);
        in.setSingleLine(true);
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.manifest_attr_edit, key))
                .setView(in)
                .setPositiveButton(R.string.manifest_allow, (d, w) -> {
                    String now = in.getText().toString();
                    String text = editor.getText().toString();
                    String from = key + "=\"" + oldValue + "\"";
                    String to = key + "=\"" + now + "\"";
                    int at = text.indexOf(from);
                    if (at < 0) {
                        status.setText(R.string.manifest_attr_not_found);
                        return;
                    }
                    String out = text.substring(0, at) + to + text.substring(at + from.length());
                    editor.setText(out);
                    renderAttrs(out);
                    status.setText(getString(R.string.manifest_attr_changed, key, now));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String between(String s, String a, String b) {
        int i = s.indexOf(a);
        if (i < 0) return null;
        int j = s.indexOf(b, i + a.length());
        if (j < 0) return null;
        return s.substring(i + a.length(), j);
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    private void confirmSave() {
        final String xml = editor.getText().toString().trim();
        if (xml.isEmpty()) {
            status.setText(R.string.manifest_empty);
            return;
        }
        if (session == null) {
            status.setText(R.string.manifest_need_open);
            return;
        }
        if (writeBlocked != null) {
            status.setText(getString(R.string.manifest_blocked, writeBlocked));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.manifest_save)
                .setMessage(R.string.manifest_save_msg)
                .setPositiveButton(R.string.manifest_allow, (d, w) -> save(xml))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void save(final String xml) {
        status.setText(R.string.manifest_saving);
        exec.execute(() -> {
            try {
                // 1. the manifest that is in the APK right now, for the diff, the backup and the types.
                JsonObject readArgs = new JsonObject();
                readArgs.addProperty("session", session);
                readArgs.addProperty("entry", "AndroidManifest.xml");
                JsonObject entryRead = structured(registry.call("mp_apk_read_entry", readArgs));
                if (!entryRead.has("base64")) throw new Exception(getString(R.string.manifest_not_binary));
                final byte[] original = android.util.Base64.decode(entryRead.get("base64").getAsString(),
                        android.util.Base64.DEFAULT);
                final AxmlCodec.Document before = AxmlCodec.decode(original);
                final String beforeText = AxmlCodec.toText(before);

                if (beforeText.equals(xml)) {
                    runOnUiThread(() -> status.setText(R.string.manifest_no_change));
                    return;
                }

                // 2. encode the edit as Android binary XML, keeping every attribute and namespace.
                AxmlCodec.Document requested = AxmlCodec.parseText(xml);
                AxmlCodec.inheritTypes(requested, before);
                final byte[] encoded = AxmlCodec.encode(requested);

                // 3. read back what was produced and compare it with the edit that was asked for.
                String problem = AxmlCodec.verify(requested, encoded);
                if (problem != null) {
                    refuse(getString(R.string.manifest_refused, problem));
                    return;
                }

                final String diff = diffOf(beforeText, xml);
                final String backupPath = backup(original);

                // 4. only now touch the APK.
                JsonObject args = new JsonObject();
                args.addProperty("session", session);
                args.addProperty("entry", "AndroidManifest.xml");
                args.addProperty("base64", android.util.Base64.encodeToString(encoded, android.util.Base64.NO_WRAP));
                JsonObject r = structured(registry.call("mp_apk_write_entry", args));
                final int size = r.has("size") ? r.get("size").getAsInt() : encoded.length;
                final int was = original.length;
                runOnUiThread(() -> {
                    status.setText(getString(R.string.manifest_saved, size));
                    showSaved(size, was, diff, backupPath);
                });
            } catch (Exception e) {
                AgentLog.logThrowable(this, "manifest_save", e);
                String msg = e.getMessage();
                refuse(getString(R.string.manifest_refused, msg == null ? e.toString() : msg));
            }
        });
    }

    /** Round-trips the text through the encoder; returns null when it comes back identical. */
    private static String selfCheck(String xml, AxmlCodec.Document original) {
        try {
            AxmlCodec.Document requested = AxmlCodec.parseText(xml);
            AxmlCodec.inheritTypes(requested, original);
            return AxmlCodec.verify(requested, AxmlCodec.encode(requested));
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    /** Refuses the write, says exactly why, and leaves the editor text untouched. */
    private void refuse(String reason) {
        AgentLog.log(this, "manifest_save_refused", reason);
        runOnUiThread(() -> {
            status.setText(reason);
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.manifest_refused_title)
                    .setMessage(reason)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        });
    }

    private String diffOf(String before, String after) {
        List<String> left = linesOf(before);
        List<String> right = linesOf(after);
        boolean leftNl = before.endsWith("\n");
        boolean rightNl = after.endsWith("\n");
        List<TextDiffEngine.DiffLine> rows = TextDiffEngine.buildDiff(left, leftNl, right, rightNl,
                TextDiffEngine.IgnoreMode.NONE, true);
        return TextDiffEngine.toUnifiedDiff(rows, left, right,
                "AndroidManifest.xml (before)", "AndroidManifest.xml (after)", leftNl, rightNl);
    }

    private static List<String> linesOf(String text) {
        List<String> out = new ArrayList<>();
        if (text.isEmpty()) return out;
        for (String line : text.split("\n", -1)) out.add(line);
        if (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
        return out;
    }

    /** Keeps the manifest exactly as it was before the write, next to the APK when that is writable. */
    private String backup(byte[] original) {
        try {
            File dir = null;
            if (openedSource != null) {
                File parent = new File(openedSource).getParentFile();
                if (parent != null) {
                    File candidate = new File(parent, ".studio-backups");
                    if (candidate.isDirectory() || candidate.mkdirs()) dir = candidate;
                }
            }
            if (dir == null) {
                dir = new File(getFilesDir(), "manifest-backups");
                if (!dir.isDirectory() && !dir.mkdirs()) return null;
            }
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            File out = new File(dir, "AndroidManifest-" + stamp + ".xml");
            try (FileOutputStream f = new FileOutputStream(out)) {
                f.write(original);
            }
            return out.getAbsolutePath();
        } catch (Exception e) {
            AgentLog.logThrowable(this, "manifest_backup", e);
            return null;
        }
    }

    private void showSaved(int size, int was, String diff, String backupPath) {
        StringBuilder body = new StringBuilder();
        if (workApk != null) body.append(getString(R.string.manifest_saved_where, workApk)).append("\n\n");
        body.append(getString(R.string.manifest_saved_diff, size, was)).append('\n');
        body.append(backupPath == null ? getString(R.string.manifest_backup_none)
                : getString(R.string.manifest_backup_at, backupPath));
        TextView view = new TextView(this);
        view.setTextSize(11f);
        view.setTypeface(Typeface.MONOSPACE);
        view.setText(body + "\n\n" + (diff.isEmpty() ? "" : diff));
        view.setPadding(dp(14), dp(10), dp(14), dp(10));
        view.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.manifest_diff_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
