package io.github.abdurazaaqmohammed.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.EditText;

import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Measures whether the hint is actually drawn, in ink pixels. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w411dp-h891dp-night-xxhdpi")
public class HintProbeTest {

    @Test
    public void probe() {
        io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry.setCurrentId(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.DARK_ID);
        try (ActivityScenario<StudioHomeActivity> s = ActivityScenario.launch(StudioHomeActivity.class)) {
            s.onActivity(a -> {
                View root = a.getWindow().getDecorView();
                root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, 1080, 2340);
                EditText f = a.findViewById(io.github.abdurazaaqmohammed.MPManager.R.id.studio_home_search);
                System.out.println("A scrollX=" + f.getScrollX() + " w=" + f.getWidth()
                        + " textW=" + f.getPaint().measureText(f.getHint().toString())
                        + " inkDecorBefore=" + inkInDecor(root, f));
                // Force the cached hint layout to be rebuilt at the settled width.
                CharSequence hint = f.getHint();
                int w = f.getWidth(), h = f.getHeight();
                f.setHint(null);
                f.setHint(hint);
                f.requestLayout();
                f.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                f.layout(f.getLeft(), f.getTop(), f.getRight(), f.getBottom());
                f.scrollTo(0, 0);
                System.out.println("B scrollX=" + f.getScrollX() + " inkDecorAfter=" + inkInDecor(root, f));
            });
        }
    }

    /** Widest run of ink inside the field's bounds, from a full-window draw. */
    private static int inkInDecor(View root, EditText f) {
        Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.BLACK);
        root.draw(c);
        int[] loc = new int[2];
        f.getLocationInWindow(loc);
        int left = Math.max(0, loc[0]);
        int top = Math.max(0, loc[1]);
        int right = Math.min(1080, loc[0] + f.getWidth());
        int bottom = Math.min(2340, loc[1] + f.getHeight());
        int minX = right, maxX = -1;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int p = b.getPixel(x, y);
                int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, bl = p & 0xFF;
                if (r + g + bl > 200) { // text pixels are far brighter than the field
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                }
            }
        }
        return maxX < 0 ? 0 : maxX - minX + 1;
    }

    /** Widest run of non-background pixels drawn by the widget. */
    private static int ink(EditText f) {
        if (f.getWidth() <= 0 || f.getHeight() <= 0) return -1;
        Bitmap b = Bitmap.createBitmap(f.getWidth(), f.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.BLACK);
        f.draw(c);
        int minX = f.getWidth(), maxX = -1;
        for (int y = 0; y < f.getHeight(); y++) {
            for (int x = 0; x < f.getWidth(); x++) {
                if ((b.getPixel(x, y) & 0xFFFFFF) != 0) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                }
            }
        }
        return maxX < 0 ? 0 : maxX - minX + 1;
    }
}
