package io.github.abdurazaaqmohammed.agent;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/** Full-screen entrance; the panel and this screen use the same chat fragment. */
public class AiAgentActivity extends BaseActivity {
    public static final String EXTRA_DECOMPILE_PATH = "ai_decompile_path";
    public static final String EXTRA_ATTACH_PATH = "ai_attach_path";
    public static final String EXTRA_ATTACH_FILE = "ai_attach_file";
    public static final String EXTRA_HEAVY_JAVA = "ai_heavy_java";
    private AssistantChatFragment chat;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout host = new FrameLayout(this);
        host.setId(R.id.studio_assistant_full_host);
        setContentView(host);
        chat = (AssistantChatFragment) getSupportFragmentManager().findFragmentById(host.getId());
        if (chat == null) {
            try {
                chat = AssistantChatFragment.create(false);
                getSupportFragmentManager().beginTransaction().add(host.getId(), chat).commitNow();
                chat.acceptIntent(getIntent());
            } catch (Throwable error) {
                // Opening the assistant from an APK menu must never take the app down with it.
                chat = null;
                io.github.abdurazaaqmohammed.studio.ActionGuard.failed(this, getString(R.string.agent_assistant_on_apk), error);
            }
        }
        View content = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, insets) -> {
            var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            // System bars only. The fragment pads the composer by the keyboard height itself, so
            // one owner moves it: with both, the composer floats above a gap and the chat above it
            // collapses, which is what made typing look broken on the phone.
            applyChatInsets(view, bars.left, bars.top, bars.right, bars.bottom, 0);
            return insets;
        });
        ViewCompat.requestApplyInsets(content);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        try {
            chat.acceptIntent(intent);
        } catch (Throwable error) {
            io.github.abdurazaaqmohammed.studio.ActionGuard.failed(this, getString(R.string.agent_assistant_on_apk), error);
        }
    }

    static void applyChatInsets(View content, int left, int top, int right, int bottom, int keyboard) {
        content.setPadding(left, top, right, Math.max(bottom, keyboard));
    }
}
