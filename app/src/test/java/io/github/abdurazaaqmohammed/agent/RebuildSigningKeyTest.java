package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.List;

import io.github.abdurazaaqmohammed.feature.apk.SignWrapper;
import io.github.abdurazaaqmohammed.util.io.FileUtils;

/**
 * The signer a rebuild carries must be the same key every time, and it must be the key Studio ships
 * rather than one minted on the phone. That is what decides whether his own rebuilt APKs can update
 * each other and whether they keep updating after he clears the app data.
 */
@RunWith(RobolectricTestRunner.class)
public class RebuildSigningKeyTest {

    private static final File BUNDLED = new File("src/full/assets/keystore");

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    @Test
    public void theBundledKeystoreIsUsedAsItIsAndItsRealPasswordIsFound() throws Exception {
        File resolved = FileUtils.getDebugKeystore(context());
        assertNotNull(resolved);
        assertTrue("the key exists after resolving it", resolved.isFile());
        assertTrue("the bundled keystore ships with the app", BUNDLED.isFile());
        assertEquals("the shipped key was used, not one generated on the phone",
                sha256(Files.readAllBytes(BUNDLED.toPath())),
                sha256(Files.readAllBytes(resolved.toPath())));
        assertEquals("the password that opens the shipped key", "123456",
                FileUtils.getDebugKeystorePassword());
    }

    @Test
    public void signingTwiceGivesTheSameSignerAndItIsTheBundledCert() throws Exception {
        Context context = context();
        File keyFile = FileUtils.getDebugKeystore(context);
        String password = FileUtils.getDebugKeystorePassword();
        File fixture = new File("src/test/resources/fixture-v2.apk");
        assertTrue(fixture.isFile());

        // Paths that do not exist yet: apksig writes a fresh output, and an existing empty file
        // makes the second signing produce something the scan cannot read.
        File outDir = Files.createTempDirectory("rebuild-signing").toFile();
        File first = new File(outDir, "signed-one.apk");
        File second = new File(outDir, "signed-two.apk");
        new SignWrapper(keyFile, password, true, true, true, false).signApk(fixture, first);
        new SignWrapper(keyFile, password, true, true, true, false).signApk(fixture, second);

        List<String> firstSigners = ApkScan.scan(first).certificates;
        List<String> secondSigners = ApkScan.scan(second).certificates;
        assertNotNull(firstSigners);
        assertTrue("the signed APK carries a signer certificate: " + firstSigners,
                !firstSigners.isEmpty());
        assertEquals("two rebuilds sign with the same certificate",
                firstSigners.get(0).toUpperCase(), secondSigners.get(0).toUpperCase());

        String expected = fingerprintOf(BUNDLED);
        assertEquals("the signer is the bundled keystore's certificate, not a generated one",
                expected.toUpperCase(), firstSigners.get(0).toUpperCase());
        assertEquals("the rebuild reports the key it actually signed with",
                expected, ProjectRebuild.signerFingerprint(ProjectRebuild.signingKey(context)));
        assertTrue("the shipped key means no key was generated on the phone",
                !ProjectRebuild.signingKey(context).generated);
    }

    @Test
    public void theNoteNamesTheKeyAndTheInstallConsequence() throws Exception {
        String note = ProjectRebuild.signerNote(context());
        assertTrue(note, note.contains(ProjectRebuild.signerFingerprint(
                ProjectRebuild.signingKey(context()))));
        assertTrue(note, note.contains("uninstalled first"));
        // The fallback case is the one that breaks future updates, so the text says where the key
        // comes from. With the bundled key in place this text must not appear.
        assertTrue("the shipped key means no warning about a key generated on the phone: " + note,
                !note.contains("generated on this phone"));
    }

    private static String sha256(byte[] bytes) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /** The certificate's SHA-256, read straight from the keystore file, independent of FileUtils. */
    private static String fingerprintOf(File keystore) throws Exception {
        java.security.KeyStore store = java.security.KeyStore.getInstance("JKS");
        try (java.io.InputStream in = Files.newInputStream(keystore.toPath())) {
            store.load(in, "123456".toCharArray());
        }
        java.util.Enumeration<String> aliases = store.aliases();
        X509Certificate certificate = null;
        while (aliases.hasMoreElements() && certificate == null) {
            String alias = aliases.nextElement();
            if (store.isCertificateEntry(alias) || store.isKeyEntry(alias)) {
                java.security.cert.Certificate found = store.getCertificate(alias);
                if (found instanceof X509Certificate) certificate = (X509Certificate) found;
            }
        }
        assertNotNull("the bundled keystore holds a certificate", certificate);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            if (hex.length() > 0) hex.append(':');
            hex.append(String.format("%02X", b));
        }
        return hex.toString();
    }
}
