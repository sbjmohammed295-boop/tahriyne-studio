package io.github.abdurazaaqmohammed.agent;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * Providers and models on one surface.
 *
 * <p>The split that matters is visible without touching a filter: models that work with no key and
 * models that need one sit in two labelled groups with their counts, every row says which it is,
 * and every provider chip says whether it needs a key at all. A segmented control narrows the list
 * to one group, the key field lives at the top of the models area with its saved state, and the
 * actions that change something (fetch, test, use, remove failing) are always in the same places.
 *
 * <p>Nothing that worked before was dropped: each provider keeps its own key and model, the model
 * list is fetched from the provider itself, testing is per model and in bulk, failing models are
 * removed in one go, selection can be applied to everything currently shown, and the base URL is
 * still editable for a provider that is not in the catalog.
 */
public class AgentSettingsActivity extends BaseActivity implements AssistantContext.Source {

    @Override
    public AssistantContext assistantContext() {
        return new AssistantContext(null, null, null, 0, 0, 0)
                .withScreen(getString(R.string.agent_menu_settings));
    }

    private static final int BG = 0xFF0A0A0E;
    private static final int SURFACE = 0xFF12121A;
    private static final int SURFACE_2 = 0xFF17171F;
    private static final int LINE = 0x1FFFFFFF;
    private static final int TEXT = 0xFFF4F4F8;
    private static final int MUTED = 0xFF8C8CA4;
    private static final int ACCENT = 0xFF8B7CFF;
    private static final int OK = 0xFF45D483;
    private static final int WARN = 0xFFF5B544;
    private static final int BAD = 0xFFFF6B6B;

    /** Which group the segmented control is showing. */
    private static final int GROUP_ALL = 0, GROUP_FREE = 1, GROUP_KEYED = 2;

    private MaterialToolbar toolbar;
    private LinearLayout segments;
    private LinearLayout chipsRow;
    private LinearLayout keyRow;
    private TextView keyState;
    private EditText keyField;
    private EditText search;
    private TextView count;
    private LinearLayout list;
    private TextView status;
    private MaterialButton fetchButton;
    private MaterialButton testButton;
    private MaterialButton useButton;
    private MaterialButton removeButton;

    private List<AgentStore.Entry> models = new ArrayList<>();
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private volatile boolean testing;
    private volatile boolean fetching;
    private int group = GROUP_ALL;
    private String query = "";

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(BG);

