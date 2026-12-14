package io.github.abdurazaaqmohammed.studio;

import android.os.Bundle;
import android.provider.DocumentsContract;
import java.util.HashMap;
import java.util.Map;
import android.net.Uri;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.result.contract.ActivityResultContracts;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.ui.common.util.UiButtons;
import io.github.abdurazaaqmohammed.util.misc.AppExecutors;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class OfflineLayoutActivity extends BaseActivity implements io.github.abdurazaaqmohammed.agent.AssistantContext.Source {
    private String diagramFilename;
    private io.github.abdurazaaqmohammed.agent.AssistantContext focusedDeclaration;

    @Override public io.github.abdurazaaqmohammed.agent.AssistantContext assistantContext() {
        return focusedDeclaration == null
                ? new io.github.abdurazaaqmohammed.agent.AssistantContext(diagramFilename, null, null, 0, 0, 0)
                    .withScreen(getString(R.string.offline_layout_title))
                : focusedDeclaration;
    }
    private LinearLayout rows;
    private final java.util.ArrayList<View> tiles = new java.util.ArrayList<>();
    private TextView status;
    private View choose;
    private final androidx.activity.result.ActivityResultLauncher<Uri> folderPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), this::selectFolder);
    private LinearLayout intro;
    private ScrollView diagram;
    private ScrollView declaration;
    private TextView source;
    private MaterialToolbar toolbar;
    private TextView referenceText;
    private View chooseTable, chooseSmali;
    private String selectedId, numericId;
    private int referenceRequest;
    private static final String[] DOCUMENT_TYPES = {"text/plain", "text/xml", "application/xml", "application/octet-stream"};
    private final androidx.activity.result.ActivityResultLauncher<String[]> tablePicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> inspectReferences(uri, true));
    private final androidx.activity.result.ActivityResultLauncher<String[]> smaliPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> inspectReferences(uri, false));
    private final androidx.activity.result.ActivityResultLauncher<String[]> picker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::open);

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(MaterialColors.getColor(root, com.google.android.material.R.attr.colorSurface));
        MaterialToolbar bar = toolbar = new MaterialToolbar(this);
        bar.setTitle(R.string.offline_layout_title);
        bar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        bar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
        bar.setNavigationOnClickListener(v -> { if (!showDiagram()) finish(); });
        root.addView(bar);

        intro = new LinearLayout(this);
        intro.setOrientation(LinearLayout.VERTICAL);
        intro.setPaddingRelative(dp(16), dp(8), dp(16), dp(12));
        status = new TextView(this);
        status.setTextAppearance(R.style.Studio_Text_Body);
        status.setText(R.string.offline_layout_intro);
        intro.addView(status);
        choose = UiButtons.create(this, R.string.offline_layout_choose, UiButtons.Variant.PRIMARY);
        choose.setOnClickListener(v -> picker.launch(new String[] {"text/xml", "application/xml", "text/plain", "application/octet-stream"}));
        intro.addView(choose);
        View folderAction = UiButtons.create(this, R.string.offline_layout_folder, UiButtons.Variant.TEXT);
        folderAction.setOnClickListener(v -> folderPicker.launch(null));
        intro.addView(folderAction);
        root.addView(intro);

        ScrollView scroll = diagram = new ScrollView(this);
        scroll.setFillViewport(true);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPaddingRelative(dp(16), 0, dp(16), dp(24));
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        declaration = new ScrollView(this);
        declaration.setVisibility(View.GONE);
        source = new TextView(this);
        source.setTextIsSelectable(true);
        source.setTextAppearance(R.style.Studio_Text_Body);
        source.setTypeface(Typeface.MONOSPACE);
        source.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        source.setTextDirection(View.TEXT_DIRECTION_LTR);
        source.setPadding(dp(16), dp(12), dp(16), dp(16));
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.addView(source);
        referenceText = new TextView(this);
        referenceText.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        details.addView(referenceText);
        chooseTable = UiButtons.create(this, R.string.offline_layout_choose_table, UiButtons.Variant.TEXT);
        chooseTable.setOnClickListener(v -> tablePicker.launch(DOCUMENT_TYPES));
        details.addView(chooseTable);
        chooseSmali = UiButtons.create(this, R.string.offline_layout_choose_smali, UiButtons.Variant.TEXT);
        chooseSmali.setOnClickListener(v -> smaliPicker.launch(DOCUMENT_TYPES));
        details.addView(chooseSmali);
        declaration.addView(details);
        root.addView(declaration, new LinearLayout.LayoutParams(-1, 0, 1));
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (!showDiagram()) finish(); }
        });
        setContentView(root);
    }

    private void open(Uri uri) {
        if (uri == null) return;
        showDiagram();
        choose.setEnabled(false);
        status.setText(R.string.offline_layout_loading);
        rows.removeAllViews();
        AppExecutors.io().execute(() -> {
            try {
                String xml = read(uri);
                List<LayoutXml.Element> elements = LayoutXml.parse(xml);
                AppExecutors.runOnUiIfAlive(this, () -> show(elements, xml));
            } catch (IOException | org.xmlpull.v1.XmlPullParserException | SecurityException e) {
                AppExecutors.runOnUiIfAlive(this, () -> {
                    choose.setEnabled(true);
                    status.setText(R.string.offline_layout_failed);
                });
            }
        });
    }

    private void selectFolder(Uri tree) {
        if (tree == null) return;
        status.setText(R.string.offline_layout_loading);
        AppExecutors.io().execute(() -> {
            Map<String, Uri> choices = new java.util.TreeMap<>();
            try {
                String root = DocumentsContract.getTreeDocumentId(tree);
                Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root);
                try (var cursor = getContentResolver().query(children,
                        new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE},
                        null, null, null)) {
                    if (cursor != null) for (int n = 0; n < 1024 && cursor.moveToNext(); n++) {
                        String name = cursor.getString(1);
                        if (name != null && name.matches("[a-z0-9_]+\\.xml")
                                && !DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) {
                            choices.put(name, DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)));
                        }
                    }
                }
            } catch (RuntimeException ignored) { choices.clear(); }
            AppExecutors.runOnUiIfAlive(this, () -> {
                if (choices.isEmpty()) { status.setText(R.string.offline_layout_failed); return; }
                String[] names = choices.keySet().toArray(new String[0]);
                status.setText(R.string.offline_layout_intro);
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.offline_layout_choose)
                        .setItems(names, (dialog, index) -> openWithSiblings(names[index], choices))
                        .setNegativeButton(android.R.string.cancel, null).show();
            });
        });
    }

    private void openWithSiblings(String filename, Map<String, Uri> files) {
        showDiagram();
        choose.setEnabled(false);
        status.setText(R.string.offline_layout_loading);
        rows.removeAllViews();
        AppExecutors.io().execute(() -> {
            try {
                String text = read(files.get(filename));
                var main = new LayoutDiagram.Document(text, LayoutXml.parse(text));
                Map<String, LayoutDiagram.Document> siblings = new HashMap<>();
                java.util.ArrayDeque<LayoutXml.Element> pending = new java.util.ArrayDeque<>(main.elements());
                java.util.HashSet<String> seen = new java.util.HashSet<>();
                seen.add(filename);
                while (!pending.isEmpty() && seen.size() < 24) {
                    String ref = pending.remove().include();
                    if (ref == null || !ref.matches("@layout/[a-z0-9_]+")) continue;
                    String child = ref.substring(8) + ".xml";
                    if (!seen.add(child) || !files.containsKey(child)) continue;
                    try {
                        String xml = read(files.get(child));
                        var doc = new LayoutDiagram.Document(xml, LayoutXml.parse(xml));
                        siblings.put(child, doc);
                        pending.addAll(doc.elements());
                    } catch (IOException | org.xmlpull.v1.XmlPullParserException | SecurityException ignored) { }
                }
                var diagram = LayoutDiagram.expand(filename, main, siblings);
                AppExecutors.runOnUiIfAlive(this, () -> showRows(diagram));
            } catch (IOException | org.xmlpull.v1.XmlPullParserException | SecurityException e) {
                AppExecutors.runOnUiIfAlive(this, () -> {
                    choose.setEnabled(true);
                    status.setText(R.string.offline_layout_failed);
                });
            }
        });
    }

    private String read(Uri uri) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("Unavailable");
            byte[] buf = new byte[8192];
            for (int count; (count = in.read(buf)) != -1;) {
                if (out.size() + count > LayoutXml.MAX_BYTES) throw new IOException("Too large");
                out.write(buf, 0, count);
            }
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        }
    }

    private void show(List<LayoutXml.Element> elements, String xml) {
        showRows(LayoutDiagram.expand(null, new LayoutDiagram.Document(xml, elements), Map.of()));
    }

    private void showRows(List<LayoutDiagram.Row> elements) {
        choose.setEnabled(true);
        rows.removeAllViews();
        status.setText(getString(R.string.offline_layout_loaded, Integer.toString(elements.size())));
        diagramFilename = elements.isEmpty() ? null : elements.get(0).filename();
        tiles.clear();
        java.util.ArrayList<LinearLayout> levels = new java.util.ArrayList<>();
        levels.add(rows);
        Map<String, String[]> lineCache = new HashMap<>();
        for (LayoutDiagram.Row row : elements) {
            LayoutXml.Element element = row.element();
            int depth = row.depth();
            while (levels.size() > depth + 1) levels.remove(levels.size() - 1);
            LinearLayout parent = levels.get(depth);
            MaterialCardView card = new MaterialCardView(this);
            card.setRadius(dp(12));
            card.setCardElevation(0);
            card.setCardBackgroundColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorSurfaceContainer));
            card.setStrokeColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorOutline));
            card.setStrokeWidth(dp(1));
            TextView label = new TextView(this);
            label.setTextAppearance(R.style.Studio_Text_Body);
            label.setMinHeight(dp(48));
            label.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            label.setTextDirection(View.TEXT_DIRECTION_LTR);
            label.setTypeface(Typeface.MONOSPACE);
            label.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setText(row.includedFile() != null ? "include  " + row.includedFile()
                    : element.id() == null ? element.name() : element.name() + "  " + element.id());
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.addView(label);
            if (element.placeholder() && row.includedFile() == null) {
                TextView note = new TextView(this);
                note.setText(element.include() != null ? R.string.offline_layout_missing_include : R.string.offline_layout_placeholder);
                note.setTextColor(MaterialColors.getColor(note, com.google.android.material.R.attr.colorOnSurfaceVariant));
                note.setPaddingRelative(dp(12), 0, dp(12), dp(8));
                tile.addView(note);
            }
            LinearLayout children = new LinearLayout(this);
            children.setOrientation(element.horizontal() ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            children.setPaddingRelative(dp(4), 0, dp(4), 0);
            tile.addView(children);
            levels.add(children);
            card.addView(tile);
            label.setFocusable(true);
            label.setOnClickListener(v -> showSource(element,
                    lineCache.computeIfAbsent(row.filename(), ignored -> row.source().split("\\r\\n|\\r|\\n", -1)),
                    row.filename()));
            tiles.add(label);
            boolean sideBySide = parent.getOrientation() == LinearLayout.HORIZONTAL;
            LinearLayout.LayoutParams lp = sideBySide
                    ? new LinearLayout.LayoutParams(0, -2, 1)
                    : new LinearLayout.LayoutParams(-1, -2);
            lp.setMarginStart(dp(depth == 0 ? 0 : 4));
            lp.setMarginEnd(dp(depth == 0 ? 0 : 4));
            lp.bottomMargin = dp(8);
            parent.addView(card, lp);
        }
    }

    private void showSource(LayoutXml.Element element, String[] lines, String filename) {
        int line = Math.max(1, Math.min(element.startLine(), lines.length));
        android.text.SpannableStringBuilder snippet = new android.text.SpannableStringBuilder();
        int selectedEnd = 0;
        for (int i = line; i <= Math.min(lines.length, Math.max(line + 3, element.endLine())); i++) {
            snippet.append(i == line ? "> " : "  ").append(Integer.toString(i)).append("  ").append(lines[i - 1]).append('\n');
            if (i <= element.endLine()) selectedEnd = snippet.length();
        }
        if (selectedEnd > 0) snippet.setSpan(new android.text.style.BackgroundColorSpan(
                MaterialColors.getColor(source, com.google.android.material.R.attr.colorSurfaceContainerHigh)),
                0, selectedEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        source.setText(snippet);
        String declarationText = snippet.subSequence(0, Math.min(1800, selectedEnd)).toString();
        focusedDeclaration = new io.github.abdurazaaqmohammed.agent.AssistantContext(
                filename, null, null, line, line, element.endLine(), getString(R.string.offline_layout_title), declarationText);
        referenceRequest++;
        selectedId = LayoutReferences.name(element.id());
        numericId = null;
        int actions = selectedId == null ? View.GONE : View.VISIBLE;
        chooseTable.setVisibility(actions);
        chooseSmali.setVisibility(actions);
        referenceText.setText(selectedId == null ? R.string.offline_layout_no_id : R.string.offline_layout_candidates_help);
        toolbar.setTitle(getString(R.string.offline_layout_line, Integer.toString(line)));
        toolbar.setSubtitle(filename);
        intro.setVisibility(View.GONE);
        diagram.setVisibility(View.GONE);
        declaration.setVisibility(View.VISIBLE);
        declaration.scrollTo(0, 0);
    }

    private void inspectReferences(Uri uri, boolean table) {
        if (uri == null || selectedId == null || declaration.getVisibility() != View.VISIBLE) return;
        int request = ++referenceRequest;
        String name = selectedId, number = numericId;
        referenceText.setText(R.string.offline_layout_loading);
        AppExecutors.io().execute(() -> {
            try {
                String text = read(uri);
                if (table) {
                    String mapped = LayoutReferences.numeric(text, name);
                    AppExecutors.runOnUiIfAlive(this, () -> {
                        if (request != referenceRequest) return;
                        numericId = mapped;
                        referenceText.setText(mapped == null ? getString(R.string.offline_layout_no_mapping)
                                : getString(R.string.offline_layout_mapping, mapped));
                    });
                } else {
                    List<String> hits = LayoutReferences.candidates(text, name, number);
                    AppExecutors.runOnUiIfAlive(this, () -> {
                        if (request != referenceRequest) return;
                        referenceText.setText(hits.isEmpty() ? getString(R.string.offline_layout_no_hits)
                                : getString(R.string.offline_layout_hits) + "\n" + String.join("\n", hits));
                    });
                }
            } catch (IOException | org.xmlpull.v1.XmlPullParserException | SecurityException e) {
                AppExecutors.runOnUiIfAlive(this, () -> {
                    if (request == referenceRequest) referenceText.setText(R.string.offline_layout_reference_error);
                });
            }
        });
    }

    private boolean showDiagram() {
        if (declaration.getVisibility() != View.VISIBLE) return false;
        referenceRequest++;
        focusedDeclaration = null;
        declaration.setVisibility(View.GONE);
        intro.setVisibility(View.VISIBLE);
        diagram.setVisibility(View.VISIBLE);
        toolbar.setTitle(R.string.offline_layout_title);
        toolbar.setSubtitle(null);
        return true;
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
