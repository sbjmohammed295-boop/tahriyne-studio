package io.github.abdurazaaqmohammed.agent;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * The about-me section: the few lines the assistant always knows about him.
 *
 * <p>Editable from the chat menu and from the assistant settings, saved in the same preferences the
 * turn reads, so a change takes effect on the next message with no build. The starting content is
 * his own description of himself; he can rewrite any line of it.</p>
 */
public final class AssistantProfile {

    private AssistantProfile() {
    }

    public static void edit(Context context, Runnable afterSave) {
        if (context == null) return;
        EditText field = new EditText(context);
        field.setMinLines(8);
        field.setMaxLines(16);
        field.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        field.setTextSize(13f);
        field.setHint(R.string.agent_profile_hint);
        field.setText(AgentStore.profile(context));

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (14 * context.getResources().getDisplayMetrics().density);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.agent_profile_title)
                .setView(wrap)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    AgentStore.setProfile(context, field.getText().toString());
                    Toast.makeText(context, R.string.agent_profile_saved, Toast.LENGTH_SHORT).show();
                    if (afterSave != null) afterSave.run();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** The block the turn carries, or an empty string when there is nothing to say. */
    public static String promptBlock(Context context) {
        String text = AgentStore.profile(context);
        if (text == null || text.trim().isEmpty()) return "";
        return "\nAbout him. His own words, and the only facts about him you may state:\n" + text.trim() + "\n";
    }
}
