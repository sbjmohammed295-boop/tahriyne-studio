package io.github.abdurazaaqmohammed.agent;

import java.io.File;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AssistantThreadRestartTest {
    private static final AssistantThreadStore.Target SOURCE = new AssistantThreadStore.Target("/sample/first.apk!/classes2.dex!/fixture/Counter.smali", "Counter.smali");
    private static final AssistantThreadStore.Target OTHER = new AssistantThreadStore.Target("/sample/second.apk!/classes2.dex!/fixture/Counter.smali", "Counter.smali");
    private static final String DIR = System.getenv("STUDIO_RESTART_TEST_DIR");

    @Test public void writerProcessCommitsThread() {
        org.junit.Assume.assumeNotNull(DIR);
        var store = new AssistantThreadStore(new File(DIR));
        assertTrue(store.save(new AssistantThreadStore.ThreadData(SOURCE, 1, "unsent draft", "Line: 6", "Counter.smali · 6–7",
                "add-int/lit8 v0, p0, 0x1", SOURCE.key(), 6, List.of(),
                List.of(new AssistantThreadStore.Message("user", "Explain this", "Explain this\nLine: 6"),
                        new AssistantThreadStore.Message("assistant", "Adds one.", null)))));
        assertNotNull(store.read(SOURCE));
    }

    @Test public void readerProcessReopensThreadWithoutWriterState() {
        org.junit.Assume.assumeNotNull(DIR);
        var store = new AssistantThreadStore(new File(DIR));
        var thread = store.read(SOURCE);
        assertNotNull(thread);
        assertEquals("unsent draft", thread.draft());
        assertEquals("Counter.smali · 6–7", thread.summary());
        assertEquals(6, thread.sourceLine());
        assertEquals("add-int/lit8 v0, p0, 0x1", thread.excerpt());
        assertEquals("Adds one.", thread.messages().get(1).text());
        assertNull(store.read(OTHER));
        assertEquals(List.of(SOURCE), store.recent());
    }
}
