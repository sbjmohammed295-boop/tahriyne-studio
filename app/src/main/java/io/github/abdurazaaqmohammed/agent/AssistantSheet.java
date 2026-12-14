package io.github.abdurazaaqmohammed.agent;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.color.MaterialColors;
import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.util.UiButtons;

/** Nonmodal bottom panel. The editor above it keeps receiving input. */
final class AssistantSheet {
    enum State { HIDDEN, PEEK, OPEN }
    private final AppCompatActivity activity;
    private final FrameLayout host, chatHost;
    private final LinearLayout sheet;
    private final TextView handle;
    private final View gear;
    private final AssistantChatFragment chat;
    private final OnBackPressedCallback back;
    private State state = State.HIDDEN;
    private int appliedHeight;
    private WindowInsetsCompat latestInsets;

    static void open(AppCompatActivity activity, Intent context) {
        FrameLayout host = activity.findViewById(android.R.id.content);
        if (host == null || activity.getSupportFragmentManager().isStateSaved()) return;
        Object existing = host.getTag(R.id.studio_assistant_sheet);
        AssistantSheet dock = existing instanceof AssistantSheet d ? d : new AssistantSheet(activity, host);
        if (dock.chat.openPanel(context)) dock.setState(State.OPEN, true);
    }

    /** Stop the turn the panel is running, from the bubble's long-press menu. */
    void stopTurn() {
        chat.stopTurn();
    }

    static boolean isShown(FrameLayout host) {
        return host.getTag(R.id.studio_assistant_sheet) instanceof AssistantSheet d && d.state != State.HIDDEN;
    }

