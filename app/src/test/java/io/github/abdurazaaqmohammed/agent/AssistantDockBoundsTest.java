package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.feature.system.ToolsHubActivity;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;

/**
 * The floating assistant must not sit on a tool card in either dock position: the covered part of
 * a card is not tappable, because the bubble takes the touch. Checked at a normal phone width and
 * at a narrow one, since the bubble and the grid share the same edge there.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class AssistantDockBoundsTest {

    private static void pin() {
        Context context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("studio_assistant_fraction").remove("studio_assistant_right").commit();
    }

    private static void size(View root, int width, int height) {
        int w = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        int h = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 3; i++) {
            root.measure(w, h);
            root.layout(0, 0, width, height);
        }
    }

    private static Rect screenRect(View view) {
        Rect rect = new Rect();
        assertTrue("bubble is on screen", view.getGlobalVisibleRect(rect));
        return rect;
    }

    /** Every card the grid is currently showing, in screen coordinates. */
    private static java.util.List<Rect> cards(View root) {
        RecyclerView grid = root.findViewById(R.id.tools_grid);
        assertNotNull("tools grid", grid);
        java.util.List<Rect> out = new java.util.ArrayList<>();
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            if (child.getWidth() == 0 || child.getHeight() == 0) continue;
            Rect rect = new Rect();
            if (!child.getGlobalVisibleRect(rect)) continue;
            out.add(rect);
        }
        return out;
    }

    private static void assertNothingCovered(View root, String where) {
        View bubble = root.findViewById(R.id.studio_assistant_button);
        assertNotNull("floating assistant", bubble);
        Rect rect = screenRect(bubble);
        for (Rect card : cards(root)) {
            Rect overlap = new Rect(rect);
            if (!overlap.intersect(card)) continue;
            // A card may only share the bubble's column where the card has already scrolled off.
            assertTrue(where + ": bubble " + rect + " covers a tool card " + card,
                    overlap.width() == 0 || overlap.height() == 0);
        }
    }

    private static void drag(View bubble, float dx) {
        float x = bubble.getTranslationX(), y = bubble.getTranslationY();
        long time = android.os.SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(time, time, action,
                    action == MotionEvent.ACTION_DOWN ? x + 20 : x + 20 + dx, y + 28, 0);
            bubble.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    private void check(int width, int height) {
        pin();
        try (ActivityScenario<ToolsHubActivity> scenario = ActivityScenario.launch(ToolsHubActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.getWindow().getDecorView();
                size(root, width, height);
                View bubble = root.findViewById(R.id.studio_assistant_button);
                assertNotNull(bubble);
                Rect rect = screenRect(bubble);
                assertTrue("bubble inside the screen: " + rect,
                        rect.left >= 0 && rect.top >= 0 && rect.right <= width && rect.bottom <= height);
                assertNothingCovered(root, "right dock");

                drag(bubble, -width + 40f);
                size(root, width, height);
                assertTrue("snapped to the left edge", bubble.getTranslationX() < 80);
                assertNothingCovered(root, "left dock");
            });
        }
    }

    /** The page itself, sliders included, must not be under the bubble either. */
    private static void assertPageClear(View bubble, View root, String where) {
        androidx.viewpager2.widget.ViewPager2 pager = findPager(root);
        assertNotNull("settings pager", pager);
        Rect page = new Rect();
        assertTrue(pager.getGlobalVisibleRect(page));
        Rect b = screenRect(bubble);
        assertTrue(where + ": bubble " + b + " covers the settings page " + page,
                !Rect.intersects(b, page));
    }

    private static androidx.viewpager2.widget.ViewPager2 findPager(View view) {
        if (view instanceof androidx.viewpager2.widget.ViewPager2 pager) return pager;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                androidx.viewpager2.widget.ViewPager2 found = findPager(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void assertTabBarClear(View bubble, View nav, String where) {
        Rect b = screenRect(bubble);
        Rect bar = new Rect();
        assertTrue("tab bar is on screen", nav.getGlobalVisibleRect(bar));
        assertTrue(where + ": bubble " + b + " covers the tab bar " + bar, !Rect.intersects(b, bar));
        for (int i = 0; i < ((ViewGroup) nav).getChildCount(); i++) {
            View tab = ((ViewGroup) nav).getChildAt(i);
            Rect t = new Rect();
            if (!tab.getGlobalVisibleRect(t)) continue;
            assertTrue(where + ": bubble " + b + " covers tab " + i + " " + t, !Rect.intersects(b, t));
        }
    }

    @Test
    public void everySettingsTabStaysTappableInBothDocks() {
        pin();
        try (ActivityScenario<io.github.abdurazaaqmohammed.feature.files.MainSettingsActivity> scenario =
                     ActivityScenario.launch(io.github.abdurazaaqmohammed.feature.files.MainSettingsActivity.class)) {
            scenario.onActivity(activity -> {
                View root = activity.getWindow().getDecorView();
                size(root, 720, 1600);
                View bubble = root.findViewById(R.id.studio_assistant_button);
                assertNotNull("floating assistant", bubble);
                View nav = root.findViewById(R.id.settingsBottomNav);
                assertNotNull("settings tab bar", nav);
                assertTabBarClear(bubble, nav, "right dock");
                assertPageClear(bubble, root, "right dock");

                drag(bubble, -680f);
                size(root, 720, 1600);
                assertTrue("snapped to the left edge", bubble.getTranslationX() < 80);
                assertTabBarClear(bubble, nav, "left dock");
                assertPageClear(bubble, root, "left dock");
            });
        }
    }

    @Test
    public void rightAndLeftDockCoverNoCardOnAPhone() {
        check(720, 1600);
    }

    @Test
    @Config(qualifiers = "ar-rSA-w320dp-h640dp-night-xhdpi")
    public void rightAndLeftDockCoverNoCardOnANarrowPhone() {
        check(640, 1280);
    }
}
