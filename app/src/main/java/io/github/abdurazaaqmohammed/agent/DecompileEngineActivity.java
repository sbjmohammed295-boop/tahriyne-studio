package io.github.abdurazaaqmohammed.agent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.ui.common.base.BaseActivity;

/**
 * المفكِّك: one place that turns an APK into a readable project.
 *
 * <p>Default path is resources plus smali, produced on the device by the APKEditor engine the app
 * already ships; it is the route that works on a phone without a desktop toolchain. Java is a
 * separate, per-class step through jadx, because a whole-project Java pass is slow on a phone.</p>
 */
public class DecompileEngineActivity extends BaseActivity implements AssistantContext.Source {

    private EditText pathField;
    private EditText classField;
    private TextView status;
    private TextView result;
    private MaterialButton runButton;
    private MaterialButton javaButton;
    private MaterialButton openButton;
    private MaterialButton rebuildButton;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    /** The project this screen last produced, so the assistant knows what it is looking at. */
    private volatile String decodedProject;

    @Override
    public AssistantContext assistantContext() {
        String project = decodedProject;
        if (project == null) return null;
        // The project is not an open file: it is a folder the assistant may read, list and search.
        // Saying it is "the open file" made the assistant ask him to open one.
        return new AssistantContext(null, null, null, 0, 0, 0, getString(R.string.decompile_title),
                null, project);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        int p = dp(14);
        root.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText(R.string.decompile_title);
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.decompile_sub);
        sub.setTextSize(13f);
        sub.setAlpha(0.75f);
        sub.setPadding(0, dp(4), 0, dp(12));
        root.addView(sub);

        pathField = new EditText(this);
        pathField.setHint(R.string.decompile_hint);
        pathField.setSingleLine(true);
        pathField.setInputType(InputType.TYPE_CLASS_TEXT);
        pathField.setTextSize(13f);
        root.addView(pathField);

        LinearLayout pickRow = new LinearLayout(this);
        pickRow.setOrientation(LinearLayout.HORIZONTAL);
        pickRow.setPadding(0, dp(8), 0, dp(8));
        MaterialButton pick = new MaterialButton(this);
        pick.setText(R.string.decompile_pick);
        pick.setOnClickListener(v -> pickApk());
        pickRow.addView(pick);
        root.addView(pickRow);

        TextView defaultNote = new TextView(this);
        defaultNote.setText(R.string.decompile_default_note);
        defaultNote.setTextSize(12f);
        defaultNote.setAlpha(0.7f);
        defaultNote.setPadding(0, 0, 0, dp(10));
        root.addView(defaultNote);

        runButton = new MaterialButton(this);
        runButton.setText(R.string.decompile_run);
        runButton.setEnabled(false);
        runButton.setOnClickListener(v -> decompile());
        root.addView(runButton);

        TextView javaNote = new TextView(this);
        javaNote.setText(R.string.decompile_java_note);
        javaNote.setTextSize(12f);
        javaNote.setAlpha(0.7f);
        javaNote.setPadding(0, dp(14), 0, dp(4));
        root.addView(javaNote);

        classField = new EditText(this);
        classField.setHint(R.string.decompile_class_hint);
        classField.setSingleLine(true);
        classField.setInputType(InputType.TYPE_CLASS_TEXT);
        classField.setTextSize(13f);
        root.addView(classField);

        javaButton = new MaterialButton(this);
        javaButton.setText(R.string.decompile_java_run);
        javaButton.setEnabled(false);
        javaButton.setOnClickListener(v -> javaForClass());
        root.addView(javaButton);

        rebuildButton = new MaterialButton(this);
        rebuildButton.setText(R.string.decompile_rebuild);
        rebuildButton.setEnabled(false);
        rebuildButton.setOnClickListener(v -> rebuild());
        root.addView(rebuildButton);

        MaterialButton reskin = new MaterialButton(this);
        reskin.setText(R.string.reskin_open);
        reskin.setOnClickListener(v -> {
            if (decodedProject == null) {
                status.setText(R.string.decompile_need_project);
                return;
            }
            startActivity(new android.content.Intent(this, ImageReskinActivity.class));
        });
        root.addView(reskin);

