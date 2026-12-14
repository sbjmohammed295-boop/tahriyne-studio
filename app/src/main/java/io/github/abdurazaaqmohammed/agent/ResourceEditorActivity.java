package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.mcp.McpPathPolicy;
import io.github.abdurazaaqmohammed.mcp.McpPrefs;
import io.github.abdurazaaqmohammed.mcp.McpToolContext;
import io.github.abdurazaaqmohammed.mcp.McpToolRegistry;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * Visual editor for an APK's theme colors and image resources. All edits go through the same
 * APK session tools the assistant uses, so the source APK is never modified; a Build button
 * produces a signed copy.
 */
public class ResourceEditorActivity extends BaseActivity {

    private static final int MAX_COLOR_ROWS = 400;
    private static final int MAX_IMAGE_ROWS = 400;

    private McpToolRegistry registry;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();

    private String session;
    private EditText pathField, colorFilter, imageFilter;
    private TextView status, apkLabel;
    private LinearLayout colorsList, imagesList;
    private ScrollView colorsScroll, imagesScroll;
    private MaterialButton colorsTab, imagesTab, buildBtn;

    private final List<JsonObject> colors = new ArrayList<>();
    private final List<JsonObject> images = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int p = dp(12);

        TextView title = new TextView(this);
        title.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_title));
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(p, dp(10), p, 0);
        root.addView(title);

        apkLabel = new TextView(this);
        apkLabel.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_no_apk));
        apkLabel.setTextSize(12f);
        apkLabel.setPadding(p, dp(2), p, dp(6));
        root.addView(apkLabel);

        LinearLayout openRow = new LinearLayout(this);
        openRow.setOrientation(LinearLayout.HORIZONTAL);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(p, 0, p, 0);
        pathField = new EditText(this);
        pathField.setHint(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_path_hint));
        pathField.setTextSize(13f);
        pathField.setSingleLine(true);
        pathField.setInputType(InputType.TYPE_CLASS_TEXT);
        openRow.addView(pathField, new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialButton pick = new MaterialButton(this);
        pick.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_pick));
        pick.setAllCaps(false);
        pick.setTextSize(13f);
        pick.setMinWidth(0);
        pick.setMinimumWidth(0);
        pick.setOnClickListener(v -> filePicker.launch("*/*"));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, dp(44));
        blp.leftMargin = dp(6);
        openRow.addView(pick, blp);
        MaterialButton open = new MaterialButton(this);
        open.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_open));
        open.setAllCaps(false);
        open.setTextSize(13f);
        open.setMinWidth(0);
        open.setMinimumWidth(0);
        open.setOnClickListener(v -> openApk(pathField.getText().toString().trim()));
        openRow.addView(open, blp);
        root.addView(openRow, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setTextSize(12f);
        status.setPadding(p, dp(6), p, dp(6));
        status.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_open_hint));
        root.addView(status);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(p, 0, p, dp(6));
        colorsTab = new MaterialButton(this);
        colorsTab.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_colors));
        colorsTab.setAllCaps(false);
        colorsTab.setTextSize(13f);
        colorsTab.setMinWidth(0);
        colorsTab.setMinimumWidth(0);
        colorsTab.setOnClickListener(v -> showTab(true));
        tabs.addView(colorsTab, new LinearLayout.LayoutParams(0, dp(40), 1f));
        imagesTab = new MaterialButton(this);
        imagesTab.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_images));
        imagesTab.setAllCaps(false);
        imagesTab.setTextSize(13f);
        imagesTab.setMinWidth(0);
        imagesTab.setMinimumWidth(0);
        imagesTab.setOnClickListener(v -> showTab(false));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        ilp.leftMargin = dp(6);
        tabs.addView(imagesTab, ilp);
        root.addView(tabs, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout content = new FrameLayout(this);

        LinearLayout colorsPanel = new LinearLayout(this);
        colorsPanel.setOrientation(LinearLayout.VERTICAL);
        colorFilter = new EditText(this);
        colorFilter.setHint(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_filter_colors));
        colorFilter.setTextSize(13f);
        colorFilter.setSingleLine(true);
        colorFilter.setPadding(dp(8), 0, dp(8), 0);
        colorFilter.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable s) { renderColors(); }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });
        colorsPanel.addView(colorFilter, new LinearLayout.LayoutParams(-1, -2));
        colorsScroll = new ScrollView(this);
        colorsList = new LinearLayout(this);
        colorsList.setOrientation(LinearLayout.VERTICAL);
        colorsList.setPadding(p, dp(4), p, dp(4));
        colorsScroll.addView(colorsList, new ViewGroup.LayoutParams(-1, -2));
        colorsPanel.addView(colorsScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        content.addView(colorsPanel, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout imagesPanel = new LinearLayout(this);
        imagesPanel.setOrientation(LinearLayout.VERTICAL);
        imageFilter = new EditText(this);
        imageFilter.setHint(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_filter_images));
        imageFilter.setTextSize(13f);
        imageFilter.setSingleLine(true);
        imageFilter.setPadding(dp(8), 0, dp(8), 0);
        imageFilter.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable s) { renderImages(); }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });
        imagesPanel.addView(imageFilter, new LinearLayout.LayoutParams(-1, -2));
        imagesScroll = new ScrollView(this);
        imagesList = new LinearLayout(this);
        imagesList.setOrientation(LinearLayout.VERTICAL);
        imagesList.setPadding(p, dp(4), p, dp(4));
        imagesScroll.addView(imagesList, new ViewGroup.LayoutParams(-1, -2));
        imagesPanel.addView(imagesScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        content.addView(imagesPanel, new FrameLayout.LayoutParams(-1, -1));
        imagesPanel.setVisibility(View.GONE);

        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        buildBtn = new MaterialButton(this);
        buildBtn.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_build));
        buildBtn.setAllCaps(false);
        buildBtn.setTextSize(14f);
        buildBtn.setEnabled(false);
        buildBtn.setOnClickListener(v -> build());
        LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(-1, dp(48));
        brp.setMargins(p, dp(6), p, dp(8));
        root.addView(buildBtn, brp);

        setContentView(root);

        File home = McpPrefs.getHome(this);
        if (!home.isDirectory()) home.mkdirs();
        McpToolContext toolCtx = new McpToolContext(this, new McpPathPolicy(home, McpPrefs.getRulesJson(this)));
        registry = new McpToolRegistry(toolCtx);
        showTab(true);
    }

    // ---------- picker ----------

    private final androidx.activity.result.ActivityResultLauncher<String> filePicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) importUri(uri);
            });

    private void importUri(android.net.Uri uri) {
        try {
            String name = "picked_" + System.currentTimeMillis() + ".apk";
            android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (c.moveToFirst() && i >= 0 && c.getString(i) != null) {
                    name = c.getString(i).replaceAll("[/\\\\]", "_");
                }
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
            openApk(out.getPath());
        } catch (Exception e) {
            toast(getString(R.string.re_import_failed, e.getMessage()));
        }
    }

    // ---------- tools ----------

    private JsonObject call(String name, JsonObject args) throws Exception {
        JsonObject r = registry.call(name, args);
        if (r == null) throw new Exception(getString(R.string.re_tool_unavailable, name));
        if (r.has("isError") && r.get("isError").getAsBoolean()) {
            throw new Exception(firstText(r));
        }
        if (r.has("structuredContent") && r.get("structuredContent").isJsonObject()) {
            return r.getAsJsonObject("structuredContent");
        }
        return r;
    }

    private String firstText(JsonObject r) {
        try {
            JsonArray c = r.getAsJsonArray("content");
            if (c != null && c.size() > 0) return c.get(0).getAsJsonObject().get("text").getAsString();
        } catch (Exception ignored) {
        }
        return getString(R.string.re_tool_failed);
    }

    private void openApk(String path) {
        if (path == null || path.isEmpty()) {
            toast(getString(R.string.re_enter_apk));
            return;
        }
        setStatus(getString(R.string.re_opening, path));
        JsonObject args = new JsonObject();
        args.addProperty("path", path);
        exec.execute(() -> {
            try {
                JsonObject r = call("mp_apk_open", args);
                final String id = r.get("session").getAsString();
                session = id;
                runOnUiThread(() -> {
                    apkLabel.setText(getString(R.string.re_open_label, path, id));
                    buildBtn.setEnabled(true);
                });
                loadColors();
                loadImages();
            } catch (Exception e) {
                setStatus(getString(R.string.re_open_failed, e.getMessage()));
            }
        });
    }

    private void loadColors() {
        setStatus(getString(R.string.re_reading_colors));
        JsonObject args = new JsonObject();
        args.addProperty("session", session);
        exec.execute(() -> {
            try {
                JsonObject r = call("mp_apk_list_colors", args);
                JsonArray arr = r.has("colors") ? r.getAsJsonArray("colors") : new JsonArray();
                final List<JsonObject> found = new ArrayList<>();
                for (JsonElement el : arr) if (el.isJsonObject()) found.add(el.getAsJsonObject());
                runOnUiThread(() -> {
                    colors.clear();
                    colors.addAll(found);
                    renderColors();
                    setStatus(colors.size() + " colors. Tap a color to change it, then Build.");
                });
            } catch (Exception e) {
                setStatus(getString(R.string.re_colors_failed, e.getMessage()));
            }
        });
    }

    private void loadImages() {
        JsonObject args = new JsonObject();
        args.addProperty("session", session);
        exec.execute(() -> {
            try {
                JsonObject r = call("mp_apk_list_entries", args);
                JsonArray arr = r.has("entries") ? r.getAsJsonArray("entries") : new JsonArray();
                final List<JsonObject> found = new ArrayList<>();
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    if (o.has("directory") && o.get("directory").getAsBoolean()) continue;
                    String n = o.has("name") ? o.get("name").getAsString().toLowerCase() : "";
                    if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp")) {
                        found.add(o);
                    }
                }
                runOnUiThread(() -> {
                    images.clear();
                    images.addAll(found);
                    renderImages();
                });
            } catch (Exception e) {
                setStatus(getString(R.string.re_images_failed, e.getMessage()));
            }
        });
    }

    // ---------- rendering ----------

    private void showTab(boolean colorsOn) {
        colorsScroll.setVisibility(colorsOn ? View.VISIBLE : View.GONE);
        imagesScroll.setVisibility(colorsOn ? View.GONE : View.VISIBLE);
        colorFilter.setVisibility(colorsOn ? View.VISIBLE : View.GONE);
        imageFilter.setVisibility(colorsOn ? View.GONE : View.VISIBLE);
        colorsTab.setAlpha(colorsOn ? 1f : 0.6f);
        imagesTab.setAlpha(colorsOn ? 0.6f : 1f);
    }

    private void renderColors() {
        colorsList.removeAllViews();
        String q = colorFilter.getText().toString().trim().toLowerCase();
        int shown = 0;
        for (JsonObject c : colors) {
            String name = c.has("name") ? c.get("name").getAsString() : "";
            if (!q.isEmpty() && !name.toLowerCase().contains(q)) continue;
            if (shown >= MAX_COLOR_ROWS) break;
            shown++;
            final String value = c.has("value") ? c.get("value").getAsString() : "#FF000000";
            String config = c.has("config") ? c.get("config").getAsString() : "";
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(8), dp(4), dp(8));
            row.setMinimumHeight(dp(48));
            View swatch = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(6));
            try {
                g.setColor((int) Long.parseLong(value.replace("#", ""), 16));
            } catch (Exception e) {
                g.setColor(0xFF888888);
            }
            g.setStroke(dp(1), 0x33888888);
            swatch.setBackground(g);
            LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(dp(32), dp(32));
            swp.rightMargin = dp(10);
            row.addView(swatch, swp);
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(this);
            n.setText(name);
            n.setTextSize(13f);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            text.addView(n);
            TextView v = new TextView(this);
            v.setText(value + (config.isEmpty() ? "" : "  " + config));
            v.setTextSize(11f);
            v.setAlpha(0.7f);
            v.setSingleLine(true);
            text.addView(v);
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            row.setOnClickListener(x -> editColor(name, value));
            colorsList.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(colors.isEmpty() ? getString(R.string.re_no_colors) : getString(R.string.re_no_color_match));
            empty.setTextSize(13f);
            empty.setPadding(dp(4), dp(12), dp(4), dp(4));
            colorsList.addView(empty);
        } else if (colors.size() > MAX_COLOR_ROWS) {
            TextView more = new TextView(this);
            more.setText(getString(R.string.re_colors_capped, MAX_COLOR_ROWS));
            more.setTextSize(11f);
            more.setPadding(dp(4), dp(8), dp(4), dp(4));
            colorsList.addView(more);
        }
    }

    private void renderImages() {
        imagesList.removeAllViews();
        String q = imageFilter.getText().toString().trim().toLowerCase();
        int shown = 0;
        for (JsonObject e : images) {
            String name = e.has("name") ? e.get("name").getAsString() : "";
            if (!q.isEmpty() && !name.toLowerCase().contains(q)) continue;
            if (shown >= MAX_IMAGE_ROWS) break;
            shown++;
            long size = e.has("size") ? e.get("size").getAsLong() : 0;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(8), dp(4), dp(8));
            row.setMinimumHeight(dp(52));
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(this);
            n.setText(name);
            n.setTextSize(13f);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            text.addView(n);
            TextView s = new TextView(this);
            s.setText(human(size) + "  tap to replace");
            s.setTextSize(11f);
            s.setAlpha(0.7f);
            text.addView(s);
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            row.setOnClickListener(x -> openImageDialog(name));
            imagesList.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(images.isEmpty() ? getString(R.string.re_no_images) : getString(R.string.re_no_image_match));
            empty.setTextSize(13f);
            empty.setPadding(dp(4), dp(12), dp(4), dp(4));
            imagesList.addView(empty);
        }
    }

    // ---------- color editor ----------

    private void editColor(String name, String current) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, dp(8), pad, 0);

        final View preview = new View(this);
        GradientDrawable pg = new GradientDrawable();
        pg.setCornerRadius(dp(8));
        pg.setColor(parseColor(current, 0xFF888888));
        pg.setStroke(dp(1), 0x33888888);
        preview.setBackground(pg);
        box.addView(preview, new LinearLayout.LayoutParams(-1, dp(56)));

        final EditText hex = new EditText(this);
        hex.setText(normalizeHex(current));
        hex.setTextSize(14f);
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(8);
        box.addView(hex, hlp);

        final int[] rgb = channels(current);
        String[] labels = {getString(R.string.re_red), getString(R.string.re_green), getString(R.string.re_blue)};
        final SeekBar[] bars = new SeekBar[3];
        for (int i = 0; i < 3; i++) {
            TextView l = new TextView(this);
            l.setText(labels[i]);
            l.setTextSize(12f);
            box.addView(l);
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            bars[i] = sb;
            box.addView(sb, new LinearLayout.LayoutParams(-1, -2));
        }

        final boolean[] typing = {false};
        Runnable syncFromBars = () -> {
            if (typing[0]) return;
            typing[0] = true;
            int c = 0xFF000000 | (bars[0].getProgress() << 16) | (bars[1].getProgress() << 8) | bars[2].getProgress();
            hex.setText(String.format("#%06X", c & 0xFFFFFF));
            ((GradientDrawable) preview.getBackground()).setColor(c);
            typing[0] = false;
        };
        for (SeekBar sb : bars) {
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                    if (fromUser) syncFromBars.run();
                }
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) { }
            });
        }
        hex.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable s) {
                if (typing[0]) return;
                int c = parseColor(s.toString(), -1);
                if (c == -1) return;
                typing[0] = true;
                bars[0].setProgress((c >> 16) & 0xFF);
                bars[1].setProgress((c >> 8) & 0xFF);
                bars[2].setProgress(c & 0xFF);
                ((GradientDrawable) preview.getBackground()).setColor(c);
                typing[0] = false;
            }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new MaterialAlertDialogBuilder(this)
                .setTitle(name)
                .setView(sv)
                .setPositiveButton(R.string.re_apply, (d, w) -> {
                    int c = 0xFF000000 | (bars[0].getProgress() << 16) | (bars[1].getProgress() << 8) | bars[2].getProgress();
                    applyColor(name, String.format("#%08X", c));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyColor(String name, String hex) {
        setStatus(getString(R.string.re_setting, name, hex));
        JsonObject changes = new JsonObject();
        changes.addProperty(name, hex);
        JsonObject args = new JsonObject();
        args.addProperty("session", session);
        args.add("changes", changes);
        exec.execute(() -> {
            try {
                JsonObject r = call("mp_apk_set_colors", args);
                final int changed = r.has("changed") ? r.get("changed").getAsInt() : 0;
                runOnUiThread(() -> {
                    setStatus(getString(R.string.re_set_done, name, hex, changed));
                    loadColors();
                });
            } catch (Exception e) {
                setStatus(getString(R.string.re_set_failed, e.getMessage()));
            }
        });
    }

    // ---------- image editor ----------

    private void openImageDialog(String entry) {
        setStatus(getString(R.string.re_loading, entry));
        JsonObject args = new JsonObject();
        args.addProperty("session", session);
        args.addProperty("entry", entry);
        exec.execute(() -> {
            Bitmap original = null;
            String err = null;
            long bytes = 0;
            try {
                JsonObject r = call("mp_apk_read_entry", args);
                bytes = r.has("size") ? r.get("size").getAsLong() : 0;
                if (r.has("base64")) {
                    if (bytes > 12L * 1024 * 1024) {
                        err = getString(R.string.re_preview_too_big, human(bytes));
                    } else {
                        byte[] data = android.util.Base64.decode(r.get("base64").getAsString(), android.util.Base64.DEFAULT);
                        original = decodeScaled(data, 1080);
                        data = null;
                    }
                }
            } catch (Exception e) {
                err = e.getMessage();
            }
            final Bitmap bmp = original;
            final long size = bytes;
            final String failure = err;
            runOnUiThread(() -> showImageDialog(entry, bmp, size, failure));
        });
    }

    private void showImageDialog(String entry, Bitmap original, long originalSize, String error) {
        setStatus("");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, dp(8), pad, 0);

        LinearLayout previews = new LinearLayout(this);
        previews.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView l1 = new TextView(this);
        l1.setText(R.string.re_original);
        l1.setTextSize(12f);
        left.addView(l1);
        ImageView iv1 = new ImageView(this);
        iv1.setAdjustViewBounds(true);
        iv1.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv1.setBackgroundColor(0x22888888);
        if (original != null) iv1.setImageBitmap(original);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(120), 1f);
        left.addView(iv1, ilp);
        TextView l1b = new TextView(this);
        l1b.setText(original == null ? "not an image" :
                original.getWidth() + "x" + original.getHeight() + "  " + human(originalSize));
        l1b.setTextSize(11f);
        l1b.setAlpha(0.7f);
        left.addView(l1b);
        previews.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView l2 = new TextView(this);
        l2.setText(R.string.re_replacement);
        l2.setTextSize(12f);
        right.addView(l2);
        final ImageView iv2 = new ImageView(this);
        iv2.setAdjustViewBounds(true);
        iv2.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv2.setBackgroundColor(0x22888888);
        LinearLayout.LayoutParams ilp2 = new LinearLayout.LayoutParams(0, dp(120), 1f);
        right.addView(iv2, ilp2);
        final TextView l2b = new TextView(this);
        l2b.setText("none yet");
        l2b.setTextSize(11f);
        l2b.setAlpha(0.7f);
        right.addView(l2b);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -2, 1f);
        rlp.leftMargin = dp(8);
        previews.addView(right, rlp);
        box.addView(previews);

        TextView note = new TextView(this);
        note.setTextSize(11f);
        note.setAlpha(0.8f);
        note.setPadding(0, dp(8), 0, 0);
        note.setText(error != null ? getString(R.string.re_read_failed, error)
                : getString(R.string.re_same_format));
        box.addView(note);

        final File[] chosen = new File[1];
        MaterialButton pickReplacement = new MaterialButton(this);
        pickReplacement.setText(R.string.re_pick_replacement);
        pickReplacement.setAllCaps(false);
        pickReplacement.setTextSize(13f);
        pickReplacement.setOnClickListener(v -> replacementPicker.launch("image/*"));
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(-1, dp(44));
        prp.topMargin = dp(8);
        box.addView(pickReplacement, prp);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(entry)
                .setView(sv)
                .setPositiveButton(R.string.re_apply, null)
                .setNegativeButton(R.string.re_close, null)
                .create();

        // keep the replacement picker wired to this dialog while it is open
        this.pendingReplacement = (file, preview, caption) -> {
            chosen[0] = file;
            Bitmap b = decodeScaled(file.getPath(), 1080);
            preview.setImageBitmap(b);
            String ext = ext(file.getName());
            String want = ext(entry);
            String warn = "";
            if (!ext.equals(want)) warn += " Format differs (" + ext + " vs " + want + ").";
            if (b != null && original != null && (b.getWidth() != original.getWidth() || b.getHeight() != original.getHeight())) {
                warn += " Size differs (" + b.getWidth() + "x" + b.getHeight() + " vs "
                        + original.getWidth() + "x" + original.getHeight() + ").";
            }
            if (file.length() > 20L * 1024 * 1024) warn += " Over 20 MB.";
            caption.setText(ext + "  " + (b == null ? "unreadable" : b.getWidth() + "x" + b.getHeight())
                    + "  " + human(file.length()) + (warn.isEmpty() ? "  looks fine" : warn));
        };

        dialog.setOnShowListener(d -> {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (chosen[0] == null) {
                    Toast.makeText(this, R.string.re_pick_first, Toast.LENGTH_SHORT).show();
                    return;
                }
                dialog.dismiss();
                replaceImage(entry, chosen[0]);
            });
        });
        this.currentReplacementViews = new Object[]{iv2, l2b};
        dialog.setOnDismissListener(d -> {
            pendingReplacement = null;
            currentReplacementViews = null;
        });
        dialog.show();
    }

    private interface ReplacementHandler {
        void onPicked(File file, ImageView preview, TextView caption);
    }

    private ReplacementHandler pendingReplacement;
    private Object[] currentReplacementViews;

    private final androidx.activity.result.ActivityResultLauncher<String> replacementPicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.GetContent(), uri -> {
                if (uri == null || pendingReplacement == null || currentReplacementViews == null) return;
                try {
                    String name = "img_" + System.currentTimeMillis();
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
                    pendingReplacement.onPicked(out, (ImageView) currentReplacementViews[0], (TextView) currentReplacementViews[1]);
                } catch (Exception e) {
                    toast(getString(R.string.re_import_image_failed, e.getMessage()));
                }
            });

    private void replaceImage(String entry, File source) {
        setStatus(getString(R.string.re_replacing, entry));
        JsonObject args = new JsonObject();
        args.addProperty("session", session);
        args.addProperty("entry", entry);
        args.addProperty("source_path", source.getPath());
        exec.execute(() -> {
            try {
                JsonObject r = call("mp_apk_replace_image", args);
                final long size = r.has("size") ? r.get("size").getAsLong() : source.length();
                runOnUiThread(() -> setStatus(entry + " replaced (" + human(size) + "). Tap Build to produce a signed APK."));
            } catch (Exception e) {
                setStatus(getString(R.string.re_replace_failed, e.getMessage()));
            }
        });
    }

    // ---------- build ----------

    private void build() {
        if (session == null) return;
        setStatus(getString(R.string.re_building));
        buildBtn.setEnabled(false);
        JsonObject args = new JsonObject();
        args.addProperty("session", session);
        exec.execute(() -> {
            try {
                JsonObject r = call("mp_apk_build", args);
                final String out = r.has("output") ? r.get("output").getAsString() : r.toString();
                String report;
                try {
                    JsonObject verifyArgs = new JsonObject();
                    verifyArgs.addProperty("path", out);
                    JsonObject v = call("mp_apk_verify", verifyArgs);
                    StringBuilder sb = new StringBuilder();
                    sb.append(v.has("verdict") ? v.get("verdict").getAsString() : "").append("\n\n");
                    sb.append(getString(R.string.re_rep_file)).append(out).append('\n');
                    sb.append(getString(R.string.re_rep_package)).append(str(v, "package")).append('\n');
                    sb.append(getString(R.string.re_rep_version)).append(str(v, "version_name")).append(" (").append(str(v, "version_code")).append(")\n");
                    sb.append(getString(R.string.re_rep_signature)).append(str(v, "signature_status"));
                    String schemes = str(v, "signature_schemes");
                    if (!schemes.isEmpty()) sb.append(" [").append(schemes).append(']');
                    sb.append('\n');
                    String sha = str(v, "certificate_sha256");
                    if (!sha.isEmpty()) sb.append(getString(R.string.re_rep_cert)).append(sha).append('\n');
                    if (v.has("signature_errors") && v.get("signature_errors").isJsonArray()
                            && v.getAsJsonArray("signature_errors").size() > 0) {
                        sb.append(getString(R.string.re_rep_sig_errors)).append(v.getAsJsonArray("signature_errors").toString()).append('\n');
                    }
                    sb.append(getString(R.string.re_rep_entries)).append(str(v, "entries")).append("  ").append(getString(R.string.re_rep_size)).append(human(v.has("size") ? v.get("size").getAsLong() : 0));
                    report = sb.toString();
                } catch (Exception ve) {
                    report = getString(R.string.re_built, out) + "\n\n" + getString(R.string.re_verify_failed, ve.getMessage());
                }
                final String message = report;
                runOnUiThread(() -> {
                    buildBtn.setEnabled(true);
                    setStatus(getString(R.string.re_built, out));
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(getString(io.github.abdurazaaqmohammed.MPManager.R.string.re_build_done))
                            .setMessage(message)
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    buildBtn.setEnabled(true);
                    setStatus(getString(R.string.re_build_failed, e.getMessage()));
                });
            }
        });
    }

    // ---------- small helpers ----------

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return "";
        try {
            return o.get(key).getAsString();
        } catch (Exception e) {
            return o.get(key).toString();
        }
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

    private static Bitmap decodeScaled(String path, int maxPx) {
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, probe);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(probe.outWidth, probe.outHeight, maxPx);
        return BitmapFactory.decodeFile(path, opts);
    }

    private static Bitmap decodeScaled(byte[] data, int maxPx) {
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, probe);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize(probe.outWidth, probe.outHeight, maxPx);
        return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
    }

    private static int sampleSize(int w, int h, int maxPx) {
        int s = 1;
        if (w <= 0 || h <= 0) return s;
        while (w / (s * 2) >= maxPx || h / (s * 2) >= maxPx) s *= 2;
        return s;
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase();
    }

    private static String normalizeHex(String v) {
        int c = parseColor(v, 0xFF888888);
        return String.format("#%06X", c & 0xFFFFFF);
    }

    private static int[] channels(String v) {
        int c = parseColor(v, 0xFF888888);
        return new int[]{(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF};
    }

    /** Parses #RGB, #RRGGBB or #AARRGGBB; returns fallback when unreadable. */
    static int parseColor(String v, int fallback) {
        if (v == null) return fallback;
        String s = v.trim().replace("#", "");
        try {
            if (s.length() == 3) {
                int r = Integer.parseInt(s.substring(0, 1), 16) * 17;
                int g = Integer.parseInt(s.substring(1, 2), 16) * 17;
                int b = Integer.parseInt(s.substring(2, 3), 16) * 17;
                return 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            if (s.length() == 6) return 0xFF000000 | (int) Long.parseLong(s, 16);
            if (s.length() == 8) return (int) Long.parseLong(s, 16);
        } catch (Exception ignored) {
        }
        return fallback;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        exec.shutdownNow();
    }
}
