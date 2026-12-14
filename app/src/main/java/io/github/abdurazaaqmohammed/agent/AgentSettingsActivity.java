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

        button(col, "Choose a provider (free, no key / with key)", v -> pickPreset());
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

    private static final String[][] PRESETS = {
            {"Gemini (Google)", "https://generativelanguage.googleapis.com/v1beta/openai", ""},
            {"FREE, no key: Pollinations", "https://text.pollinations.ai/openai", "openai-fast"},
            {"FREE, no key: FLM (stonech.at)", "https://flm.stonech.at/v1", "auto"},
            {"FREE, no key: BlockRun", "https://blockrun.ai/api/v1", "nvidia/nemotron-3.5-lightning"},
            {"Key: OpenCode Zen", "https://opencode.ai/zen/v1", ""},
            {"Key: OpenRouter", "https://openrouter.ai/api/v1", ""},
            {"Key: OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"},
            {"Key: Groq", "https://api.groq.com/openai/v1", ""},
    };

    private void pickPreset() {
        String[] names = new String[PRESETS.length];
        for (int i = 0; i < PRESETS.length; i++) names[i] = PRESETS[i][0];
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Provider")
                .setItems(names, (d, i) -> {
                    url.setText(PRESETS[i][1]);
                    boolean free = PRESETS[i][0].startsWith("FREE");
                    if (free) key.setText("");
                    if (!PRESETS[i][2].isEmpty()) {
                        AgentStore.prefs(this).edit().putString(AgentStore.P_MODEL, PRESETS[i][2]).apply();
                        boolean have = false;
                        for (AgentStore.Entry e : models) if (e.id.equals(PRESETS[i][2])) have = true;
                        if (!have) {
                            AgentStore.Entry e = new AgentStore.Entry();
                            e.id = PRESETS[i][2];
                            e.selected = true;
                            models.add(0, e);
                            AgentStore.save(this, models);
                            render();
                        }
                    }
                    setStatus(free ? "Free endpoint, no key needed. Third-party service: do not send private data. Tap Test or Fetch models."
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

    private void render() {
        list.removeAllViews();
        String f = filter.getText().toString().trim().toLowerCase();
        int shown = 0;
        for (AgentStore.Entry e : models) {
            if (!f.isEmpty() && !e.id.toLowerCase().contains(f)) continue;
            if (++shown > 400) break;
            CheckBox cb = new CheckBox(this);
            String label = e.id + (e.status == AgentStore.ST_FAIL && !e.error.isEmpty() ? "\n" + e.error : "");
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
