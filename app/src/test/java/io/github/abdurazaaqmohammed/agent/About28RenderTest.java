package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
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
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;

/** The About screen in Arabic, so the wording and the links are looked at and not assumed. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class About28RenderTest {

    @Test
    public void theAboutScreenInArabic() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        View about = LayoutInflater.from(activity).inflate(R.layout.dialog_about, null, false);
        assertNotNull(about);
        TextView version = about.findViewById(R.id.aboutVersion);
        version.setText(activity.getString(R.string.about_version, "2.8.3"));
        String description = activity.getString(R.string.about_description);
        assertTrue("description no longer names another product: " + description,
                !description.toLowerCase(java.util.Locale.ROOT).contains("mt manager"));
        assertTrue("description says what the app is", description.contains("APK"));

        int w = View.MeasureSpec.makeMeasureSpec(656, View.MeasureSpec.EXACTLY);
        int h = View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.AT_MOST);
        about.measure(w, h);
        about.layout(0, 0, 656, about.getMeasuredHeight());

        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF16181F);
        canvas.translate(32, 40);
        about.draw(canvas);
        File out = new File("build/renders/about-ar.png");
        out.getParentFile().mkdirs();
        try (FileOutputStream stream = new FileOutputStream(out)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }
}
