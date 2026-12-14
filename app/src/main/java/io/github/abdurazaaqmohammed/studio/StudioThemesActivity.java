package io.github.abdurazaaqmohammed.studio;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.result.ActivityResult;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.feature.files.SettingsController;
import io.github.abdurazaaqmohammed.plugins.themes.ThemePacks;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeEditorDialog;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemePlugin;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;
import io.github.abdurazaaqmohammed.ui.common.util.ThemeDialogs;

/**
 * Themes as swatches: tap one to apply it, see the accent and the editor from
 * the same screen. The engine underneath is the upstream one; this screen only
 * presents it in the Studio language.
 */
public class StudioThemesActivity extends BaseActivity {

    private static final int REQUEST_EXTERNAL = 4801;

    private final List<ThemePlugin> themes = new ArrayList<>();
    private ThemeAdapter adapter;
    private Consumer<ActivityResult> pendingCallback;

    private final SettingsController.ExternalSettingLauncher launcher = (intent, callback) -> {
        pendingCallback = callback;
        try {
            startActivityForResult(intent, REQUEST_EXTERNAL);
        } catch (RuntimeException e) {
            pendingCallback = null;
            ProblemLog.logThrowable(this, "THEMES", "cannot open the picker", e);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_studio_themes);

        RecyclerView grid = findViewById(R.id.studio_themes_grid);
        grid.setLayoutManager(new GridLayoutManager(this, 2));
        adapter = new ThemeAdapter();
        grid.setAdapter(adapter);

        MaterialButton accent = findViewById(R.id.studio_themes_accent);
        accent.setOnClickListener(v -> ThemeDialogs.showAccentChooser(this));
        MaterialButton editor = findViewById(R.id.studio_themes_editor);
        editor.setOnClickListener(v -> ThemeEditorDialog.show(this, launcher, this::recreate));

        reloadThemes();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadThemes();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EXTERNAL && pendingCallback != null) {
            Consumer<ActivityResult> callback = pendingCallback;
            pendingCallback = null;
            callback.accept(new ActivityResult(resultCode, data));
        }
    }

    private void reloadThemes() {
        themes.clear();
        themes.addAll(ThemeRegistry.getAll());
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void applyTheme(ThemePlugin plugin) {
        if (plugin == null) return;
        try {
            ThemePacks.deactivate(this);
            ThemeRegistry.setCurrentId(this, plugin.id());
            ThemeRegistry.reload(this);
            reloadThemes();
        } catch (RuntimeException e) {
            ProblemLog.logThrowable(this, "THEMES", "cannot apply " + plugin.id(), e);
        }
    }

    /** Preview colours per built-in theme; unknown packs fall back to the live theme. */
    private int[] previewColours(ThemePlugin plugin) {
        String id = plugin.id() == null ? "" : plugin.id();
        if (BuiltInThemes.LIGHT_ID.equals(id)) return new int[]{0xFFF7F8FA, 0xFF5B4BE0, 0xFF12151A};
        if (BuiltInThemes.BLACK_ID.equals(id)) return new int[]{0xFF000000, 0xFF8B7CFF, 0xFFF2F4F8};
        if (BuiltInThemes.DARK_ID.equals(id)) return new int[]{0xFF0E1116, 0xFF8B7CFF, 0xFFF2F4F8};
        if (BuiltInThemes.SYSTEM_DEFAULT_ID.equals(id)) return new int[]{0xFF0E1116, 0xFF8B7CFF, 0xFFA7B0BD};
        int surface = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorSurface, Color.DKGRAY);
        int accent = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorPrimary, Color.WHITE);
        int onSurface = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        return new int[]{surface, accent, onSurface};
    }

    /**
     * A swatch is a tiny mock of the theme: surface, a card on it, an accent dot
     * and a line of text. Laid out left to right in both languages so a theme
     * never looks like a different theme in Arabic.
     */
    private void applyPreview(ThemeAdapter.Holder holder, ThemePlugin plugin) {
        int[] colours = previewColours(plugin);
        boolean followsSystem = BuiltInThemes.SYSTEM_DEFAULT_ID.equals(plugin.id());
        android.graphics.drawable.GradientDrawable surface =
                new android.graphics.drawable.GradientDrawable();
        surface.setCornerRadius(dp(10));
        if (followsSystem) {
            surface.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT);
            surface.setColors(new int[]{0xFFF7F8FA, 0xFF0E1116});
        } else {
            surface.setColor(colours[0]);
        }
        holder.preview.setBackground(surface);
        holder.card.setBackground(rounded(mix(colours[0], colours[2], 0.16f), dp(6)));
        holder.dot.setBackground(oval(colours[1]));
        holder.bar.setBackground(rounded(withAlpha(colours[2], 0.7f), dp(2)));
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private android.graphics.drawable.GradientDrawable rounded(int colour, float radius) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        shape.setCornerRadius(radius);
        shape.setColor(colour);
        return shape;
    }

    private android.graphics.drawable.GradientDrawable oval(int colour) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        shape.setColor(colour);
        return shape;
    }

    private int mix(int base, int over, float amount) {
        float a = Math.min(1f, Math.max(0f, amount));
        int r = Math.round(Color.red(base) * (1 - a) + Color.red(over) * a);
        int g = Math.round(Color.green(base) * (1 - a) + Color.green(over) * a);
        int b = Math.round(Color.blue(base) * (1 - a) + Color.blue(over) * a);
        return Color.rgb(r, g, b);
    }

    private int withAlpha(int colour, float alpha) {
        return Color.argb(Math.round(255 * alpha), Color.red(colour), Color.green(colour),
                Color.blue(colour));
    }

    private CharSequence localizedName(ThemePlugin plugin) {
        String id = plugin.id();
        if (io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.SYSTEM_DEFAULT_ID.equals(id)) {
            return getString(R.string.studio_theme_name_system);
        }
        if (io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.LIGHT_ID.equals(id)) {
            return getString(R.string.studio_theme_name_light);
        }
        if (io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.DARK_ID.equals(id)) {
            return getString(R.string.studio_theme_name_dark);
        }
        if (io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.BLACK_ID.equals(id)) {
            return getString(R.string.studio_theme_name_black);
        }
        return plugin.displayName();
    }

    private final class ThemeAdapter extends RecyclerView.Adapter<ThemeAdapter.Holder> {

        final class Holder extends RecyclerView.ViewHolder {
            final View preview;
            final View card;
            final View dot;
            final View bar;
            final TextView name;
            final TextView state;

            Holder(View view) {
                super(view);
                preview = view.findViewById(R.id.studio_theme_preview);
                card = view.findViewById(R.id.studio_theme_card);
                dot = view.findViewById(R.id.studio_theme_dot);
                bar = view.findViewById(R.id.studio_theme_bar);
                name = view.findViewById(R.id.studio_theme_name);
                state = view.findViewById(R.id.studio_theme_state);
            }
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_studio_theme_swatch, parent, false);
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            ThemePlugin plugin = themes.get(position);
            applyPreview(holder, plugin);
            holder.name.setText(localizedName(plugin));
            boolean active = plugin.id() != null
                    && plugin.id().equals(ThemeRegistry.getCurrentId(StudioThemesActivity.this));
            holder.state.setText(active
                    ? R.string.studio_theme_is_active
                    : R.string.studio_theme_tap_to_apply);
            holder.itemView.setOnClickListener(v -> applyTheme(plugin));
        }

        @Override
        public int getItemCount() {
            return themes.size();
        }
    }
}
