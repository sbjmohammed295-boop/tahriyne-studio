package io.github.abdurazaaqmohammed.studio;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.privilege.api.PrivilegeManager;
import io.github.abdurazaaqmohammed.privilege.api.ShellSession;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.ui.common.util.UiButtons;
import io.github.abdurazaaqmohammed.util.misc.AppExecutors;
import io.github.abdurazaaqmohammed.util.misc.AppLogs;

/**
 * Read-only system report: what the phone is, how it is protected, how full it is,
 * and which system packages are installed and where they live.
 *
 * <p>Every command here only reads. Nothing is written, stopped, mounted or changed,
 * which is why this is safe to expose behind a Tools Center entry. Root or Shizuku is
 * used when it is there and is not required: getprop, df, getenforce and pm all answer
 * for this app's own uid too.</p>
 */
public class SystemReportActivity extends BaseActivity {

    private LinearLayout content;
    private MaterialButton systemChip;
    private MaterialButton packagesChip;
    private boolean showingPackages;
    private String lastReport = "";
    private int loadToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, dp(18), p, dp(24));

        TextView title = new TextView(this);
        title.setText(R.string.tool_system_title);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface, 0xFFF2F4F8));
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView sub = new TextView(this);
        sub.setText(R.string.tool_system_subtitle);
        sub.setTextSize(12f);
        sub.setAlpha(0.75f);
        sub.setPadding(0, dp(4), 0, dp(10));
        sub.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF9AA3AF));
        root.addView(sub, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modes.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        systemChip = UiButtons.create(this, R.string.system_mode_device, UiButtons.Variant.PRIMARY);
        packagesChip = UiButtons.create(this, R.string.system_mode_packages, UiButtons.Variant.TEXT);
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, dp(40));
        chipParams.setMarginEnd(dp(8));
        modes.addView(systemChip, chipParams);
        modes.addView(packagesChip, new LinearLayout.LayoutParams(-2, dp(40)));
        root.addView(modes, new LinearLayout.LayoutParams(-1, -2));

        systemChip.setOnClickListener(v -> switchMode(false));
        packagesChip.setOnClickListener(v -> switchMode(true));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(-1, -2);
        contentParams.topMargin = dp(12);
        root.addView(content, contentParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        MaterialButton copy = UiButtons.create(this, R.string.system_copy, UiButtons.Variant.TEXT);
        MaterialButton save = UiButtons.create(this, R.string.system_save, UiButtons.Variant.PRIMARY);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-2, dp(44));
        actionParams.setMarginEnd(dp(8));
        actions.addView(copy, actionParams);
        actions.addView(save, new LinearLayout.LayoutParams(-2, dp(44)));
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = dp(14);
        root.addView(actions, actionsParams);

        copy.setOnClickListener(v -> copyReport());
        save.setOnClickListener(v -> saveReport());

        scroll.addView(root);
        setContentView(scroll);

        load(false);
    }

    private void switchMode(boolean packages) {
        if (showingPackages == packages) return;
        showingPackages = packages;
        systemChip.setVisibility(View.VISIBLE);
        // Selected chip is full strength and bold, the other one steps back.
        systemChip.setAlpha(packages ? 0.55f : 1f);
        packagesChip.setAlpha(packages ? 1f : 0.55f);
        systemChip.setTypeface(null, packages ? Typeface.NORMAL : Typeface.BOLD);
        packagesChip.setTypeface(null, packages ? Typeface.BOLD : Typeface.NORMAL);
        load(packages);
    }

    private void load(final boolean packages) {
        final int token = ++loadToken;
        setBusy(true);
        final Context app = getApplicationContext();
        AppExecutors.io().execute(() -> {
            List<Section> sections = new ArrayList<>();
            try {
                if (packages) collectPackages(sections);
                else collectSystem(sections);
            } catch (Throwable error) {
                ActionGuard.failed(this, getString(packages
                        ? R.string.system_mode_packages : R.string.system_mode_device), error);
            }
            AppExecutors.runOnUiIfAlive(this, () -> {
                if (token != loadToken) return;
                setBusy(false);
                render(sections);
            });
        });
    }

    /** Device, protection and storage. All read-only commands. */
    private void collectSystem(List<Section> out) {
        String backend = backendLabel();
        String props = run("getprop");
        Section device = new Section(getString(R.string.system_section_device));
        for (String key : new String[]{
                "ro.product.manufacturer", "ro.product.model", "ro.build.version.release",
                "ro.build.version.sdk", "ro.build.version.security_patch", "ro.build.fingerprint",
                "ro.product.cpu.abi", "ro.boot.hardware", "ro.boot.verifiedbootstate",
                "ro.boot.flash.locked", "ro.crypto.state", "ro.crypto.type", "ro.debuggable"}) {
            String value = prop(props, key);
            if (value != null && !value.isEmpty()) device.lines.add(key + " = " + value);
        }
        device.lines.add(getString(R.string.system_backend, backend));
        out.add(device);

        Section guard = new Section(getString(R.string.system_section_guard));
        guard.lines.add("SELinux = " + run("getenforce").trim());
        String kernel = run("uname -r").trim();
        if (!kernel.isEmpty()) guard.lines.add("kernel = " + kernel);
        String uptime = run("cat /proc/uptime").trim();
        if (!uptime.isEmpty()) {
            try {
                double seconds = Double.parseDouble(uptime.split("\\s+")[0]);
                guard.lines.add(getString(R.string.system_uptime,
                        String.format(Locale.US, "%.1f", seconds / 3600d)));
            } catch (NumberFormatException ignored) {
            }
        }
        out.add(guard);

        Section storage = new Section(getString(R.string.system_section_storage));
        for (String line : run("df -h /data /storage/emulated/0").split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) storage.lines.add(trimmed);
        }
        out.add(storage);
    }

    /** Installed system packages and the APK path each one runs from. */
    private void collectPackages(List<Section> out) {
        Section apps = new Section(getString(R.string.system_section_packages, 0));
        String raw = run("pm list packages -s -f");
        int count = 0;
        for (String line : raw.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("package:")) continue;
            apps.lines.add(trimmed.substring("package:".length()));
            if (++count >= 400) {
                apps.lines.add(getString(R.string.system_packages_truncated));
                break;
            }
        }
        if (count == 0) apps.lines.add(getString(R.string.system_packages_empty));
        apps.title = getString(R.string.system_section_packages, count);
        out.add(apps);
    }

    private String run(String command) {
        try {
            PrivilegeManager.Backend backend = PrivilegeManager.active(this);
            if (backend == PrivilegeManager.Backend.ROOT) {
                ShellSession.ShellResult result = PrivilegeManager.Root.execute(this, command, 20);
                String out = result == null ? null : result.output();
                if (out != null && !out.isEmpty()) return out;
            } else if (backend == PrivilegeManager.Backend.SHIZUKU) {
                ShellSession.Result result = PrivilegeManager.shell().exec(command, 20L);
                if (result != null && result.stdout != null && !result.stdout.isEmpty()) return result.stdout;
            }
        } catch (Throwable ignored) {
            // Fall through to the unprivileged attempt below.
        }
        try {
            Process process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            java.io.InputStream in = process.getInputStream();
            while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
            process.waitFor();
            return buffer.toString(StandardCharsets.UTF_8.name());
        } catch (Throwable error) {
            ActionGuard.failed(this, command, error);
            return "";
        }
    }

    private String backendLabel() {
        try {
            switch (PrivilegeManager.active(this)) {
                case ROOT: return getString(R.string.studio_mode_root);
                case SHIZUKU: return getString(R.string.studio_mode_shizuku);
                default: return getString(R.string.studio_mode_own);
            }
        } catch (Throwable e) {
            return getString(R.string.studio_mode_own);
        }
    }

    private static String prop(String all, String key) {
        for (String line : all.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            if (line.substring(0, eq).trim().equals(key)) return line.substring(eq + 1).trim();
        }
        return null;
    }

    private void render(List<Section> sections) {
        content.removeAllViews();
        StringBuilder report = new StringBuilder();
        report.append(getString(R.string.tool_system_title)).append('\n')
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()))
                .append("\n\n");
        for (Section section : sections) {
            content.addView(card(section), cardParams());
            report.append(section.title).append('\n');
            for (String line : section.lines) report.append("  ").append(line).append('\n');
            report.append('\n');
        }
        lastReport = report.toString();
    }

    private View card(Section section) {
        MaterialCardView card = new MaterialCardView(this);
        card.setRadius(dp(16));
        card.setCardElevation(0f);
        card.setStrokeWidth(dp(1));
        card.setStrokeColor(themeColor(com.google.android.material.R.attr.colorOutlineVariant, 0x33808080));
        card.setCardBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurfaceContainerLow, 0xFF151A21));
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        inner.setPadding(p, dp(12), p, dp(12));

        TextView heading = new TextView(this);
        heading.setText(section.title);
        heading.setTextSize(13f);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(themeColor(com.google.android.material.R.attr.colorPrimary, 0xFF8B7CFF));
        inner.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        TextView body = new TextView(this);
        body.setText(join(section.lines));
        body.setTextSize(11.5f);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setLineSpacing(dp(2), 1.1f);
        body.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        body.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFB8C0CC));
        body.setPadding(0, dp(6), 0, 0);
        inner.addView(body, new LinearLayout.LayoutParams(-1, -2));

        card.addView(inner);
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        return params;
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    private void setBusy(boolean busy) {
        if (content == null) return;
        if (busy && content.getChildCount() == 0) {
            TextView loading = new TextView(this);
            loading.setText(R.string.system_loading);
            loading.setTextSize(13f);
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(0, dp(24), 0, dp(24));
            content.addView(loading, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void copyReport() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("system-report", lastReport));
            Toast.makeText(this, R.string.system_copy, Toast.LENGTH_SHORT).show();
        } catch (Throwable error) {
            ActionGuard.failed(this, getString(R.string.system_copy), error);
        }
    }

    private void saveReport() {
        try {
            File dir = AppLogs.getLogsDir();
            File out = new File(dir, "system-report-"
                    + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt");
            try (FileOutputStream stream = new FileOutputStream(out)) {
                stream.write(lastReport.getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(this, getString(R.string.system_saved, out.getAbsolutePath()),
                    Toast.LENGTH_LONG).show();
            ProblemLog.trace(this, "SYSTEM", "report saved to " + out.getAbsolutePath());
        } catch (Throwable error) {
            ActionGuard.failed(this, getString(R.string.system_save), error);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int themeColor(int attr, int fallback) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (getTheme().resolveAttribute(attr, value, true)) {
            if (value.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data;
            }
            if (value.resourceId != 0) {
                try {
                    return androidx.core.content.ContextCompat.getColor(this, value.resourceId);
                } catch (Throwable ignored) {
                }
            }
        }
        return fallback;
    }

    private static final class Section {
        String title;
        final List<String> lines = new ArrayList<>();

        Section(String title) {
            this.title = title;
        }
    }
}
