package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The local backend: its prompt shape, and its honesty when the library is not there. */
class LocalBackendTest {

    private fun backend(): LocalBackend = LocalBackend(
        MedBackCatalog.QWEN_08B,
        File(System.getProperty("java.io.tmpdir"), "no-such-model.gguf"),
    )

    @Test
    fun `the prompt uses the chat markers the pinned models expect`() {
        val prompt = LocalBackend.buildPrompt(
            MedBackRequest(
                "you are MedBack",
                listOf(MedBackMessage.user("hello"), MedBackMessage.assistant("hi"), MedBackMessage.tool("read_file", "abc")),
                MedBackTools.catalog(),
            )
        )
        assertTrue(prompt.startsWith("<|im_start|>system\nyou are MedBack<|im_end|>\n"))
        assertTrue(prompt.contains("<|im_start|>user\nhello<|im_end|>"))
        assertTrue(prompt.contains("<|im_start|>assistant\nhi<|im_end|>"))
        assertTrue("a tool result is context for the model", prompt.contains("<|im_start|>user\nresult of read_file"))
        assertTrue("the model must be left ready to answer", prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun `a local model never claims native tool calls`() {
        assertFalse(backend().supportsNativeTools)
    }

    @Test
    fun `without the library it says so instead of running something`() {
        val backend = backend()
        if (LocalBackend.available()) {
            // On a machine with the bridge this test cannot run the real path without a model file,
            // so it checks the missing-model message instead.
            assertTrue(backend.load()!!.contains("not downloaded"))
        } else {
            assertTrue(backend.load()!!.contains("not in this build"))
        }
    }

    @Test
    fun `the context budget is the one it was given`() {
        assertTrue(LocalBackend(MedBackCatalog.QWEN_08B, File("/nonexistent"), nCtx = 4096).contextTokens == 4096)
    }
}
