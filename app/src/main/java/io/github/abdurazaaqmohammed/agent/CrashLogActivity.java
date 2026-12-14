package io.github.abdurazaaqmohammed.agent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.util.misc.AppLogs;

/**
 * Lists the crash reports and assistant error logs the app has written, newest first, with the full
 * text and copy / share buttons so a failure can be sent on as exact text instead of a description.
 */
public class CrashLogActivity extends BaseActivity {

    private static final int MAX_ENTRIES = 60;

    private LinearLayout list;
    private TextView empty;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int p = dp(12);

        TextView title = new TextView(this);
        title.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_title));
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(p, dp(10), p, 0);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_sub));
        sub.setTextSize(12f);
        sub.setAlpha(0.8f);
        sub.setPadding(p, dp(4), p, dp(8));
        root.addView(sub);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(p, 0, p, dp(6));
        MaterialButton refresh = smallButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_refresh), v -> load());
        actions.addView(refresh, new LinearLayout.LayoutParams(0, dp(42), 1f));
        MaterialButton shareLatest = smallButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_share_newest), v -> shareNewest());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        slp.leftMargin = dp(6);
        actions.addView(shareLatest, slp);
        MaterialButton clear = smallButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_clear), v -> confirmClear());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        clp.leftMargin = dp(6);
        actions.addView(clear, clp);
        root.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(p, 0, p, dp(12));
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        empty = new TextView(this);
        empty.setText(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_empty));
        empty.setTextSize(13f);
        empty.setPadding(p, dp(16), p, 0);
        empty.setVisibility(View.GONE);
        root.addView(empty);

        setContentView(root);
        load();
    }

    private MaterialButton smallButton(String text, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setOnClickListener(l);
        return b;
    }

    private List<File> logs() {
        List<File> out = new ArrayList<>();
        File dir = AppLogs.getLogsDir();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f.isFile() && f.getName().toLowerCase().endsWith(".txt")) out.add(f);
        }
        out.sort(Comparator.comparingLong(File::lastModified).reversed());
        if (out.size() > MAX_ENTRIES) return new ArrayList<>(out.subList(0, MAX_ENTRIES));
        return out;
    }

    private void load() {
        list.removeAllViews();
        List<File> logs = logs();
        empty.setVisibility(logs.isEmpty() ? View.VISIBLE : View.GONE);
        for (File f : logs) {
            list.addView(row(f), new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private View row(File f) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(10), dp(4), dp(10));
        box.setMinimumHeight(dp(56));
        TextView name = new TextView(this);
        String n = f.getName();
        boolean crash = n.startsWith("crash_");
        name.setText((crash ? "CRASH  " : "LOG  ") + n);
        name.setTextSize(13f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        box.addView(name);
        TextView when = new TextView(this);
        when.setText(new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(new Date(f.lastModified()))
                + "   " + human(f.length()) + "   " + getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_tap_open));
        when.setTextSize(11f);
        when.setAlpha(0.7f);
        box.addView(when);
        TextView first = new TextView(this);
        String head = firstLine(f);
        if (!head.isEmpty()) {
            first.setText(head);
            first.setTextSize(11f);
            first.setAlpha(0.85f);
            first.setSingleLine(true);
            first.setEllipsize(android.text.TextUtils.TruncateAt.END);
            first.setPadding(0, dp(4), 0, 0);
            box.addView(first);
        }
        box.setOnClickListener(v -> open(f));
        return box;
    }

    private String firstLine(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            if (n <= 0) return "";
            String text = new String(buf, 0, n, StandardCharsets.UTF_8);
            for (String line : text.split("\n")) {
                String t = line.trim();
                if (!t.isEmpty()) return t;
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 2_000_000)];
            int n = 0;
            while (n < buf.length) {
                int r = in.read(buf, n, buf.length - n);
                if (r <= 0) break;
                n += r;
            }
            return new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "Could not read this log: " + e.getMessage();
        }
    }

    private void open(File f) {
        String text = read(f);
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new MaterialAlertDialogBuilder(this)
                .setTitle(f.getName())
                .setView(sv)
                .setPositiveButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_copy), (d, w) -> copy(text))
                .setNeutralButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_share), (d, w) -> share(text))
                .setNegativeButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_close), null)
                .show();
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("log", text));
        Toast.makeText(this, getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_copied), Toast.LENGTH_SHORT).show();
    }

    private void share(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_share_subject));
        i.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(i, "Share error log"));
        } catch (Exception e) {
            Toast.makeText(this, "No app can share text: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void shareNewest() {
        List<File> logs = logs();
        if (logs.isEmpty()) {
            Toast.makeText(this, getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_no_logs), Toast.LENGTH_SHORT).show();
            return;
        }
        share(read(logs.get(0)));
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_delete_title))
                .setMessage(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_delete_msg))
                .setPositiveButton(getString(io.github.abdurazaaqmohammed.MPManager.R.string.crash_delete), (d, w) -> {
                    for (File f : logs()) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                    load();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
