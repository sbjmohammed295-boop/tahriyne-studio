package io.github.abdurazaaqmohammed.agent;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * The assistant's output panel: everything it is doing, live, in plain text.
 *
 * It reads the shared activity log rather than owning the work, so closing it changes nothing about
 * what the assistant is doing. Native views only: a scroll view of monospace lines, a status line,
 * and two buttons, minimise and stop.
 */
public class AgentLogActivity extends BaseActivity implements AgentActivityLog.Listener {

    private TextView lines;
    private TextView status;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(R.string.agent_log_title);
        title.setTextSize(17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setTextSize(12f);
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        lines = new TextView(this);
        lines.setTypeface(Typeface.MONOSPACE);
        lines.setTextSize(11.5f);
        lines.setTextIsSelectable(true);
        scroll.addView(lines, new ViewGroup.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = pad;
        root.addView(scroll, scrollParams);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        com.google.android.material.button.MaterialButton minimise =
                new com.google.android.material.button.MaterialButton(this);
        minimise.setText(R.string.agent_log_minimise);
        minimise.setOnClickListener(v -> finish());
        com.google.android.material.button.MaterialButton stop =
                new com.google.android.material.button.MaterialButton(this);
        stop.setText(R.string.agent_log_close);
        stop.setOnClickListener(v -> {
            AgentActivityService.stop(this);
            finish();
        });
        buttons.addView(minimise);
        buttons.addView(stop);
        root.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    @Override
    protected void onStart() {
        super.onStart();
        AgentActivityLog.addListener(this);
        redraw();
    }

    @Override
    protected void onStop() {
        AgentActivityLog.removeListener(this);
        super.onStop();
    }

    @Override
    public void onEntry(AgentActivityLog.Entry entry) {
        runOnUiThread(this::redraw);
    }

    private void redraw() {
        if (lines == null) return;
        List<AgentActivityLog.Entry> entries = AgentActivityLog.snapshot();
        StringBuilder text = new StringBuilder();
        for (AgentActivityLog.Entry entry : entries) text.append(entry.line()).append('\n');
        if (text.length() == 0) text.append(getString(R.string.agent_log_empty));
        lines.setText(text.toString());
        boolean running = AgentActivityLog.isRunning();
        status.setText(running ? R.string.agent_log_running : R.string.agent_log_idle);
        if (scroll != null) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }
}
