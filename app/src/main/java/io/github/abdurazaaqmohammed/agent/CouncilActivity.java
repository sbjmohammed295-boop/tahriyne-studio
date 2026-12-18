package io.github.abdurazaaqmohammed.agent;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The council screen: one question to several providers, each answer under its own name.
 *
 * <p>The line above the button names every provider that will receive the question before anything
 * is sent. Each provider gets its own panel; one that fails shows its own error there and does not
 * take the others down. A final panel compares the answers and has to name the disagreements.</p>
 */
public class CouncilActivity extends AppCompatActivity {

    private static final int BG = 0xFF0A0A0E;
    private static final int SURFACE = 0xFF16171E;
    private static final int LINE = 0xFF262833;
    private static final int TEXT = 0xFFEDEEF3;
    private static final int MUTED = 0xFF9AA3AF;
    private static final int ACCENT = 0xFF8B7CFF;
    private static final int BAD = 0xFFFF8A80;

    private EditText question;
    private TextView recipients;
    private LinearLayout results;
    private MaterialButton send;
    private final List<ProviderCatalog.Provider> panel = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        root.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView title = new TextView(this);
        title.setText("مجلس النماذج");
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        root.addView(title);

        TextView note = new TextView(this);
        note.setText("سؤال واحد إلى عدة مزوّدين. كل جواب تحت اسم من أعطاه، ولا تبديل صامت: مزوّد يفشل يُظهر خطأه في لوحته.");
        note.setTextSize(12f);
        note.setTextColor(MUTED);
        note.setPadding(0, dp(4), 0, dp(8));
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        body.addView(section("من يستلم السؤال"));
        for (ProviderCatalog.Provider p : ProviderCatalog.all()) {
            body.addView(providerRow(p));
        }

        body.addView(section("سياق المشروع"));
        TextView contextNote = new TextView(this);
        contextNote.setText("لا يُرسل سياق المشروع إلى مزوّد بلا مفتاح، ولا إلى مزوّد بمفتاح إلا إذا أشّرت عليه. الافتراضي: لا.");
        contextNote.setTextSize(11.5f);
        contextNote.setTextColor(MUTED);
        contextNote.setPadding(0, 0, 0, dp(6));
        body.addView(contextNote);

        recipients = new TextView(this);
        recipients.setTextSize(12f);
        recipients.setTextColor(ACCENT);
        recipients.setPadding(dp(10), dp(8), dp(10), dp(8));
        recipients.setBackground(round(SURFACE));
        body.addView(recipients);

        question = new EditText(this);
        question.setHint("سؤالك…");
        question.setHintTextColor(MUTED);
        question.setTextColor(TEXT);
        question.setTextSize(14f);
        question.setMinLines(2);
        question.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        question.setBackground(round(SURFACE));
        question.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(-1, -2);
        qp.topMargin = dp(10);
        body.addView(question, qp);

