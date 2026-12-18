package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;

/**
 * The guard that keeps a background thread's failure from killing the app, and the small readers
 * that turn bad input into a fallback instead of an exception.
 */
public class GuardTest {

    @Test
    public void anEscapingThrowableIsCaughtAndDoesNotPropagate() {
        boolean[] ran = {false};
        Guard.run(null, "اختبار", () -> {
            ran[0] = true;
            throw new IllegalStateException("boom");
        });
        assertTrue("the body ran", ran[0]);
    }

    @Test
    public void anErrorIsCaughtTooNotOnlyAnException() {
        Guard.run(null, "اختبار", () -> {
            throw new OutOfMemoryError("pretend");
        });
    }

    @Test
    public void aBodyThatSucceedsIsUntouched() {
        int[] value = {0};
        Guard.run(null, "اختبار", () -> value[0] = 7);
        assertEquals(7, value[0]);
    }

    @Test
    public void theMessageNamesTheStepAndSaysNothingChanged() {
        String line = Guard.message("فحص الصفحة", new IllegalStateException("bad url"));
        assertTrue(line, line.contains("فحص الصفحة"));
        assertTrue(line, line.contains("IllegalStateException"));
        assertTrue(line, line.contains("bad url"));
        assertTrue(line, line.contains("لم يتغيّر"));
        assertTrue(Guard.message("", null).contains("this step"));
    }

    @Test
    public void aLongDetailIsCut() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 400; i++) longText.append('x');
        String line = Guard.message("step", new RuntimeException(longText.toString()));
        assertTrue(line.length() < 400);
        assertTrue(line, line.contains("…"));
    }

    @Test
    public void badNumbersFallBackInsteadOfThrowing() {
        assertEquals(12, Guard.intOr("12", -1));
        assertEquals(12, Guard.intOr(" 12 ", -1));
        assertEquals(-1, Guard.intOr("twelve", -1));
        assertEquals(-1, Guard.intOr("", -1));
        assertEquals(-1, Guard.intOr(null, -1));
    }

    @Test
    public void aMissingOrWrongFileIsNullNotAnException() throws Exception {
        assertNull(Guard.fileOrNull(null));
        assertNull(Guard.fileOrNull(""));
        assertNull(Guard.fileOrNull("/definitely/not/here.apk"));
        File real = File.createTempFile("guard", ".apk");
        try {
            assertNotNull(Guard.fileOrNull(real.getAbsolutePath()));
            assertTrue(Guard.isApk(real.getAbsolutePath()));
        } finally {
            real.delete();
        }
    }

    @Test
    public void aFolderIsNotAFileAndNotAnApk() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("guard-dir").toFile();
        try {
            assertNull(Guard.fileOrNull(dir.getAbsolutePath()));
            assertFalse(Guard.isApk(dir.getAbsolutePath()));
        } finally {
            dir.delete();
        }
    }

    @Test
    public void emptyTextFallsBack() {
        assertEquals("(none)", Guard.textOr(null, "(none)"));
        assertEquals("(none)", Guard.textOr("   ", "(none)"));
        assertEquals("x", Guard.textOr(" x ", "(none)"));
    }
}
