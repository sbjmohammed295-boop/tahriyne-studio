package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.abdurazaaqmohammed.feature.apk.SignWrapper;
import io.github.abdurazaaqmohammed.util.io.FileUtils;

/**
 * Signing must never be impossible. When the shipped key cannot be opened, a key created on the
 * phone still signs and the result still says which key it was, because a refusal here means he
 * cannot produce an APK at all.
 */
@RunWith(RobolectricTestRunner.class)
public class SigningFallbackTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    @Test
    public void aKeyCreatedOnThePhoneStillOpensAndStillSigns() throws Exception {
        File dir = Files.createTempDirectory("fallback-key").toFile();
        File key = new File(dir, "generated.keystore");
        mt.signature.generate.BouncyCastleKeystoreGenerator.GenerationRequest request =
                new mt.signature.generate.BouncyCastleKeystoreGenerator.GenerationRequest();
        request.keySize = 2048;
        request.alias = "androiddebugkey";
        request.storePass = "android";
        request.keyPass = "android";
        request.validityDays = 365L * 27L;
        request.commonName = "Android Debug";
        request.organizationName = "Android";
        request.country = "US";
        request.jksFile = key;
        mt.signature.generate.BouncyCastleKeystoreGenerator.generate(request);
        assertTrue("the generated key exists", key.isFile());

        // The same reader the app uses must open it, with the password the signer will use.
        String password = FileUtils.openPassword(key);
        assertEquals("a generated key opens with android", "android", password);

        File fixture = new File("src/test/resources/fixture-v2.apk");
        File signed = new File(dir, "signed-with-generated.apk");
        new SignWrapper(key, password, true, true, true, false).signApk(fixture, signed);
        List<String> signers = ApkScan.scan(signed).certificates;
        assertTrue("the generated key signs: " + signers, !signers.isEmpty());
    }

    @Test
    public void theBundledKeyStillOpensWithItsRealPassword() {
        File bundled = new File("src/full/assets/keystore");
        assertTrue("the shipped keystore is in the tree", bundled.isFile());
        assertEquals("the shipped key opens with 123456", "123456", FileUtils.openPassword(bundled));
    }

    @Test
    public void aSplitBundleIsRefusedInItsOwnWords() throws Exception {
        File dir = Files.createTempDirectory("bundle").toFile();
        File bundle = new File(dir, "Camera v6.1.1.apks");
        try (ZipOutputStream zip = new ZipOutputStream(new java.io.FileOutputStream(bundle))) {
            zip.putNextEntry(new ZipEntry("toc.pb"));
            zip.write(new byte[]{1, 2, 3});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("splits/base-master.apk"));
            zip.write(new byte[]{4, 5});
            zip.closeEntry();
        }
        assertTrue("an .apks is a split bundle", ApkBundle.isSplitBundle(bundle));
        String refusal = ApkBundle.refusal(bundle);
        assertTrue(refusal, refusal.contains("split bundle"));
        assertTrue(refusal, refusal.contains("cannot rebuild it as a single APK"));

        File realApk = new File("src/test/resources/fixture-v2.apk");
        assertFalse("a real APK is not a bundle", ApkBundle.isSplitBundle(realApk));

        try {
            ProjectRebuild.build(context(), bundle, new File(dir, "out.apk"));
            throw new AssertionError("a bundle must not be rebuilt as one APK");
        } catch (IllegalArgumentException refused) {
            assertTrue(String.valueOf(refused.getMessage()), String.valueOf(refused.getMessage())
                    .contains("split bundle"));
        }
    }

    @Test
    public void aRebuildReportsTheKeyThatSignedIt() throws Exception {
        String note = ProjectRebuild.signerNote(context());
        assertNotNull(note);
        assertTrue("the note names a fingerprint: " + note, note.contains("SHA-256"));
        assertTrue("the note says what installing takes: " + note, note.contains("uninstalled first"));
    }
}
