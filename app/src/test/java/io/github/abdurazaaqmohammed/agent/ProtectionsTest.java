package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * The protection report: it names what is there, and it says nothing it cannot see.
 */
public class ProtectionsTest {

    @Test
    public void aSignatureCheckAndRootDetectionAreNamedWithCounts() {
        List<String> found = Protections.find("Landroid/content/pm/PackageManager;->getSignatures"
                + " ... /system/bin/su ... magisk ... getSignatures");
        String joined = String.join("\n", found);
        assertTrue(joined, joined.contains("signature check"));
        assertTrue(joined, joined.contains("root detection"));
        assertTrue("a word seen twice is counted twice: " + joined, joined.contains("×2"));
    }

    @Test
    public void anEmulatorAndPinningAreNamed() {
        String joined = String.join("\n", Protections.find("goldfish ranchu certificatePinner network_security_config"));
        assertTrue(joined, joined.contains("emulator detection"));
        assertTrue(joined, joined.contains("certificate pinning"));
    }

    @Test
    public void aCleanAppReportsNothingRatherThanAGuess() {
        assertTrue(Protections.find("hello world, a plain app").isEmpty());
        assertFalse(Protections.any("hello world"));
        assertTrue(Protections.find(null).isEmpty());
        assertTrue(Protections.find("").isEmpty());
    }

    @Test
    public void theLineAlwaysSaysWhatTheListIsAndThatNothingIsDisabled() {
        String line = Protections.disclaimer();
        assertTrue(line, line.contains("لا يعطّل أي حماية"));
    }

    @Test
    public void dartObfuscationIsNotClaimedFromASnapshot() {
        String line = Protections.dartObfuscation(List.of("some", "strings"));
        assertTrue(line, line.contains("لا يُقرأ من اللقطة"));
        assertTrue(Protections.dartObfuscation(List.of()).contains("لا يمكن الحكم"));
    }
}