    static android.content.Context editorTheme(AppCompatActivity activity) {
        if (activity instanceof AssistantContext.Navigation editor) {
            Boolean editorDark = editor.assistantDarkSurface();
            int surface = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurface, 0xFF101319);
            if (editorDark != null && editorDark != AssistantContext.dark(surface)) {
                return new androidx.appcompat.view.ContextThemeWrapper(activity,
                        editorDark ? R.style.Theme_MyApp_Dark : R.style.Theme_MyApp_Light);
            }
        }
        return activity;
    }

    private AssistantSheet(AppCompatActivity activity, FrameLayout host) {
        this.activity = activity;
        this.host = host;
        host.setTag(R.id.studio_assistant_sheet, this);
        var themed = editorTheme(activity);
        sheet = new LinearLayout(themed);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setId(R.id.studio_assistant_sheet);
        sheet.setClickable(true); // only its own rectangle is opaque to touch
        sheet.setElevation(dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(20),dp(20),dp(20),dp(20),0,0,0,0});
        bg.setStroke(dp(1), MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOutline, 0xFF3A414D));
        bg.setColor(MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSurface, 0xFF101319));
        sheet.setBackground(bg);
        sheet.setVisibility(View.GONE);
        host.addView(sheet, new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM));
        LinearLayout header = new LinearLayout(themed);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPaddingRelative(dp(12), 0, dp(4), 0);
        handle = new TextView(themed);
        handle.setId(R.id.studio_assistant_sheet_handle);
        handle.setTextSize(14);
        handle.setFocusable(true);
        handle.setTypeface(Typeface.DEFAULT_BOLD);
        handle.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        handle.setTextColor(MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF));
        header.addView(handle, new LinearLayout.LayoutParams(0, -1, 1));
        var settings = new androidx.appcompat.widget.AppCompatImageButton(themed);
        gear = settings;
        settings.setId(R.id.studio_assistant_gear);
        settings.setImageResource(R.drawable.baseline_settings_24);
        settings.setImageTintList(android.content.res.ColorStateList.valueOf(handle.getCurrentTextColor()));
        settings.setContentDescription(activity.getString(R.string.agent_menu_settings));
        android.util.TypedValue selectable = new android.util.TypedValue();
        if (themed.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, selectable, true)) {
            settings.setBackgroundResource(selectable.resourceId);
        }
        header.addView(settings, new LinearLayout.LayoutParams(dp(48), -1));
        var close = UiButtons.create(themed, R.string.studio_assistant_sheet_close, UiButtons.Variant.TEXT);
        close.setId(R.id.studio_assistant_sheet_close);
        close.setOnClickListener(v -> setState(State.HIDDEN, true));
        header.addView(close, new LinearLayout.LayoutParams(-2, -1));
        sheet.addView(header, new LinearLayout.LayoutParams(-1, dp(48)));
        chatHost = new FrameLayout(themed);
        chatHost.setId(R.id.studio_assistant_sheet_chat);
        sheet.addView(chatHost, new LinearLayout.LayoutParams(-1, 0, 1));
        var fm = activity.getSupportFragmentManager();
        var restored = fm.findFragmentByTag("studio-chat-panel");
        if (restored instanceof AssistantChatFragment found) {
            chat = found;
        } else {
            chat = AssistantChatFragment.create(true);
            fm.beginTransaction().add(chat, "studio-chat-panel").commitNow();
        }
        if (chat.getView() != null && chat.getView().getParent() == null) {
            chatHost.addView(chat.getView(), new FrameLayout.LayoutParams(-1, -1));
        }
        settings.setOnClickListener(chat::showPanelGear);
        chat.setCollapseForJump(() -> setState(State.PEEK, false));
        back = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() { setState(State.HIDDEN, true); }
        };
        activity.getOnBackPressedDispatcher().addCallback(activity, back);
        handle.setOnClickListener(v -> setState(state == State.OPEN ? State.PEEK : State.OPEN, true));
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            float initial;
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: initial = event.getRawY(); return true;
                    case MotionEvent.ACTION_UP:
                        float movement = event.getRawY() - initial;
                        if (Math.abs(movement) < slop) v.performClick();
                        else if (movement < 0) setState(State.OPEN, true);
                        else setState(state == State.OPEN ? State.PEEK : State.HIDDEN, true);
                        return true;
                    default: return true;
                }
            }
        });
        latestInsets = ViewCompat.getRootWindowInsets(host);
        host.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> resize());
        ViewCompat.setOnApplyWindowInsetsListener(sheet, (v, insets) -> {
            latestInsets = insets;
            host.post(this::resize);
            return insets;
        });
        ViewCompat.requestApplyInsets(sheet);
    }

    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }
    private void setState(State next, boolean animate) {
        State previous = state;
        state = next;
        back.setEnabled(state != State.HIDDEN);
        if (state != State.OPEN) {
            if (chatHost.hasFocus()) {
                var controller = ViewCompat.getWindowInsetsController(chatHost);
                if (controller != null) controller.hide(WindowInsetsCompat.Type.ime());
                chatHost.clearFocus();
            }
            chat.stopRecordingForPanel();
            chat.flushThread();
        }
        sheet.animate().cancel();
        sheet.setVisibility(next == State.HIDDEN ? View.GONE : View.VISIBLE);
        chatHost.setVisibility(next == State.OPEN ? View.VISIBLE : View.GONE);
        gear.setVisibility(next == State.OPEN ? View.VISIBLE : View.GONE);
        handle.setText(next == State.OPEN ? R.string.studio_assistant_sheet_collapse : R.string.studio_assistant_sheet_expand);
        resize();
        if (animate && previous == State.HIDDEN && next == State.OPEN) {
            sheet.setTranslationY(appliedHeight);
            sheet.animate().translationY(0).setDuration(180).start();
        } else sheet.setTranslationY(0);
        FloatingAssistant.panelChanged(activity);
    }

    static void simulateKeyboardInsetForTest(FrameLayout host, int inset) {
        if (host.getTag(R.id.studio_assistant_sheet) instanceof AssistantSheet dock) {
            var builder = dock.latestInsets == null ? new WindowInsetsCompat.Builder()
                    : new WindowInsetsCompat.Builder(dock.latestInsets);
            var type = WindowInsetsCompat.Type.ime();
            ViewCompat.dispatchApplyWindowInsets(dock.sheet, builder.setInsets(type,
                    androidx.core.graphics.Insets.of(0, 0, 0, inset)).setVisible(type, inset > 0).build());
            dock.resize();
        }
    }

    private void resize() {
        var insets = latestInsets;
        resizeForInset(insets == null ? 0 : insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
    }

    private void resizeForInset(int ime) {
        if (state == State.HIDDEN) return;
        boolean keyboard = ime > dp(60);
        int padding = Math.max(host.getPaddingBottom(), ime);
        int area = host.getHeight() - host.getPaddingTop() - padding;
        int height = state == State.PEEK ? dp(48) : Math.max(dp(140), Math.min(
                Math.round(area * (keyboard ? .55f : .62f)), area - dp(keyboard ? 112 : 152)));
        height = Math.max(dp(48), Math.min(height, Math.max(dp(48), area)));
        var lp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
        int extra = padding - host.getPaddingBottom();
        if (appliedHeight != height || lp.bottomMargin != extra) {
            appliedHeight = height;
            lp.height = height;
            lp.bottomMargin = extra;
            sheet.setLayoutParams(lp);
        }
        chat.refreshPanel(keyboard);
    }
}
