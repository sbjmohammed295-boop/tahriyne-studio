package io.github.abdurazaaqmohammed.agent;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.abdurazaaqmohammed.MPManager.R;

/**
 * The image screen: every drawable and mipmap in the attached decoded project, one tap to replace
 * one, one tap to replace the icon in every density, and the app label next to it.
 *
 * <p>Three rules keep a rebuild working: the resource name and its density folder never change, the
 * new pixels are scaled and centre-cropped to the old pixel size, and the file keeps the format the
 * project already used there. Then the same verified rebuild path signs the APK.</p>
 */
public class ImageReskinActivity extends Activity {

    private static final int PICK = 4711;
    private final List<File> images = new ArrayList<>();
    private LinearLayout list;
    private TextView status;
    private File pendingTarget;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0E0E12"));
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(getString(R.string.reskin_title));
        title.setTextColor(Color.parseColor("#F2F2F7"));
        title.setTextSize(21f);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#B9B9C6"));
        status.setTextSize(12f);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button icon = button(getString(R.string.reskin_icon));
        icon.setOnClickListener(v -> pickImage(null));
        actions.addView(icon, new LinearLayout.LayoutParams(0, -2, 1f));
        Button label = button(getString(R.string.reskin_label));
        label.setOnClickListener(v -> renameLabel());
        actions.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(actions);

