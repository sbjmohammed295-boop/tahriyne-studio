package io.github.abdurazaaqmohammed.agent;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * The scan report: one APK, read out of the file itself, in words.
 *
 * <p>It answers what the app is built with (React Native and its Hermes bundle, Flutter), what it
 * ships (ABIs, native libraries, dex count), whether it is signed and how, whether the code is
 * renamed, and which known ad or analytics SDKs are inside it. Every line comes from the zip or the
 * dex bytes, so it can be checked; nothing here removes ads or bypasses anything.</p>
 */
public class ScanReportActivity extends AppCompatActivity {

    private static final int BG = 0xFF0A0A0E;
    private static final int SURFACE = 0xFF16171E;
    private static final int LINE = 0xFF262833;
    private static final int TEXT = 0xFFEDEEF3;
    private static final int MUTED = 0xFF9AA3AF;

    private EditText path;
    private TextView report;
    private MaterialButton extract;
    private ApkScan.Report last;
    private MaterialButton remember;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        int pad = dp(14);
        root.setPadding(pad, dp(12), pad, dp(8));

        TextView title = new TextView(this);
        title.setText(R.string.scan_title);
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        root.addView(title);

        path = new EditText(this);
        path.setSingleLine(true);
        path.setTextSize(12f);
        path.setTextColor(TEXT);
        path.setHintTextColor(MUTED);
        path.setHint(R.string.scan_hint);
        String source = AssistantProject.source(this);
        if (source != null && !source.isEmpty()) path.setText(source);
        root.addView(path, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        MaterialButton scan = button(getString(R.string.scan_run), v -> run());
        row.addView(scan);
        extract = button(getString(R.string.scan_extract), v -> extractBundle());
        extract.setEnabled(false);
        row.addView(extract);
        root.addView(row);

        remember = button("أضِف هذا التطبيق إلى قائمتي", v -> rememberThisApp());
        remember.setEnabled(false);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, dp(44));
        rp.topMargin = dp(8);
        root.addView(remember, rp);

        ScrollView scroll = new ScrollView(this);
        report = new TextView(this);
        report.setTypeface(Typeface.MONOSPACE);
        report.setTextSize(11.5f);
        report.setTextColor(TEXT);
        report.setTextIsSelectable(true);
        report.setPadding(dp(10), dp(10), dp(10), dp(10));
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(SURFACE);
        shape.setCornerRadius(dp(12));
        shape.setStroke(Math.max(1, dp(1)), LINE);
        report.setBackground(shape);
        report.setText(R.string.scan_welcome);
        scroll.addView(report, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
    }

    private void run() {
        String value = path.getText().toString().trim();
        if (value.isEmpty()) {
            toast(getString(R.string.scan_need_path));
            return;
        }
        final File apk = new File(value);
        report.setText(getString(R.string.scan_running));
        new Thread(() -> {
            String text;
            boolean canExtract = false;
            ApkScan.Report result = null;
            try {
                result = ApkScan.scan(apk);
                // The manifest is binary inside the APK; the app already ships the parser for it.
                try {
                    com.apk.axml.APKParser parser = new com.apk.axml.APKParser();
                    parser.parse(apk.getPath(), ScanReportActivity.this);
                    ApkScan.readManifest(result, parser.getManifestAsString());
                } catch (Throwable error) {
                    result.notes.add("Manifest could not be read: " + error.getClass().getSimpleName());
                }
                text = String.join("\n", ApkScan.lines(result));
                canExtract = result.reactNative || result.flutter;
            } catch (Throwable error) {
                text = getString(R.string.scan_failed, error.toString());
            }
            final String shown = text;
            final boolean allow = canExtract;
            final ApkScan.Report scanned = result;
            runOnUiThread(() -> {
                report.setText(shown);
                extract.setEnabled(allow);
                showOwnership(scanned);
            });
        }).start();
    }

    /** Says whether this APK is one of his own apps, and offers to add it to the local list. */
    private void showOwnership(ApkScan.Report result) {
        if (result == null) return;
        last = result;
        String certificate = result.v2Certificates.isEmpty() ? "" : result.v2Certificates.get(0);
        String line = OwnApps.describeMatch(this, result.packageName, certificate);
        String shown = result.packageName.isEmpty() ? line : result.packageName + " · " + line;
        report.append("\n" + shown);
        remember.setEnabled(!certificate.isEmpty() && !result.packageName.isEmpty());
        Toast.makeText(this, shown, Toast.LENGTH_LONG).show();
    }

    /** Adds this APK to the local list of his apps: name, package id, signer certificate. */
    private void rememberThisApp() {
        if (last == null) return;
        String certificate = last.v2Certificates.isEmpty() ? "" : last.v2Certificates.get(0);
        if (certificate.isEmpty() || last.packageName.isEmpty()) return;
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("اسم التطبيق");
        name.setText(last.packageName);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("أضِف إلى قائمة تطبيقاتي")
                .setMessage(last.packageName + "\n" + certificate)
                .setView(name)
                .setPositiveButton("أضِف", (dialog, which) -> {
                    OwnApps.add(this, new OwnApps.App(name.getText().toString(), last.packageName, certificate));
                    Toast.makeText(this, OwnApps.describeMatch(this, last.packageName, certificate),
                            Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Copies the React Native bundle, or the Flutter libapp.so, next to the app's own files. */
    private void extractBundle() {
        String value = path.getText().toString().trim();
        if (value.isEmpty()) return;
        final File apk = new File(value);
        new Thread(() -> {
            String message;
            try (ZipFile zip = new ZipFile(apk)) {
                String target = null;
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (name.equals("assets/index.android.bundle") || name.endsWith("libapp.so")) {
                        target = name;
                        break;
                    }
                }
                if (target == null) {
                    message = getString(R.string.scan_nothing_to_extract);
                } else {
                    File out = new File(getExternalFilesDir(null), new File(target).getName());
                    try (InputStream in = zip.getInputStream(zip.getEntry(target));
                         OutputStream os = new java.io.FileOutputStream(out)) {
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = in.read(buffer)) > 0) os.write(buffer, 0, read);
                    }
                    message = getString(R.string.scan_extracted, out.getPath(), out.length());
                }
            } catch (Throwable error) {
                message = getString(R.string.scan_failed, error.toString());
            }
            final String shown = message;
            runOnUiThread(() -> toast(shown));
        }).start();
    }

    private MaterialButton button(String text, android.view.View.OnClickListener l) {
        MaterialButton b = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setTextSize(12f);
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        b.setStrokeColor(android.content.res.ColorStateList.valueOf(LINE));
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
