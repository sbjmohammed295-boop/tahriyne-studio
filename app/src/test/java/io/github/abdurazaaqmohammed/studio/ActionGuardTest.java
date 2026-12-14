package io.github.abdurazaaqmohammed.studio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The contract the APK menu depends on: a step that fails leaves a line behind and
 * does not take the process with it.
 *
 * <p>Every case here throws something that used to kill Studio, including an
 * {@link OutOfMemoryError}, which is an Error and so was never caught by the
 * {@code catch (Exception)} blocks around the decompile work.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ActionGuardTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    @Test
    public void anErrorInsideAnActionIsRecordedInsteadOfEscaping() {
        Context context = context();
        ProblemLog.clear(context);

        ActionGuard.run(context, "AI decompile", "thunder.apk", () -> {
            throw new OutOfMemoryError("simulated");
        });

        String log = ProblemLog.read(context);
        assertTrue("failure is recorded", log.contains("ACTION-FAILED"));
        assertTrue("the step is named", log.contains("AI decompile"));
        assertTrue("the error is named", log.contains("OutOfMemoryError"));
        assertEquals("AI decompile | thunder.apk", ProblemLog.lastAction());
    }

    @Test
    public void aCheckedExceptionInsideAnActionIsRecordedInsteadOfEscaping() {
        Context context = context();
        ProblemLog.clear(context);

        ActionGuard.run(context, "REAndroid APKEditor", "thunder.apk", () -> {
            throw new IllegalStateException("decompile failed");
        });

        String log = ProblemLog.read(context);
        assertTrue(log.contains("ACTION-FAILED"));
        assertTrue(log.contains("IllegalStateException: decompile failed"));
    }

    @Test
    public void anActionThatWorksStillRunsAndIsTrailed() {
        Context context = context();
        ProblemLog.clear(context);
        AtomicBoolean ran = new AtomicBoolean();

        ActionGuard.run(context, "Optimize resources (AAPT2)", "thunder.apk", () -> ran.set(true));

        assertTrue("the action itself ran", ran.get());
        String log = ProblemLog.read(context);
        assertTrue("start is trailed", log.contains("[ACTION] Optimize resources (AAPT2) | thunder.apk"));
        assertFalse("nothing failed", log.contains("ACTION-FAILED"));
    }
}
