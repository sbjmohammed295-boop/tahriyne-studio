package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Memory as plain files: core always in, notes chosen by overlap, rules that gain a hit count. */
class MedBackMemoryTest {

    private fun memory(): MedBackMemory {
        val dir = File(System.getProperty("java.io.tmpdir"), "medback-mem-" + System.nanoTime())
        dir.mkdirs()
        return MedBackMemory(dir)
    }

    @Test
    fun `core and profile are read from their files`() {
        val memory = memory()
        File(memory.dir, "rules").mkdirs()
        File(memory.dir, "rules/core.md").writeText("Always keep smali registers balanced.")
        File(memory.dir, "profile.json").writeText("{\"name\":\"Mohammed Tahriyne\"}")
        assertEquals("Always keep smali registers balanced.", memory.core())
        assertTrue(memory.profile().contains("Mohammed Tahriyne"))
    }

    @Test
    fun `a learned rule gains a hit count instead of duplicating`() {
        val memory = memory()
        memory.addLearnedRule("check the manifest before building")
        memory.addLearnedRule("check the manifest before building")
        memory.addLearnedRule("read the whole method before patching")
        val learned = memory.learned()
        assertEquals(2, learned.size)
        assertTrue(learned[0].startsWith("2 - check the manifest"))
        assertTrue(learned[1].startsWith("1 - read the whole method"))
    }

    @Test
    fun `the top notes are the ones that share words with the request`() {
        val memory = memory()
        memory.saveNote(null, "manifest merge", "The manifest merge fails when a library repeats the activity name.")
        memory.saveNote(null, "gradle cache", "Clear the gradle cache when the daemon holds a lock.")
        val notes = memory.topNotes("the manifest merge fails again", null, null, null, 5)
        assertTrue(notes.isNotEmpty())
        assertTrue(notes[0].text.contains("manifest merge"))
    }

    @Test
    fun `a project note is kept per package`() {
        val memory = memory()
        memory.saveNote("com.example.app", "build", "assembleDebug needs the sdk path")
        assertTrue(memory.projectNotes("com.example.app").contains("sdk path"))
        assertEquals("", memory.projectNotes("com.other.app"))
    }

    @Test
    fun `edits are appended, never rewritten`() {
        val memory = memory()
        memory.appendEdit("a.txt", "+one")
        memory.appendEdit("b.txt", "+two")
        val lines = File(memory.dir, "edits.jsonl").readLines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("a.txt"))
        assertTrue(lines[1].contains("b.txt"))
    }

    @Test
    fun `the index counts what is there`() {
        val memory = memory()
        memory.saveNote(null, "one", "first")
        memory.saveNote("com.example.app", "two", "second")
        memory.appendEdit("a.txt", "+one")
        val index = memory.index()
        assertEquals(1, index.get("snippets").asInt)
        assertEquals(1, index.get("projects").asInt)
        assertEquals(1, index.get("edits").asInt)
    }
}
