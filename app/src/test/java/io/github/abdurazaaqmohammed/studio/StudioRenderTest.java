package io.github.abdurazaaqmohammed.studio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Real renders of the Studio screens, drawn by the same views the phone draws.
 *
 * <p>These exist so a change can be looked at before it reaches a device: the
 * activity is launched for real, laid out at a phone size, and its decor view
 * is drawn into a bitmap. Arabic is rendered through the RTL qualifier so the
 * mirrored layout is what gets checked, not an English stand-in.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w411dp-h891dp-night-xxhdpi")
public class StudioRenderTest {

    private static final int W = 1080;
    private static final int H = 2340;

    /** The shipped look is the dark theme, so renders pin it before launching. */
    private static void pinTheme() {
        android.content.Context context =
                androidx.test.core.app.ApplicationProvider.getApplicationContext();
        io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry.setCurrentId(
                context, io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.DARK_ID);
    }

    @Test
    public void homeArabic() throws Exception {
        pinTheme();
        render(StudioHomeActivity.class, null, "studio-home-ar");
        assertHintFits(StudioHomeActivity.class,
                io.github.abdurazaaqmohammed.MPManager.R.id.studio_home_search_hint);
    }

    @Test
    public void problemsArabic() throws Exception {
        pinTheme();
        render(ProblemsActivity.class, null, "studio-problems-ar");
    }

    @Test
    public void themesArabic() throws Exception {
        pinTheme();
        render(StudioThemesActivity.class, null, "studio-themes-ar");
    }

    @Test
    public void appsArabic() throws Exception {
        Intent intent = new Intent();
        pinTheme();
        intent.putExtra("studio_demo_apps", true);
        render(StudioAppsActivity.class, intent, "studio-apps-ar");
        assertHintFits(StudioAppsActivity.class,
                io.github.abdurazaaqmohammed.MPManager.R.id.studio_apps_search_hint);
    }

    /**
     * Launches the activity, lays it out at 1080x2340 and writes one PNG under
     * build/renders.
     */
    /**
     * TextView caches its hint layout at the width it had when the hint was
     * set. In a headless draw the first measure happens at width 0, so an
     * Arabic hint comes out clipped to its last word. Setting the same hint
     * again drops the cache and it is rebuilt at the settled width, which is
     * what a device does on its own size change.
     */
    /**
     * Not called: resetting an EditText's scroll in a headless draw blanks its
     * hint completely, which is worse than the clipped hint it starts with.
     * Robolectric leaves a single-line field scrolled by ~1e6 px, so a hint in
     * this harness is not a faithful picture of the field; verify hints on a
     * device instead.
     */
    private static void settleFields(View view) {
        if (view instanceof android.widget.EditText) {
            view.scrollTo(0, 0);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) settleFields(group.getChildAt(i));
        }
    }

    /**
     * The search hint is drawn by a TextView of our own, so this can be checked
     * instead of eyeballed: it must be visible, laid out, and not ellipsised,
     * and its measured text must fit the width it was given.
     */
    private void assertHintFits(Class<? extends Activity> activityClass, int hintId) {
        try (ActivityScenario<? extends Activity> scenario = ActivityScenario.launch(activityClass)) {
            scenario.onActivity(activity -> {
                android.widget.TextView hint = activity.findViewById(hintId);
                assertNotNull("no hint view " + hintId, hint);
                android.view.View root = activity.getWindow().getDecorView();
                root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, W, H);
                assertEquals("hint is not visible", View.VISIBLE, hint.getVisibility());
                String text = hint.getText().toString();
                float needed = hint.getPaint().measureText(text);
                assertTrue("hint width " + hint.getWidth() + " < text " + needed,
                        hint.getWidth() >= needed);
                android.text.Layout layout = hint.getLayout();
                assertNotNull("hint has no layout", layout);
                assertEquals("hint is ellipsised", 0, layout.getEllipsisCount(0));
                assertEquals("hint wrapped onto " + layout.getLineCount() + " lines",
                        1, layout.getLineCount());
                System.out.println("HINT-OK " + text + " needed=" + needed
                        + " width=" + hint.getWidth());
            });
        }
    }

    private void render(Class<? extends Activity> activityClass, Intent intent, String name)
            throws Exception {
        final File out = new File("build/renders/" + name + ".png");
        final boolean[] drawn = {false};
        ActivityScenario<? extends Activity> scenario = intent == null
                ? ActivityScenario.launch(activityClass)
                : ActivityScenario.launch(intent.setClass(
                        androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                        activityClass));
        scenario.onActivity(activity -> {
            View root = activity.getWindow().getDecorView();
            // Two passes, like a device: the first one resolves weights and
            // hint layouts, the second draws with the settled widths. A single
            // pass leaves EditText's cached hint layout at a stale width and
            // clips the hint, which is a harness artefact, not an app bug.
            for (int pass = 0; pass < 2; pass++) {
                root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, W, H);
            }
            Bitmap bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(0xFF0B1220);
            root.draw(canvas);
            try {
                File parent = out.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("cannot create " + parent);
                }
                try (FileOutputStream stream = new FileOutputStream(out)) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
                }
                drawn[0] = true;
            } catch (IOException e) {
                throw new IllegalStateException("cannot write " + out, e);
            }
        });
        scenario.close();
        assertTrue("no render written for " + name, drawn[0]);
        assertNotNull(out);
        assertTrue("render is empty: " + out, out.length() > 2000);
    }
}
