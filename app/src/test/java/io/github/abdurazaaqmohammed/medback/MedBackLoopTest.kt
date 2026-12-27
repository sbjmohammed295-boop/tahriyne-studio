package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The loop end to end, with a scripted model standing in for a real one. */
class MedBackLoopTest {

    /** Answers the script in order, and keeps what it was asked so the test can read the messages. */
    private class Scripted(
        private val replies: List<MedBackReply>,
        override val supportsNativeTools: Boolean = false,
    ) : MedBackBackend {
        override val id = "scripted"
        override val contextTokens = 8192
        val seen = ArrayList<MedBackRequest>()

        override fun chat(request: MedBackRequest, onToken: ((String) -> Unit)?): MedBackReply {
            seen.add(request)
            val reply = replies.getOrElse(seen.size - 1) { MedBackReply("done") }
            onToken?.invoke(reply.text)
            return reply
        }
    }

    private fun loop(backend: MedBackBackend, audit: MedBackAudit? = null, steps: Int = 8, executor: (MedBackToolCall) -> String) =
        MedBackLoop(backend, MedBackTools.catalog(), executor, maxSteps = steps, audit = audit)

    @Test
    fun `a tool call runs and its result comes back before the answer`() {
        val backend = Scripted(
            listOf(
                MedBackReply("""{"tool":"read_file","args":{"path":"a.txt"}}"""),
                MedBackReply("The file says hello."),
            )
        )
        var ran = ""
        val run = loop(backend) { call ->
            ran = call.name
            "hello"
        }.run("system", listOf(MedBackMessage.user("what is in a.txt")))
        assertEquals("read_file", ran)
        assertEquals("The file says hello.", run.answer)
        assertEquals(1, run.steps.size)
        assertEquals(2, run.turns)
        assertFalse(run.stopped)
        // The second request must carry the tool result, or the model answered blind. A backend
        // without the native protocol has no tool_call_id to answer, so the result goes back as
        // ordinary context and never as a bare "tool" message.
        val second = backend.seen[1].messages
        assertTrue(second.any { it.role == MedBackMessage.USER && it.content.contains("result of read_file") })
        assertTrue(second.none { it.role == MedBackMessage.TOOL })
    }

    @Test
    fun `a broken turn is repaired once with the parse error`() {
        val backend = Scripted(
            listOf(
                MedBackReply("""{"tool":"read_file","args":{"path":}}"""),
                MedBackReply("""{"tool":"list_dir","args":{"path":"."}}"""),
                MedBackReply("There is one file."),
            )
        )
        var calls = 0
        val run = loop(backend) {
            calls++
            "a.txt"
        }.run("system", listOf(MedBackMessage.user("list")))
        assertEquals(1, calls)
        assertEquals("There is one file.", run.answer)
        val repair = backend.seen[1].messages.last()
        assertEquals(MedBackMessage.USER, repair.role)
        assertTrue(repair.content.contains("could not be read as a tool call"))
    }

    @Test
    fun `a second broken turn is taken as the answer instead of looping`() {
        val backend = Scripted(
            listOf(
                MedBackReply("""{"tool":"nope","args":{}}"""),
                MedBackReply("""{"tool":"still_nope","args":{}}"""),
            )
        )
        var calls = 0
        val run = loop(backend) { calls++; "x" }.run("system", listOf(MedBackMessage.user("hi")))
        assertEquals(0, calls)
        assertTrue(run.answer.contains("still_nope"))
        assertEquals(2, run.turns)
    }

    @Test
    fun `native tool calls are used when the backend supports them`() {
        val backend = Scripted(
            listOf(
                MedBackReply("", listOf(MedBackToolCall("search", """{"query":"TODO"}""", "call_1"))),
                MedBackReply("Found two TODOs."),
            ),
            supportsNativeTools = true,
        )
        val run = loop(backend) { "a.java:1: // TODO" }.run("system", listOf(MedBackMessage.user("find todos")))
        assertEquals("Found two TODOs.", run.answer)
        assertEquals(1, run.steps.size)
        assertEquals("search", run.steps[0].tool)
    }

