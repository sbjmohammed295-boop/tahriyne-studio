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
        // A bundle is worth naming before anything else: "no project folder" would hide the reason.
        if (ApkBundle.isSplitBundle(projectDir)) {
            throw new IllegalArgumentException(ApkBundle.refusal(projectDir));
        }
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
            SigningKey signingKey = signingKey(context);
            new io.github.abdurazaaqmohammed.feature.apk.SignWrapper(
                    signingKey.file, signingKey.password, true, true, true, false)
                    .signApk(unsigned, outApk);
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

    /** The key a rebuild signs with, and whether it is the key he picked or Studio's own debug key. */
    public static final class SigningKey {
        public final File file;
        public final String password;
        /** True when this is the key from the sign settings, false when it is Studio's debug key. */
        public final boolean chosen;
        /** True when no shipped key opened and this key was created on the phone. */
        public final boolean generated;

        SigningKey(File file, String password, boolean chosen, boolean generated) {
            this.file = file;
            this.password = password;
            this.chosen = chosen;
            this.generated = generated;
        }
    }

    /**
     * The key a rebuild signs with: the one picked in the sign settings when it is set and usable,
     * otherwise Studio's debug key. A rebuild never signs with the original APK's key, so which key
     * it used is the fact that decides whether the result can install.
     */
    public static SigningKey signingKey(Context context) throws java.io.IOException {
        File debug = io.github.abdurazaaqmohammed.util.io.FileUtils.getDebugKeystore(context);
        android.content.SharedPreferences prefs =
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        String path = prefs.getString("keyPath", null);
        if (path != null && !path.isEmpty()) {
            File picked = new File(path);
            if (picked.isFile() && !sameFile(picked, debug)) {
                boolean pair = path.endsWith(".pk8") || path.endsWith(".pem");
                if (pair) return new SigningKey(picked, "", true, false);
                String password = prefs.getString("keyPass", null);
                if (password != null && !password.isEmpty()) {
                    try {
                        password = io.github.abdurazaaqmohammed.util.hash.PasswordEncryptor
                                .decryptString(password);
                    } catch (Throwable notEncrypted) {
                        // Stored as plain text by an older build; use it as it is.
                    }
                }
                // Without a password the key cannot be unlocked, and guessing one would fail the
                // build with a confusing message. Fall back to the debug key and say so in the result.
                if (password != null && !password.isEmpty()) {
                    return new SigningKey(picked, password, true, false);
                }
            }
        }
        return new SigningKey(debug,
                io.github.abdurazaaqmohammed.util.io.FileUtils.getDebugKeystorePassword(), false,
                io.github.abdurazaaqmohammed.util.io.FileUtils.isDebugKeystoreGenerated());
    }

    private static boolean sameFile(File a, File b) {
        try {
            return a.getCanonicalPath().equals(b.getCanonicalPath());
        } catch (java.io.IOException samePath) {
            return a.getAbsolutePath().equals(b.getAbsolutePath());
        }
    }

    /**
     * The SHA-256 fingerprint of the certificate inside a signing key, or an empty string when it
     * cannot be read. Keystore types are tried in the same order the signer tries them.
     */
    public static String signerFingerprint(SigningKey key) {
        if (key == null) return "";
        if (key.password.isEmpty() && (key.file.getName().endsWith(".pk8")
                || key.file.getName().endsWith(".pem"))) {
            return fingerprintOfPem(key.file);
        }
        for (String type : new String[]{"PKCS12", "JKS", "BKS"}) {
            try (java.io.InputStream in = new java.io.FileInputStream(key.file)) {
                java.security.KeyStore store =
                        mt.signature.generate.BouncyCastleKeystoreGenerator.newKeyStore(type);
                store.load(in, key.password.toCharArray());
                java.security.KeyStore.PrivateKeyEntry entry =
                        mt.signature.generate.BouncyCastleKeystoreGenerator
                                .readPrivateKeyEntry(store, key.password.toCharArray());
                return fingerprint(entry.getCertificate());
            } catch (Throwable wrongType) {
                // Try the next keystore type.
            }
        }
        return "";
    }

    /** The certificate of a .pem file, when the key ships as pk8/pem rather than a keystore. */
    private static String fingerprintOfPem(File file) {
        try {
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.US_ASCII);
            int begin = text.indexOf("-----BEGIN CERTIFICATE-----");
            int end = text.indexOf("-----END CERTIFICATE-----");
            if (begin < 0 || end < begin) return "";
            String base64 = text.substring(begin + "-----BEGIN CERTIFICATE-----".length(), end)
                    .replaceAll("\\s", "");
            byte[] der = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
            java.security.cert.CertificateFactory factory =
                    java.security.cert.CertificateFactory.getInstance("X.509");
            return fingerprint(factory.generateCertificate(new java.io.ByteArrayInputStream(der)));
        } catch (Throwable unreadable) {
            return "";
        }
    }

    private static String fingerprint(java.security.cert.Certificate certificate) {
        if (certificate == null) return "";
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(certificate.getEncoded());
            StringBuilder hex = new StringBuilder(digest.length * 3);
            for (byte b : digest) {
                if (hex.length() > 0) hex.append(':');
                hex.append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
            return hex.toString();
        } catch (Throwable hashing) {
            return "";
        }
    }

    /**
     * The lines he needs after a rebuild: which key signed it, and what that means for installing
     * it. When it falls back to Studio's own debug key, it says the key is generated on the phone,
     * because clearing the app's data changes it and his own rebuilt APKs then stop updating each
     * other.
     */
    public static String signerNote(Context context) {
        SigningKey key;
        try {
            key = signingKey(context);
        } catch (Throwable unreadable) {
            return context.getString(io.github.abdurazaaqmohammed.MPManager.R.string.rebuild_signer_unknown);
        }
        String fingerprint = signerFingerprint(key);
        if (fingerprint.isEmpty()) {
            return context.getString(io.github.abdurazaaqmohammed.MPManager.R.string.rebuild_signer_unknown);
        }
        if (key.chosen) {
            return context.getString(
                    io.github.abdurazaaqmohammed.MPManager.R.string.rebuild_signer_note, fingerprint);
        }
        if (key.generated) {
            return context.getString(
                    io.github.abdurazaaqmohammed.MPManager.R.string.rebuild_signer_debug, fingerprint);
        }
        return context.getString(
                io.github.abdurazaaqmohammed.MPManager.R.string.rebuild_signer_builtin, fingerprint);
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
