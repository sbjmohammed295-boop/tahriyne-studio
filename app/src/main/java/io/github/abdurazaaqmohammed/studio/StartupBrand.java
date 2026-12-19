package io.github.abdurazaaqmohammed.studio;

import android.animation.TimeInterpolator;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The first frame he sees after the system splash: Studio's own mark and name, briefly.
 *
 * <p>What he saw before was the original app's folder-and-robot logo, drawn by the Android 12+
 * splash from {@code windowSplashScreenAnimatedIcon}. That drawable now carries Studio's mark too,
 * so the system splash and this frame say the same thing.</p>
 *
 * <p>It is a frame, not a video: nothing blocks the first layout, the overlay never takes touch,
 * and it removes itself on a hard timeout even if an animation never reports its end. With
 * animations turned off in the system settings it appears for one frame and goes.</p>
 */
public final class StartupBrand {

    /** Long enough to read, short enough to never feel like a wait. */
    private static final long HOLD_MS = 220;
    private static final long FADE_MS = 200;
    /** Whatever the animations do, the overlay is gone by then. */
    private static final long HARD_REMOVE_MS = 1200;

    private StartupBrand() {
    }

    /** True when the system asks apps to skip animations. */
    public static boolean reducedMotion(Activity activity) {
        try {
            float scale = Settings.Global.getFloat(activity.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale == 0f;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Shows the brand frame over the activity's content. Call once, after setContentView, and only
     * on a cold start.
     */
    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        ViewGroup root;
        try {
            root = activity.findViewById(android.R.id.content);
        } catch (RuntimeException ignored) {
            return;
        }
        if (root == null) return;

        float density = activity.getResources().getDisplayMetrics().density;
        int markSize = Math.round(96 * density);

        FrameLayout overlay = new FrameLayout(activity);
        overlay.setBackgroundColor(0xFF0B0B0F);
        overlay.setClickable(false);
        overlay.setFocusable(false);
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView mark = new ImageView(activity);
        mark.setImageResource(io.github.abdurazaaqmohammed.MPManager.R.drawable.ic_tahriyne_mark);
        mark.setContentDescription(activity.getString(io.github.abdurazaaqmohammed.MPManager.R.string.app_name));
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(markSize, markSize);
        markParams.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(mark, markParams);

        TextView name = new TextView(activity);
        name.setText(io.github.abdurazaaqmohammed.MPManager.R.string.app_name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameParams.topMargin = Math.round(14 * density);
        nameParams.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(name, nameParams);

        FrameLayout.LayoutParams columnParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        columnParams.gravity = Gravity.CENTER;
        overlay.addView(column, columnParams);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final Runnable remove = () -> {
            try {
                if (overlay.getParent() instanceof ViewGroup parent) parent.removeView(overlay);
            } catch (RuntimeException ignored) {
                // The activity went away first; nothing left to remove.
            }
        };

        if (reducedMotion(activity)) {
            overlay.post(remove);
            return;
        }

        TimeInterpolator ease = new DecelerateInterpolator();
        mark.setAlpha(0f);
        mark.setScaleX(0.92f);
        mark.setScaleY(0.92f);
        name.setAlpha(0f);
        name.setTranslationY(6 * density);
        mark.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(ease).start();
        name.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(ease)
                .setStartDelay(60).start();
        overlay.postDelayed(() -> overlay.animate().alpha(0f).setDuration(FADE_MS)
                .withEndAction(remove).start(), 180 + HOLD_MS);
        overlay.postDelayed(remove, HARD_REMOVE_MS);
    }
}
