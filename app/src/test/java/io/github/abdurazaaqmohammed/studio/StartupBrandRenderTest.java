package io.github.abdurazaaqmohammed.studio;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.View;

import androidx.core.content.ContextCompat;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * What the first frame looks like: Studio's mark and name on near-black, and the launch window that
 * is drawn before any activity exists. Rendered from the real views and drawables, not a mockup.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class StartupBrandRenderTest {

    @Test
    public void brandFrame() {
        Context context = ApplicationProvider.getApplicationContext();
        // Reduced motion: the frame is shown without the animation, which is the state a screenshot
        // can capture and the state a device with animations off actually shows.
        Settings.Global.putFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        var controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        activity.setContentView(new View(activity));
        StartupBrand.show(activity);
        draw(activity, "startup-brand-ar");
    }

    @Test
    public void launchWindow() {
        Context context = ApplicationProvider.getApplicationContext();
        Drawable window = ContextCompat.getDrawable(context, R.drawable.studio_splash_window);
        assertNotNull(window);
        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        window.setBounds(0, 0, 720, 1600);
        window.draw(canvas);
        write(bitmap, "startup-window-ar");
    }

    private static void draw(Activity activity, String name) {
        View root = activity.getWindow().getDecorView();
        int width = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 2; i++) {
            root.measure(width, height);
            root.layout(0, 0, 720, 1600);
        }
        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        write(bitmap, name);
    }

    private static void write(Bitmap bitmap, String name) {
        File file = new File("build/renders/" + name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }
}
