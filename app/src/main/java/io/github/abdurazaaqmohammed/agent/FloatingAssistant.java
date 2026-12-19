package io.github.abdurazaaqmohammed.agent;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;
import com.google.android.material.color.MaterialColors;
import io.github.abdurazaaqmohammed.MPManager.R;

/** One small in-window button per resumed screen. No overlay permission or static Activity. */
public final class FloatingAssistant implements Application.ActivityLifecycleCallbacks {
    private static final String ENABLED = "floating_assistant_on";
    private static final String RIGHT = "studio_assistant_right";
    private static final String POSITION = "studio_assistant_fraction";
    private static final int TAG = R.id.studio_assistant_button;

    public static void install(Application app) { app.registerActivityLifecycleCallbacks(new FloatingAssistant()); }
    private static SharedPreferences prefs(Activity activity) { return PreferenceManager.getDefaultSharedPreferences(activity); }
    public static boolean isOn(Activity activity) { return prefs(activity).getBoolean(ENABLED, true); }
    public static void setOn(Activity activity, boolean value) {
        prefs(activity).edit().putBoolean(ENABLED, value).apply();
        if (value) attach(activity); else detach(activity);
    }

    public static void attach(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        FrameLayout host = content instanceof FrameLayout frame ? frame : null;
        if (activity instanceof AiAgentActivity || !isOn(activity) || host == null || host.getTag(TAG) != null) return;
        Controller controller = new Controller(activity, host);
        host.setTag(TAG, controller);
        controller.install();
    }

    public static void onEditorScroll(Activity activity) {
        if (activity == null) return;
        View content = activity.findViewById(android.R.id.content);
        FrameLayout host = content instanceof FrameLayout frame ? frame : null;
        if (host != null && host.getTag(TAG) instanceof Controller controller) controller.onScrollChanged();
    }

