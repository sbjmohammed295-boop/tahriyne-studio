package io.github.abdurazaaqmohammed.linux;

import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * A terminal into the Linux on the phone. No pty (Java cannot open /dev/ptmx without the NDK),
 * so full-screen programs do not render and Ctrl-C is not available; restarting the shell is the
 * escape hatch.
 */
public class LinuxTerminalActivity extends BaseActivity implements ProotEnv.Listener {

    private TextView output;
    private ScrollView scroll;
    private EditText input;
    private boolean attached;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        MaterialToolbar toolbar = new MaterialToolbar(this);
        toolbar.setTitle("Linux terminal");
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(11f);
        output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setTextIsSelectable(true);
        int p = dp(10);
        output.setPadding(p, p, p, p);
        scroll.addView(output, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        input = new EditText(this);
        input.setHint("command inside the Linux, e.g. opencode --version");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialButton run = new MaterialButton(this);
        run.setText("Run");
        run.setAllCaps(false);
        run.setOnClickListener(v -> run());
        row.addView(run, new LinearLayout.LayoutParams(-2, -2));
        root.addView(row, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        MaterialButton restart = new MaterialButton(this);
        restart.setText("Restart shell");
        restart.setAllCaps(false);
        restart.setOnClickListener(v -> {
            LinuxRuntime.get(this).stop();
            append("\n[restarting the shell]\n");
            start();
        });
        row2.addView(restart, new LinearLayout.LayoutParams(0, -2, 1f));
        MaterialButton clear = new MaterialButton(this);
        clear.setText("Clear");
        clear.setAllCaps(false);
        clear.setOnClickListener(v -> output.setText(""));
        row2.addView(clear, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(row2, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        append(LinuxRuntime.get(this).statusLine() + "\n\n");
        start();
    }

    private void start() {
        LinuxRuntime runtime = LinuxRuntime.get(this);
        if (!runtime.installed()) {
            append("Nothing to run yet: open the setup screen first.\n");
            return;
        }
        new Thread(() -> {
            boolean ok = runtime.startShell();
            runOnUiThread(() -> append(ok ? "Shell ready. Try: opencode --version\n\n"
                    : "The shell did not start. proot's own output is above.\n"));
        }, "linux-shell").start();
    }

    private void run() {
        String cmd = input.getText().toString().trim();
        if (cmd.isEmpty()) return;
        input.setText("");
        append("\n$ " + cmd + "\n");
        new Thread(() -> {
            try {
                LinuxRuntime.get(this).run(cmd, 120_000L);
            } catch (Exception e) {
                runOnUiThread(() -> append("[error] " + e.getMessage() + "\n"));
            }
        }, "linux-cmd").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!attached) {
            LinuxRuntime.get(this).addWatcher(this);
            attached = true;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        LinuxRuntime.get(this).removeWatcher(this);
        attached = false;
    }

    private void append(String text) {
        if (text == null || text.isEmpty()) return;
        output.append(text);
        scroll.post(() -> scroll.fullScroll(android.view.View.FOCUS_DOWN));
    }

    @Override
    public void onOutput(String text) {
        runOnUiThread(() -> append(text));
    }

    @Override
    public void onExit(int code) {
        runOnUiThread(() -> append("[exit " + code + "]\n"));
    }

    @Override
    public void onDead(String reason) {
        runOnUiThread(() -> append("\n[shell stopped: " + reason + "]\n"));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
