package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text protocol: one JSON object per turn, read strictly, with one repair. */
class MedBackProtocolTest {

    private val known = MedBackTools.names()

    @Test
    fun `the tool block names every tool on one line each`() {
        val block = MedBackProtocol.toolBlock(MedBackTools.catalog())
        for (tool in MedBackTools.catalog()) {
            assertTrue("missing " + tool.name, block.contains(tool.name + "("))
        }
        assertEquals(12, MedBackTools.catalog().size)
        assertEquals("one line per tool plus the header", 13, block.trim().lines().size)
    }

    @Test
    fun `a bare object is a tool call`() {
        val turn = MedBackProtocol.parse("""{"tool":"read_file","args":{"path":"a.txt"}}""", known)
        assertTrue(turn is MedBackProtocol.Turn.Call)
        val call = (turn as MedBackProtocol.Turn.Call).call
        assertEquals("read_file", call.name)
        assertEquals("""{"path":"a.txt"}""", call.argumentsJson)
    }

    @Test
    fun `a fenced object is still a tool call`() {
        val turn = MedBackProtocol.parse("```json\n{\"tool\":\"list_dir\",\"args\":{\"path\":\".\"}}\n```", known)
        assertTrue(turn is MedBackProtocol.Turn.Call)
        assertEquals("list_dir", (turn as MedBackProtocol.Turn.Call).call.name)
    }

    @Test
    fun `missing args means empty args`() {
        val turn = MedBackProtocol.parse("""{"tool":"undo_last"}""", known)
        assertEquals("{}", (turn as MedBackProtocol.Turn.Call).call.argumentsJson)
    }

    @Test
    fun `prose is the answer, not an error`() {
        val turn = MedBackProtocol.parse("I changed the manifest and the build passes.", known)
        assertTrue(turn is MedBackProtocol.Turn.Prose)
        assertEquals("I changed the manifest and the build passes.", (turn as MedBackProtocol.Turn.Prose).text)
    }

    @Test
    fun `broken json is invalid and says why`() {
        val turn = MedBackProtocol.parse("""{"tool":"read_file", "args": {"path":}}""", known)
        assertTrue(turn is MedBackProtocol.Turn.Invalid)
        assertTrue((turn as MedBackProtocol.Turn.Invalid).error.contains("not valid JSON"))
    }

    @Test
    fun `an unknown tool is invalid and names it`() {
        val turn = MedBackProtocol.parse("""{"tool":"delete_everything","args":{}}""", known)
        assertTrue(turn is MedBackProtocol.Turn.Invalid)
        assertTrue((turn as MedBackProtocol.Turn.Invalid).error.contains("delete_everything"))
    }

    @Test
    fun `args that are not an object are invalid`() {
        val turn = MedBackProtocol.parse("""{"tool":"read_file","args":"a.txt"}""", known)
        assertTrue(turn is MedBackProtocol.Turn.Invalid)
        assertTrue((turn as MedBackProtocol.Turn.Invalid).error.contains("must be a JSON object"))
    }

    @Test
    fun `an object with no tool key is invalid`() {
        val turn = MedBackProtocol.parse("""{"name":"read_file"}""", known)
        assertTrue(turn is MedBackProtocol.Turn.Invalid)
    }

    @Test
    fun `the repair prompt carries the parse error`() {
        val prompt = MedBackProtocol.repairPrompt("not valid JSON (Expected name at line 1)")
        assertTrue(prompt.contains("Expected name at line 1"))
        assertTrue(prompt.contains("{\"tool\":\"name\",\"args\":{...}}"))
    }

    @Test
    fun `an empty reply is invalid, not prose`() {
        assertTrue(MedBackProtocol.parse("   ", known) is MedBackProtocol.Turn.Invalid)
    }
}
