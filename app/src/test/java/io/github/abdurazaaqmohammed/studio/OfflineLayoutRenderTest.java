package io.github.abdurazaaqmohammed.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w411dp-h891dp-night-xxhdpi")
public class OfflineLayoutRenderTest {
    private static final String SAMPLE = """
            <LinearLayout xmlns:a="http://schemas.android.com/apk/res/android">
                <FrameLayout>
                    <com.example.CustomView a:id="@+id/preview" />
                </FrameLayout>
                <Button
                    a:id="@+id/apply" />
                <include layout="@layout/footer" />
            </LinearLayout>
            """;

    @Test public void mapsElementsWithoutLoadingClasses() throws Exception {
        List<LayoutXml.Element> rows = LayoutXml.parse(SAMPLE);
        assertEquals(5, rows.size());
        assertEquals(2, rows.get(2).depth());
        assertEquals("com.example.CustomView", rows.get(2).name());
        assertEquals("@+id/apply", rows.get(3).id());
        assertEquals(5, rows.get(3).startLine());
        assertEquals(6, rows.get(3).endLine());
        assertTrue(rows.get(2).placeholder());
        assertEquals("include", rows.get(4).name());
    }

    @Test public void rejectsUnsupportedInput() {
        assertThrows(org.xmlpull.v1.XmlPullParserException.class,
                () -> LayoutXml.parse("<!DOCTYPE A [<!ENTITY x SYSTEM 'file:///example'>]><A>&x;</A>"));
        assertThrows(org.xmlpull.v1.XmlPullParserException.class, () -> LayoutXml.parse("<A></B>"));
        assertThrows(org.xmlpull.v1.XmlPullParserException.class,
                () -> LayoutXml.parse("<A>" + "<B/>".repeat(LayoutXml.MAX_ELEMENTS) + "</A>"));
    }

    @Test public void renderAndSelect() throws Exception {
        io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry.setCurrentId(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes.DARK_ID);
        List<LayoutXml.Element> elements = LayoutXml.parse(SAMPLE);
        try (ActivityScenario<OfflineLayoutActivity> scenario = ActivityScenario.launch(OfflineLayoutActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    var show = OfflineLayoutActivity.class.getDeclaredMethod("showRows", List.class);
                    show.setAccessible(true);
                    String footer = "<FrameLayout>\n<TextView/>\n</FrameLayout>";
                    var main = new LayoutDiagram.Document(SAMPLE, elements);
                    var child = new LayoutDiagram.Document(footer, LayoutXml.parse(footer));
                    show.invoke(activity, LayoutDiagram.expand("main.xml", main, java.util.Map.of("footer.xml", child)));
                    assertTrue(hasText(activity.getWindow().getDecorView(), activity.getString(
                            io.github.abdurazaaqmohammed.MPManager.R.string.offline_layout_loaded, "7")));
                    render(activity.getWindow().getDecorView(), "offline-layout-ar", 1080, 2340);
                    var field = OfflineLayoutActivity.class.getDeclaredField("tiles");
                    field.setAccessible(true);
                    var rows = (List<?>) field.get(activity);
                    assertEquals(7, rows.size());
                    assertTrue(((View) rows.get(3)).performClick());
                    View decor = activity.getWindow().getDecorView();
                    assertTrue(hasText(decor, "> 5"));
                    assertTrue(hasText(decor, activity.getString(
                            io.github.abdurazaaqmohammed.MPManager.R.string.offline_layout_line, "5")));
                    assertFalse(hasText(decor, "٥"));
                    var sourceField = OfflineLayoutActivity.class.getDeclaredField("source");
                    sourceField.setAccessible(true);
                    var displayed = (android.text.Spanned) ((TextView) sourceField.get(activity)).getText();
                    var span = displayed.getSpans(0, 1, android.text.style.BackgroundColorSpan.class)[0];
                    String highlighted = displayed.subSequence(displayed.getSpanStart(span), displayed.getSpanEnd(span)).toString();
                    assertTrue(highlighted.startsWith("> 5"));
                    assertTrue(highlighted.contains("6  "));
                    assertFalse(highlighted.contains("7  "));
                    render(decor, "offline-layout-source-ar", 960, 780);
                } catch (ReflectiveOperationException | java.io.IOException | org.xmlpull.v1.XmlPullParserException e) { throw new AssertionError(e); }
            });
        }
    }

    @Test public void listsOnlyCandidateCodeMatches() throws Exception {
        var id = LayoutReferences.numeric("<resources><public type='id' name='apply' id='0x7f010001'/></resources>", "apply");
        assertEquals("0x7f010001", id);
        var hits = LayoutReferences.candidates("sget v0, Lcom/example/R$id;->apply:I\nconst v1, 0x7f010001\n# const v1, 0x7f010001\nconst-string v2, \"0x7f010001\"", "apply", id);
        assertEquals(2, hits.size());
    }

    @Test public void expandsOnlyAvailableIncludesAndKeepsOriginalSource() throws Exception {
        String footer = "<FrameLayout>\n<TextView/>\n<include layout='@layout/main'/>\n</FrameLayout>";
        var main = new LayoutDiagram.Document(SAMPLE, LayoutXml.parse(SAMPLE));
        var child = new LayoutDiagram.Document(footer, LayoutXml.parse(footer));
        var rows = LayoutDiagram.expand("main.xml", main, java.util.Map.of("footer.xml", child, "main.xml", main));
        assertEquals(8, rows.size());
        assertEquals("footer.xml", rows.get(4).includedFile());
        assertEquals("footer.xml", rows.get(6).filename());
        assertEquals(2, rows.get(6).element().startLine());
        assertEquals(footer, rows.get(6).source());
        assertNull(rows.get(7).includedFile()); // cycle is a placeholder
    }

    private static boolean hasText(View v, String text) {
        if (v instanceof TextView tv && tv.getText().toString().contains(text)) return true;
        if (v instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) if (hasText(group.getChildAt(i), text)) return true;
        }
        return false;
    }

    private static void render(View root, String name, int width, int height) throws java.io.IOException {
        for (int pass = 0; pass < 2; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
        }
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        File path = new File("build/renders/" + name + ".png");
        path.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(path)) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
    }
}
