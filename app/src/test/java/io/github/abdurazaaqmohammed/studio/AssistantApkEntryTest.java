package io.github.abdurazaaqmohammed.studio;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.agent.AiAgentActivity;

/**
 * The APK menu entry that killed Studio on the Nokia: "AI decompile" starts the
 * assistant and hands it a path before the chat container exists.
 *
 * <p>A fragment added with commitNow() during onCreate only reaches CREATED, not
 * VIEW_CREATED, so its onCreateView has not run yet when acceptIntent() is called
 * from the same onCreate. The bubble used to be added straight away and hit a null
 * LinearLayout. This test drives that exact entry and asserts the screen comes up
 * with the conversation container in place.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class AssistantApkEntryTest {

    private File tinyApk(Context context) throws Exception {
        File apk = new File(context.getCacheDir(), "thunder-vpn.apk");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write(new byte[]{0x03, 0x00, 0x08, 0x00});
            zip.closeEntry();
        }
        return apk;
    }

    @Test
    public void aiDecompileFromTheApkMenuBuildsTheChatBeforeTheBubble() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File apk = tinyApk(context);

        Intent intent = new Intent(context, AiAgentActivity.class)
                .putExtra(AiAgentActivity.EXTRA_DECOMPILE_PATH, apk.getAbsolutePath());

        ActivityController<AiAgentActivity> controller =
                Robolectric.buildActivity(AiAgentActivity.class, intent).setup();

        AiAgentActivity activity = controller.get();
        View host = activity.findViewById(R.id.studio_assistant_full_host);
        assertNotNull("the assistant host exists", host);
        assertTrue("the chat screen was built", ((ViewGroup) host).getChildCount() > 0);

        // The bubble must land in the conversation container, not on a null one.
        Object fragment = activity.getSupportFragmentManager()
                .findFragmentById(R.id.studio_assistant_full_host);
        assertNotNull("the chat fragment is attached", fragment);
        java.lang.reflect.Field chatField =
                io.github.abdurazaaqmohammed.agent.AssistantChatFragment.class.getDeclaredField("chat");
        chatField.setAccessible(true);
        Object chat = chatField.get(fragment);
        assertNotNull("the conversation container exists", chat);
        assertTrue("the decompile bubble is in the container",
                ((ViewGroup) chat).getChildCount() >= 1);

        controller.pause().stop().destroy();
    }
}