    /**
     * The bubble as a status light: while a turn runs it carries the current step and counts
     * the seconds, so he can keep reading the file and still see that work is happening.
     */
    static void status(Activity activity, String step) {
        if (activity == null) return;
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof FrameLayout host && host.getTag(TAG) instanceof Controller c) {
            c.showStatus(step);
        }
    }

    static void clearStatus(Activity activity) {
        if (activity == null) return;
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof FrameLayout host && host.getTag(TAG) instanceof Controller c) c.hideStatus();
    }

    static void panelChanged(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof FrameLayout host && host.getTag(TAG) instanceof Controller c) c.place();
    }

    private static void detach(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        FrameLayout host = content instanceof FrameLayout frame ? frame : null;
        if (host != null && host.getTag(TAG) instanceof Controller controller) {
            host.setTag(TAG, null);
            controller.remove();
        }
    }

    @Override public void onActivityResumed(Activity a) { attach(a); }
    @Override public void onActivityPaused(Activity a) { detach(a); }
    @Override public void onActivityDestroyed(Activity a) { detach(a); }
    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }

    private static final class Controller implements ViewTreeObserver.OnScrollChangedListener,
            View.OnLayoutChangeListener {
        private final Activity activity;
        private final FrameLayout host;
        private final TextView button;
        private final int size, edge, gesture;
        private final Rect visible = new Rect();
        private final int[] location = new int[2];
        private boolean right, dragging;
        private float fraction, downX, downY, originX, originY, minX, maxX, minY, maxY;
        private long lastScroll;
        private final Runnable restore = () -> dim(false);
        private PopupMenu menu;
        private final TextView status;
        private String statusStep;
        private long statusSince;
        private boolean pulsing;
        private final Runnable statusTick = new Runnable() {
            @Override public void run() {
                if (statusStep == null || status.getVisibility() != View.VISIBLE) return;
                long seconds = Math.max(0, (System.currentTimeMillis() - statusSince) / 1000L);
                status.setText(statusStep + " · " + seconds + "s");
                status.postDelayed(this, 500);
            }
        };
        private final View homeContent;
        private final int homeLeft, homeTop, homeRight, homeBottom;

        Controller(Activity a, FrameLayout h) {
            activity = a; host = h;
            homeContent = a instanceof io.github.abdurazaaqmohammed.studio.StudioHomeActivity ? h.getChildAt(0) : null;
            homeLeft = homeContent == null ? 0 : homeContent.getPaddingLeft();
            homeTop = homeContent == null ? 0 : homeContent.getPaddingTop();
            homeRight = homeContent == null ? 0 : homeContent.getPaddingRight();
            homeBottom = homeContent == null ? 0 : homeContent.getPaddingBottom();
            size = dp(48); edge = dp(8); gesture = ViewConfiguration.get(a).getScaledTouchSlop();
            right = prefs(a).getBoolean(RIGHT, h.getLayoutDirection() != View.LAYOUT_DIRECTION_RTL);
            // Dock low by default: a bubble parked mid-screen sits on top of a card or a row,
            // and the part it covers cannot be tapped. Low, it stays in the empty
            // area under the content, and the scroll padding lets the last row clear it.
            fraction = prefs(a).getFloat(POSITION, 1f);
            button = new TextView(a);
            button.setId(TAG);
            button.setText(R.string.studio_assistant_badge);
            button.setTextDirection(View.TEXT_DIRECTION_LTR);
            button.setGravity(Gravity.CENTER);
            button.setTextSize(13);
            button.setTypeface(Typeface.DEFAULT_BOLD);
            button.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF));
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF1B212B));
            shape.setStroke(dp(1), MaterialColors.getColor(a, com.google.android.material.R.attr.colorOutline, 0xFF808080));
            button.setBackground(shape);
            button.setElevation(dp(4));
            button.setContentDescription(a.getString(R.string.agent_floating_menu_open));
            androidx.appcompat.widget.TooltipCompat.setTooltipText(button, a.getString(R.string.studio_assistant_long_press));
            button.setFocusable(true);
            button.setOnClickListener(v -> open());
            button.setOnLongClickListener(v -> { showMenu(); return true; });
            button.setOnTouchListener(this::touch);
            status = new TextView(a);
            status.setId(R.id.studio_assistant_status);
            status.setTextSize(11.5f);
            status.setSingleLine(true);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.setMaxWidth(dp(190));
            status.setPadding(dp(10), dp(5), dp(10), dp(5));
            status.setTextDirection(View.TEXT_DIRECTION_LOCALE);
            status.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF9AA3AF));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(14));
            pill.setColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF1B212B));
            pill.setStroke(dp(1), MaterialColors.getColor(a, com.google.android.material.R.attr.colorOutlineVariant, 0xFF333333));
            status.setBackground(pill);
            status.setVisibility(View.GONE);
            status.setClickable(true);
            status.setOnClickListener(v -> open());
        }

        void showStatus(String step) {
            if (step == null) return;
            statusStep = step;
            if (status.getVisibility() != View.VISIBLE) statusSince = System.currentTimeMillis();
            status.setText(step + " · 0s");
            status.setVisibility(View.VISIBLE);
            status.removeCallbacks(statusTick);
            status.postDelayed(statusTick, 500);
            pulse(true);
            place();
        }

        void hideStatus() {
            statusStep = null;
            status.removeCallbacks(statusTick);
            status.setVisibility(View.GONE);
            pulse(false);
            place();
        }

        private void pulse(boolean on) {
            if (on == pulsing) return;
            pulsing = on;
            button.animate().cancel();
            if (!on) {
                button.setScaleX(1f);
                button.setScaleY(1f);
                return;
            }
            button.animate().scaleX(1.08f).scaleY(1.08f).setDuration(620)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                    .withEndAction(() -> {
                        if (!pulsing) return;
                        button.animate().scaleX(1f).scaleY(1f).setDuration(620)
                                .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                                .withEndAction(() -> {
                                    if (pulsing) pulseAgain();
                                }).start();
                    }).start();
        }

        private void pulseAgain() {
            if (!pulsing) return;
            button.animate().scaleX(1.08f).scaleY(1.08f).setDuration(620)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                    .withEndAction(this::pulseAgain).start();
        }

        void install() {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT);
            host.addView(button, lp);
            host.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT));
            reserveHomeLane();
            host.addOnLayoutChangeListener(this);
            host.getViewTreeObserver().addOnScrollChangedListener(this);
            place();
        }

        void remove() {
            if (menu != null) menu.dismiss();
            host.removeOnLayoutChangeListener(this);
            if (host.getViewTreeObserver().isAlive()) host.getViewTreeObserver().removeOnScrollChangedListener(this);
            button.removeCallbacks(restore);
            status.removeCallbacks(statusTick);
            pulsing = false;
            button.animate().cancel();
            host.removeView(button);
            host.removeView(status);
            if (homeContent != null) homeContent.setPadding(homeLeft, homeTop, homeRight, homeBottom);
        }

        /** The status pill sits above the bubble, on the same side, and never covers it. */
        private void placeStatus() {
            boolean running = statusStep != null && !AssistantSheet.isShown(host);
            status.setVisibility(running ? View.VISIBLE : View.GONE);
            if (!running) return;
            status.measure(View.MeasureSpec.makeMeasureSpec(dp(200), View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(dp(40), View.MeasureSpec.AT_MOST));
            float x = right ? Math.max(minX, maxX + size - status.getMeasuredWidth()) : minX;
            float y = Math.max(minY, button.getTranslationY() - status.getMeasuredHeight() - dp(6));
            status.setTranslationX(x);
            status.setTranslationY(y);
        }

        private void reserveHomeLane() {
            if (homeContent != null) homeContent.setPadding(homeLeft + (right ? 0 : dp(48)), homeTop,
                    homeRight + (right ? dp(48) : 0), homeBottom);
        }

        private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }
        private void bounds() {
            var ins = ViewCompat.getRootWindowInsets(host);
            var bars = ins == null ? androidx.core.graphics.Insets.NONE : ins.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                            | WindowInsetsCompat.Type.mandatorySystemGestures());
            host.getWindowVisibleDisplayFrame(visible);
            host.getLocationOnScreen(location);
            int visibleHeight = visible.bottom > location[1] ? visible.bottom - location[1] : host.getHeight();
            boolean ime = ins != null && ins.isVisible(WindowInsetsCompat.Type.ime());
            int imeBottom = ime ? ins.getInsets(WindowInsetsCompat.Type.ime()).bottom : 0;
            minX = edge + Math.max(0, bars.left - location[0]);
            maxX = Math.max(minX, host.getWidth() - size - edge - bars.right);
            minY = Math.max(edge + dp(56), bars.top + edge - location[1]);
            int rootBottom = host.getRootView().getHeight() - Math.max(bars.bottom, imeBottom) - location[1];
            int bottom = Math.min(host.getHeight(), Math.min(visibleHeight, rootBottom));
            // The bottom dock sits just above the safe bottom edge, so a screen can keep the
            // last 60dp of its list clear and the bubble lands in that band instead of on a card.
            // Screens with their own bottom bar keep it tappable: the bubble stops above it.
            // The file manager's action bar and the settings tab bar are both covered here.
            int ownBar = 0;
            for (int id : new int[]{io.github.abdurazaaqmohammed.MPManager.R.id.bottomBarContainer,
                    io.github.abdurazaaqmohammed.MPManager.R.id.settingsBottomNav}) {
                View bar = activity.findViewById(id);
                if (bar != null && bar.getVisibility() == View.VISIBLE && bar.getHeight() > 0) {
                    ownBar = Math.max(ownBar, bar.getHeight());
                }
            }
            maxY = bottom - size - dp(12) - ownBar;
        }

        void place() {
            bounds();
            boolean fits = host.getWidth() >= size + edge * 2 && maxY >= minY;
            button.setVisibility(fits && !AssistantSheet.isShown(host) ? View.VISIBLE : View.INVISIBLE);
            if (!fits || dragging) return;
            button.setTranslationX(right ? maxX : minX);
            button.setTranslationY(minY + (maxY - minY) * fraction);
            placeStatus();
        }

        private boolean touch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    dragging = false;
                    downX = e.getRawX(); downY = e.getRawY();
                    originX = v.getTranslationX(); originY = v.getTranslationY();
                    dim(false);
                    return false; // the native view handles clicks, focus and long presses
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) <= gesture) return false;
                    if (!dragging) { v.cancelLongPress(); v.setPressed(false); dragging = true; }
                    bounds();
                    v.setTranslationX(clamp(originX + dx, minX, maxX));
                    v.setTranslationY(clamp(originY + dy, minY, maxY));
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return false;
                    dragging = false;
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                        right = v.getTranslationX() >= (minX + maxX) / 2;
                        fraction = maxY <= minY ? .52f : clamp((v.getTranslationY() - minY) / (maxY - minY), 0, 1);
                        prefs(activity).edit().putBoolean(RIGHT, right).putFloat(POSITION, fraction).apply();
                        reserveHomeLane();
                    }
                    place();
                    return true;
                }
                default -> { return false; }
            }
        }

        private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(v, hi)); }
        private void dim(boolean value) {
            button.animate().alpha(value ? .67f : 1f).scaleX(value ? .82f : 1f)
                    .scaleY(value ? .82f : 1f).setDuration(120).start();
        }
        @Override public void onScrollChanged() {
            if (dragging) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastScroll > 150) dim(true);
            lastScroll = now;
            button.removeCallbacks(restore);
            button.postDelayed(restore, 650);
        }
        @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) { place(); }

        private void open() {
            AssistantContext context = activity instanceof AssistantContext.Source source ? source.assistantContext() : null;
            Intent intent = new Intent(activity, AiAgentActivity.class);
            intent.putExtra("studio_floating", true);
            if (context != null) {
                intent.putExtra("studio_context_excerpt", context.excerpt());
                intent.putExtra("studio_context_screen", context.screen());
                intent.putExtra("studio_context_file", context.file());
                intent.putExtra("studio_context_identity", context.sourceIdentity());
                intent.putExtra("studio_context_owner", context.owner());
                intent.putExtra("studio_context_method", context.method());
                intent.putExtra("studio_context_line", context.line());
                intent.putExtra("studio_context_first", context.first());
                intent.putExtra("studio_context_last", context.last());
            }
            if (activity instanceof androidx.appcompat.app.AppCompatActivity app) AssistantSheet.open(app, intent);
            else activity.startActivity(intent);
        }
        private void showMenu() {
            menu = new PopupMenu(activity, button);
            if (statusStep != null) menu.getMenu().add(0, 1, 0, R.string.agent_stop);
            menu.getMenu().add(0, 2, 1, R.string.agent_floating_menu_hide);
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    Object dock = host.getTag(R.id.studio_assistant_sheet);
                    if (dock instanceof AssistantSheet sheet) sheet.stopTurn();
                    hideStatus();
                } else {
                    setOn(activity, false);
                }
                return true;
            });
            menu.show();
        }
    }
}
