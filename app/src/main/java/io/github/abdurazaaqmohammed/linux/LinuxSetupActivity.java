package io.github.abdurazaaqmohammed.linux;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import io.github.abdurazaaqmohammed.agent.AgentStore;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * One-time setup for the Linux on the phone, and the honest numbers before anything is downloaded:
 * 3.9 MB for the image, 127 MB for opencode, about 275 MB kept on the phone afterwards.
 *
 * <p>Nothing is downloaded until the button is pressed, and every download is checked against a
 * pinned sha256 before it is used.
 */
public class LinuxSetupActivity extends BaseActivity {

    private TextView status;
    private TextView progressText;
    private TextView result;
    private ProgressBar bar;
    private MaterialButton installButton;
    private MaterialButton testButton;

    private final LinuxRuntime.Progress progress = new LinuxRuntime.Progress() {
        @Override
        public void onStep(String label, long done, long total) {
            runOnUiThread(() -> {
                progressText.setText(total > 0
                        ? label + ": " + LinuxRuntime.mb(done) + " / " + LinuxRuntime.mb(total) + " MB"
                        : label + (done > 0 ? " (" + done + ")" : ""));
                if (total > 0) {
                    bar.setIndeterminate(false);
                    bar.setMax(1000);
                    bar.setProgress((int) Math.min(1000, done * 1000 / total));
                } else {
                    bar.setIndeterminate(true);
                }
            });
        }

        @Override
        public void onDone(boolean ok, String error) {
            runOnUiThread(() -> {
                bar.setIndeterminate(false);
                bar.setProgress(0);
                installButton.setEnabled(true);
                if (ok) {
                    progressText.setText("Done. opencode " + LinuxRuntime.OPENCODE_VERSION + " is on this phone.");
                    result.setText("");
                } else {
                    progressText.setText("Setup failed: " + error);
                }
                refresh();
            });
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        MaterialToolbar toolbar = new MaterialToolbar(this);
        toolbar.setTitle("opencode on this phone");
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        col.setPadding(p, p, p, p);
        scroll.addView(col, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        TextView explain = new TextView(this);
        explain.setTextSize(13f);
        explain.setText("opencode is a Linux program, so it runs inside a small Linux kept in this app. "
                + "It is downloaded once, stays on the phone, and the APK stays the same size.\n\n"
                + "Linux image (Alpine, arm64): 3.9 MB\n"
                + "opencode " + LinuxRuntime.OPENCODE_VERSION + " (arm64): 127 MB download, 263 MB unpacked\n"
                + "Kept on the phone afterwards: about 275 MB\n\n"
                + "Its free models need no account and no API key. They work because the real opencode "
                + "runs here; the endpoint itself refuses other clients.");
        col.addView(explain);

        status = new TextView(this);
        status.setTextSize(13f);
        status.setPadding(0, dp(12), 0, dp(6));
        col.addView(status);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(false);
        bar.setMax(1000);
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(10)));

        progressText = new TextView(this);
        progressText.setTextSize(12f);
        progressText.setPadding(0, dp(4), 0, dp(10));
        col.addView(progressText);

        installButton = new MaterialButton(this);
        installButton.setText("Download and set up");
        installButton.setAllCaps(false);
        installButton.setOnClickListener(v -> startInstall());
        col.addView(installButton, new LinearLayout.LayoutParams(-1, -2));

        testButton = new MaterialButton(this);
        testButton.setText("Test opencode now");
        testButton.setAllCaps(false);
        testButton.setOnClickListener(v -> test());
        col.addView(testButton, new LinearLayout.LayoutParams(-1, -2));

        MaterialButton terminal = new MaterialButton(this);
        terminal.setText("Open the terminal");
        terminal.setAllCaps(false);
        terminal.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, LinuxTerminalActivity.class)));
        col.addView(terminal, new LinearLayout.LayoutParams(-1, -2));

        MaterialButton use = new MaterialButton(this);
        use.setText("Use it in the assistant (no key)");
        use.setAllCaps(false);
        use.setOnClickListener(v -> useInAssistant());
        col.addView(use, new LinearLayout.LayoutParams(-1, -2));

        result = new TextView(this);
        result.setTextSize(12f);
        result.setPadding(0, dp(10), 0, 0);
        col.addView(result);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // An upgrade from 2.9.0/2.9.1 leaves the Alpine image behind; clear it before anything else
        // so the free-space figure and the state line are both true.
        new Thread(() -> {
            long freed = LinuxRuntime.get(this).cleanupLegacyAlpine();
            runOnUiThread(() -> {
                if (freed > 0) {
                    progressText.setText("Removed the old Alpine image: "
                            + LinuxRuntime.mb(freed) + " MB freed.");
                }
                refresh();
            });
        }, "legacy-cleanup").start();
    }

    private void refresh() {
        LinuxRuntime runtime = LinuxRuntime.get(this);
        status.setText(runtime.statusLine()
                + "\nFree space: " + LinuxRuntime.mb(runtime.usableBytes()) + " MB"
                + "\nNeeded: " + LinuxRuntime.mb(LinuxRuntime.NEEDED_BYTES) + " MB");
        boolean ready = runtime.installed();
        installButton.setEnabled(!ready && LinuxRuntime.supported());
        installButton.setText(ready ? "Already set up" : "Download and set up");
        testButton.setEnabled(ready);
    }

    private void startInstall() {
        LinuxRuntime runtime = LinuxRuntime.get(this);
        if (!LinuxRuntime.supported()) {
            progressText.setText(runtime.statusLine());
            return;
        }
        if (runtime.usableBytes() >= 0 && runtime.usableBytes() < LinuxRuntime.NEEDED_BYTES) {
            progressText.setText("Not enough space: " + LinuxRuntime.mb(LinuxRuntime.NEEDED_BYTES)
                    + " MB needed, " + LinuxRuntime.mb(runtime.usableBytes()) + " MB free.");
            return;
        }
        installButton.setEnabled(false);
        result.setText("");
        bar.setIndeterminate(true);
        progressText.setText("Starting...");
        new Thread(() -> runtime.install(progress), "linux-install").start();
    }

    private void test() {
        testButton.setEnabled(false);
        result.setText("Asking opencode for a one-word answer (first run starts the shell, a few seconds)...");
        new Thread(() -> {
            String out;
            try {
                out = LinuxRuntime.get(this).ask("Reply with exactly: OK", "opencode/big-pickle");
                out = "opencode answered: " + out;
            } catch (Exception e) {
                out = "opencode failed: " + e.getMessage();
            }
            String finalOut = out;
            runOnUiThread(() -> {
                result.setText(finalOut);
                testButton.setEnabled(true);
            });
        }, "linux-test").start();
    }

    private void useInAssistant() {
        LinuxBridge.ensureStarted(this);
        AgentStore.Provider saved = new AgentStore.Provider();
        saved.id = "opencode-linux";
        saved.url = LinuxBridge.BASE_URL;
        saved.key = "";
        saved.model = "opencode/big-pickle";
        AgentStore.saveProvider(this, saved);
        AgentStore.setCurrentProvider(this, saved.id);
        AgentStore.prefs(this).edit()
                .putString(AgentStore.P_URL, saved.url)
                .putString(AgentStore.P_KEY, "")
                .putString(AgentStore.P_MODEL, saved.model).apply();
        Toast.makeText(this, "The assistant now answers from opencode on this phone. No key needed.", Toast.LENGTH_LONG).show();
        result.setText("Provider set: " + saved.url + "  model " + saved.model
                + "\nRunner: " + (LinuxBridge.get(this).running() ? "listening on 127.0.0.1:" + LinuxBridge.PORT
                : "not listening: " + LinuxBridge.get(this).lastError()));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
