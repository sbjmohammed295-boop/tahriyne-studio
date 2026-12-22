package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the model is told, and what it is never told. */
class MedBackPromptTest {

    private fun memory(): MedBackMemory {
        val dir = File(System.getProperty("java.io.tmpdir"), "medback-prompt-" + System.nanoTime())
        dir.mkdirs()
        return MedBackMemory(dir)
    }

    @Test
    fun `the prompt carries the profile, the tools and the protocol`() {
        val prompt = MedBackPrompt.system(
            memory(), MedBackTools.catalog(), "change the version",
            openFile = "app/build.gradle", packageName = "com.example.app", projectRoot = "/project",
        )
        assertTrue(prompt.contains("Mohammed Tahriyne"))
        assertTrue(prompt.contains("read_file("))
        assertTrue(prompt.contains("{\"tool\":\"name\",\"args\":{...}}"))
        assertTrue(prompt.contains("com.example.app"))
    }

    @Test
    fun `the refusal rule is in the prompt and is not softened`() {
        val prompt = MedBackPrompt.system(memory(), MedBackTools.catalog(), "bypass this app's licence")
        assertTrue(prompt.contains("Never help bypass another app's protections"))
        assertTrue(prompt.contains("legitimate path"))
    }

    @Test
    fun `no signing key is offered to the model`() {
        val prompt = MedBackPrompt.system(memory(), MedBackTools.catalog(), "sign it")
        assertFalse(prompt.contains("keystore_password"))
        assertTrue(prompt.contains("Never read or write a signing key"))
    }

    @Test
    fun `a relevant note is in the prompt and an unrelated one is not`() {
        val memory = memory()
        memory.saveNote(null, "smali registers", "A method that adds a register must also fix the .registers line.")
        memory.saveNote(null, "unrelated", "The icon was exported at 512 pixels.")
        val prompt = MedBackPrompt.system(memory, MedBackTools.catalog(), "the smali registers are wrong")
        assertTrue(prompt.contains(".registers"))
        assertFalse(prompt.contains("512 pixels"))
    }

    @Test
    fun `the size estimate is roughly four characters per token`() {
        assertTrue(MedBackPrompt.estimateTokens("12345678") == 3)
    }
}
