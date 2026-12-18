package io.github.abdurazaaqmohammed.mcp;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

/**
 * The switch for every tool that can change something.
 *
 * <p>Reading the phone and an APK's insides is on, because an assistant that cannot read is
 * useless. Writing, deleting, rebuilding, signing, installing and decompiling are each a switch the
 * user turns on, and nothing runs until they do. This screen is where that happens; the tool
 * refusal the model sees names this screen, so a blocked call ends in a sentence a person can act
 * on rather than a mystery.</p>
 */
public class ToolConsentActivity extends AppCompatActivity {

    private static final int BG = 0xFF0A0A0E;
    private static final int SURFACE = 0xFF16171E;
    private static final int LINE = 0xFF262833;
    private static final int TEXT = 0xFFEDEEF3;
    private static final int MUTED = 0xFF9AA3AF;
    private static final int ACCENT = 0xFF8B7CFF;

    private final List<String> tools = new ArrayList<>();
    private LinearLayout body;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        root.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView title = new TextView(this);
        title.setText("أدوات المساعد: ما يُسمح له بالعمل");
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        root.addView(title);

        TextView note = new TextView(this);
        note.setText("القراءة مفتوحة. الكتابة والحذف والبناء والتوقيع والتثبيت وفكّ الترميز كل واحدة بمفتاحها: "
                + "لا تعمل حتى تشغّلها هنا. هذا ما يمنع أي أداة من أن تفعل شيئًا لم تطلبه.");
        note.setTextSize(12f);
        note.setTextColor(MUTED);
        note.setPadding(0, dp(4), 0, dp(8));
        root.addView(note);

        // The opt-in progress stream: its own switch, off until it is turned on.
        android.widget.CheckBox stream = new android.widget.CheckBox(this);
        stream.setText("بثّ التقدّم عبر /mcp/stream");
        stream.setTextSize(12.5f);
        stream.setTextColor(TEXT);
        stream.setChecked(McpPrefs.progressStreamEnabled(this));
        stream.setOnCheckedChangeListener((button, checked) -> {
            McpPrefs.setProgressStreamEnabled(this, checked);
            TextView hint = new TextView(this);
            hint.setText(checked
                    ? "مفتوح: العميل يقدر يطلب التقدّم على /mcp/stream. باقي النقاط كما هي."
                    : "مغلق: /mcp/stream يردّ 403 برسالة واضحة، ولا يفتح اتصالًا صامتًا.");
            hint.setTextSize(10.5f);
            hint.setTextColor(MUTED);
            android.widget.Toast.makeText(this, hint.getText(), android.widget.Toast.LENGTH_LONG).show();
        });
        root.addView(stream);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        MaterialButton on = button("تشغيل كل التعديلات", v -> {
            ToolConsent.setAll(this, tools, true);
            render();
        });
        MaterialButton off = button("إيقاف الكل", v -> {
            ToolConsent.setAll(this, tools, false);
            render();
        });
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(46), 1f);
        row.addView(on, half);
        LinearLayout.LayoutParams halfGap = new LinearLayout.LayoutParams(0, dp(46), 1f);
        halfGap.leftMargin = dp(8);
        row.addView(off, halfGap);
        root.addView(row);

        ScrollView scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(10), 0, dp(20));
        scroll.addView(body, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        load();
        render();
    }

    private void load() {
        tools.clear();
        try {
            McpToolRegistry registry = new McpToolRegistry(new McpToolContext(this,
                    new McpPathPolicy(McpPrefs.getHome(this), McpPrefs.getRulesJson(this))));
            for (com.google.gson.JsonElement element : registry.listTools()) {
                tools.add(element.getAsJsonObject().get("name").getAsString());
            }
        } catch (Throwable error) {
            noteLine("تعذّرت قراءة قائمة الأدوات: " + error.getClass().getSimpleName());
        }
    }

    private void render() {
        body.removeAllViews();
        section("التعديلات والبناء (مغلقة افتراضيًا)",
                ToolConsent.ofKind(tools, "write"), ToolConsent.ofKind(tools, "build"));
        section("القراءة (مفتوحة دائمًا)", ToolConsent.ofKind(tools, "read"), List.of());
    }

    private void section(String heading, List<String> first, List<String> second) {
        int count = ToolConsent.allowedCount(this, first) + ToolConsent.allowedCount(this, second);
        TextView head = new TextView(this);
        head.setText(heading + "  ·  " + count + "/" + (first.size() + second.size()) + " مفتوحة");
        head.setTextSize(13f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setTextColor(TEXT);
        head.setPadding(0, dp(12), 0, dp(6));
        body.addView(head);
        for (String tool : first) body.addView(switchRow(tool, true));
        for (String tool : second) body.addView(switchRow(tool, true));
        if (first.isEmpty() && second.isEmpty()) noteLine("لا شيء في هذا القسم.");
    }

    private LinearLayout switchRow(String tool, boolean changeable) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(SURFACE);
        shape.setCornerRadius(dp(12));
        shape.setStroke(Math.max(1, dp(1)), LINE);
        box.setBackground(shape);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        box.setLayoutParams(lp);

        CheckBox check = new CheckBox(this);
        check.setText(tool);
        check.setTextSize(12.5f);
        check.setTextColor(TEXT);
        check.setChecked(ToolConsent.allows(this, tool));
        check.setEnabled(changeable && ToolConsent.needsConsent(tool));
        check.setOnCheckedChangeListener((button, checked) -> ToolConsent.setAllowed(this, tool, checked));
        box.addView(check);

        TextView kind = new TextView(this);
        kind.setText(ToolConsent.needsConsent(tool) ? "يحتاج تشغيلًا" : "قراءة، لا تحتاج تشغيلًا");
        kind.setTextSize(10.5f);
        kind.setTextColor(ToolConsent.needsConsent(tool) ? MUTED : ACCENT);
        box.addView(kind);
        return box;
    }

    private void noteLine(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(12f);
        view.setTextColor(MUTED);
        view.setPadding(dp(2), dp(6), dp(2), dp(6));
        body.addView(view);
    }

    private MaterialButton button(String text, android.view.View.OnClickListener listener) {
        MaterialButton button = new MaterialButton(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(12f);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        button.setTextColor(0xFF0B0B0F);
        button.setOnClickListener(listener);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