        Button rebuild = button(getString(R.string.reskin_rebuild));
        rebuild.setOnClickListener(v -> rebuild());
        root.addView(rebuild);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        loadImages();
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13f);
        return b;
    }

    /** Every drawable and mipmap file in the project, with the density folder it lives in. */
    private void loadImages() {
        images.clear();
        list.removeAllViews();
        String dir = AssistantProject.dir(this);
        if (dir == null || dir.isEmpty()) {
            status.setText(getString(R.string.reskin_no_project));
            return;
        }
        File root = new File(dir);
        collect(root, images, 0);
        status.setText(getString(R.string.reskin_found, images.size()));
        float density = getResources().getDisplayMetrics().density;
        for (File f : images) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, (int) (6 * density), 0, (int) (6 * density));

            ImageView preview = new ImageView(this);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), bounds);
            Bitmap thumb = BitmapFactory.decodeFile(f.getPath());
            if (thumb != null) preview.setImageBitmap(thumb);
            row.addView(preview, new LinearLayout.LayoutParams((int) (44 * density), (int) (44 * density)));

            TextView meta = new TextView(this);
            meta.setText(name(f) + "\n" + densityFolder(f) + " · " + bounds.outWidth + "×" + bounds.outHeight
                    + " · " + (f.length() / 1024) + " KB");
            meta.setTextColor(Color.parseColor("#F2F2F7"));
            meta.setTextSize(12f);
            meta.setPadding((int) (10 * density), 0, (int) (6 * density), 0);
            row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

            Button replace = button(getString(R.string.reskin_replace));
            replace.setOnClickListener(v -> pickImage(f));
            row.addView(replace);
            list.addView(row);
        }
    }

    private static void collect(File dir, List<File> out, int depth) {
        if (dir == null || depth > 12) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) {
                collect(k, out, depth + 1);
            } else if (isImage(k) && inImageFolder(k)) {
                out.add(k);
            }
        }
    }

    private static boolean isImage(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".jpg") || n.endsWith(".jpeg");
    }

    /** res/drawable, res/mipmap-hdpi and their packaged forms; never res/values. */
    private static boolean inImageFolder(File f) {
        File parent = f.getParentFile();
        if (parent == null) return false;
        String name = parent.getName().toLowerCase(Locale.ROOT);
        return name.startsWith("drawable") || name.startsWith("mipmap") || name.equals("res-files");
    }

    private static String name(File f) {
        return f.getName();
    }

    private static String densityFolder(File f) {
        File parent = f.getParentFile();
        return parent == null ? "" : parent.getName();
    }

    private void pickImage(File target) {
        pendingTarget = target;
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, PICK);
        } catch (Throwable error) {
            status.setText(getString(R.string.reskin_no_gallery, String.valueOf(error.getMessage())));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (pendingTarget != null) {
            File target = pendingTarget;
            pendingTarget = null;
            replaceOne(uri, target);
        } else {
            replaceIcon(uri);
        }
    }

    /** One image, scaled and cropped to the size the resource already had. */
    private void replaceOne(Uri uri, File target) {
        try {
            Bitmap source = decode(uri);
            if (source == null) {
                status.setText(getString(R.string.reskin_bad_image));
                return;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(target.getPath(), bounds);
            Bitmap sized = fit(source, bounds.outWidth, bounds.outHeight);
            write(target, sized);
            status.setText(getString(R.string.reskin_replaced, target.getName(),
                    bounds.outWidth + "×" + bounds.outHeight));
            loadImages();
        } catch (Throwable error) {
            status.setText(getString(R.string.reskin_failed, String.valueOf(error.getMessage())));
        }
    }

    /** The same picture into every mipmap icon of the project, each at its own size. */
    private void replaceIcon(Uri uri) {
        try {
            Bitmap source = decode(uri);
            if (source == null) {
                status.setText(getString(R.string.reskin_bad_image));
                return;
            }
            int done = 0;
            for (File f : new ArrayList<>(images)) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (!n.startsWith("ic_launcher") && !n.startsWith("ic_launcher_round")) continue;
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getPath(), bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue;
                write(f, fit(source, bounds.outWidth, bounds.outHeight));
                done++;
            }
            status.setText(done == 0
                    ? getString(R.string.reskin_no_icon)
                    : getString(R.string.reskin_icon_done, done));
            loadImages();
        } catch (Throwable error) {
            status.setText(getString(R.string.reskin_failed, String.valueOf(error.getMessage())));
        }
    }

    /** The app label, written where the manifest reads it. */
    private void renameLabel() {
        String dir = AssistantProject.dir(this);
        if (dir == null || dir.isEmpty()) return;
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint(R.string.reskin_label_hint);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.reskin_label)
                .setView(field)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String label = field.getText().toString().trim();
                    if (label.isEmpty()) return;
                    try {
                        File strings = findStrings(new File(dir));
                        if (strings == null) {
                            status.setText(getString(R.string.reskin_no_strings));
                            return;
                        }
                        String text = new String(java.nio.file.Files.readAllBytes(strings.toPath()), "UTF-8");
                        String safe = label.replace("&", "&amp;").replace("<", "&lt;");
                        String updated = text.replaceAll("(<string\\s+name=\"app_name\"\\s*>)([^<]*)(</string>)",
                                "$1" + java.util.regex.Matcher.quoteReplacement(safe) + "$3");
                        java.nio.file.Files.write(strings.toPath(), updated.getBytes("UTF-8"));
                        status.setText(getString(R.string.reskin_label_done, label));
                    } catch (Throwable error) {
                        status.setText(getString(R.string.reskin_failed, String.valueOf(error.getMessage())));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static File findStrings(File dir) {
        File[] kids = dir.listFiles();
        if (kids == null) return null;
        for (File k : kids) {
            if (k.isDirectory()) {
                File found = findStrings(k);
                if (found != null) return found;
            } else if (k.getName().equals("strings.xml")) {
                return k;
            }
        }
        return null;
    }

    private void rebuild() {
        String dir = AssistantProject.dir(this);
        if (dir == null || dir.isEmpty()) {
            status.setText(getString(R.string.reskin_no_project));
            return;
        }
        File project = new File(dir);
        status.setText(getString(R.string.reskin_rebuilding));
        new Thread(() -> {
            try {
                File out = ProjectRebuild.outputFor(project);
                ProjectRebuild.build(this, project, out);
                final String signer = ProjectRebuild.signerNote(this);
                runOnUiThread(() -> status.setText(getString(R.string.decompile_signed_apk,
                        out.getPath(), out.length()) + "\n" + signer));
            } catch (Throwable error) {
                runOnUiThread(() -> status.setText(getString(R.string.reskin_failed,
                        String.valueOf(error.getMessage()))));
            }
        }).start();
    }

    private Bitmap decode(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            return BitmapFactory.decodeStream(in);
        }
    }

    /** Scale to cover, then centre-crop: the new picture fills the old box without distortion. */
    static Bitmap fit(Bitmap source, int width, int height) {
        if (width <= 0 || height <= 0) return source;
        float scale = Math.max((float) width / source.getWidth(), (float) height / source.getHeight());
        int w = Math.max(1, Math.round(source.getWidth() * scale));
        int h = Math.max(1, Math.round(source.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(source, w, h, true);
        int x = Math.max(0, (w - width) / 2);
        int y = Math.max(0, (h - height) / 2);
        Bitmap cropped = Bitmap.createBitmap(scaled, x, y, Math.min(width, w), Math.min(height, h));
        if (cropped != scaled) scaled.recycle();
        return cropped;
    }

    /** Same file, same folder, same format the resource already used. */
    private static void write(File target, Bitmap bitmap) throws Exception {
        String n = target.getName().toLowerCase(Locale.ROOT);
        Bitmap.CompressFormat format = n.endsWith(".webp")
                ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.PNG;
        try (FileOutputStream out = new FileOutputStream(target)) {
            bitmap.compress(format, 95, out);
        } finally {
            bitmap.recycle();
        }
    }
}