        toolbar = new MaterialToolbar(this);
        toolbar.setTitle(R.string.ap_title);
        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        toolbar.setNavigationOnClickListener(v -> finish());
        // About me lives in the settings, one tap from the top of the screen.
        MaterialButton about = new MaterialButton(this);
        about.setText(R.string.agent_profile_title);
        about.setContentDescription(getString(R.string.agent_profile_hint));
        about.setOnClickListener(v -> AssistantProfile.edit(this, null));
        toolbar.addView(about, new androidx.appcompat.widget.Toolbar.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.END));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        root.addView(buildHeader(), new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        list.setPadding(pad, dp(4), pad, dp(8));
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        status = label("", 13f, MUTED);
        status.setPadding(pad, dp(2), pad, dp(4));
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        root.addView(buildBottomBar(), new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        models = AgentStore.load(this);
        restoreProvider();
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveProvider();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        exec.shutdownNow();
    }

    // ------------------------------------------------------------------ header

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        header.setPadding(pad, 0, pad, dp(6));

        segments = new LinearLayout(this);
        segments.setOrientation(LinearLayout.HORIZONTAL);
        segments.setBackground(round(SURFACE, LINE, 16));
        segments.setPadding(dp(4), dp(4), dp(4), dp(4));
        String[] labels = {getString(R.string.ap_seg_all), getString(R.string.ap_seg_free), getString(R.string.ap_seg_keyed)};
        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            TextView segment = label(labels[i], 15f, MUTED);
            segment.setGravity(Gravity.CENTER);
            segment.setPadding(0, dp(11), 0, dp(11));
            segment.setOnClickListener(v -> {
                group = which;
                paintSegments();
                render();
            });
            segments.addView(segment, new LinearLayout.LayoutParams(0, -2, 1f));
            if (i == 0) segment.setTag("first");
        }
        header.addView(segments, new LinearLayout.LayoutParams(-1, -2));
        paintSegments();

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipToPadding(false);
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setPadding(0, dp(10), 0, dp(2));
        chipScroll.addView(chipsRow);
        header.addView(chipScroll, new LinearLayout.LayoutParams(-1, -2));

        keyRow = new LinearLayout(this);
        keyRow.setOrientation(LinearLayout.HORIZONTAL);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        keyRow.setBackground(round(SURFACE, LINE, 15));
        keyRow.setPadding(dp(12), dp(4), dp(12), dp(4));
        keyState = label("", 13f, MUTED);
        keyField = new EditText(this);
        keyField.setHint(R.string.ap_key_hint);
        keyField.setTextSize(14f);
        keyField.setSingleLine(true);
        keyField.setTextColor(TEXT);
        keyField.setHintTextColor(MUTED);
        keyField.setBackground(null);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable e) { paintKeyState(); }
        });
        TextView edit = label("✎", 18f, ACCENT);
        edit.setPadding(dp(10), dp(8), dp(2), dp(8));
        edit.setOnClickListener(v -> editUrlAndKey());
        keyRow.addView(keyState, new LinearLayout.LayoutParams(-2, -2));
        keyRow.addView(keyField, new LinearLayout.LayoutParams(0, -2, 1f));
        keyRow.addView(edit, new LinearLayout.LayoutParams(-2, -2));
        header.addView(keyRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);
        fetchButton = action(getString(R.string.ap_fetch), false, v -> fetch());
        testButton = action(getString(R.string.ap_test), true, v -> testSelected());
        actions.addView(fetchButton, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, dp(52), 1f);
        gap.leftMargin = dp(8);
        actions.addView(testButton, gap);
        header.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        MaterialButton health = action(getString(R.string.ap_health), false, v -> healthCheck());
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, dp(48));
        hp.topMargin = dp(8);
        header.addView(health, hp);

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setBackground(round(SURFACE, LINE, 15));
        searchRow.setPadding(dp(12), 0, dp(12), 0);
        TextView glass = label("⌕", 18f, MUTED);
        glass.setPadding(0, 0, dp(8), 0);
        search = new EditText(this);
        search.setHint(R.string.ap_search);
        search.setTextSize(14f);
        search.setSingleLine(true);
        search.setTextColor(TEXT);
        search.setHintTextColor(MUTED);
        search.setBackground(null);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable e) {
                query = e.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
        count = label("", 13f, ACCENT);
        LinearLayout.LayoutParams sr = new LinearLayout.LayoutParams(-1, dp(50));
        sr.topMargin = dp(8);
        searchRow.addView(glass, new LinearLayout.LayoutParams(-2, -2));
        searchRow.addView(search, new LinearLayout.LayoutParams(0, -2, 1f));
        searchRow.addView(count, new LinearLayout.LayoutParams(-2, -2));
        header.addView(searchRow, sr);
        return header;
    }

    private void paintSegments() {
        int[] bg = {0, 0, 0};
        for (int i = 0; i < segments.getChildCount(); i++) {
            TextView segment = (TextView) segments.getChildAt(i);
            boolean on = i == group;
            segment.setTextColor(on ? 0xFF0B0B10 : MUTED);
            segment.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            segment.setBackground(on ? round(ACCENT, 0, 13) : null);
        }
    }

    private void paintKeyState() {
        ProviderCatalog.Provider provider = currentProvider();
        String typed = AgentStore.normalizeKey(keyField.getText().toString());
        if (!typed.isEmpty()) {
            // Length and last four, not a row of dots: a key that was cut short has to be visible.
            String summary = AgentStore.keySummary(typed);
            int bar = summary.indexOf('|');
            keyState.setText(getString(R.string.ap_key_saved_summary,
                    Integer.parseInt(summary.substring(0, bar)), summary.substring(bar + 1)));
            keyState.setTextColor(OK);
        } else if (provider != null && provider.needsKey) {
            keyState.setText(getString(R.string.ap_needs_key));
            keyState.setTextColor(WARN);
        } else {
            keyState.setText(getString(R.string.ap_no_key_needed));
            keyState.setTextColor(OK);
        }
        if (toolbar != null) toolbar.setSubtitle(subtitleFor(provider));
    }

    private String subtitleFor(ProviderCatalog.Provider provider) {
        if (provider == null) return getString(R.string.ap_sub_none);
        String modelsText = getString(R.string.ap_sub_models, models.size());
        return provider.needsKey
                ? getString(R.string.ap_sub_keyed, provider.label) + " · " + modelsText
                : getString(R.string.ap_sub_free, provider.label) + " · " + modelsText;
    }

    private View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        int pad = dp(14);
        bar.setPadding(pad, dp(8), pad, dp(14));
        bar.setBackgroundColor(BG);
        removeButton = action(getString(R.string.ap_remove_failing), false, v -> removeFailing());
        useButton = action(getString(R.string.ap_use), true, v -> useSelected());
        bar.addView(removeButton, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, dp(52), 1.25f);
        gap.leftMargin = dp(8);
        bar.addView(useButton, gap);
        return bar;
    }

    // ------------------------------------------------------------------ providers

    private ProviderCatalog.Provider currentProvider() {
        return ProviderCatalog.byUrl(AgentStore.prefs(this).getString(AgentStore.P_URL, ""));
    }

    private void restoreProvider() {
        ProviderCatalog.Provider provider = currentProvider();
        if (provider == null) {
            String id = AgentStore.currentProvider(this);
            provider = ProviderCatalog.byId(id);
            if (provider != null) applyProvider(provider, false);
        }
        if (provider != null) {
            AgentStore.Provider saved = AgentStore.provider(this, provider.id);
            keyField.setText(saved == null ? "" : saved.key);
        }
        paintChips();
        paintKeyState();
    }

    private void paintChips() {
        chipsRow.removeAllViews();
        List<ProviderCatalog.Provider> catalog = ProviderCatalog.all();
        for (ProviderCatalog.Provider provider : catalog) {
            AgentStore.Provider saved = AgentStore.provider(this, provider.id);
            boolean active = provider.baseUrl.equalsIgnoreCase(
                    AgentStore.prefs(this).getString(AgentStore.P_URL, ""));
            int dot = !provider.needsKey ? OK : (saved != null && !saved.key.isEmpty() ? OK : WARN);
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(12), dp(9), dp(12), dp(9));
            chip.setBackground(round(active ? 0x2A8B7CFF : SURFACE_2, active ? 0x998B7CFF : LINE, 14));
            View dotView = new View(this);
            dotView.setBackground(round(dot, 0, 5));
            TextView name = label(provider.label, 14f, active ? 0xFFCFC7FF : 0xFFB9B9CC);
            name.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(9), dp(9));
            dlp.rightMargin = dp(7);
            chip.addView(dotView, dlp);
            chip.addView(name);
            chip.setOnClickListener(v -> {
                rememberCurrentProvider();
                applyProvider(provider, true);
                paintChips();
                paintKeyState();
                render();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = dp(7);
            chipsRow.addView(chip, clp);
        }
    }

    /** Switching provider keeps each one's own key and model, exactly as the old picker did. */
    private void applyProvider(ProviderCatalog.Provider chosen, boolean announce) {
        AgentStore.Provider saved = AgentStore.provider(this, chosen.id);
        AgentStore.setCurrentProvider(this, chosen.id);
        String url = saved != null && !saved.url.isEmpty() ? saved.url : chosen.baseUrl;
        String key = saved != null ? saved.key : "";
        AgentStore.prefs(this).edit()
                .putString(AgentStore.P_URL, url)
                .apply();
                AgentStore.setKey(this, key);
        keyField.setText(key);
        String model = saved != null && !saved.model.isEmpty() ? saved.model : chosen.defaultModel;
        if (!model.isEmpty()) {
            AgentStore.prefs(this).edit().putString(AgentStore.P_MODEL, model).apply();
            boolean have = false;
            for (AgentStore.Entry e : models) if (e.id.equals(model)) have = true;
            if (!have) {
                AgentStore.Entry e = new AgentStore.Entry();
                e.id = model;
                e.selected = true;
                models.add(0, e);
                AgentStore.save(this, models);
            }
        }
        if (announce) {
            setStatus(chosen.needsKey && key.isEmpty()
                    ? getString(R.string.ap_pick_keyed)
                    : getString(R.string.ap_pick_free));
        }
    }

    private void editUrlAndKey() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, dp(4), pad, dp(4));
        TextView urlHint = label(getString(R.string.ap_url_hint), 12f, MUTED);
        EditText url = new EditText(this);
        url.setText(AgentStore.prefs(this).getString(AgentStore.P_URL, ""));
        url.setSingleLine(true);
        url.setTextSize(13f);
        EditText apiKey = new EditText(this);
        apiKey.setText(keyField.getText().toString());
        apiKey.setHint(R.string.ap_key_hint);
        apiKey.setSingleLine(true);
        apiKey.setTextSize(13f);
        // Any OpenAI-compatible endpoint, including one whose /models call fails: the model id can
        // be typed here, so a provider outside the catalog is still usable.
        TextView modelHint = label(getString(R.string.ap_model_hint), 12f, MUTED);
        EditText modelField = new EditText(this);
        modelField.setText(AgentStore.prefs(this).getString(AgentStore.P_MODEL, ""));
        modelField.setHint(R.string.ap_model_hint);
        modelField.setSingleLine(true);
        modelField.setTextSize(13f);
        box.addView(urlHint);
        box.addView(url);
        box.addView(apiKey);
        box.addView(modelHint);
        box.addView(modelField);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ap_edit_title)
                .setView(box)
                .setPositiveButton(R.string.ap_save, (d, w) -> {
                    String fixed = AgentClient.normalizeBaseUrl(url.getText().toString());
                    String typedModel = modelField.getText().toString().trim();
                    AgentStore.prefs(this).edit()
                            .putString(AgentStore.P_URL, fixed)
                            .putString(AgentStore.P_MODEL, typedModel)
                            .apply();
                    AgentStore.setKey(this, apiKey.getText().toString().trim());
                    if (!typedModel.isEmpty()) {
                        boolean have = false;
                        for (AgentStore.Entry e : models) if (e.id.equals(typedModel)) have = true;
                        if (!have) {
                            AgentStore.Entry added = new AgentStore.Entry();
                            added.id = typedModel;
                            added.selected = true;
                            models.add(0, added);
                            AgentStore.save(this, models);
                        }
                    }
                    keyField.setText(AgentStore.normalizeKey(apiKey.getText().toString()));
                    rememberCurrentProvider();
                    paintChips();
                    paintKeyState();
                    render();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------------ actions

    private void saveProvider() {
        String url = AgentClient.normalizeBaseUrl(AgentStore.prefs(this).getString(AgentStore.P_URL, ""));
        AgentStore.prefs(this).edit()
                .putString(AgentStore.P_URL, url)
                .apply();
                AgentStore.setKey(this, AgentStore.normalizeKey(keyField.getText().toString()));
        rememberCurrentProvider();
    }

    private void rememberCurrentProvider() {
        ProviderCatalog.Provider known = currentProvider();
        if (known == null) return;
        AgentStore.Provider p = new AgentStore.Provider();
        p.id = known.id;
        p.url = AgentClient.normalizeBaseUrl(AgentStore.prefs(this).getString(AgentStore.P_URL, ""));
        p.key = AgentStore.normalizeKey(keyField.getText().toString());
        p.model = AgentStore.prefs(this).getString(AgentStore.P_MODEL, "");
        AgentStore.saveProvider(this, p);
    }

    private void fetch() {
        if (fetching) return;
        saveProvider();
        fetching = true;
        fetchButton.setEnabled(false);
        setStatus(getString(R.string.ap_fetching, AgentStore.client(this).getBaseUrl()));
        final AgentClient client = AgentStore.client(this);
        exec.execute(() -> {
            try {
                List<String> ids = client.listModels();
                Set<String> have = new HashSet<>();
                for (AgentStore.Entry e : models) have.add(e.id);
                for (String id : ids) {
                    if (have.add(id)) {
                        AgentStore.Entry e = new AgentStore.Entry();
                        e.id = id;
                        models.add(e);
                    }
                }
                AgentStore.save(this, models);
                runOnUiThread(() -> {
                    fetching = false;
                    fetchButton.setEnabled(true);
                    setStatus(getString(R.string.ap_found, ids.size()));
                    paintChips();
                    paintKeyState();
                    render();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    fetching = false;
                    fetchButton.setEnabled(true);
                    // The class name and the cause chain, not just the message: this is how the
                    // "models do not work" report turned out to be a TLS context that never built.
                    String why = AgentErrors.describe(error);
                    if (AgentErrors.isTlsProblem(error)) {
                        why = why + "\n" + getString(R.string.ap_fetch_tls);
                    }
                    setStatus(getString(R.string.ap_fetch_failed, why));
                    render();
                });
            }
        });
    }

    /**
     * Ask the configured provider one trivial question, then the keyless ones if it fails, and say
     * which one answered, with the allowance that provider itself returned.
     */
    private void healthCheck() {
        if (testing) {
            setStatus(getString(R.string.ap_testing_now));
            return;
        }
        testing = true;
        setStatus(getString(R.string.ap_health_running));
        exec.execute(() -> {
            ProviderHealth.Result result = ProviderHealth.check(this);
            testing = false;
            final String text = result.summary();
            runOnUiThread(() -> setStatus(text));
        });
    }

    private void testSelected() {
        List<AgentStore.Entry> targets = new ArrayList<>();
        for (AgentStore.Entry e : models) if (e.selected) targets.add(e);
        if (targets.isEmpty()) targets.addAll(models);
        testModels(targets);
    }

    private void testOne(AgentStore.Entry entry) {
        List<AgentStore.Entry> one = new ArrayList<>();
        one.add(entry);
        testModels(one);
    }

    private void testModels(List<AgentStore.Entry> targets) {
        if (testing) {
            setStatus(getString(R.string.ap_testing_now));
            return;
        }
        if (targets.isEmpty()) {
            setStatus(getString(R.string.ap_no_models));
            return;
        }
        saveProvider();
        testing = true;
        final AgentClient client = AgentStore.client(this);
        final List<AgentStore.Entry> run = new ArrayList<>(targets);
        exec.execute(() -> {
            int ok = 0, done = 0;
            for (AgentStore.Entry e : run) {
                done++;
                final int step = done;
                runOnUiThread(() -> setStatus(getString(R.string.ap_testing, step, run.size(), e.id)));
                String err = client.test(e.id);
                e.status = err == null ? AgentStore.ST_OK : AgentStore.ST_FAIL;
                e.error = err == null ? "" : err;
                if (err == null) ok++;
                AgentStore.save(this, models);
                runOnUiThread(this::render);
            }
            testing = false;
            final int passed = ok;
            runOnUiThread(() -> setStatus(getString(R.string.ap_test_done, passed, run.size() - passed)));
        });
    }

    private void removeFailing() {
        List<AgentStore.Entry> keep = new ArrayList<>();
        int removed = 0;
        for (AgentStore.Entry e : models) {
            if (e.status == AgentStore.ST_FAIL) removed++;
            else keep.add(e);
        }
        models = keep;
        AgentStore.save(this, models);
        setStatus(getString(R.string.ap_removed, removed));
        render();
    }

    private void useSelected() {
        String chosen = "";
        for (AgentStore.Entry e : models) {
            if (e.selected && e.status != AgentStore.ST_FAIL) { chosen = e.id; break; }
        }
        if (chosen.isEmpty()) {
            for (AgentStore.Entry e : models) {
                if (e.selected) { chosen = e.id; break; }
            }
        }
        if (chosen.isEmpty()) {
            setStatus(getString(R.string.ap_select_one));
            return;
        }
        AgentStore.prefs(this).edit().putString(AgentStore.P_MODEL, chosen).apply();
        rememberCurrentProvider();
        setStatus(getString(R.string.ap_using, chosen));
        paintKeyState();
    }

    private void selectShown(boolean value) {
        for (AgentStore.Entry e : models) {
            if (!matches(e)) continue;
            e.selected = value;
        }
        AgentStore.save(this, models);
        render();
    }

    // ------------------------------------------------------------------ list

    private boolean matches(AgentStore.Entry entry) {
        ProviderCatalog.Provider provider = currentProvider();
        boolean providerIsFree = provider != null && provider.free;
        if (!query.isEmpty() && !entry.id.toLowerCase(Locale.ROOT).contains(query)) return false;
        boolean free = ModelNames.isFree(entry.id, providerIsFree);
        if (group == GROUP_FREE && !free) return false;
        if (group == GROUP_KEYED && free) return false;
        return true;
    }

    private void render() {
        list.removeAllViews();
        ProviderCatalog.Provider provider = currentProvider();
        boolean providerIsFree = provider != null && provider.free;

        if (provider == null) {
            list.addView(emptyCard(getString(R.string.ap_empty_title), getString(R.string.ap_empty_body)));
            count.setText("");
            paintKeyState();
            return;
        }

        List<AgentStore.Entry> free = new ArrayList<>();
        List<AgentStore.Entry> keyed = new ArrayList<>();
        int shown = 0;
        for (AgentStore.Entry e : models) {
            if (!matches(e)) continue;
            if (++shown > 400) break;
            if (ModelNames.isFree(e.id, providerIsFree)) free.add(e);
            else keyed.add(e);
        }
        count.setText(shown == 0 ? "" : String.valueOf(shown));

        if (group != GROUP_KEYED && !free.isEmpty()) {
            list.addView(groupBar(getString(R.string.ap_group_free), free.size(), OK,
                    getString(R.string.ap_group_free_hint)));
            for (AgentStore.Entry e : free) list.addView(modelRow(e, false));
        }
        if (group != GROUP_FREE && !keyed.isEmpty()) {
            list.addView(groupBar(getString(R.string.ap_group_keyed), keyed.size(), WARN,
                    getString(R.string.ap_group_keyed_hint)));
            for (AgentStore.Entry e : keyed) list.addView(modelRow(e, true));
        }
        if (shown == 0) {
            list.addView(emptyCard(getString(R.string.ap_no_models_title), getString(R.string.ap_no_models)));
        }
        if (!models.isEmpty()) {
            LinearLayout bulk = new LinearLayout(this);
            bulk.setOrientation(LinearLayout.HORIZONTAL);
            bulk.setPadding(0, dp(10), 0, 0);
            TextView all = label(getString(R.string.ap_select_shown), 13f, ACCENT);
            all.setPadding(dp(6), dp(8), dp(6), dp(8));
            all.setOnClickListener(v -> selectShown(true));
            TextView none = label(getString(R.string.ap_clear), 13f, MUTED);
            none.setPadding(dp(6), dp(8), dp(6), dp(8));
            none.setOnClickListener(v -> selectShown(false));
            bulk.addView(all, new LinearLayout.LayoutParams(-2, -2));
            bulk.addView(none, new LinearLayout.LayoutParams(-2, -2));
            list.addView(bulk);
        }
        paintKeyState();
    }

    private View groupBar(String title, int n, int color, String hint) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(round(0xFF0F0F16, LINE, 12));
        bar.setPadding(dp(12), dp(9), dp(12), dp(9));
        View accent = new View(this);
        accent.setBackground(round(color, 0, 3));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(5), dp(24));
        alp.rightMargin = dp(9);
        bar.addView(accent, alp);
        TextView t = label(title, 16f, TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(t);
        TextView c = label("  " + n, 13f, MUTED);
        bar.addView(c);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView h = label(hint, 12f, MUTED);
        bar.addView(h);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(4);
        bar.setLayoutParams(lp);
        return bar;
    }

    private View modelRow(AgentStore.Entry entry, boolean needsKey) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean failed = entry.status == AgentStore.ST_FAIL;
        boolean active = entry.id.equals(AgentStore.prefs(this).getString(AgentStore.P_MODEL, ""));
        int fill = failed ? 0x14FF6B6B : (entry.selected || active ? 0x1A8B7CFF : SURFACE);
        int stroke = failed ? 0x73FF6B6B : (entry.selected || active ? 0x8C8B7CFF : LINE);
        row.setBackground(round(fill, stroke, 16));
        row.setPadding(dp(12), dp(11), dp(10), dp(11));

        TextView mark = label(entry.selected ? "◉" : "○", 18f, entry.selected ? ACCENT : 0xFF4A4A5E);
        mark.setPadding(0, 0, dp(10), 0);
        row.addView(mark, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView name = label(entry.id, 15f, failed ? 0xFFFFB3B3 : TEXT);
        name.setSingleLine(true);
        name.setTextDirection(View.TEXT_DIRECTION_LTR);
        name.setGravity(Gravity.START);
        TextView meta = label(metaFor(entry), 12f, failed ? 0xFFB3B3 : MUTED);
        meta.setSingleLine(true);
        text.addView(name);
        text.addView(meta);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = label(needsKey ? getString(R.string.ap_key_badge) : getString(R.string.ap_no_key_badge),
                11f, needsKey ? WARN : OK);
        badge.setBackground(round(needsKey ? 0x22F5B544 : 0x2245D483, 0, 8));
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.rightMargin = dp(8);
        row.addView(badge, blp);

        TextView test = label("✓", 15f, ACCENT);
        test.setGravity(Gravity.CENTER);
        test.setBackground(round(SURFACE_2, LINE, 12));
        test.setOnClickListener(v -> testOne(entry));
        row.addView(test, new LinearLayout.LayoutParams(dp(40), dp(40)));

        if (failed) {
            TextView del = label("🗑", 14f, BAD);
            del.setGravity(Gravity.CENTER);
            del.setBackground(round(SURFACE_2, LINE, 12));
            del.setOnClickListener(v -> {
                models.remove(entry);
                AgentStore.save(this, models);
                setStatus(getString(R.string.ap_removed, 1));
                render();
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(40), dp(40));
            dlp.rightMargin = 0;
            dlp.leftMargin = dp(6);
            row.addView(del, dlp);
        }

        row.setOnClickListener(v -> {
            entry.selected = !entry.selected;
            AgentStore.save(this, models);
            render();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);
        return row;
    }

    private String metaFor(AgentStore.Entry entry) {
        if (entry.status == AgentStore.ST_FAIL) {
            return getString(R.string.ap_failed) + (entry.error.isEmpty() ? "" : " · " + entry.error);
        }
        if (entry.status == AgentStore.ST_OK) return getString(R.string.ap_ready);
        return getString(R.string.ap_untested);
    }

    private View emptyCard(String title, String body) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(round(0xFF101017, 0x33FFFFFF, 18));
        card.setPadding(dp(18), dp(20), dp(18), dp(20));
        TextView t = label(title, 16f, TEXT);
        t.setGravity(Gravity.CENTER);
        TextView b = label(body, 13f, MUTED);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(6), 0, 0);
        card.addView(t);
        card.addView(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    // ------------------------------------------------------------------ helpers

    private void setStatus(String text) {
        runOnUiThread(() -> status.setText(text == null ? "" : text));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private TextView label(String text, float size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }

    private MaterialButton action(String text, boolean primary, View.OnClickListener listener) {
        MaterialButton b = new MaterialButton(this);
        b.setText(text);
        b.setTextSize(14f);
        b.setAllCaps(false);
        b.setOnClickListener(listener);
        if (primary) {
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ACCENT));
            b.setTextColor(0xFF0B0B10);
        }
        return b;
    }

    private GradientDrawable round(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(1) / 2), stroke);
        return d;
    }
}