        send = new MaterialButton(this);
        send.setText("اسأل المجلس");
        send.setAllCaps(false);
        send.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        send.setTextColor(0xFF0B0B0F);
        send.setOnClickListener(v -> ask());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(48));
        bp.topMargin = dp(10);
        body.addView(send, bp);

        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        body.addView(results);

        scroll.addView(body, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        refreshRecipients();
    }

    private TextView section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(TEXT);
        t.setPadding(0, dp(12), 0, dp(4));
        return t;
    }

    /** One provider: a tick for the panel, and a separate tick for its own context opt-in. */
    private LinearLayout providerRow(ProviderCatalog.Provider p) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(10), dp(6), dp(10), dp(6));
        box.setBackground(round(SURFACE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        box.setLayoutParams(lp);

        CheckBox pick = new CheckBox(this);
        pick.setText(p.label + (ProviderPolicy.textOnly(p) ? "  ·  نص فقط" : ""));
        pick.setTextColor(TEXT);
        pick.setTextSize(13f);
        pick.setChecked(CouncilMode.selectedIds(this).contains(p.id));
        pick.setOnCheckedChangeListener((b, on) -> {
            List<String> ids = CouncilMode.selectedIds(this);
            if (on && !ids.contains(p.id)) ids.add(p.id);
            if (!on) ids.remove(p.id);
            CouncilMode.setSelectedIds(this, ids);
            refreshRecipients();
        });
        box.addView(pick);

        CheckBox ctx = new CheckBox(this);
        ctx.setText("أرسل سياق المشروع إلى هذا المزوّد");
        ctx.setTextColor(MUTED);
        ctx.setTextSize(11.5f);
        boolean keyless = ProviderPolicy.textOnly(p);
        ctx.setEnabled(!keyless);
        ctx.setChecked(!keyless && CouncilMode.contextOptIn(this, p));
        if (keyless) ctx.setText("لا سياق لمزوّد بلا مفتاح");
        ctx.setOnCheckedChangeListener((b, on) -> CouncilMode.setContextOptIn(this, p, on));
        box.addView(ctx);
        return box;
    }

    private void refreshRecipients() {
        panel.clear();
        panel.addAll(CouncilMode.panel(this));
        recipients.setText(CouncilMode.recipientsLine(panel));
    }

    private void ask() {
        String text = question.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "اكتب سؤالك أولًا", Toast.LENGTH_SHORT).show();
            return;
        }
        refreshRecipients();
        if (panel.isEmpty()) {
            Toast.makeText(this, "اختر مزوّدًا واحدًا على الأقل", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!CouncilMode.introShown(this)) {
            CouncilMode.markIntroShown(this);
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("قبل الإرسال")
                    .setMessage(CouncilMode.leavingPhone(panel))
                    .setPositiveButton("فهمت، أرسل", (d, w) -> runPanel(text))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        runPanel(text);
    }

    /** Each provider is asked on its own thread; a failure is written in that provider's panel. */
    private void runPanel(String text) {
        results.removeAllViews();
        send.setEnabled(false);
        final List<CouncilMode.Answer> answers = java.util.Collections.synchronizedList(new ArrayList<>());
        final List<TextView> slots = new ArrayList<>();
        final List<ProviderCatalog.Provider> asked = new ArrayList<>(panel);
        for (ProviderCatalog.Provider p : asked) {
            TextView slot = panelCard(p);
            slots.add(slot);
            results.addView(slot, cardParams());
        }
        TextView synth = card("التركيب", "…");
        results.addView(synth, cardParams());

        final CountDownLatch done = new CountDownLatch(asked.size());
        final AtomicInteger index = new AtomicInteger(0);
        for (int i = 0; i < asked.size(); i++) {
            final ProviderCatalog.Provider p = asked.get(i);
            final int slotIndex = i;
            new Thread(() -> {
                CouncilMode.Answer answer;
                try {
                    String model = CouncilMode.modelFor(this, p);
                    AgentClient client = new AgentClient(p.baseUrl, CouncilMode.keyFor(this, p), model);
                    boolean withContext = CouncilMode.contextOptIn(this, p);
                    JsonArray messages = CouncilMode.question(text, projectContext(), withContext);
                    JsonObject reply = client.chat(messages, null, 120000);
                    answer = new CouncilMode.Answer(p.id, p.label, model, text(reply), "");
                } catch (Throwable error) {
                    answer = new CouncilMode.Answer(p.id, p.label, CouncilMode.modelFor(this, p), "", describe(error));
                }
                answers.add(answer);
                final CouncilMode.Answer shown = answer;
                runOnUiThread(() -> {
                    TextView slot = slots.get(slotIndex);
                    slot.setText(body(shown));
                    slot.setTextColor(shown.ok() ? TEXT : BAD);
                });
                done.countDown();
            }, "council-" + p.id).start();
        }
        new Thread(() -> {
            try {
                done.await();
            } catch (InterruptedException ignored) {
            }
            final String synthesis = synthesize(text, answers, asked);
            runOnUiThread(() -> {
                synth.setText(synthesis);
                send.setEnabled(true);
            });
        }, "council-synth").start();
    }

    private String synthesize(String question, List<CouncilMode.Answer> answers, List<ProviderCatalog.Provider> asked) {
        ProviderCatalog.Provider writer = CouncilMode.synthesizer(asked);
        if (writer == null) return "لا مزوّد للتركيب.";
        String model = CouncilMode.modelFor(this, writer);
        try {
            AgentClient client = new AgentClient(writer.baseUrl, CouncilMode.keyFor(this, writer), model);
            JsonObject reply = client.chat(CouncilMode.synthesis(question, answers), null, 150000);
            String out = text(reply);
            if (out.isEmpty()) return "المزوّد " + writer.label + " أعاد ردًّا فارغًا.";
            return out + "\n\n— " + writer.label + (model.isEmpty() ? "" : " · " + model);
        } catch (Throwable error) {
            return "تعذّر التركيب عبر " + writer.label + ": " + describe(error);
        }
    }

    /** The open project's paths and open file name; never a file's bytes. */
    private String projectContext() {
        try {
            StringBuilder sb = new StringBuilder();
            String source = AssistantProject.source(this);
            if (source != null && !source.isEmpty()) sb.append("project: ").append(source).append('\n');
            String open = AssistantProject.openFile(this);
            if (open != null && !open.isEmpty()) sb.append("open file: ").append(open).append('\n');
            return sb.toString();
        } catch (Throwable error) {
            return "";
        }
    }

    private TextView card(String name, String text) {
        TextView t = new TextView(this);
        t.setText(name + "\n" + text);
        t.setTextSize(13f);
        t.setTextColor(TEXT);
        t.setTextIsSelectable(true);
        t.setPadding(dp(10), dp(10), dp(10), dp(10));
        t.setBackground(round(SURFACE));
        return t;
    }

    private TextView panelCard(ProviderCatalog.Provider p) {
        String model = CouncilMode.modelFor(this, p);
        String name = p.label + (model.isEmpty() ? "" : " · " + model)
                + (ProviderPolicy.textOnly(p) ? " · نص فقط" : "");
        return card(name, "…");
    }

    private String body(CouncilMode.Answer a) {
        String name = a.label + (a.model.isEmpty() ? "" : " · " + a.model);
        return name + "\n" + a.shown();
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        return lp;
    }

    private static String text(JsonObject reply) {
        if (reply == null) return "";
        try {
            JsonElement content = reply.get("content");
            if (content != null && content.isJsonPrimitive()) return content.getAsString();
            if (content != null && content.isJsonArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonElement part : content.getAsJsonArray()) {
                    if (part.isJsonObject() && part.getAsJsonObject().has("text")) {
                        sb.append(part.getAsJsonObject().get("text").getAsString());
                    }
                }
                return sb.toString();
            }
            if (reply.has("choices")) {
                return reply.getAsJsonArray("choices").get(0).getAsJsonObject()
                        .getAsJsonObject("message").get("content").getAsString();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String describe(Throwable error) {
        if (error instanceof AgentClient.HttpError http) {
            String body = http.body == null ? "" : http.body;
            if (body.length() > 400) body = body.substring(0, 400) + "…";
            return "HTTP " + http.status + (body.isEmpty() ? "" : ": " + body);
        }
        String message = error.getMessage();
        return error.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    private GradientDrawable round(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(12));
        shape.setStroke(Math.max(1, dp(1)), LINE);
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
