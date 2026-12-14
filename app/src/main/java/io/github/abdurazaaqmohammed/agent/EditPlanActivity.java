package io.github.abdurazaaqmohammed.agent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.mcp.McpPathPolicy;
import io.github.abdurazaaqmohammed.mcp.McpPrefs;
import io.github.abdurazaaqmohammed.mcp.McpToolContext;
import io.github.abdurazaaqmohammed.mcp.McpToolRegistry;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * One entry point for "edit this app": pick an APK, get a plan you review, approve it once, and the
 * run applies each step, rebuilds, verifies and hands back the signed APK.
 */
public class EditPlanActivity extends BaseActivity {

    private static final int MAX_COLOR_CHANGES = 12;
    private static final int MAX_STRING_CHANGES = 15;

    private McpToolRegistry registry;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    private String session;
    private String apkPath;
    private String projectDir;
    private String outputApk;

    private EditText pathField;
    private TextView status;
    private LinearLayout planBox;
    private MaterialButton applyBtn;

    private final Map<String, String> colorOld = new LinkedHashMap<>();
    private final Map<String, String> stringOld = new LinkedHashMap<>();
    private final List<Change> changes = new ArrayList<>();

    private static final class Change {
        final String kind;     // "color" or "string"
        final String name;
        final String oldValue;
        final String newValue;
        final String why;
        CheckBox box;

        Change(String kind, String name, String oldValue, String newValue, String why) {
            this.kind = kind;
            this.name = name;
            this.oldValue = oldValue;
            this.newValue = newValue;
            this.why = why;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        int p = dp(12);

        TextView title = new TextView(this);
        title.setText(R.string.edit_app_title);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(p, dp(10), p, 0);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.edit_app_sub);
        sub.setTextSize(12f);
        sub.setAlpha(0.8f);
        sub.setPadding(p, dp(4), p, dp(8));
        root.addView(sub);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(p, 0, p, 0);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pathField = new EditText(this);
        pathField.setHint(R.string.re_path_hint);
        pathField.setTextSize(13f);
        pathField.setSingleLine(true);
        pathField.setInputType(InputType.TYPE_CLASS_TEXT);
        row.addView(pathField, new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialButton pick = small(getString(R.string.re_pick), v -> picker.launch("*/*"));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, dp(44));
        blp.leftMargin = dp(6);
        row.addView(pick, blp);
        root.addView(row, new LinearLayout.LayoutParams(-1, -2));

        MaterialButton plan = new MaterialButton(this);
        plan.setText(R.string.edit_app_build_plan);
        plan.setAllCaps(false);
        plan.setTextSize(14f);
        plan.setOnClickListener(v -> startPlan());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(48));
        plp.setMargins(p, dp(8), p, dp(4));
        root.addView(plan, plp);

        status = new TextView(this);
        status.setTextSize(12f);
        status.setPadding(p, dp(4), p, dp(6));
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        planBox = new LinearLayout(this);
        planBox.setOrientation(LinearLayout.VERTICAL);
        planBox.setPadding(p, 0, p, dp(12));
        scroll.addView(planBox, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        applyBtn = new MaterialButton(this);
        applyBtn.setText(R.string.edit_app_apply);
        applyBtn.setAllCaps(false);
        applyBtn.setTextSize(14f);
        applyBtn.setEnabled(false);
        applyBtn.setOnClickListener(v -> confirmApply());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(48));
        alp.setMargins(p, dp(4), p, dp(8));
        root.addView(applyBtn, alp);

        setContentView(root);

        File home = McpPrefs.getHome(this);
        if (!home.isDirectory()) home.mkdirs();
        McpToolContext ctx = new McpToolContext(this, new McpPathPolicy(home, McpPrefs.getRulesJson(this)));
        registry = new McpToolRegistry(ctx);
        status.setText(R.string.edit_app_idle);

