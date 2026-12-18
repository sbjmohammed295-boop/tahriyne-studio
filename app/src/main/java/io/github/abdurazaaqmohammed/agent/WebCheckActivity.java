package io.github.abdurazaaqmohammed.agent;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

/**
 * The web-check screen: one URL, one passive read, and the host confirmed first.
 */
public class WebCheckActivity extends AppCompatActivity {

    private static final int BG = 0xFF0A0A0E;
    private static final int SURFACE = 0xFF16171E;
    private static final int LINE = 0xFF262833;
    private static final int TEXT = 0xFFEDEEF3;
    private static final int MUTED = 0xFF9AA3AF;

    private EditText url;
    private TextView report;
    private MaterialButton check;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        root.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView title = new TextView(this);
        title.setText("فحص صفحة");
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        root.addView(title);

        TextView note = new TextView(this);
        note.setText("قراءة سلبيّة: الصفحة التي تعطيها وحدها، مع تحويلاتها. لا مسارات أخرى، ولا تعداد، ولا حمولات.");
        note.setTextSize(12f);
        note.setTextColor(MUTED);
        note.setPadding(0, dp(4), 0, dp(8));
        root.addView(note);

        url = new EditText(this);
        url.setSingleLine(true);
        url.setTextSize(13f);
        url.setTextColor(TEXT);
        url.setHintTextColor(MUTED);
        url.setHint("example.com");
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(url, new LinearLayout.LayoutParams(-1, -2));

        check = new MaterialButton(this);
        check.setText("افحص");
        check.setAllCaps(false);
        check.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF8B7CFF));
        check.setTextColor(0xFF0B0B0F);
        check.setOnClickListener(v -> start());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(48));
        bp.topMargin = dp(8);
        root.addView(check, bp);

        ScrollView scroll = new ScrollView(this);
        report = new TextView(this);
        report.setTypeface(Typeface.MONOSPACE);
        report.setTextSize(11.5f);
        report.setTextColor(TEXT);
        report.setTextIsSelectable(true);
        report.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(SURFACE);
        shape.setCornerRadius(dp(12));
        shape.setStroke(Math.max(1, dp(1)), LINE);
        report.setBackground(shape);
        report.setText("لا شيء بعد.");
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(10);
        scroll.addView(report, rp);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
    }

    /** Confirm the host once, then run. The confirmation is kept per host. */
    private void start() {
        final String target = WebCheck.normalize(url.getText().toString());
        final String host = WebCheck.host(target);
        if (host.isEmpty()) {
            Toast.makeText(this, "اكتب رابطًا صحيحًا", Toast.LENGTH_SHORT).show();
            return;
        }
        if (WebCheck.allowed(this, host)) {
            run(target);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("قبل الفحص")
                .setMessage(WebCheck.authorizationQuestion(host))
                .setPositiveButton("نعم، لديّ إذن", (d, w) -> {
                    WebCheck.allow(this, host);
                    run(target);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void run(String target) {
        check.setEnabled(false);
        report.setText("يفحص " + target + " …");
        Guard.thread(this, "فحص الصفحة", () -> {
            WebCheck.Report result = WebCheck.fetch(target);
            String text = String.join("\n", WebCheck.lines(result));
            runOnUiThread(() -> {
                report.setText(text);
                check.setEnabled(true);
            });
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