    @Test
    fun `a native call is ignored on a backend that cannot do them`() {
        val backend = Scripted(
            listOf(
                MedBackReply("", listOf(MedBackToolCall("search", "{}", "call_1"))),
                MedBackReply("I cannot search here."),
            ),
            supportsNativeTools = false,
        )
        var calls = 0
        val run = loop(backend) { calls++; "x" }.run("system", listOf(MedBackMessage.user("find")))
        assertEquals(0, calls)
        assertEquals("I cannot search here.", run.answer)
    }

    @Test
    fun `an executor that throws becomes a tool error, not a dead turn`() {
        val backend = Scripted(
            listOf(
                MedBackReply("""{"tool":"write_file","args":{"path":"a.txt","content":"x"}}"""),
                MedBackReply("I could not write it."),
            )
        )
        val run = loop(backend) { throw IllegalStateException("disk full") }
            .run("system", listOf(MedBackMessage.user("write")))
        assertEquals("I could not write it.", run.answer)
        assertTrue(run.steps[0].result.contains("disk full"))
    }

    @Test
    fun `the loop stops at the step limit and says so`() {
        val backend = Scripted(List(10) { MedBackReply("""{"tool":"list_dir","args":{"path":"."}}""") })
        var calls = 0
        val run = loop(backend, steps = 3) { calls++; "a" }.run("system", listOf(MedBackMessage.user("loop")))
        assertEquals(3, calls)
        assertTrue(run.stopped)
    }

    @Test
    fun `every call is in the audit log`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "medback-audit-" + System.nanoTime())
        dir.mkdirs()
        val audit = MedBackAudit(File(dir, "audit.jsonl"))
        val backend = Scripted(
            listOf(
                MedBackReply("""{"tool":"list_dir","args":{"path":"."}}"""),
                MedBackReply("done"),
            )
        )
        loop(backend, audit) { "a.txt" }.run("system", listOf(MedBackMessage.user("list")))
        val lines = audit.lines()
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("\"tool\":\"list_dir\""))
        assertTrue(lines[0].contains("\"ok\":true"))
    }
    @Test
    fun `a native turn records its calls and answers each one by id`() {
        val backend = Scripted(
            listOf(
                MedBackReply(
                    "",
                    listOf(
                        MedBackToolCall("read_file", "{\"path\":\"a.txt\"}", "call_1"),
                        MedBackToolCall("list_dir", "{\"path\":\".\"}", "call_2"),
                    ),
                ),
                MedBackReply("Both done."),
            ),
            supportsNativeTools = true,
        )
        val ran = ArrayList<String>()
        val run = loop(backend) { call ->
            ran.add(call.name)
            "ok " + call.name
        }.run("system", listOf(MedBackMessage.user("look")))
        assertEquals(listOf("read_file", "list_dir"), ran)
        assertEquals("Both done.", run.answer)

        val second = backend.seen[1].messages
        val assistant = second.last { it.role == MedBackMessage.ASSISTANT }
        assertEquals(listOf("call_1", "call_2"), assistant.toolCalls.map { it.id })
        val results = second.filter { it.role == MedBackMessage.TOOL }
        assertEquals(2, results.size)
        assertEquals(listOf("call_1", "call_2"), results.map { it.toolCallId })
        // The whole conversation the loop hands back is valid for a strict provider.
        MedBackWire.validate(second)
    }

    @Test
    fun `a provider that sends no id still produces a valid conversation`() {
        val backend = Scripted(
            listOf(
                MedBackReply("", listOf(MedBackToolCall("read_file", "{}", null))),
                MedBackReply("Done."),
            ),
            supportsNativeTools = true,
        )
        loop(backend) { "ok" }.run("system", listOf(MedBackMessage.user("look")))
        val second = backend.seen[1].messages
        val assistant = second.last { it.role == MedBackMessage.ASSISTANT }
        val id = assistant.toolCalls.single().id
        assertTrue("a generated id is never blank", !id.isNullOrBlank())
        assertEquals(id, second.last { it.role == MedBackMessage.TOOL }.toolCallId)
        MedBackWire.validate(second)
    }

}
