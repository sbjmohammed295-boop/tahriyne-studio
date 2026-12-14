package io.github.abdurazaaqmohammed.studio;

import android.util.Base64;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

import modder.hub.dexeditor.GraphDot.SmaliFlowChart;
import modder.hub.dexeditor.fragment.GraphFragment;

/**
 * Writes the exact page the chart tab loads, so it can be rendered outside the
 * app. A WebView has no engine under Robolectric, so the HTML is the honest
 * thing to inspect: it is byte for byte what the app hands to the WebView.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ChartPanelRenderTest {

    private static final String SMALI = String.join("\n",
            ".class public Lcom/example/Sample;",
            ".super Ljava/lang/Object;",
            "",
            ".method public static classify(II)I",
            "    .registers 4",
            "    .line 10",
            "    if-lez p0, :negative",
            "    const/4 v0, 0x0",
            "    :loop_start",
            "    .line 14",
            "    add-int/2addr v0, p0",
            "    add-int/lit8 p1, p1, -0x1",
            "    if-gtz p1, :done",
            "    goto :loop_start",
            "    :negative",
            "    .line 20",
            "    const/4 v0, -0x1",
            "    :done",
            "    .line 22",
            "    packed-switch p0, :switch_data",
            "    const/4 v0, 0x1",
            "    goto :end",
            "    :case_a",
            "    const/4 v0, 0x2",
            "    goto :end",
            "    :case_b",
            "    const/4 v0, 0x3",
            "    :end",
            "    return v0",
            "    :switch_data",
            "    .packed-switch 0x0",
            "        :case_a",
            "        :case_b",
            "    .end packed-switch",
            ".end method",
            "");

    @Test
    public void writeChartPages() throws Exception {
        SmaliFlowChart chart = SmaliFlowChart.forMethod(SMALI, "classify(II)I");
        for (boolean rtl : new boolean[]{true, false}) {
            SmaliFlowChart.Lang lang = rtl ? SmaliFlowChart.Lang.AR : SmaliFlowChart.Lang.EN;
            String dot = Base64.encodeToString(chart.dot(lang).getBytes(StandardCharsets.UTF_8),
                    Base64.NO_WRAP);
            String explain = Base64.encodeToString(
                    chart.explainHtml(lang).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            String html = GraphFragment.buildPage(true, rtl, true, dot, explain);
            File out = new File("build/renders/chart-panel-" + (rtl ? "ar" : "en") + ".html");
            File parent = out.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(out), StandardCharsets.UTF_8)) {
                writer.write(html);
            }
        }
    }
}
