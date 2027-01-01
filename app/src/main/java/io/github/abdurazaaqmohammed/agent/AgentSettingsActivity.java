package io.github.abdurazaaqmohammed.agent;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/** Provider (base URL + key), model fetching, multi-select, test-all and remove-failing. */
public class AgentSettingsActivity extends BaseActivity implements io.github.abdurazaaqmohammed.agent.AssistantContext.Source {
    @Override public io.github.abdurazaaqmohammed.agent.AssistantContext assistantContext() {
        return new io.github.abdurazaaqmohammed.agent.AssistantContext(null, null, null, 0, 0, 0)
                .withScreen(getString(io.github.abdurazaaqmohammed.MPManager.R.string.agent_menu_settings));
    }


    private EditText url, key, filter;
    private CheckBox freeOnly;
    private TextView status;
    private LinearLayout list;
    private List<AgentStore.Entry> models;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private volatile boolean testing;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        MaterialToolbar bar = new MaterialToolbar(this);
        bar.setTitle("AI providers and models");
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        col.setPadding(p, p, p, p);
        sv.addView(col, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        url = edit(col, "Base URL (OpenCode Zen: https://opencode.ai/zen/v1, OpenRouter: https://openrouter.ai/api/v1). It is fixed automatically.",
                AgentStore.prefs(this).getString(AgentStore.P_URL, "https://openrouter.ai/api/v1"));
        key = edit(col, "API key (stored on this device only)", AgentStore.prefs(this).getString(AgentStore.P_KEY, ""));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        button(col, "Use a free no-key model for tool work (Pollinations)", v -> {
            ProviderCatalog.Provider free = ProviderCatalog.byId("pollinations");
            if (free == null) return;
            rememberCurrentProvider();
            AgentStore.Provider saved = AgentStore.provider(this, free.id);
            AgentStore.setCurrentProvider(this, free.id);
            url.setText(saved != null && !saved.url.isEmpty() ? saved.url : free.baseUrl);
            key.setText("");
            String model = saved != null && !saved.model.isEmpty() ? saved.model : free.defaultModel;
            if (model != null && !model.isEmpty()) {
                boolean have = false;
                for (AgentStore.Entry e : models) if (e.id.equals(model)) have = true;
                if (!have) {
                    AgentStore.Entry entry = new AgentStore.Entry();
                    entry.id = model;
                    models.add(entry);
                }
                for (AgentStore.Entry e : models) e.selected = e.id.equals(model);
                AgentStore.save(this, models);
                AgentStore.prefs(this).edit().putString(AgentStore.P_MODEL, model).apply();
            }
            setStatus("Free provider set: " + free.label + ", no key. It allows one reply every 45 seconds.");
            render();
        });
        button(col, "MedBack model on this phone (offline)", v -> startActivity(
                new android.content.Intent(this, io.github.abdurazaaqmohammed.medback.MedBackModelActivity.class)));
        CheckBox engine = new CheckBox(this);
        engine.setText("MedBack engine (new loop; free providers keep the old one)");
        engine.setChecked(io.github.abdurazaaqmohammed.medback.MedBackEngine.INSTANCE.enabled(AgentStore.prefs(this)));
        engine.setOnCheckedChangeListener((v, checked) ->
                io.github.abdurazaaqmohammed.medback.MedBackEngine.INSTANCE.setEnabled(AgentStore.prefs(this), checked));
        col.addView(engine);
        button(col, "Choose a provider (free, no key / with key)", v -> pickPreset());
        button(col, "opencode on this phone (Linux, no key)", v -> startActivity(
                new android.content.Intent(this, io.github.abdurazaaqmohammed.linux.LinuxSetupActivity.class)));
        button(col, "Fetch models", v -> fetch());
        button(col, "Test selected models (all if none selected)", v -> testAll());
        button(col, "Remove all failing models", v -> removeFailing());
        LinearLayout sel = new LinearLayout(this);
        sel.setOrientation(LinearLayout.HORIZONTAL);
        button(sel, "Select shown", v -> setShown(true));
        button(sel, "Clear", v -> setShown(false));
        col.addView(sel);
        status = new TextView(this);
        status.setTextSize(13f);
        col.addView(status);
        freeOnly = new CheckBox(this);
        freeOnly.setText(io.github.abdurazaaqmohammed.MPManager.R.string.agent_model_free_only);
        freeOnly.setTextSize(13f);
        col.addView(freeOnly, new LinearLayout.LayoutParams(-1, -2));
        freeOnly.setOnCheckedChangeListener((v, checked) -> render());
        filter = edit(col, "Filter models", "");
        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { }
            public void afterTextChanged(Editable e) { render(); }
        });
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        models = AgentStore.load(this);
        render();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private EditText edit(LinearLayout parent, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        parent.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private void button(LinearLayout parent, String text, android.view.View.OnClickListener l) {
        MaterialButton btn = new MaterialButton(this);
        btn.setText(text);
        btn.setTextSize(13f);
        btn.setAllCaps(false);
        btn.setOnClickListener(l);
        parent.addView(btn, parent.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-1, -2));
    }

    private void pickPreset() {
        java.util.List<ProviderCatalog.Provider> catalog = ProviderCatalog.all();
        String[] names = new String[catalog.size()];
        for (int i = 0; i < catalog.size(); i++) names[i] = catalog.get(i).display();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Provider")
                .setItems(names, (d, i) -> {
                    ProviderCatalog.Provider chosen = catalog.get(i);
                    rememberCurrentProvider();
                    AgentStore.Provider saved = AgentStore.provider(this, chosen.id);
                    AgentStore.setCurrentProvider(this, chosen.id);
                    url.setText(saved != null && !saved.url.isEmpty() ? saved.url : chosen.baseUrl);
                    key.setText(saved != null ? saved.key : "");
                    String model = saved != null && !saved.model.isEmpty() ? saved.model : chosen.defaultModel;
                    boolean free = chosen.free;
                    boolean freeTier = chosen.freeTier;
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
                            render();
                        }
                    }
                    setStatus(free ? "Free endpoint, no key needed. Third-party service: do not send private data. Tap Test or Fetch models."
                            : freeTier ? "Paste your key for this provider, then tap Fetch models. Every model here has a free trial tier."
                            : "Paste your API key for this provider, then tap Fetch models.");
                })
                .show();
    }

    private void saveProvider() {
        String fixed = AgentClient.normalizeBaseUrl(url.getText().toString());
        if (!fixed.equals(url.getText().toString().trim())) url.setText(fixed);
        AgentStore.prefs(this).edit()
                .putString(AgentStore.P_URL, fixed)
                .putString(AgentStore.P_KEY, key.getText().toString().trim()).apply();
        rememberCurrentProvider();
    }

    /**
     * Keep this provider's key and model under its own name, so choosing another provider later
     * brings them back instead of leaving an empty box and a lost key.
     */
    private void rememberCurrentProvider() {
        ProviderCatalog.Provider known = ProviderCatalog.byUrl(url.getText().toString());
        if (known == null) return;
        AgentStore.Provider p = new AgentStore.Provider();
        p.id = known.id;
        p.url = AgentClient.normalizeBaseUrl(url.getText().toString());
        p.key = key.getText().toString().trim();
        p.model = AgentStore.prefs(this).getString(AgentStore.P_MODEL, "");
        AgentStore.saveProvider(this, p);
    }

    private void setStatus(String s) {
        runOnUiThread(() -> status.setText(s));
    }

    private void fetch() {
        saveProvider();
        setStatus("Fetching models from " + AgentStore.client(this).getBaseUrl() + "/models ...");
        AgentClient c = AgentStore.client(this);
        exec.execute(() -> {
            try {
                List<String> ids = c.listModels();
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
                setStatus("Found " + ids.size() + " models. Select some, then test.");
                runOnUiThread(this::render);
            } catch (Exception e) {
                setStatus("Fetch failed: " + e.getMessage());
            }
        });
    }

    private void testAll() {
        if (testing) return;
        saveProvider();
        List<AgentStore.Entry> targets = new ArrayList<>();
        for (AgentStore.Entry e : models) if (e.selected) targets.add(e);
        if (targets.isEmpty()) targets.addAll(models);
        if (targets.isEmpty()) {
            Toast.makeText(this, "No models. Fetch first.", Toast.LENGTH_SHORT).show();
            return;
        }
        testing = true;
        AgentClient c = AgentStore.client(this);
        final List<AgentStore.Entry> run = targets;
        exec.execute(() -> {
            int ok = 0, done = 0;
            for (AgentStore.Entry e : run) {
                setStatus("Testing " + (++done) + "/" + run.size() + ": " + e.id);
                String err = c.test(e.id);
                e.status = err == null ? AgentStore.ST_OK : AgentStore.ST_FAIL;
                e.error = err == null ? "" : err;
                if (err == null) ok++;
                AgentStore.save(this, models);
                runOnUiThread(this::render);
            }
            testing = false;
            setStatus("Done: " + ok + " working, " + (run.size() - ok) + " failing.");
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
        setStatus("Removed " + removed + " failing models.");
        render();
    }

    private void setShown(boolean value) {
        String f = filter.getText().toString().trim().toLowerCase();
        for (AgentStore.Entry e : models) if (f.isEmpty() || e.id.toLowerCase().contains(f)) e.selected = value;
        AgentStore.save(this, models);
        render();
    }

    /**
     * A model small enough that multi-step tool work will break halfway: named, so he is not left
     * wondering why the assistant stopped. The choice stays his.
     */
    private static String smallModelNote(String id) {
        if (id == null) return "";
        String lower = id.toLowerCase(java.util.Locale.ROOT);
        String[] small = {"0.5b", "0.8b", "1b", "1.2b", "1.5b", "2b", "3b", "tiny", "mini-", "-mini", "nano"};
        for (String marker : small) {
            if (lower.contains(marker)) return "  -  too small for multi-step tool work";
        }
        return "";
    }

    private void render() {
        list.removeAllViews();
        String f = filter.getText().toString().trim().toLowerCase();
        int shown = 0;
        ProviderCatalog.Provider provider = ProviderCatalog.byUrl(url.getText().toString());
        // A free trial tier counts as free for this switch, but it is not a shared keyless endpoint:
        // ProviderRequestPolicy only reads Provider.free, so tools and pacing are left alone.
        boolean providerIsFree = provider != null && (provider.free || provider.freeTier);
        for (AgentStore.Entry e : models) {
            if (!f.isEmpty() && !e.id.toLowerCase().contains(f)) continue;
            if (freeOnly != null && freeOnly.isChecked() && !ModelNames.isFree(e.id, providerIsFree)) continue;
            if (++shown > 400) break;
            CheckBox cb = new CheckBox(this);
            String label = e.id + smallModelNote(e.id)
                    + (e.status == AgentStore.ST_FAIL && !e.error.isEmpty() ? "\n" + e.error : "");
            cb.setText(label);
            cb.setTextSize(13f);
            cb.setChecked(e.selected);
            if (e.status == AgentStore.ST_OK) cb.setTextColor(0xFF2E7D32);
            else if (e.status == AgentStore.ST_FAIL) cb.setTextColor(0xFFD32F2F);
            cb.setOnCheckedChangeListener((v, checked) -> {
                e.selected = checked;
                AgentStore.save(this, models);
            });
            list.addView(cb);
        }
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
}
