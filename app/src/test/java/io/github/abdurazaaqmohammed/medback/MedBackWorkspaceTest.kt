package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** The safety that lives in code: containment, no signing keys, snapshot and undo. */
class MedBackWorkspaceTest {

    private fun workspace(): MedBackWorkspace {
        val base = File(System.getProperty("java.io.tmpdir"), "medback-ws-" + System.nanoTime())
        val root = File(base, "project").apply { mkdirs() }
        return MedBackWorkspace(root, File(base, "snapshots"))
    }

    @Test
    fun `a normal path resolves inside the project`() {
        val ws = workspace()
        val file = ws.resolve("smali/com/example/Main.smali")
        assertTrue(file.path.startsWith(ws.root.path))
    }

    @Test
    fun `climbing out with dot dot is refused`() {
        val ws = workspace()
        try {
            ws.resolve("../outside.txt")
            fail("should have refused")
        } catch (refused: MedBackSecurityException) {
            assertTrue(refused.message!!.contains("climbs out"))
        }
    }

    @Test
    fun `an absolute path is refused`() {
        val ws = workspace()
        try {
            ws.resolve("/sdcard/secret.txt")
            fail("should have refused")
        } catch (refused: MedBackSecurityException) {
            assertTrue(refused.message!!.contains("inside the project"))
        }
    }

    @Test
    fun `a signing key is refused by name`() {
        val ws = workspace()
        for (name in listOf("key.jks", "release.keystore", "signing/key.pem", "keystore/debug.bks")) {
            try {
                ws.resolve(name)
                fail("should have refused " + name)
            } catch (refused: MedBackSecurityException) {
                assertTrue(refused.message!!.contains("signing keys"))
            }
        }
    }

    @Test
    fun `a write keeps the old content and undo puts it back`() {
        val ws = workspace()
        val file = File(ws.root, "notes.txt")
        file.writeText("one\ntwo\n")
        val written = ws.write("notes.txt", "one\nchanged\n")
        assertEquals("one\nchanged\n", file.readText())
        assertTrue(written.diff.contains("-two"))
        assertTrue(written.diff.contains("+changed"))
        assertEquals("notes.txt", ws.undoLast())
        assertEquals("one\ntwo\n", file.readText())
    }

    @Test
    fun `undo of a new file deletes it`() {
        val ws = workspace()
        ws.write("new/file.txt", "hello")
        assertTrue(File(ws.root, "new/file.txt").isFile)
        assertEquals("new/file.txt", ws.undoLast())
        assertFalse(File(ws.root, "new/file.txt").exists())
    }

    @Test
    fun `nothing to undo is null, not an error`() {
        assertEquals(null, workspace().undoLast())
    }

    @Test
    fun `a diff shows the changed middle only`() {
        val ws = workspace()
        val before = (1..20).joinToString("\n") { "line " + it }
        val after = before.replace("line 10", "line ten")
        val diff = ws.diff(before, after)
        assertTrue(diff.contains("-line 10"))
        assertTrue(diff.contains("+line ten"))
        assertFalse("unchanged head must not be repeated", diff.contains("-line 1\n"))
    }
}