        MaterialButton smaliMax = new MaterialButton(this);
        smaliMax.setText(R.string.smalimax_title);
        smaliMax.setOnClickListener(v -> {
            if (decodedProject == null) {
                status.setText(R.string.decompile_need_project);
                return;
            }
            startActivity(new android.content.Intent(this, SmaliMaxActivity.class));
        });
        root.addView(smaliMax);

        openButton = new MaterialButton(this);
        openButton.setText(R.string.decompile_open_project);
        openButton.setVisibility(View.GONE);
        openButton.setOnClickListener(v -> {
            String project = decodedProject;
            if (project == null) return;
            Intent i = new Intent(this, ProjectBrowserActivity.class);
            i.putExtra("dir", project);
            startActivity(i);
        });
        root.addView(openButton);

        status = new TextView(this);
        status.setTextSize(13f);
        status.setPadding(0, dp(14), 0, dp(6));
        status.setText(R.string.decompile_idle);
        root.addView(status);

        result = new TextView(this);
        result.setTextSize(11f);
        result.setTypeface(Typeface.MONOSPACE);
        result.setTextIsSelectable(true);
        root.addView(result);

        MaterialButton copy = new MaterialButton(this);
        copy.setText(R.string.decompile_copy);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("path", result.getText()));
                Toast.makeText(this, R.string.decompile_copied, Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(copy);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        pathField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable s) { refreshSelection(); }
        });
        refreshSelection();
    }

    /** The picked or typed APK is the one state the screen reads; the buttons and status follow it. */
    private void refreshSelection() {
        File selected = selectedApk();
        runButton.setEnabled(selected != null);
        javaButton.setEnabled(selected != null);
        if (selected == null) {
            status.setText(R.string.decompile_idle);
            return;
        }
        if (ApkBundle.isSplitBundle(selected)) {
            status.setText(ApkBundle.refusal(selected));
            runButton.setEnabled(false);
            javaButton.setEnabled(false);
            return;
        }
        status.setText(getString(R.string.decompile_ready, selected.getName()));
    }

    /** The selected APK, or null when the field is empty or does not point at a readable file. */
    private File selectedApk() {
        String path = pathField.getText().toString().trim();
        if (path.isEmpty()) return null;
        File file = new File(path);
        return file.isFile() ? file : null;
    }

    private void pickApk() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        startActivityForResult(i, 51);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 51 || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        // A picker usually hands back a content:// URI whose getPath() is not a file path at all
        // (for example /document/primary:Download/app.apk), so copy the stream to a real file.
        if ("content".equals(uri.getScheme())) {
            status.setText(R.string.decompile_copying);
            exec.execute(() -> {
                try {
                    File copy = copyToCache(uri);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        pathField.setText(copy.getAbsolutePath());
                        refreshSelection();
                    });
                } catch (Throwable t) {
                    AgentLog.logThrowable(this, "decompile_pick", t);
                    final String msg = t.getMessage() == null ? t.toString() : t.getMessage();
                    runOnUiThread(() -> status.setText(getString(R.string.decompile_failed, msg)));
                }
            });
            return;
        }
        String path = uri.getPath();
        if (path == null) {
            Toast.makeText(this, R.string.decompile_pick_failed, Toast.LENGTH_LONG).show();
            return;
        }
        pathField.setText(path);
        refreshSelection();
    }

    /** Copies a picked document into app storage so the engine has a real path to read. */
    private File copyToCache(Uri uri) throws Exception {
        String name = "picked.apk";
        ContentResolver resolver = getContentResolver();
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String found = cursor.getString(index);
                    if (found != null && !found.trim().isEmpty()) name = found.trim();
                }
            }
        } catch (Exception ignored) {
        }
        File dir = new File(getCacheDir(), "decompile-input");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("cannot create " + dir);
        File target = new File(dir, name);
        try (InputStream in = resolver.openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("cannot open the picked file");
            try (OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[16384];
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            }
        }
        if (target.length() == 0) throw new java.io.IOException("the picked file is empty");
        return target;
    }

    /** One button, one job: decode the APK into smali plus resources. */
    private void decompile() {
        final File in = inputFile();
        if (in == null) return;
        final File outDir = resolveOutDir(in);
        final boolean besideTheApk = outDir.getParentFile() != null
                && in.getParentFile() != null
                && outDir.getParentFile().equals(in.getParentFile());
        status.setText(R.string.decompile_running);
        runButton.setEnabled(false);
        result.setText("");
        exec.execute(() -> {
            final StringBuilder errors = new StringBuilder();
            try {
                int api = targetSdkOf(in);
                api = Math.max(io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.MIN_API,
                        Math.min(io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.MAX_API, api));
                io.github.abdurazaaqmohammed.feature.apk.FrameworkExtractor.ensureFrameworkExtracted(this, api);
                com.reandroid.apk.APKLogger logger = engineLogger(errors);
                // Phase 1: resources, with the dex files copied raw (cheap). Loading every dex for smali at
                // once needs more memory than a phone has: an 8-dex 44 MB APK died at 1.5 GB here.
                com.reandroid.apkeditor.decompile.DecompileOptions options =
                        new com.reandroid.apkeditor.decompile.DecompileOptions();
                options.inputFile = in;
                options.outputFile = outDir;
                options.frameworkVersion = api;
                options.type = com.reandroid.apkeditor.decompile.DecompileOptions.TYPE_XML;
                options.dexLib = com.reandroid.apkeditor.decompile.DecompileOptions.DEX_LIB_INTERNAL;
                options.dex = true;           // resources only; dex is copied raw in this pass
                options.noDexDebug = true;
                options.keepResPath = true;
                options.splitJson = true;
                options.validateResDir = true;
                options.force = true;
                com.reandroid.apkeditor.decompile.Decompiler decompiler =
                        options.newCommandExecutor(logger);
                decompiler.setEnableLog(true);
                decompiler.runCommand();
                final int resourceFiles = countFiles(outDir);

                // Phase 2: smali one dex at a time into the same project, so peak memory stays flat.
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) status.setText(R.string.decompile_smali_stage);
                });
                com.reandroid.apkeditor.decompile.DecompileOptions smaliOptions =
                        new com.reandroid.apkeditor.decompile.DecompileOptions();
                smaliOptions.dexLib = com.reandroid.apkeditor.decompile.DecompileOptions.DEX_LIB_INTERNAL;
                smaliOptions.dex = false;
                smaliOptions.noDexDebug = true;
                com.reandroid.apkeditor.smali.SmaliDecompiler smaliDecompiler =
                        new com.reandroid.apkeditor.smali.SmaliDecompiler(null, smaliOptions);
                smaliDecompiler.setApkLogger(logger);
                com.reandroid.apk.ApkModule module = com.reandroid.apk.ApkModule.loadApkFile(in);
                int dexCount = 0;
                int dexDone = 0;
                String smaliFailure = null;
                try {
                    java.util.List<com.reandroid.apk.DexFileInputSource> dexes = module.listDexFiles();
                    dexCount = dexes.size();
                    for (com.reandroid.apk.DexFileInputSource source : dexes) {
                        try {
                            smaliDecompiler.decodeDex(source, outDir);
                        } catch (Throwable perDex) {
                            // One dex failing must not throw away the resources and the dex files that
                            // already decoded: say exactly how far it got and keep the project.
                            AgentLog.logThrowable(this, "decompile_dex", perDex);
                            smaliFailure = perDex.getMessage() == null ? perDex.toString() : perDex.getMessage();
                            break;
                        }
                        dexDone++;
                        final int done = dexDone;
                        final int total = dexCount;
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                status.setText(getString(R.string.decompile_smali_progress, done, total));
                            }
                        });
                    }
                } finally {
                    try {
                        module.close();
                    } catch (Throwable ignored) {
                    }
                    File[] kids = outDir.listFiles();
                    if (kids != null) {
                        for (File kid : kids) {
                            if (kid.isFile() && kid.getName().endsWith(".dex")) {
                                //noinspection ResultOfMethodCallIgnored
                                kid.delete();
                            }
                        }
                    }
                }

                int files = countFiles(outDir);
                int smali = countFiles(new File(outDir, "smali"));
                writeNotice(outDir);
                if (smaliFailure != null || smali == 0) {
                    final int f = files;
                    final int done = dexDone;
                    final int total = dexCount;
                    final String why = smaliFailure != null ? smaliFailure : getString(R.string.decompile_no_smali);
                    final File partial = outDir;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        runButton.setEnabled(selectedApk() != null);
                        rebuildButton.setEnabled(false);   // a partial project must not be rebuilt
                        decodedProject = partial.getPath();
                        // A partial project is still a project: the assistant must be able to read it,
                        // and the kind says plainly how far the smali got.
                        AssistantProject.set(DecompileEngineActivity.this, partial, in.getPath(), f);
                        AssistantProject.setKind(DecompileEngineActivity.this,
                                "smali project, partial: smali stopped at dex " + done + " of " + total);
                        status.setText(getString(R.string.decompile_partial, f, done, total, why)
                                + "\n" + getString(R.string.decompile_assistant_knows));
                        result.setText(getString(R.string.decompile_out, partial.getPath()));
                        openButton.setVisibility(View.VISIBLE);
                    });
                    return;
                }
                final int f = files;
                final int sm = smali;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    runButton.setEnabled(true);
                    rebuildButton.setEnabled(true);
                    decodedProject = outDir.getPath();
                    // Hand the project to the assistant at the moment it exists, so his next message
                    // about it needs no path and no file open in the editor.
                    AssistantProject.set(DecompileEngineActivity.this, outDir, in.getPath(), f);
                    AssistantProject.setKind(DecompileEngineActivity.this, "smali project");
                    status.setText(getString(R.string.decompile_done, f, sm)
                            + "\n" + getString(R.string.decompile_assistant_knows)
                            + (besideTheApk ? "" : "\n" + getString(R.string.decompile_out_fallback)));
                    result.setText(getString(R.string.decompile_out, outDir.getPath()));
                    openButton.setVisibility(View.VISIBLE);
                });
            } catch (Throwable t) {
                fail("decompile", t, errors, besideTheApk);
            }
        });
    }

    /** The second button: rebuild the decoded project into a signed, installable APK. */
    private void rebuild() {
        final String project = decodedProject;
        if (project == null) {
            status.setText(R.string.decompile_need_project);
            return;
        }
        final File outDir = new File(project);
        String dirName = outDir.getName();
        final String base = baseName(dirName.endsWith("_decoded")
                ? dirName.substring(0, dirName.length() - "_decoded".length()) : dirName);
        status.setText(R.string.decompile_rebuilding);
        rebuildButton.setEnabled(false);
        exec.execute(() -> {
            final StringBuilder errors = new StringBuilder();
            try {
                com.reandroid.apk.APKLogger logger = engineLogger(errors);
                File rebuilt = new File(outDir.getParentFile(), base + "_rebuilt.apk");
                if (rebuilt.exists() && !rebuilt.delete()) throw new java.io.IOException("cannot replace " + rebuilt);
                com.reandroid.apkeditor.compile.BuildOptions build =
                        new com.reandroid.apkeditor.compile.BuildOptions();
                build.type = com.reandroid.apkeditor.compile.BuildOptions.TYPE_XML;
                build.extractNativeLibs = "manifest";
                build.dexLib = com.reandroid.apkeditor.compile.BuildOptions.DEX_LIB_INTERNAL;
                build.validateResDir = true;
                build.noCache = false;
                build.dexProfile = false;
                build.resDirName = null;
                build.inputFile = outDir;
                build.outputFile = rebuilt;
                new com.reandroid.apkeditor.compile.Builder(build, logger).runCommand();

                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) status.setText(R.string.decompile_signing);
                });
                // The rebuilt APK still carries the original META-INF signature, and signing over it fails
                // with "Mandatory Manifest-Version attribute missing". Strip it first.
                stripStaleSignature(rebuilt);
                File signed = new File(outDir.getParentFile(), base + "_rebuilt_signed.apk");
                if (signed.exists() && !signed.delete()) throw new java.io.IOException("cannot replace " + signed);
                new io.github.abdurazaaqmohammed.feature.apk.SignWrapper(
                        io.github.abdurazaaqmohammed.util.io.FileUtils.getDebugKeystore(this),
                        io.github.abdurazaaqmohammed.util.io.FileUtils.getDebugKeystorePassword(),
                        true, true, true, false).signApk(rebuilt, signed);
                final long signedSize = signed.length();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    rebuildButton.setEnabled(true);
                    status.setText(getString(R.string.decompile_signed_apk, signed.getPath(), signedSize));
                    result.setText(getString(R.string.decompile_out, outDir.getPath())
                            + "\n" + getString(R.string.decompile_out, signed.getPath()));
                });
            } catch (Throwable t) {
                AgentLog.logThrowable(this, "rebuild", t);
                String msg = t.getMessage() == null ? t.toString() : t.getMessage();
                if (errors.length() > 0) msg = msg + "\n" + errors.toString().trim();
                final String shown = msg;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    rebuildButton.setEnabled(true);
                    status.setText(getString(R.string.decompile_failed, shown));
                });
            }
        });
    }

    /** Removes the old signature entries a rebuilt APK still carries, so it can be signed cleanly. */
    private static void stripStaleSignature(File apk) throws java.io.IOException {
        File tmp = new File(apk.getParentFile(), apk.getName() + ".unsigned");
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk);
             java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new FileOutputStream(tmp))) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("META-INF/")) {
                    String upper = name.toUpperCase(java.util.Locale.US);
                    if (upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA")
                            || upper.endsWith(".EC") || upper.equals("META-INF/MANIFEST.MF")) {
                        continue;
                    }
                }
                out.putNextEntry(new java.util.zip.ZipEntry(name));
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                }
                out.closeEntry();
            }
        }
        if (!tmp.renameTo(apk)) {
            java.nio.file.Files.copy(tmp.toPath(), apk.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private com.reandroid.apk.APKLogger engineLogger(final StringBuilder errors) {
        return new com.reandroid.apk.APKLogger() {
            @Override public void logMessage(String msg) { }
            @Override public void logError(String msg, Throwable tr) {
                if (msg != null) errors.append(msg).append('\n');
                if (tr != null) errors.append(tr.toString()).append('\n');
            }
            @Override public void logVerbose(String msg) { }
        };
    }

    private void fail(String tag, Throwable t, StringBuilder errors, boolean besideTheApk) {
        AgentLog.logThrowable(this, tag, t);
        String msg = t.getMessage() == null ? t.toString() : t.getMessage();
        if (errors.length() > 0) msg = msg + "\n" + errors.toString().trim();
        final String shown = msg;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            runButton.setEnabled(selectedApk() != null);
            rebuildButton.setEnabled(decodedProject != null);
            status.setText(getString(R.string.decompile_failed, shown));
            if (!besideTheApk && io.github.abdurazaaqmohammed.util.io.FileUtils.doesNotHaveStoragePerm(this)) {
                offerAllFilesAccess();
            }
        });
    }

    /** Java for one class, through jadx, only when asked for. */
    private void javaForClass() {
        final File in = inputFile();
        if (in == null) return;
        final String wanted = classField.getText().toString().trim();
        if (wanted.isEmpty()) {
            status.setText(R.string.decompile_class_need);
            return;
        }
        final File outDir = new File(resolveOutDir(in), "java_src");
        status.setText(R.string.decompile_java_running);
        javaButton.setEnabled(false);
        exec.execute(() -> {
            File tmp = new File(getCacheDir(), "decompile-dex-" + System.nanoTime());
            try {
                if (!tmp.mkdirs() && !tmp.isDirectory()) throw new java.io.IOException("cannot create " + tmp);
                List<File> dexFiles = extractDex(in, tmp);
                if (dexFiles.isEmpty()) throw new java.io.IOException("no classes.dex in the APK");
                String code = null;
                String fullName = wanted;
                try (jadx.api.JadxDecompiler decompiler = io.github.abdurazaaqmohammed.feature.dex.JadxDecompileHelper.openDecompiler(dexFiles)) {
                    for (jadx.api.JavaClass clazz : decompiler.getClasses()) {
                        String name = clazz.getFullName();
                        if (name.equals(wanted) || name.endsWith("." + wanted)) {
                            fullName = name;
                            code = clazz.getCode();
                            break;
                        }
                    }
                }
                if (code == null) throw new java.io.IOException("class not found: " + wanted);
                File target = new File(outDir, fullName.replace('.', '/') + ".java");
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new java.io.IOException("cannot create " + parent);
                }
                try (OutputStream out = new FileOutputStream(target)) {
                    out.write(code.getBytes("UTF-8"));
                }
                final File written = target;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    javaButton.setEnabled(true);
                    status.setText(getString(R.string.decompile_java_done, written.getPath()));
                });
            } catch (Throwable t) {
                AgentLog.logThrowable(this, "decompile_java", t);
                final String msg = t.getMessage() == null ? t.toString() : t.getMessage();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    javaButton.setEnabled(true);
                    status.setText(getString(R.string.decompile_failed, msg));
                });
            } finally {
                io.github.abdurazaaqmohammed.feature.dex.JadxDecompileHelper.deleteRecursively(tmp);
            }
        });
    }

    private File inputFile() {
        String path = pathField.getText().toString().trim();
        if (path.isEmpty()) {
            status.setText(R.string.decompile_need_apk);
            return null;
        }
        File in = new File(path);
        if (!in.isFile()) {
            status.setText(getString(R.string.decompile_not_apk, path));
            return null;
        }
        if (ApkBundle.isSplitBundle(in)) {
            // Say what the file is instead of failing later inside signing.
            status.setText(ApkBundle.refusal(in));
            return null;
        }
        return in;
    }

    private static List<File> extractDex(File apk, File into) throws Exception {
        List<File> out = new ArrayList<>();
        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String entryName = entry.getName();
                if (!entryName.endsWith(".dex") || entryName.contains("/")) continue;
                File target = new File(into, entryName);
                try (InputStream in = zip.getInputStream(entry); OutputStream os = new FileOutputStream(target)) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = in.read(buffer)) != -1) os.write(buffer, 0, read);
                }
                out.add(target);
            }
        }
        return out;
    }

    private static int countFiles(File dir) {
        if (dir == null || !dir.isDirectory()) return 0;
        int n = 0;
        File[] children = dir.listFiles();
        if (children == null) return 0;
        for (File child : children) {
            n += child.isDirectory() ? countFiles(child) : 1;
        }
        return n;
    }

    /** Keeps the engine attribution with every decoded project, as the licences require. */
    private static void writeNotice(File outDir) {
        File notice = new File(outDir, "NOTICE.txt");
        String body = "Decoded by Tahriyne Studio (المفكِّك).\n\n"
                + "This project was produced with these engines:\n"
                + "- APKEditor by REAndroid, Apache License 2.0 (https://github.com/REAndroid/APKEditor)\n"
                + "- jadx by skylot, Apache License 2.0 (https://github.com/skylot/jadx)\n"
                + "- aapt2, Apache License 2.0 (Android Open Source Project)\n\n"
                + "Tahriyne Studio is a fork of MP Manager by Abdurazaaq Mohammed, GNU GPL v3.\n"
                + "Full licence texts are in the app under Licences.\n";
        try (OutputStream out = new FileOutputStream(notice)) {
            out.write(body.getBytes("UTF-8"));
        } catch (Exception ignored) {
        }
    }

    /** A folder the engine can actually write into, with a clear fallback when shared storage refuses. */
    private File resolveOutDir(File apk) {
        String base = baseName(apk.getName());
        if (apk.getParentFile() != null) {
            File beside = new File(apk.getParentFile(), base + "_decoded");
            if (canWriteInto(beside)) return beside;
        }
        File appFolder = new File(io.github.abdurazaaqmohammed.util.io.StorageNames.activeBase(this), "decoded/" + base);
        if (canWriteInto(appFolder)) return appFolder;
        File priv = new File(getFilesDir(), "decoded/" + base);
        canWriteInto(priv);
        return priv;
    }

    private static boolean canWriteInto(File dir) {
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            File probe = new File(dir, ".write-probe");
            try (OutputStream out = new FileOutputStream(probe)) {
                out.write(1);
            }
            //noinspection ResultOfMethodCallIgnored
            probe.delete();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void offerAllFilesAccess() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.decompile_perm_title)
                .setMessage(R.string.decompile_perm_note)
                .setPositiveButton(R.string.decompile_grant, (d, w) -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception ignored) {
                            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        }
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** The APK's own target SDK, so the right bundled framework is loaded for its resource ids. */
    private int targetSdkOf(File apk) {
        try {
            android.content.pm.PackageInfo info = getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (info != null && info.applicationInfo != null && info.applicationInfo.targetSdkVersion > 0) {
                return info.applicationInfo.targetSdkVersion;
            }
        } catch (Exception ignored) {
        }
        return io.github.abdurazaaqmohammed.feature.apk.FrameworkVersions.DEFAULT_FRAMEWORK_API;
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
