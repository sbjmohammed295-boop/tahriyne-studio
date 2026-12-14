package io.github.abdurazaaqmohammed.studio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.agent.AiAgentActivity;
import io.github.abdurazaaqmohammed.agent.AssistantContext;
import io.github.abdurazaaqmohammed.agent.FloatingAssistant;
import io.github.abdurazaaqmohammed.ui.editor.UnifiedEditorFragment;
import io.github.abdurazaaqmohammed.ui.common.theme.ThemeRegistry;
import io.github.abdurazaaqmohammed.ui.common.theme.BuiltInThemes;
import modder.hub.dexeditor.activity.DexEditorActivity;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.Shadows;
import java.io.File;
import java.io.FileOutputStream;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class FloatingAssistantRenderTest {
    private static final String SMALI = """
            .class public Lstudio/sample/Counter;
            .super Ljava/lang/Object;
            
            .method public static increment(I)I
                .locals 1
                add-int/lit8 v0, p0, 0x1
                return v0
            .end method
            """;

    private static void pin() {
        var context = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(context, BuiltInThemes.DARK_ID);
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove("floating_assistant_on").remove("studio_assistant_right").remove("studio_assistant_fraction")
                .remove("agent_api_key").remove("agent_base_url").commit();
    }

    @Test public void homeHasExactlyOneButtonAndOpensPlain() throws Exception {
        pin();
        try (var scenario = ActivityScenario.launch(StudioHomeActivity.class)) {
            scenario.onActivity(a -> {
                draw(a, "assistant-home-ar");
                View button = a.findViewById(R.id.studio_assistant_button);
                assertNotNull(button);
                assertEquals(View.VISIBLE, button.getVisibility());
                var bounds = new android.graphics.Rect();
                assertTrue(button.getGlobalVisibleRect(bounds));
                assertTrue(bounds.left >= 0 && bounds.right <= 720 && bounds.bottom <= 1472);
                // Drag from the default right dock to the left, then reattach.
                float x = button.getX(), y = button.getY();
                long time = android.os.SystemClock.uptimeMillis();
                for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN,
                        android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP}) {
                    var event = android.view.MotionEvent.obtain(time, time, action,
                            action == android.view.MotionEvent.ACTION_DOWN ? x : x - 560, y + 36, 0);
                    button.dispatchTouchEvent(event);
                    event.recycle();
                }
                assertTrue("did not snap left", button.getTranslationX() < 80);
                FloatingAssistant.setOn(a, false);
                assertNull(a.findViewById(R.id.studio_assistant_button));
                FloatingAssistant.setOn(a, true);
                size(a);
                assertTrue(a.findViewById(R.id.studio_assistant_button).getTranslationX() < 80);
                assertTrue(a.findViewById(R.id.studio_assistant_button).performClick());
                assertNull(((org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(a)).getNextStartedActivity());
                assertNotNull(a.findViewById(R.id.studio_assistant_sheet));
                assertFalse(a.findViewById(R.id.studio_assistant_context_card).isShown());
            });
        }
    }

    @Test public void editorSelectionOpensConfiguredPanelAndRetainsDraft() throws Exception {
        pin();
        var app = ApplicationProvider.getApplicationContext();
        File dex = File.createTempFile("studio-counter-", ".dex", app.getCacheDir());
        try (var in = getClass().getResourceAsStream("/studio/counter.dex"); var out = new FileOutputStream(dex)) {
            assertNotNull(in);
            in.transferTo(out);
        }
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(app).edit()
                .putString("agent_base_url", "https://generativelanguage.googleapis.com/v1beta/openai")
                .putString("agent_api_key", "local-render-fixture-not-a-key").commit();
        Intent launch = new Intent(app, DexEditorActivity.class);
        launch.putStringArrayListExtra("SelectedDexFiles", new java.util.ArrayList<>(java.util.List.of(dex.getPath())));
        try (var scenario = ActivityScenario.<DexEditorActivity>launch(launch)) {
            scenario.onActivity(a -> { size(a); a.addTab("studio/sample/Counter", "Counter", SMALI, 0); });
            ((org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(Looper.getMainLooper())).idle();
            scenario.onActivity(a -> {
                size(a);
                a.getSupportFragmentManager().executePendingTransactions();
                var tab = a.tabs.get(a.tabs.size() - 1);
                var fragment = (UnifiedEditorFragment) a.getSupportFragmentManager().findFragmentByTag("f" + tab.id);
                assertNotNull(fragment);
                var editor = fragment.getEditor();
                assertNotNull(editor);
                editor.setText(SMALI);
                editor.setSelectionRegion(5, 4, 7, 0);
                AssistantContext snapshot = a.assistantContext();
                assertEquals("increment(I)I", snapshot.method());
                assertEquals(6, snapshot.first());
                assertEquals(7, snapshot.last());
                assertTrue(snapshot.excerpt().contains("return v0"));
                var loop = (org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(Looper.getMainLooper());
                loop.idleFor(java.time.Duration.ofSeconds(1));
                draw(a, "assistant-smali-ar");
                View button = a.findViewById(R.id.studio_assistant_button);
                assertNotNull(button);
                float x = button.getTranslationX(), y = button.getTranslationY();
                FloatingAssistant.onEditorScroll(a);
                assertEquals(x, button.getTranslationX(), .01);
                assertEquals(y, button.getTranslationY(), .01);
                assertTrue(button.performClick());
                settleStore();
                loop.idleFor(java.time.Duration.ofSeconds(1));
                addLocalConversation(a);
                draw(a, "assistant-panel-open-ar");
                View sheet = a.findViewById(R.id.studio_assistant_sheet);
                View handle = a.findViewById(R.id.studio_assistant_sheet_handle);
                View close = a.findViewById(R.id.studio_assistant_sheet_close);
                assertTrue(editor.isShown());
                var delivered = new java.util.concurrent.atomic.AtomicBoolean();
                editor.setOnTouchListener((v, event) -> { delivered.set(true); return false; });
                View decor = a.getWindow().getDecorView();
                int[] editorLocation = new int[2];
                editor.getLocationInWindow(editorLocation);
                long now = android.os.SystemClock.uptimeMillis();
                for (int action : new int[] { android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_CANCEL }) {
                    var event = android.view.MotionEvent.obtain(now, now, action, editorLocation[0] + 300, editorLocation[1] + 70, 0);
                    decor.dispatchTouchEvent(event);
                    event.recycle();
                }
                editor.setOnTouchListener(null);
                assertTrue("panel intercepted editor touch above its bounds", delivered.get());
                assertEquals(View.INVISIBLE, button.getVisibility());
                assertNotNull(a.findViewById(R.id.studio_assistant_gear));
                assertFalse(hasText(a.getWindow().getDecorView(), a.getString(R.string.studio_assistant_setup)));
                assertFalse(hasText(a.getWindow().getDecorView(), a.getString(R.string.agent_model_tap)));
                assertTrue(hasText(a.getWindow().getDecorView(), "تأخذ الدالة عدداً"));
                assertTrue(hasText(a.getWindow().getDecorView(), "6–7"));
                assertNull(((org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(a)).getNextStartedActivity());
                View context = a.findViewById(R.id.studio_assistant_context_card);
                assertTrue(context.performClick());
                var details = a.findViewById(R.id.studio_assistant_context_details);
                assertTrue(details.isShown());
                assertTrue(((TextView) details).getText().toString().contains("increment(I)I"));
                assertTrue(details.performClick());
                var dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                dialog.dismiss();
                assertTrue(context.isShown());
                var draft = (android.widget.EditText) a.findViewById(R.id.studio_assistant_input);
                draft.setText("اشرح السطرين المحددين");
                assertTrue(handle.performClick());
                draw(a, "assistant-panel-peek-ar");
                assertFalse(draft.isShown());
                assertTrue(close.performClick());
                assertFalse(sheet.isShown());
                assertTrue(button.performClick());
                settleStore();
                loop.idleFor(java.time.Duration.ofSeconds(1));
                assertEquals("اشرح السطرين المحددين", draft.getText().toString());
                assertTrue(context.isShown());
                draft.requestFocus();
                View actions = a.findViewById(R.id.studio_assistant_actions);
                assertNotNull(actions);
                simulateIme(a, 580);
                assertNull("attachment row still attached", actions.getParent());
                assertNull(a.findViewById(R.id.studio_assistant_actions));
                assertFalse(details.isShown());
                draw(a, "assistant-panel-ime-ar", 1020);
                assertNull("attachment row reappeared after keyboard frame layout", actions.getParent());
                for (int id : new int[] { R.id.studio_assistant_input, R.id.studio_assistant_send }) {
                    var rectangle = new android.graphics.Rect();
                    assertTrue(a.findViewById(id).getGlobalVisibleRect(rectangle));
                    assertTrue("composer under IME: " + rectangle, rectangle.bottom <= 1020);
                }
                var visibleContext = new android.graphics.Rect();
                assertTrue(context.getGlobalVisibleRect(visibleContext));
                assertTrue(visibleContext.bottom <= 1020);
                assertTrue(sheet.getTop() >= 220);
                assertTrue(context.performClick());
                assertTrue(details.isShown());
                assertTrue(a.findViewById(R.id.studio_assistant_remove_button).performClick());
                assertFalse(context.isShown());
                simulateIme(a, 0);
                size(a);
                assertSame(actions, a.findViewById(R.id.studio_assistant_actions));
            });
        }
        dex.delete();
    }

    @Test public void fullScreenEntryStillUsesTheSameChatFragment() {
        pin();
        try (var scenario = ActivityScenario.launch(AiAgentActivity.class)) {
            scenario.onActivity(a -> {
                size(a);
                assertNotNull(a.getSupportFragmentManager().findFragmentById(R.id.studio_assistant_full_host));
                assertNotNull(a.findViewById(R.id.studio_assistant_input));
                assertNull(a.findViewById(R.id.studio_assistant_button));
            });
        }
    }

    @Test public void threadRestoresOnFreshEditorLaunchAndSeparatesEqualClassNames() throws Exception {
        pin();
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(ApplicationProvider.getApplicationContext()).edit()
                .putString("agent_base_url", "https://generativelanguage.googleapis.com/v1beta/openai")
                .putString("agent_api_key", "local-render-fixture-not-a-key").commit();
        File first = fixtureDex();
        File second = fixtureDex();
        try {
            visitFile(first, a -> {
                addLocalConversation(a);
                var draft = (TextView) a.findViewById(R.id.studio_assistant_input);
                draft.setText("اشرح لماذا تعيد الدالة الناتج هنا");
                assertTrue(a.findViewById(R.id.studio_assistant_context_card).isShown());
                a.findViewById(R.id.studio_assistant_sheet_close).performClick();
                settleStore();
            });
            visitFile(second, a -> {
                assertFalse(hasText(a.getWindow().getDecorView(), "تأخذ الدالة عدداً"));
                assertEquals("", ((TextView) a.findViewById(R.id.studio_assistant_input)).getText().toString());
            });
            visitFile(first, a -> {
                assertTrue(hasText(a.getWindow().getDecorView(), "تأخذ الدالة عدداً"));
                assertEquals("اشرح لماذا تعيد الدالة الناتج هنا", ((TextView) a.findViewById(R.id.studio_assistant_input)).getText().toString());
                assertTrue(((TextView) a.findViewById(R.id.studio_assistant_context_card)).getText().toString().contains("6–7"));
                assertTrue(a.findViewById(R.id.studio_assistant_context_card).performClick());
                assertTrue(((TextView) a.findViewById(R.id.studio_assistant_context_details)).getText().toString().contains("increment(I)I"));
                View jump = a.findViewById(R.id.studio_assistant_jump);
                assertEquals(a.getString(R.string.studio_assistant_jump, "6"), ((TextView) jump).getText().toString());
                draw(a, "assistant-thread-restored-jump-ar");
                assertTrue(jump.performClick());
                assertFalse(a.findViewById(R.id.studio_assistant_input).isShown());
                assertEquals(5, a.getCurrentFragment().getEditor().getCursor().getLeftLine());
                assertEquals(0, a.getCurrentFragment().getEditor().getCursor().getLeftColumn());
            });
        } finally { first.delete(); second.delete(); }
    }

    private File fixtureDex() throws Exception {
        var app = ApplicationProvider.getApplicationContext();
        File dex = File.createTempFile("studio-counter-", ".dex", app.getCacheDir());
        try (var in = getClass().getResourceAsStream("/studio/counter.dex"); var out = new FileOutputStream(dex)) {
            assertNotNull(in);
            in.transferTo(out);
        }
        return dex;
    }

    private void visitFile(File dex, java.util.function.Consumer<DexEditorActivity> assertion) {
        var app = ApplicationProvider.getApplicationContext();
        Intent launch = new Intent(app, DexEditorActivity.class);
        launch.putStringArrayListExtra("SelectedDexFiles", new java.util.ArrayList<>(java.util.List.of(dex.getPath())));
        try (var scenario = ActivityScenario.<DexEditorActivity>launch(launch)) {
            scenario.onActivity(a -> { size(a); a.addTab("studio/sample/Counter", "Counter", SMALI, 0); });
            ((org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(Looper.getMainLooper())).idle();
            scenario.onActivity(a -> {
                size(a);
                a.getSupportFragmentManager().executePendingTransactions();
                var tab = a.tabs.get(a.tabs.size() - 1);
                var fragment = (UnifiedEditorFragment) a.getSupportFragmentManager().findFragmentByTag("f" + tab.id);
                assertNotNull(fragment);
                fragment.getEditor().setText(SMALI);
                fragment.getEditor().setSelectionRegion(5, 4, 7, 0);
                assertTrue(a.findViewById(R.id.studio_assistant_button).performClick());
                settleStore();
                ((org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(Looper.getMainLooper())).idleFor(java.time.Duration.ofMillis(500));
                size(a);
                assertion.accept(a);
            });
        }
    }

    @Test public void decodedManifestUsesEditorThemeAndReattachesContextAfterEarlierTurn() throws Exception {
        pin();
        var app = ApplicationProvider.getApplicationContext();
        ThemeRegistry.setCurrentId(app, BuiltInThemes.LIGHT_ID);
        File archive = File.createTempFile("studio-manifest-", ".apk", app.getCacheDir());
        File staged = File.createTempFile("AndroidManifest", ".xml", app.getCacheDir());
        String xml = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="studio.sample.counter">
                    <application android:label="Counter" />
                </manifest>
                """;
        java.nio.file.Files.writeString(staged.toPath(), xml);
        var launch = new Intent(app, io.github.abdurazaaqmohammed.ui.editor.TextEditorActivity.class)
                .putExtra("path", staged.getPath()).putExtra("zf", archive.getPath())
                .putExtra("zipEntryPath", "AndroidManifest.xml").putExtra("axml", true)
                .putExtra(Intent.EXTRA_TEXT, xml);
        try (var scenario = ActivityScenario.<io.github.abdurazaaqmohammed.ui.editor.TextEditorActivity>launch(launch)) {
            var loop = (org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(Looper.getMainLooper());
            for (int i = 0; i < 12; i++) {
                loop.idleFor(java.time.Duration.ofMillis(300));
                var ready = new java.util.concurrent.atomic.AtomicBoolean();
                scenario.onActivity(a -> {
                    size(a);
                    var snapshot = a.assistantContext();
                    ready.set(snapshot != null && snapshot.excerpt() != null && snapshot.excerpt().contains("xml version"));
                });
                if (ready.get()) break;
                Thread.sleep(60);
            }
            scenario.onActivity(a -> {
                var snapshot = a.assistantContext();
                assertNotNull(snapshot);
                assertEquals("AndroidManifest.xml", snapshot.file());
                assertTrue(snapshot.sourceIdentity().endsWith("!/AndroidManifest.xml"));
                var editor = a.assistantOpenEditor(snapshot.sourceIdentity());
                assertNotNull(editor);
                assertEquals("<?xml version=\"1.0\" encoding=\"utf-8\"?>", editor.getText().getLineString(0));
                var scheme = editor.getColorScheme();
                scheme.setColor(io.github.rosemoe.sora.widget.schemes.EditorColorScheme.WHOLE_BACKGROUND, android.graphics.Color.BLACK);
                editor.setSelection(2, 0);
                assertEquals(3, a.assistantContext().line());
                assertTrue(a.findViewById(R.id.studio_assistant_button).performClick());
                settleStore();
                loop.idleFor(java.time.Duration.ofMillis(500));
                size(a);
                assertTrue(hasText(a.getWindow().getDecorView(), "AndroidManifest.xml"));
                var field = (TextView) a.findViewById(R.id.studio_assistant_input);
                assertTrue(androidx.core.graphics.ColorUtils.calculateLuminance(field.getCurrentTextColor()) > .5);
                var sheet = a.findViewById(R.id.studio_assistant_sheet);
                int surface = com.google.android.material.color.MaterialColors.getColor(sheet,
                        com.google.android.material.R.attr.colorSurface, android.graphics.Color.WHITE);
                assertTrue(androidx.core.graphics.ColorUtils.calculateLuminance(surface) < .25);
                var context = (TextView) a.findViewById(R.id.studio_assistant_context_card);
                assertTrue(context.getText().toString().contains("· 3"));
                assertTrue(context.performClick());
                assertTrue(a.findViewById(R.id.studio_assistant_remove_button).performClick());
                a.findViewById(R.id.studio_assistant_sheet_close).performClick();
                settleStore();
                assertTrue(a.findViewById(R.id.studio_assistant_button).performClick());
                assertTrue(context.isShown());
                loop.idleFor(java.time.Duration.ofMillis(500));
                draw(a, "assistant-manifest-mixed-theme-ar");
                assertTrue(sheet.getTranslationY() < 1f);
                try {
                    var host = a.getSupportFragmentManager().findFragmentByTag("studio-chat-panel");
                    var kind = Class.forName("io.github.abdurazaaqmohammed.agent.AssistantMaintenance");
                    var parse = kind.getDeclaredMethod("parse", String.class);
                    parse.setAccessible(true);
                    Object proposal = parse.invoke(null, "{\"studio_maintenance\":\"APP_LABEL\",\"value\":\"Counter & tools\"}");
                    assertNotNull(proposal);
                    var offer = host.getClass().getDeclaredMethod("offerMaintenanceSearch", String.class, proposal.getClass());
                    offer.setAccessible(true);
                    offer.invoke(host, snapshot.sourceIdentity(), proposal);
                    var search = a.findViewById(R.id.studio_assistant_search_review);
                    assertNotNull(search);
                    assertEquals(xml, editor.getText().toString());
                    assertTrue(search.performClick());
                    var results = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                    assertNotNull(results);
                    results.getListView().performItemClick(results.getListView().getAdapter().getView(0, null, results.getListView()), 0, 0);
                    var diff = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                    assertNotSame(results, diff);
                    assertEquals(xml, editor.getText().toString());
                    View panel = diff.getWindow().getDecorView();
                    assertTrue(hasText(panel, "Counter &amp; tools"));
                    assertTrue(hasText(panel, a.getString(R.string.studio_assistant_verify_note)));
                    drawDialog(a, panel, "assistant-manifest-review-ar");
                    assertTrue(panel.findViewById(R.id.studio_assistant_apply_review).performClick());
                    loop.idle();
                    assertEquals(xml.replace("Counter", "Counter &amp; tools"), editor.getText().toString());
                    assertTrue(editor.canUndo());
                    editor.undo();
                    assertEquals(xml, editor.getText().toString());
                    assertTrue(a.findViewById(R.id.studio_assistant_sheet_handle).performClick());
                    assertTrue(search.performClick());
                    var again = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                    again.getListView().performItemClick(again.getListView().getAdapter().getView(0, null, again.getListView()), 0, 0);
                    var discarded = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                    assertTrue(discarded.findViewById(R.id.studio_assistant_discard_review).performClick());
                    assertEquals(xml, editor.getText().toString());
                    assertTrue(search.performClick());
                    var stale = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                    stale.getListView().performItemClick(stale.getListView().getAdapter().getView(0, null, stale.getListView()), 0, 0);
                    var staleDiff = (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                    editor.getText().insert(2, 0, " ");
                    assertTrue(staleDiff.findViewById(R.id.studio_assistant_apply_review).performClick());
                    assertEquals(xml.replace("    <application", "     <application"), editor.getText().toString());
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
        } finally { archive.delete(); staged.delete(); }
    }

    private static boolean hasText(View v, String text) {
        if (v instanceof TextView t && t.getVisibility() == View.VISIBLE && t.getText().toString().contains(text)) return true;
        if (v instanceof android.view.ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) if (hasText(g.getChildAt(i), text)) return true;
        return false;
    }

    private static void settleStore() {
        try {
            var fragment = Class.forName("io.github.abdurazaaqmohammed.agent.AssistantChatFragment");
            var f = fragment.getDeclaredField("THREAD_IO");
            f.setAccessible(true);
            ((java.util.concurrent.ExecutorService) f.get(null)).submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (ReflectiveOperationException | java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void addLocalConversation(DexEditorActivity a) {
        var chat = a.getSupportFragmentManager().findFragmentByTag("studio-chat-panel");
        assertNotNull(chat);
        try {
            var bubble = chat.getClass().getDeclaredMethod("recordTurn", String.class, String.class, String.class);
            bubble.setAccessible(true);
            bubble.invoke(chat, "user", "ماذا تفعل هذه الدالة؟", null);
            bubble.invoke(chat, "assistant", "تأخذ الدالة عدداً، وتضيف إليه 1، ثم ترجع الناتج.", null);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void simulateIme(Activity a, int bottom) {
        var content = a.findViewById(android.R.id.content);
        try {
            var sheet = Class.forName("io.github.abdurazaaqmohammed.agent.AssistantSheet");
            var method = sheet.getDeclaredMethod("simulateKeyboardInsetForTest", android.widget.FrameLayout.class, int.class);
            method.setAccessible(true);
            method.invoke(null, content, bottom);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static View size(Activity a) {
        View root = a.getWindow().getDecorView();
        int width = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY);
        for (int i = 0; i < 2; i++) { root.measure(width, height); root.layout(0, 0, 720, 1600); }
        return root;
    }

    private static void drawDialog(Activity a, View dialog, String name) {
        View root = size(a);
        Bitmap bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        root.draw(canvas);
        canvas.drawColor(0x80000000);
        dialog.measure(View.MeasureSpec.makeMeasureSpec(656, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.AT_MOST));
        dialog.layout(0, 0, 656, dialog.getMeasuredHeight());
        canvas.translate(32, (1600 - dialog.getHeight()) / 2f);
        dialog.draw(canvas);
        File file = new File("build/renders/" + name + ".png");
        file.getParentFile().mkdirs();
        try (var out = new FileOutputStream(file)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        catch (Exception e) { throw new AssertionError(e); }
    }

    private static void draw(Activity a, String name) { draw(a, name, 1600); }

    private static void draw(Activity a, String name, int bottom) {
        View root = size(a);
        Bitmap map = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(map);
        canvas.save();
        canvas.clipRect(0, 0, 720, bottom);
        // Start a fresh display list on each snapshot. The same Android View hierarchy is
        // used for test interactions, but this software Canvas must not replay old lists.
        forceRedraw(root);
        root.draw(canvas);
        canvas.restore();
        if (bottom < 1600) {
            var paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(0xFF16181F);
            canvas.drawRect(0, bottom, 720, 1600, paint);
            paint.setColor(0xFFB6BBC7);
            paint.setTextSize(24);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            canvas.drawText("Simulated keyboard area", 360, (bottom + 1600) / 2f, paint);
        }
        File f = new File("build/renders/" + name + ".png");
        f.getParentFile().mkdirs();
        try (var out = new FileOutputStream(f)) { assertTrue(map.compress(Bitmap.CompressFormat.PNG, 100, out)); }
        catch (Exception e) { throw new AssertionError(e); }
    }
    private static void forceRedraw(View view) {
        view.invalidate();
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) forceRedraw(group.getChildAt(i));
        }
    }

}
