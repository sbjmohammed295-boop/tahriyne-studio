package io.github.abdurazaaqmohammed.feature.video;

import android.content.Intent;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * The video editor: pick clips, pick a template, get one MP4.
 *
 * The screen says what it will write before it writes it, and it refuses rather than producing
 * something broken. Nothing here claims a title burned into the picture: the export trims and joins,
 * and the title names the file.
 */
public class StudioEditorActivity extends BaseActivity {

    private static final int PICK_CLIPS = 501;
    private static final int CREATE_OUTPUT = 502;
    private static final int MAX_CLIPS = 12;

    private final List<EditPlan.Clip> clips = new ArrayList<>();
    private LinearLayout clipList;
    private EditText titleField;
    private TextView planView;
    private TextView statusView;
    private MaterialButton exportButton;
    private String skillId = SkillCatalog.PROMO;

    private File pendingTemp;
    private String pendingName;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_studio_editor);
        MaterialToolbar toolbar = findViewById(R.id.videoToolbar);
        toolbar.setTitle(R.string.studio_editor_title);
        toolbar.setNavigationOnClickListener(v -> finish());

        clipList = findViewById(R.id.videoClips);
        titleField = findViewById(R.id.videoTitle);
        planView = findViewById(R.id.videoPlan);
        statusView = findViewById(R.id.videoStatus);
        exportButton = findViewById(R.id.videoExport);

        findViewById(R.id.videoPick).setOnClickListener(v -> pickClips());
        exportButton.setOnClickListener(v -> export());
        findViewById(R.id.videoTemplatePromo).setOnClickListener(v -> chooseSkill(SkillCatalog.PROMO));
        findViewById(R.id.videoTemplateFast).setOnClickListener(v -> chooseSkill(SkillCatalog.FAST));
        findViewById(R.id.videoTemplateMemory).setOnClickListener(v -> chooseSkill(SkillCatalog.MEMORIES));
        titleField.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                refreshPlan();
            }
        });
        refresh();
    }

    private void pickClips() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, PICK_CLIPS);
        } catch (RuntimeException e) {
            say(getString(R.string.studio_editor_no_picker));
        }
    }

    private void chooseSkill(String id) {
        skillId = id;
        refreshPlan();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_CLIPS) {
            if (result != RESULT_OK || data == null) return;
            int before = clips.size();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount() && clips.size() < MAX_CLIPS; i++) {
                    addClip(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                addClip(data.getData());
            }
            refresh();
            if (clips.size() == before) say(getString(R.string.studio_editor_nothing_added));
            return;
        }
        if (request == CREATE_OUTPUT) {
            if (result != RESULT_OK || data == null || data.getData() == null || pendingTemp == null) {
                dropTemp();
                say(getString(R.string.studio_editor_cancelled));
                return;
            }
            copyOut(data.getData());
        }
    }

    /** Read one picked video's real numbers. A file that cannot be measured is not added. */
    private void addClip(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) {
            // Not every provider offers a persistable grant; reading below is what matters.
        }
        String name = displayName(uri);
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) {
                say(getString(R.string.studio_editor_unreadable, name));
                return;
            }
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(pfd.getFileDescriptor());
                long durationMs = parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                int width = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                int height = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                int rotation = (int) parseLong(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                EditPlan.Clip clip = new EditPlan.Clip(uri.toString(), name, durationMs * 1000L, width, height, rotation);
                if (!clip.usable()) {
                    say(getString(R.string.studio_editor_too_short, name));
                    return;
                }
                clips.add(clip);
            } finally {
                retriever.release();
            }
        } catch (Exception e) {
            say(getString(R.string.studio_editor_unreadable, name));
        }
    }

    private static long parseLong(String value) {
        if (value == null) return 0;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) {
            // Fall through to the path's last segment.
        }
        String last = uri.getLastPathSegment();
        return last == null ? "video" : last;
    }

    private void refresh() {
        clipList.removeAllViews();
        for (int i = 0; i < clips.size(); i++) {
            EditPlan.Clip clip = clips.get(i);
            TextView row = new TextView(this);
            row.setText(getString(R.string.studio_editor_clip_row, i + 1, clip.name,
                    Timeline.formatUs(clip.durationUs)));
            row.setTextSize(13f);
            row.setPadding(0, 6, 0, 6);
            clipList.addView(row);
        }
        refreshPlan();
        if (clips.isEmpty()) say(getString(R.string.studio_editor_pick_first));
    }

    private void refreshPlan() {
        EditPlan plan = new EditPlan(clips, titleField.getText().toString(), skillId);
        EditSkill skill = SkillCatalog.byId(skillId);
        Timeline.Result result = Timeline.build(plan, skill);
        if (!result.ok()) {
            planView.setText(getString(R.string.studio_editor_plan_empty));
            exportButton.setEnabled(false);
            return;
        }
        planView.setText(getString(R.string.studio_editor_plan,
                result.segments.size(), Timeline.formatUs(result.totalDurationUs())));
        exportButton.setEnabled(true);
    }

    /**
     * Render first, ask where to save after. The order matters: a file that cannot be produced never
     * leaves an empty document behind, and the save dialog only appears once there is something real
     * to save.
     */
    private void export() {
        final EditPlan plan = new EditPlan(clips, titleField.getText().toString(), skillId);
        final Timeline.Result result = Timeline.build(plan, SkillCatalog.byId(skillId));
        if (!result.ok()) {
            say(getString(R.string.studio_editor_pick_first));
            return;
        }
        final String name = outputName(titleField.getText().toString(), skillId);
        exportButton.setEnabled(false);
        findViewById(R.id.videoPick).setEnabled(false);
        say(getString(R.string.studio_editor_working));
        new Thread(() -> {
            File temp = new File(getCacheDir(), "studio-edit-" + System.currentTimeMillis() + ".mp4");
            String problem = null;
            long measuredUs = 0;
            try {
                VideoRenderer.Output output = VideoRenderer.render(this, plan, result, temp,
                        stage -> runOnUiThread(() -> say(stage)));
                measuredUs = output.durationUs;
            } catch (VideoRenderer.Refused refused) {
                problem = refused.getMessage();
            } catch (Exception failure) {
                problem = getString(R.string.studio_editor_failed, String.valueOf(failure.getMessage()));
            }
            final String message = problem;
            final long duration = measuredUs;
            runOnUiThread(() -> {
                exportButton.setEnabled(true);
                findViewById(R.id.videoPick).setEnabled(true);
                if (message != null) {
                    if (!temp.delete()) temp.deleteOnExit();
                    say(message);
                    return;
                }
                pendingTemp = temp;
                pendingName = name;
                say(getString(R.string.studio_editor_ready, Timeline.formatUs(duration)));
                askWhereToSave();
            });
        }).start();
    }

    private void askWhereToSave() {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType("video/mp4");
        create.putExtra(Intent.EXTRA_TITLE, pendingName);
        try {
            startActivityForResult(create, CREATE_OUTPUT);
        } catch (RuntimeException e) {
            dropTemp();
            say(getString(R.string.studio_editor_no_saver));
        }
    }

    private void copyOut(Uri destination) {
        File temp = pendingTemp;
        pendingTemp = null;
        if (temp == null) {
            say(getString(R.string.studio_editor_cancelled));
            return;
        }
        try (InputStream in = new FileInputStream(temp);
             OutputStream out = getContentResolver().openOutputStream(destination)) {
            if (out == null) {
                say(getString(R.string.studio_editor_write_failed));
                return;
            }
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            out.flush();
            say(getString(R.string.studio_editor_saved, pendingName, sizeLabel(temp.length())));
        } catch (Exception e) {
            say(getString(R.string.studio_editor_write_failed));
        } finally {
            if (!temp.delete()) temp.deleteOnExit();
        }
    }

    private static String outputName(String title, String skillId) {
        String base = title == null ? "" : title.trim();
        if (base.isEmpty()) base = "tahriyne-" + skillId;
        StringBuilder safe = new StringBuilder();
        for (char c : base.toCharArray()) {
            safe.append(Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_' ? c : ' ');
        }
        String name = safe.toString().trim().replaceAll("\\s+", "-");
        if (name.isEmpty()) name = "tahriyne-" + skillId;
        return name + ".mp4";
    }

    private static String sizeLabel(long bytes) {
        if (bytes >= 1024L * 1024L) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        return Math.max(1, bytes / 1024) + " KB";
    }

    private void dropTemp() {
        if (pendingTemp != null) {
            if (!pendingTemp.delete()) pendingTemp.deleteOnExit();
            pendingTemp = null;
        }
    }

    private void say(String message) {
        if (statusView != null) statusView.setText(message);
    }
}
