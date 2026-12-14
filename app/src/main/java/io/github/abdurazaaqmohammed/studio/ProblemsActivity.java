package io.github.abdurazaaqmohammed.studio;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;
import io.github.abdurazaaqmohammed.util.misc.AppExecutors;

/**
 * The one file the user asked for: everything that went wrong, newest at the
 * bottom, with the actions pinned to the bottom of the screen.
 *
 * <p>Refreshes itself while it is on screen and shows only the tail of the
 * file, so a 512 KB log never lands in one TextView on a low-RAM phone.
 */
public class ProblemsActivity extends BaseActivity {

    private static final int MAX_SHOWN_CHARS = 120_000;
    private static final long REFRESH_MS = 3000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    private TextView mode;
    private TextView state;
    private TextView body;
    private TextView empty;
    private ScrollView scroll;
    private com.google.android.material.card.MaterialCardView logCard;
    private MaterialButton shareButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_studio_problems);

        mode = findViewById(R.id.studio_problems_mode);
        state = findViewById(R.id.studio_problems_state);
        body = findViewById(R.id.studio_problems_body);
        empty = findViewById(R.id.studio_problems_empty);
        scroll = findViewById(R.id.studio_problems_scroll);

        MaterialButton service = findViewById(R.id.studio_problems_service);
        service.setOnClickListener(v -> toggleBackground());
        logCard = findViewById(R.id.studio_problems_log_card);
        shareButton = findViewById(R.id.studio_problems_share);
        shareButton.setOnClickListener(v -> share());
        MaterialButton clear = findViewById(R.id.studio_problems_clear);
        clear.setOnClickListener(v -> confirmClear());

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private void refresh() {
        AppExecutors.io().execute(() -> {
            String text = ProblemLog.read(this);
            final boolean hasContent = !text.trim().isEmpty();
            if (text.length() > MAX_SHOWN_CHARS) {
                text = getString(R.string.studio_problems_trimmed) + "\n"
                        + text.substring(text.length() - MAX_SHOWN_CHARS);
            }
            final String shown = text;
            AppExecutors.runOnUiIfAlive(this, () -> {
                mode.setText(getString(R.string.studio_apps_mode, CrashCapture.modeLabel(this)));
                state.setText(getString(R.string.studio_state, String.valueOf(CrashCapture.captured()),
                        StudioService.isRunning()
                                ? getString(R.string.studio_service_on)
                                : getString(R.string.studio_service_off)));
                body.setText(shown);
                body.setVisibility(hasContent ? View.VISIBLE : View.GONE);
                empty.setVisibility(hasContent ? View.GONE : View.VISIBLE);
                // An empty log is a short note, not a page of nothing.
                android.view.ViewGroup.LayoutParams params = logCard.getLayoutParams();
                if (params instanceof android.widget.LinearLayout.LayoutParams) {
                    android.widget.LinearLayout.LayoutParams lp =
                            (android.widget.LinearLayout.LayoutParams) params;
                    lp.height = hasContent ? 0 : android.widget.LinearLayout.LayoutParams.WRAP_CONTENT;
                    lp.weight = hasContent ? 1f : 0f;
                    logCard.setLayoutParams(lp);
                }
                shareButton.setEnabled(hasContent);
                if (hasContent) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
            });
        });
    }

    private void toggleBackground() {
        if (StudioService.isRunning()) {
            StudioService.setWantsToRun(this, false);
            StudioService.stop(this);
        } else {
            StudioService.setWantsToRun(this, true);
            StudioService.start(this);
        }
        handler.postDelayed(this::refresh, 600);
    }

    private void share() {
        String text = ProblemLog.read(this);
        if (text.trim().isEmpty()) text = getString(R.string.studio_problems_empty);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.studio_problems_title))
                .putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(send, getString(R.string.studio_share)));
        } catch (RuntimeException e) {
            ProblemLog.logThrowable(this, "UI", "no app accepted the share", e);
        }
    }

    private void confirmClear() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.studio_clear)
                .setMessage(R.string.studio_clear_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.studio_clear, (d, w) -> {
                    ProblemLog.clear(this);
                    refresh();
                })
                .show();
    }
}
