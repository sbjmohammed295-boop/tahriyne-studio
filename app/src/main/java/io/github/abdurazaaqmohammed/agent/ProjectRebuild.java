package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Rebuild a decoded project into a signed, installable APK.
 *
 * <p>This is the second half of the one-tap flow: the assistant decodes an APK with
 * mp_dex_decompile, changes a file, and calls this without asking the user to open a screen or
 * press a button. The steps are the ones the decompile screen has always run - APKEditor build,
 * strip the stale META-INF signature, then sign with the app's key - moved here so a tool can
 * reach them.</p>
 */
public final class ProjectRebuild {

    private ProjectRebuild() {
    }

    /** Where the signed APK lands for a project folder: next to it, named after it. */
    public static File outputFor(File projectDir) {
        String name = projectDir.getName();
        if (name.endsWith("_decoded")) name = name.substring(0, name.length() - "_decoded".length());
        File parent = projectDir.getParentFile();
        return new File(parent == null ? projectDir : parent, name + "_rebuilt_signed.apk");
    }

    /**
     * Builds and signs the project. Returns the signed APK; throws with the engine's own words when
     * a step fails, so the assistant can report the true reason instead of a generic failure.
     */
    public static File build(Context context, File projectDir, File outApk) throws Exception {
        if (projectDir == null || !projectDir.isDirectory()) {
            throw new IllegalArgumentException("No project folder to rebuild: " + projectDir);
        }
        File unsigned = new File(outApk.getParentFile(), outApk.getName().replace(".apk", "_unsigned.apk"));
        final StringBuilder errors = new StringBuilder();
        com.reandroid.apk.APKLogger logger = new com.reandroid.apk.APKLogger() {
            @Override public void logMessage(String msg) { }
            @Override public void logError(String msg, Throwable tr) {
                if (msg != null) errors.append(msg).append('\n');
                if (tr != null) errors.append(tr.toString()).append('\n');
            }
            @Override public void logVerbose(String msg) { }
        };
        try {
            if (unsigned.exists() && !unsigned.delete()) throw new java.io.IOException("cannot replace " + unsigned);
            com.reandroid.apkeditor.compile.BuildOptions build =
                    new com.reandroid.apkeditor.compile.BuildOptions();
            build.type = com.reandroid.apkeditor.compile.BuildOptions.TYPE_XML;
            build.extractNativeLibs = "manifest";
            build.dexLib = com.reandroid.apkeditor.compile.BuildOptions.DEX_LIB_INTERNAL;
            build.validateResDir = true;
            build.noCache = false;
            build.dexProfile = false;
            build.resDirName = null;
            build.inputFile = projectDir;
            build.outputFile = unsigned;
            new com.reandroid.apkeditor.compile.Builder(build, logger).runCommand();
            stripStaleSignature(unsigned);
            if (outApk.exists() && !outApk.delete()) throw new java.io.IOException("cannot replace " + outApk);
            new io.github.abdurazaaqmohammed.feature.apk.SignWrapper(
                    io.github.abdurazaaqmohammed.util.io.FileUtils.getDebugKeystore(context),
                    "android", true, true, true, false).signApk(unsigned, outApk);
            return outApk;
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.toString() : t.getMessage();
            if (errors.length() > 0) msg = msg + " | " + errors.toString().trim();
            throw new Exception(msg, t);
        } finally {
            if (unsigned.exists()) {
                //noinspection ResultOfMethodCallIgnored
                unsigned.delete();
            }
        }
    }

    /** Removes the old signature entries a rebuilt APK still carries, so signing can succeed. */
    static void stripStaleSignature(File apk) throws java.io.IOException {
        File tmp = new File(apk.getParentFile(), apk.getName() + ".unsigned");
        try (ZipFile zip = new ZipFile(apk);
             ZipOutputStream out = new ZipOutputStream(new FileOutputStream(tmp))) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith("META-INF/")) {
                    String upper = name.toUpperCase(Locale.US);
                    if (upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA")
                            || upper.endsWith(".EC") || upper.equals("META-INF/MANIFEST.MF")) {
                        continue;
                    }
                }
                out.putNextEntry(new ZipEntry(name));
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[16384];
                    int n;
                    while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                }
                out.closeEntry();
            }
        }
        if (!tmp.renameTo(apk)) {
            java.nio.file.Files.move(tmp.toPath(), apk.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
