package io.github.abdurazaaqmohammed.studio;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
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

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.util.misc.AppExecutors;

/**
 * Every app that has a launcher icon, opened from inside Studio.
 *
 * <p>Each open is written to the problems file as one {@code [OPEN]} line, and
 * when the user comes back a {@code [BACK]} line says how long the app stayed
 * open and, when the capture path saw a crash for that package, that it
 * crashed. The grid shows that record under each app.
 */
public class StudioAppsActivity extends BaseActivity {

    private final List<AppEntry> all = new ArrayList<>();
    private final List<AppEntry> shown = new ArrayList<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.US);
    private AppAdapter adapter;
    private TextView mode;
    private TextView empty;
    private LinearLayout recents;
    private View recentsScroll;

    private String pendingPackage;
    private String pendingLabel;
    private long pendingSince;
    private boolean awaitingReturn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_studio_apps);

        mode = findViewById(R.id.studio_apps_mode);
        empty = findViewById(R.id.studio_apps_empty);
        recents = findViewById(R.id.studio_apps_recents);
        recentsScroll = findViewById(R.id.studio_apps_recents_scroll);

        MaterialButton problems = findViewById(R.id.studio_apps_problems);
        problems.setOnClickListener(v -> startActivity(new Intent(this, ProblemsActivity.class)));

        EditText search = findViewById(R.id.studio_apps_search);
        final TextView searchHint = findViewById(R.id.studio_apps_search_hint);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                String typed = s == null ? "" : s.toString();
                if (searchHint != null) {
                    searchHint.setVisibility(typed.isEmpty() ? View.VISIBLE : View.GONE);
                }
                filter(typed);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        RecyclerView grid = findViewById(R.id.studio_apps_grid);
        grid.setLayoutManager(new GridLayoutManager(this, 4));
        adapter = new AppAdapter();
        grid.setAdapter(adapter);

        updateMode();
        boolean demo = io.github.abdurazaaqmohammed.MPManager.BuildConfig.DEBUG
                && getIntent().getBooleanExtra("studio_demo_apps", false);
        if (demo) seedDemoApps(); else loadApps();
        buildRecents();
        // Render harnesses run on a device image with almost no installed apps;
        // this fills the same grid with sample rows so a screenshot shows the
        // real layout. Debug builds only, and only when asked for.

    }

    @Override
    protected void onResume() {
        super.onResume();
        if (awaitingReturn) {
            awaitingReturn = false;
            if (pendingPackage != null) {
                long elapsed = System.currentTimeMillis() - pendingSince;
                boolean crashed = ProblemLog.crashedSince(pendingPackage, pendingSince);
                ProblemLog.recordReturn(this, pendingPackage, pendingLabel, elapsed, crashed);
                pendingPackage = null;
                pendingLabel = null;
            }
        }
        updateMode();
        buildRecents();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void updateMode() {
        if (mode != null) {
            mode.setText(getString(R.string.studio_apps_mode, CrashCapture.modeLabel(this)));
        }
    }

    private void seedDemoApps() {
        String[] names = {"WhatsApp", "Chrome", "Camera", "Photos", "Files", "Settings",
                "Maps", "Gmail", "YouTube", "Telegram", "Spotify", "Notes"};
        int[] icons = {android.R.drawable.sym_action_chat, android.R.drawable.ic_menu_compass,
                android.R.drawable.ic_menu_camera, android.R.drawable.ic_menu_gallery,
                android.R.drawable.ic_menu_upload, android.R.drawable.ic_menu_preferences,
                android.R.drawable.ic_menu_mylocation, android.R.drawable.sym_action_email,
                android.R.drawable.ic_menu_slideshow, android.R.drawable.ic_menu_call,
                android.R.drawable.ic_media_play, android.R.drawable.ic_menu_edit};
        List<AppEntry> demo = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            Drawable icon;
            try {
                icon = getDrawable(icons[i]);
            } catch (RuntimeException e) {
                icon = null;
            }
            demo.add(new AppEntry(names[i], "com.example.demo" + i, icon, null));
        }
        all.clear();
        all.addAll(demo);
        filter("");
    }

    private void loadApps() {
        AppExecutors.io().execute(() -> {
            PackageManager pm = getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved;
            try {
                resolved = pm.queryIntentActivities(main, 0);
            } catch (RuntimeException e) {
                ProblemLog.logThrowable(this, "APPS", "cannot list installed apps", e);
                return;
            }
            List<AppEntry> loaded = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (ResolveInfo info : resolved) {
                if (info.activityInfo == null) continue;
                String pkg = info.activityInfo.packageName;
                if (pkg == null || pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                CharSequence label = info.loadLabel(pm);
                Drawable icon;
                try {
                    icon = info.loadIcon(pm);
                } catch (RuntimeException e) {
                    icon = null;
                }
                Intent launch = new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(pkg, info.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                loaded.add(new AppEntry(label == null ? pkg : label.toString(), pkg, icon, launch));
            }
            Collator collator = Collator.getInstance(Locale.getDefault());
            Collections.sort(loaded, (a, b) -> collator.compare(a.label, b.label));
            AppExecutors.runOnUiIfAlive(this, () -> {
                all.clear();
                all.addAll(loaded);
                filter("");
            });
        });
    }

    private void filter(String query) {
        String needle = query.trim().toLowerCase(Locale.getDefault());
        shown.clear();
        if (needle.isEmpty()) {
            shown.addAll(all);
        } else {
            for (AppEntry entry : all) {
                if (entry.label.toLowerCase(Locale.getDefault()).contains(needle)
                        || entry.packageName.toLowerCase(Locale.ROOT).contains(needle)) {
                    shown.add(entry);
                }
            }
        }
        if (empty != null) {
            empty.setVisibility(all.isEmpty() ? View.GONE : (shown.isEmpty() ? View.VISIBLE : View.GONE));
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    /** The last few apps opened from Studio, newest first. */
    private void buildRecents() {
        if (recents == null) return;
        recents.removeAllViews();
        List<Map.Entry<String, ProblemLog.Launch>> entries =
                new ArrayList<>(ProblemLog.launches().entrySet());
        entries.sort(Comparator.comparingLong((Map.Entry<String, ProblemLog.Launch> e) ->
                e.getValue().openedAt).reversed());
        int shownCount = 0;
        for (Map.Entry<String, ProblemLog.Launch> entry : entries) {
            if (shownCount >= 6) break;
            Drawable icon = iconFor(entry.getKey());
            if (icon == null) continue;
            ImageView view = new ImageView(this);
            view.setImageDrawable(icon);
            int size = Math.round(40 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(Math.round(12 * getResources().getDisplayMetrics().density));
            view.setLayoutParams(lp);
            final String pkg = entry.getKey();
            view.setOnClickListener(v -> {
                for (AppEntry app : all) {
                    if (app.packageName.equals(pkg)) {
                        launch(app);
                        return;
                    }
                }
            });
            recents.addView(view);
            shownCount++;
        }
        recentsScroll.setVisibility(shownCount == 0 ? View.GONE : View.VISIBLE);
    }

    private Drawable iconFor(String packageName) {
        for (AppEntry entry : all) {
            if (entry.packageName.equals(packageName)) return entry.icon;
        }
        try {
            return getPackageManager().getApplicationIcon(packageName);
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    private void launch(AppEntry entry) {
        if (entry.launch == null) return;
        pendingPackage = entry.packageName;
        pendingLabel = entry.label;
        pendingSince = System.currentTimeMillis();
        awaitingReturn = true;
        ProblemLog.recordLaunch(this, entry.packageName, entry.label);
        try {
            startActivity(entry.launch);
        } catch (RuntimeException e) {
            awaitingReturn = false;
            pendingPackage = null;
            ProblemLog.logThrowable(this, "APPS", "cannot open " + entry.packageName, e);
        }
    }

    private String recordCaption(AppEntry entry) {
        ProblemLog.Launch record = ProblemLog.lastLaunch(entry.packageName);
        if (record == null) return "";
        if (record.crashed) {
            return getString(R.string.studio_app_crashed, clock.format(new Date(record.openedAt)));
        }
        if (record.backAt > 0) {
            long seconds = Math.max(1L, (record.backAt - record.openedAt) / 1000L);
            return getString(R.string.studio_app_back, String.valueOf(seconds));
        }
        return getString(R.string.studio_app_opened, clock.format(new Date(record.openedAt)));
    }

    private static final class AppEntry {
        final String label;
        final String packageName;
        final Drawable icon;
        final Intent launch;

        AppEntry(String label, String packageName, Drawable icon, Intent launch) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
            this.launch = launch;
        }
    }

    private final class AppAdapter extends RecyclerView.Adapter<AppAdapter.Holder> {

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView label;
            final TextView record;

            Holder(View view) {
                super(view);
                icon = view.findViewById(R.id.studio_app_icon);
                label = view.findViewById(R.id.studio_app_label);
                record = view.findViewById(R.id.studio_app_record);
            }
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_studio_app, parent, false);
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            AppEntry entry = shown.get(position);
            holder.icon.setImageDrawable(entry.icon);
            holder.label.setText(entry.label);
            String caption = recordCaption(entry);
            holder.record.setText(caption);
            holder.record.setVisibility(caption.isEmpty() ? View.GONE : View.VISIBLE);
            holder.itemView.setOnClickListener(v -> launch(entry));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }
}