        String preset = getIntent() == null ? null : getIntent().getStringExtra("apk_path");
        if (preset != null && !preset.isEmpty()) {
            pathField.setText(preset);
            startPlan();
        }
    }

    private MaterialButton small(String text, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setOnClickListener(l);
        return b;
    }

    private final androidx.activity.result.ActivityResultLauncher<String> picker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) importUri(uri);
            });

    private void importUri(android.net.Uri uri) {
        try {
            String name = "picked_" + System.currentTimeMillis() + ".apk";
            android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (c.moveToFirst() && i >= 0 && c.getString(i) != null) name = c.getString(i).replaceAll("[/\\\\]", "_");
                c.close();
            }
            File dir = new File(McpPrefs.getHome(this), "imports");
            dir.mkdirs();
            File out = new File(dir, name);
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                byte[] buf = new byte[65536];
                int n;
                while (in != null && (n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            pathField.setText(out.getPath());
        } catch (Exception e) {
            toast("Import failed: " + e.getMessage());
        }
    }

    // ---------- tools ----------

    private JsonObject call(String name, JsonObject args) throws Exception {
        JsonObject r = registry.call(name, args);
        if (r == null) throw new Exception("Tool not available: " + name);
        if (r.has("isError") && r.get("isError").getAsBoolean()) throw new Exception(firstText(r));
        if (r.has("structuredContent") && r.get("structuredContent").isJsonObject()) {
            return r.getAsJsonObject("structuredContent");
        }
        return r;
    }

    private static String firstText(JsonObject r) {
        try {
            JsonArray c = r.getAsJsonArray("content");
            if (c != null && c.size() > 0) return c.get(0).getAsJsonObject().get("text").getAsString();
        } catch (Exception ignored) {
        }
        return "Tool failed";
    }

    // ---------- plan ----------

    private void startPlan() {
        final String path = pathField.getText().toString().trim();
        if (path.isEmpty()) {
            toast(getString(R.string.re_path_hint));
            return;
        }
        apkPath = path;
        changes.clear();
        colorOld.clear();
        stringOld.clear();
        planBox.removeAllViews();
        applyBtn.setEnabled(false);
        setStatus(getString(R.string.edit_app_working));

        exec.execute(() -> {
            try {
                JsonObject openArgs = new JsonObject();
                openArgs.addProperty("path", path);
                JsonObject opened = call("mp_apk_open", openArgs);
                session = opened.get("session").getAsString();

                // Normal, light project so the user can browse and edit the same app afterwards.
                try {
                    JsonObject dec = new JsonObject();
                    dec.addProperty("path", path);
                    JsonObject dr = call("mp_apk_decompile_project", dec);
                    projectDir = dr.has("project_dir") ? dr.get("project_dir").getAsString() : null;
                } catch (Exception ignored) {
                    projectDir = null;
                }

                JsonObject scanArgs = new JsonObject();
                scanArgs.addProperty("session", session);
                JsonObject scan = call("mp_apk_security_scan", scanArgs);

                JsonObject designArgs = new JsonObject();
                designArgs.addProperty("session", session);
                JsonObject design = call("mp_apk_design_report", designArgs);

                collectColors(design);
                collectStrings();

                String aiNote = proposeWithModel(design);

                runOnUiThread(() -> renderPlan(scan, aiNote));
            } catch (Exception e) {
                AgentLog.logThrowable(this, "edit_plan", e);
                runOnUiThread(() -> {
                    setStatus(getString(R.string.edit_app_failed) + ": " + e.getMessage());
                    addErrorButton();
                });
            }
        });
    }

    private void collectColors(JsonObject design) {
        JsonArray theme = design.has("theme_colors") ? design.getAsJsonArray("theme_colors") : new JsonArray();
        for (JsonElement el : theme) {
            if (!el.isJsonObject()) continue;
            JsonObject c = el.getAsJsonObject();
            if (c.has("name") && c.has("value")) {
                colorOld.put(c.get("name").getAsString(), c.get("value").getAsString());
            }
        }
    }

    private void collectStrings() {
        try {
            JsonObject args = new JsonObject();
            args.addProperty("session", session);
            JsonObject r = call("mp_apk_list_strings", args);
            JsonArray arr = r.has("strings") ? r.getAsJsonArray("strings") : new JsonArray();
            int n = 0;
            for (JsonElement el : arr) {
                if (n >= 400) break;
                if (!el.isJsonObject()) continue;
                JsonObject s = el.getAsJsonObject();
                if (!s.has("name") || !s.has("value")) continue;
                String name = s.get("name").getAsString();
                String value = s.get("value").isJsonNull() ? "" : s.get("value").getAsString();
                if (value.length() > 160) continue;
                stringOld.put(name, value);
                n++;
            }
        } catch (Exception ignored) {
        }
    }

    /** One model call turns the facts into a reviewable list. No model, no invented changes. */
    private String proposeWithModel(JsonObject design) {
        android.content.SharedPreferences sp = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        String url = sp.getString(AgentStore.P_URL, "");
        String model = sp.getString(AgentStore.P_MODEL, "");
        String key = sp.getString(AgentStore.P_KEY, "");
        if (url.isEmpty() || model.isEmpty()) {
            return getString(R.string.edit_app_no_model);
        }
        try {
            StringBuilder ctx = new StringBuilder();
            ctx.append("APK: ").append(apkPath).append('\n');
            ctx.append("Theme colors (name = value):\n");
            int n = 0;
            for (Map.Entry<String, String> e : colorOld.entrySet()) {
                if (n++ >= 40) break;
                ctx.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
            }
            ctx.append("String resources (name = value):\n");
            n = 0;
            for (Map.Entry<String, String> e : stringOld.entrySet()) {
                if (n++ >= 60) break;
                ctx.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
            }
            String instruction = "You are planning edits for an Android app the user owns. Using ONLY the resource names listed, "
                    + "propose a small, safe, coherent set of changes: at most " + MAX_COLOR_CHANGES + " color changes and at most "
                    + MAX_STRING_CHANGES + " string changes. Do not touch licence, payment, signature or anti-tamper logic; do not "
                    + "rename resources; keep placeholders like %s and %1$d exactly. Reply with JSON only, no prose, in this shape: "
                    + "{\"colors\":[{\"name\":\"...\",\"value\":\"#RRGGBB\",\"why\":\"short reason\"}],"
                    + "\"strings\":[{\"name\":\"...\",\"text\":\"new text\",\"why\":\"short reason\"}]}";
            JsonArray messages = new JsonArray();
            JsonObject sys = new JsonObject();
            sys.addProperty("role", "system");
            sys.addProperty("content", instruction);
            messages.add(sys);
            JsonObject user = new JsonObject();
            user.addProperty("role", "user");
            user.addProperty("content", ctx.toString());
            messages.add(user);
            AgentClient client = new AgentClient(url, key, model);
            JsonObject reply = client.chat(messages, null);
            String content = reply.has("content") && reply.get("content").isJsonPrimitive()
                    ? reply.get("content").getAsString() : "";
            parseProposals(content);
            return "";
        } catch (Exception e) {
            AgentLog.logThrowable(this, "edit_plan_model", e);
            return getString(R.string.edit_app_model_failed) + ": " + e.getMessage();
        }
    }

    private void parseProposals(String raw) {
        if (raw == null) return;
        String text = raw.trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) return;
        text = text.substring(start, end + 1);
        JsonObject root;
        try {
            root = JsonParser.parseString(text).getAsJsonObject();
        } catch (Exception e) {
            return;
        }
        if (root.has("colors") && root.get("colors").isJsonArray()) {
            for (JsonElement el : root.getAsJsonArray("colors")) {
                if (changes.size() >= MAX_COLOR_CHANGES + MAX_STRING_CHANGES) break;
                if (!el.isJsonObject()) continue;
                JsonObject c = el.getAsJsonObject();
                String name = str(c, "name");
                String value = str(c, "value");
                String why = str(c, "why");
                if (name.isEmpty() || !colorOld.containsKey(name)) continue;
                if (!value.matches("#[0-9a-fA-F]{6}")) continue;
                if (value.equalsIgnoreCase(colorOld.get(name))) continue;
                changes.add(new Change("color", name, colorOld.get(name), value.toUpperCase(Locale.US), why));
            }
        }
        if (root.has("strings") && root.get("strings").isJsonArray()) {
            for (JsonElement el : root.getAsJsonArray("strings")) {
                if (changes.size() >= MAX_COLOR_CHANGES + MAX_STRING_CHANGES) break;
                if (!el.isJsonObject()) continue;
                JsonObject s = el.getAsJsonObject();
                String name = str(s, "name");
                String newValue = str(s, "text");
                String why = str(s, "why");
                if (name.isEmpty() || newValue.isEmpty() || !stringOld.containsKey(name)) continue;
                String old = stringOld.get(name);
                if (old.equals(newValue)) continue;
                if (countPlaceholders(old) != countPlaceholders(newValue)) continue;
                changes.add(new Change("string", name, old, newValue, why));
            }
        }
    }

    private static int countPlaceholders(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '%') n++;
        return n;
    }

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return "";
        try {
            return o.get(key).getAsString();
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- review ----------

    private void renderPlan(JsonObject scan, String aiNote) {
        setStatus("");
        planBox.removeAllViews();

        String risk = str(scan, "risk_level");
        String summary = str(scan, "summary");
        TextView scanHead = new TextView(this);
        scanHead.setText(getString(R.string.edit_app_scan) + ": " + risk);
        scanHead.setTextSize(14f);
        scanHead.setTypeface(Typeface.DEFAULT_BOLD);
        scanHead.setPadding(0, dp(8), 0, dp(2));
        planBox.addView(scanHead);
        if (!summary.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(summary);
            s.setTextSize(12f);
            planBox.addView(s);
        }
        if (scan.has("findings") && scan.get("findings").isJsonArray()) {
            JsonArray findings = scan.getAsJsonArray("findings");
            int shown = 0;
            for (JsonElement el : findings) {
                if (shown++ >= 8) break;
                if (!el.isJsonObject()) continue;
                JsonObject f = el.getAsJsonObject();
                TextView row = new TextView(this);
                row.setText("- [" + str(f, "severity") + "] " + str(f, "title"));
                row.setTextSize(12f);
                row.setPadding(0, dp(2), 0, dp(2));
                planBox.addView(row);
            }
        }

        TextView changeHead = new TextView(this);
        changeHead.setText(R.string.edit_app_changes);
        changeHead.setTextSize(14f);
        changeHead.setTypeface(Typeface.DEFAULT_BOLD);
        changeHead.setPadding(0, dp(12), 0, dp(2));
        planBox.addView(changeHead);

        if (!aiNote.isEmpty()) {
            TextView note = new TextView(this);
            note.setText(aiNote);
            note.setTextSize(12f);
            note.setAlpha(0.85f);
            planBox.addView(note);
        }

        if (changes.isEmpty()) {
            TextView none = new TextView(this);
            none.setText(R.string.edit_app_no_changes);
            none.setTextSize(13f);
            none.setPadding(0, dp(8), 0, dp(8));
            planBox.addView(none);
        }

        for (Change c : changes) {
            CheckBox box = new CheckBox(this);
            box.setChecked(true);
            box.setTextSize(12f);
            String label = c.kind.equals("color")
                    ? c.name + ":  " + c.oldValue + "  ->  " + c.newValue
                    : c.name + ":  " + shorten(c.oldValue) + "  ->  " + shorten(c.newValue);
            if (!c.why.isEmpty()) label = label + "\n" + c.why;
            box.setText(label);
            c.box = box;
            planBox.addView(box);
        }

        if (projectDir != null) {
            MaterialButton open = small(getString(R.string.agent_open_project), v -> {
                Intent i = new Intent(this, ProjectBrowserActivity.class);
                i.putExtra("dir", projectDir);
                startActivity(i);
            });
            LinearLayout wrap = new LinearLayout(this);
            wrap.setPadding(0, dp(10), 0, 0);
            wrap.addView(open);
            planBox.addView(wrap);
        }
        applyBtn.setEnabled(!changes.isEmpty());
    }

    private static String shorten(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ');
        return t.length() > 60 ? t.substring(0, 60) + "..." : t;
    }

    private void confirmApply() {
        int selected = 0;
        for (Change c : changes) if (c.box != null && c.box.isChecked()) selected++;
        if (selected == 0) {
            toast(getString(R.string.edit_app_none_selected));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.edit_app_apply)
                .setMessage(getString(R.string.edit_app_allow_msg, selected))
                .setPositiveButton(R.string.edit_app_allow, (d, w) -> applySelected())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void applySelected() {
        final List<Change> todo = new ArrayList<>();
        for (Change c : changes) if (c.box != null && c.box.isChecked()) todo.add(c);
        applyBtn.setEnabled(false);
        setStatus(getString(R.string.edit_app_running));

        exec.execute(() -> {
            int applied = 0;
            try {
                JsonObject colorChanges = new JsonObject();
                JsonObject stringChanges = new JsonObject();
                for (Change c : todo) {
                    if (c.kind.equals("color")) colorChanges.addProperty(c.name, c.newValue);
                    else stringChanges.addProperty(c.name, c.newValue);
                }
                if (colorChanges.size() > 0) {
                    JsonObject args = new JsonObject();
                    args.addProperty("session", session);
                    args.add("changes", colorChanges);
                    JsonObject r = call("mp_apk_set_colors", args);
                    applied += colorChanges.size();
                    final String line = getString(R.string.edit_app_step_ok, "colors", colorChanges.size());
                    runOnUiThread(() -> addStepLine(line));
                    AgentLog.log(this, "edit_plan_colors", r.toString());
                }
                if (stringChanges.size() > 0) {
                    JsonObject args = new JsonObject();
                    args.addProperty("session", session);
                    args.add("changes", stringChanges);
                    call("mp_apk_set_strings", args);
                    applied += stringChanges.size();
                    final String line = getString(R.string.edit_app_step_ok, "strings", stringChanges.size());
                    runOnUiThread(() -> addStepLine(line));
                }

                setStatus(getString(R.string.edit_app_building));
                JsonObject buildArgs = new JsonObject();
                buildArgs.addProperty("session", session);
                JsonObject built = call("mp_apk_build", buildArgs);
                outputApk = str(built, "output");
                final String b = getString(R.string.edit_app_step_ok, "build", 1);
                runOnUiThread(() -> addStepLine(b));

                JsonObject verifyArgs = new JsonObject();
                verifyArgs.addProperty("path", outputApk);
                JsonObject verify = call("mp_apk_verify", verifyArgs);

                final int count = applied;
                runOnUiThread(() -> showResult(verify, count));
            } catch (Exception e) {
                AgentLog.logThrowable(this, "edit_plan_apply", e);
                final int count = applied;
                runOnUiThread(() -> {
                    applyBtn.setEnabled(true);
                    setStatus(getString(R.string.edit_app_failed) + ": " + e.getMessage());
                    addStepLine(getString(R.string.edit_app_stopped, count));
                    addErrorButton();
                });
            }
        });
    }

    private void addStepLine(String text) {
        TextView t = new TextView(this);
        t.setText("+ " + text);
        t.setTextSize(12f);
        t.setPadding(0, dp(2), 0, dp(2));
        planBox.addView(t);
    }

    private void showResult(JsonObject verify, int applied) {
        setStatus("");
        planBox.removeAllViews();
        TextView head = new TextView(this);
        head.setText(getString(R.string.edit_app_done, applied));
        head.setTextSize(15f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        planBox.addView(head);

        String verdict = str(verify, "verdict");
        String pkg = str(verify, "package");
        String version = str(verify, "version_name");
        String sig = str(verify, "signature_status");
        String sha = str(verify, "certificate_sha256");

        StringBuilder sb = new StringBuilder();
        sb.append(verdict).append('\n');
        sb.append("APK: ").append(outputApk).append('\n');
        sb.append("Package: ").append(pkg).append('\n');
        sb.append("Version: ").append(version).append('\n');
        sb.append("Signature: ").append(sig).append('\n');
        if (!sha.isEmpty()) sb.append("Certificate SHA-256: ").append(sha).append('\n');

        TextView detail = new TextView(this);
        detail.setText(sb.toString());
        detail.setTextSize(12f);
        detail.setTextIsSelectable(true);
        detail.setPadding(0, dp(6), 0, dp(10));
        planBox.addView(detail);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        MaterialButton install = small(getString(R.string.edit_app_install), v -> installApk());
        buttons.addView(install);
        MaterialButton share = small(getString(R.string.crash_share), v -> shareApk(sb.toString()));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = dp(6);
        buttons.addView(share, slp);
        MaterialButton copy = small(getString(R.string.crash_copy), v -> copy(sb.toString()));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = dp(6);
        buttons.addView(copy, clp);
        planBox.addView(buttons);
        applyBtn.setEnabled(false);
    }

    private void installApk() {
        if (outputApk == null || outputApk.isEmpty()) return;
        exec.execute(() -> {
            try {
                JsonObject args = new JsonObject();
                args.addProperty("path", outputApk);
                call("mp_apk_install", args);
            } catch (Exception e) {
                runOnUiThread(() -> toast("Install failed: " + e.getMessage()));
            }
        });
    }

    private void shareApk(String summary) {
        Intent i = new Intent(Intent.ACTION_SEND);
        if (outputApk != null) {
            i.setType("application/vnd.android.package-archive");
            i.putExtra(Intent.EXTRA_STREAM, androidx.core.content.FileProvider.getUriForFile(this,
                    getPackageName() + ".provider", new File(outputApk)));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, summary);
        }
        try {
            startActivity(Intent.createChooser(i, getString(R.string.crash_share)));
        } catch (Exception e) {
            toast("Share failed: " + e.getMessage());
        }
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("plan", text));
        toast(getString(R.string.crash_copied));
    }

    private void addErrorButton() {
        MaterialButton open = small(getString(R.string.agent_open_error_log),
                v -> startActivity(new Intent(this, CrashLogActivity.class)));
        planBox.addView(open);
    }

    private void setStatus(String text) {
        runOnUiThread(() -> status.setText(text));
    }

    private void toast(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        exec.shutdownNow();
    }
}
