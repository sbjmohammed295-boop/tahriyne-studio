package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;
import io.github.abdurazaaqmohammed.ui.main.UIHelper;

/**
 * The real About dialog, built by the code the app runs, rendered in Arabic so the rows and the
 * links are looked at instead of assumed.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class About28RenderTest {

    @Test
    public void theAboutDialogWithItsLibraryList() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES);
        org.robolectric.android.controller.ActivityController<AppCompatActivity> controller =
                Robolectric.buildActivity(AppCompatActivity.class);
        AppCompatActivity activity = controller.get();
        activity.setTheme(R.style.Theme_MyApp_Dark);
        controller.setup();

        new UIHelper(activity).showAboutDialog();

        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull("the About dialog was built", dialog);
        View decor = dialog.getWindow().getDecorView();
        ScrollView scroll = findScroll(decor);
        assertNotNull("About content is a ScrollView", scroll);
        ViewGroup content = (ViewGroup) scroll.getChildAt(0);

        TextView version = content.findViewById(R.id.aboutVersion);
        assertTrue("version reads the real one: " + version.getText(), version.getText().toString().contains("2.8.3"));
        String description = activity.getString(R.string.about_description);
        assertTrue("description no longer names another product", !description.toLowerCase(java.util.Locale.ROOT).contains("mt manager"));

        LinearLayout libs = content.findViewById(R.id.aboutLibs);
        assertNotNull("library container exists", libs);
        assertEquals("every licence entry is added to the list", 48, libs.getChildCount());
        List<String> names = new ArrayList<>();
        for (int i = 0; i < libs.getChildCount(); i++) {
            names.add(((TextView) libs.getChildAt(i).findViewById(R.id.aboutLibName)).getText().toString());
        }
        assertTrue("rows start with the three he expects: " + names,
                names.get(0).equals("DEX Editor") && names.get(1).equals("APKEditor") && names.get(2).equals("ApkCloner"));

        com.google.android.material.card.MaterialCardView card =
                (com.google.android.material.card.MaterialCardView) libs.getParent();
        int cardColor = com.google.android.material.color.MaterialColors.getColor(card,
                com.google.android.material.R.attr.colorSurfaceContainer);
        double luminance = (0.299 * android.graphics.Color.red(cardColor)
                + 0.587 * android.graphics.Color.green(cardColor)
                + 0.114 * android.graphics.Color.blue(cardColor)) / 255.0;
        assertTrue("the licence card is a dark surface in the dark theme, not white: "
                + Integer.toHexString(cardColor), luminance < 0.35);

        int width = 720;
        int screen = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        content.measure(screen, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int full = content.getMeasuredHeight();
        assertTrue("the whole screen is taller than one window: " + full, full > 2000);

        render(decor, width, 1600, "build/renders/about-ar-dialog.png");
        render(content, width, full, "build/renders/about-ar-full.png");
    }

    private static ScrollView findScroll(View view) {
        if (view instanceof ScrollView) return (ScrollView) view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ScrollView found = findScroll(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void render(View view, int width, int height, String path) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, view.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(width, view.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF16181F);
        view.draw(canvas);
        File out = new File(path);
        out.getParentFile().mkdirs();
        try (FileOutputStream stream = new FileOutputStream(out)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }
}
