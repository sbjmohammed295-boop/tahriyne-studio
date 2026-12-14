package io.github.abdurazaaqmohammed.studio;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;

/** The logcat screen, to check the capture-path strip reads correctly in RTL. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w411dp-h891dp-night-xxhdpi")
public class LogcatStripRenderTest {


    /**
     * Puts real rows in the list so the render shows the screen in use, not an
     * empty one. Test-only reflection: nothing in the app changes for this.
     */
    @SuppressWarnings("unchecked")
    private static void seedRows(io.github.abdurazaaqmohammed.feature.system.LogcatActivity a)
            throws Exception {
        Class<?> lineClass = Class.forName("io.github.abdurazaaqmohammed.util.misc.LogcatReader$LogLine");
        java.lang.reflect.Constructor<?> ctor = lineClass.getDeclaredConstructor(
                long.class, long.class, String.class, String.class, String.class,
                String.class, char.class, String.class, String.class);
        ctor.setAccessible(true);
        String[][] rows = {
                {"I", "Studio", "فتح ملف APK: com.example.app"},
                {"D", "DexEditor", "قراءة 1240 صنفًا من classes.dex"},
                {"W", "Studio", "الذاكرة المتاحة 180 ميجابايت"},
                {"E", "Studio", "فشل تحميل المورد strings.xml"},
                {"I", "LogcatService", "بدأ التقاط السجلات"},
                {"V", "Choreographer", "Skipped 32 frames"},
        };
        long now = System.currentTimeMillis();
        java.util.List<Object> lines = new java.util.ArrayList<>();
        for (int i = 0; i < rows.length; i++) {
            lines.add(ctor.newInstance((long) i, now - (rows.length - i) * 900L,
                    "10123", "4821", "4830", "com.example.app",
                    rows[i][0].charAt(0), rows[i][1], rows[i][2]));
        }
        java.lang.reflect.Field visibleField = a.getClass().getDeclaredField("visible");
        visibleField.setAccessible(true);
        java.util.List<Object> visible = (java.util.List<Object>) visibleField.get(a);
        visible.clear();
        visible.addAll(lines);
        java.lang.reflect.Field adapterField = a.getClass().getDeclaredField("adapter");
        adapterField.setAccessible(true);
        Object adapter = adapterField.get(a);
        adapter.getClass().getMethod("notifyDataSetChanged").invoke(adapter);
        java.lang.reflect.Field emptyField = a.getClass().getDeclaredField("emptyView");
        emptyField.setAccessible(true);
        ((View) emptyField.get(a)).setVisibility(View.GONE);
    }

    @Test
    public void logcatArabic() throws Exception {
        io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry.setCurrentId(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.DARK_ID);
        try (ActivityScenario<io.github.abdurazaaqmohammed.feature.system.LogcatActivity> s =
                     ActivityScenario.launch(io.github.abdurazaaqmohammed.feature.system.LogcatActivity.class)) {
            s.onActivity(a -> {
                try { seedRows(a); } catch (Exception e) { throw new IllegalStateException(e); }
                View root = a.getWindow().getDecorView();
                for (int pass = 0; pass < 2; pass++) {
                    root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
                    root.layout(0, 0, 1080, 2340);
                }
                Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                c.drawColor(0xFF0B1220);
                root.draw(c);
                try (FileOutputStream o = new FileOutputStream("build/renders/logcat-ar.png")) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, o);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        }
    }
}
