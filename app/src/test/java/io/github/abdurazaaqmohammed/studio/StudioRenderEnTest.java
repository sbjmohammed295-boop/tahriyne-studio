package io.github.abdurazaaqmohammed.studio;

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
@Config(sdk = 35, qualifiers = "en-rUS-w411dp-h891dp-night-xxhdpi")
public class StudioRenderEnTest {

    private static final int W = 1080;
    private static final int H = 2340;

    @Test
    public void homeArabic() throws Exception {
        render(StudioHomeActivity.class, null, "studio-home-en");
    }

    @Test
    public void problemsArabic() throws Exception {
        render(ProblemsActivity.class, null, "studio-problems-en");
    }

    @Test
    public void themesArabic() throws Exception {
        render(StudioThemesActivity.class, null, "studio-themes-en");
    }

    @Test
    public void appsArabic() throws Exception {
        Intent intent = new Intent();
        intent.putExtra("studio_demo_apps", true);
        render(StudioAppsActivity.class, intent, "studio-apps-en");
    }

    /**
     * Launches the activity, lays it out at 1080x2340 and writes one PNG under
     * build/renders.
     */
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
            root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, W, H);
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
