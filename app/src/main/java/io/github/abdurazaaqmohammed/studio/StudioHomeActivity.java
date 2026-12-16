package io.github.abdurazaaqmohammed.studio;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.feature.system.ToolLauncher;
import io.github.abdurazaaqmohammed.feature.system.ToolRegistry;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * The tools screen: every tool, grouped by what the user is doing, with a
 * search box over titles and subtitles.
 *
 * <p>Recovered from the v1.4 APK (the source file was not in the v1.4 patch),
 * so the section order, the tool-to-section map, the search behaviour and the
 * row layout are the shipped ones. Only the decompiler's artefacts were
 * removed: the synthetic lambdas are written as lambdas again, and the
 * constant-folding in {@link #sectionLabel} is a plain switch.
 */
public class StudioHomeActivity extends BaseActivity {

    private static final String[] SECTIONS = {
            "chat", "edit", "web", "files", "network", "system", "apps", "settings"};

    private static final Map<String, String> SECTION_OF = new LinkedHashMap<>();

    static {
        put("chat", "ai_agent", "mcp_server");
        put("edit", "edit_app", "decompile_engine", "manifest_editor", "project_tools", "project_browser",
                "resource_editor", "sqlite_editor", "studio_offline_layout");
        put("web", "web_preview_studio", "web_live_reload", "web_responsive_inspector",
                "web_js_console", "web_project_preview");
        put("files", "documents", "extract", "recycle_bin", "storagemanager", "file_crypto",
                "partition_dumper");
        put("network", "ftp_server", "network_client", "wifi");
        put("system", "logcat", "error_log", "studio_problems", "studio_bg", "process_monitor",
                "app_ops");
        put("apps", "studio_apps", "set_edit", "command_shell", "layout", "screen_ocr",
                "color_picker");
    }

    private static void put(String section, String... toolIds) {
        for (String id : toolIds) SECTION_OF.put(id, section);
    }

    private LinearLayout container;
    private TextView empty;
    private String query = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_studio_home);

        container = findViewById(R.id.studio_home_sections);
        empty = findViewById(R.id.studio_home_empty);
        EditText search = findViewById(R.id.studio_home_search);
        final TextView searchHint = findViewById(R.id.studio_home_search_hint);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.getDefault());
                if (searchHint != null) {
                    searchHint.setVisibility(query.isEmpty() ? View.VISIBLE : View.GONE);
                }
                build();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        build();
    }

    private void build() {
        if (container == null) return;
        container.removeAllViews();
        List<ToolRegistry.ToolItem> tools = ToolRegistry.visibleTools(this);
        int shown = 0;
        for (String section : SECTIONS) {
            List<ToolRegistry.ToolItem> matches = new ArrayList<>();
            for (ToolRegistry.ToolItem tool : tools) {
                if (section.equals(sectionOf(tool.id())) && matches(tool)) matches.add(tool);
            }
            if (!matches.isEmpty()) {
                container.addView(sectionCard(section, matches));
                shown += matches.size();
            }
        }
        empty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
    }

    private boolean matches(ToolRegistry.ToolItem tool) {
        if (query.isEmpty()) return true;
        String title = tool.title() == null ? "" : tool.title().toLowerCase(Locale.getDefault());
        String subtitle = tool.subtitle() == null ? "" : tool.subtitle().toLowerCase(Locale.getDefault());
        return title.contains(query) || subtitle.contains(query);
    }

    private String sectionOf(String toolId) {
        String section = SECTION_OF.get(toolId);
        return section == null ? "settings" : section;
    }

    private View sectionCard(String section, List<ToolRegistry.ToolItem> tools) {
        View card = LayoutInflater.from(this)
                .inflate(R.layout.item_studio_section, container, false);
        TextView label = card.findViewById(R.id.studio_section_label);
        label.setText(sectionLabel(section));
        LinearLayout rows = card.findViewById(R.id.studio_section_rows);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < tools.size(); i++) {
            final ToolRegistry.ToolItem tool = tools.get(i);
            View row = inflater.inflate(R.layout.item_studio_tool_row, rows, false);
            TextView title = row.findViewById(R.id.studio_row_title);
            TextView subtitle = row.findViewById(R.id.studio_row_subtitle);
            ImageView icon = row.findViewById(R.id.studio_row_icon);
            title.setText(studioString("studio_tool_" + tool.id() + "_title", tool.title()));
            subtitle.setText(studioString("studio_tool_" + tool.id() + "_sub", tool.subtitle()));
            icon.setImageDrawable(ResourcesCompat.getDrawable(getResources(), tool.iconRes(), getTheme()));
            int neutral = MaterialColors.getColor(this,
                    com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFA9AFC4);
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(neutral));
            row.setOnClickListener(v -> ToolLauncher.open(this, tool.id()));
            rows.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (i < tools.size() - 1) rows.addView(separator());
        }
        return card;
    }

    /** A one-pixel hairline, inset to line up with the row text, not the icon. */
    private View separator() {
        View line = new View(this);
        line.setBackgroundColor(MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOutline, 0xFF242C3D));
        float density = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(density)));
        lp.setMarginStart(Math.round(density * 16f) + Math.round(density * 24f)
                + Math.round(density * 12f));
        line.setLayoutParams(lp);
        return line;
    }

    private CharSequence studioString(String key, CharSequence fallback) {
        int id = getResources().getIdentifier(key, "string", getPackageName());
        return id == 0 ? fallback : getString(id);
    }

    private String sectionLabel(String section) {
        switch (section) {
            case "chat":
                return getString(R.string.studio_section_chat);
            case "edit":
                return getString(R.string.studio_section_edit);
            case "web":
                return getString(R.string.studio_section_web);
            case "files":
                return getString(R.string.studio_section_files);
            case "network":
                return getString(R.string.studio_section_network);
            case "system":
                return getString(R.string.studio_section_system);
            case "apps":
                return getString(R.string.studio_section_apps);
            default:
                return getString(R.string.studio_section_settings);
        }
    }
}
