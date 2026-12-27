package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.abdurazaaqmohammed.agent.AgentClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hosted backend: the shape it sends, the shape it reads, and the wire it really uses. */
class RemoteBackendTest {

    @Test
    fun `the request carries the system prompt and the history in order`() {
        var sent: JsonArray? = null
        val backend = RemoteBackend("https://api.openai.com/v1", "gpt-4o-mini") { messages, _ ->
            sent = messages
            JsonObject().apply { addProperty("content", "ok") }
        }
        backend.chat(
            MedBackRequest(
                "you are MedBack",
                listOf(MedBackMessage.user("hello"), MedBackMessage.assistant("hi")),
                MedBackTools.catalog(),
            )
        )
        val messages = sent!!
        assertEquals(3, messages.size())
        assertEquals("system", messages[0].asJsonObject.get("role").asString)
        assertEquals("you are MedBack", messages[0].asJsonObject.get("content").asString)
        assertEquals("user", messages[1].asJsonObject.get("role").asString)
        assertEquals("assistant", messages[2].asJsonObject.get("role").asString)
    }

    @Test
    fun `tools go out only when the provider takes them`() {
        var toolsSeen: JsonArray? = null
        val keyed = RemoteBackend("https://api.openai.com/v1", "gpt-4o-mini") { _, tools ->
            toolsSeen = tools
            JsonObject().apply { addProperty("content", "ok") }
        }
        assertTrue(keyed.supportsNativeTools)
        keyed.chat(MedBackRequest("s", listOf(MedBackMessage.user("u")), MedBackTools.catalog()))
        assertEquals(12, toolsSeen!!.size())
        assertEquals("function", toolsSeen!![0].asJsonObject.get("type").asString)
        assertEquals("read_file", toolsSeen!![1].asJsonObject.getAsJsonObject("function").get("name").asString)

        val free = RemoteBackend("https://text.pollinations.ai/openai", "openai-fast") { _, tools ->
            toolsSeen = tools
            JsonObject().apply { addProperty("content", "ok") }
        }
        assertFalse(free.supportsNativeTools)
        toolsSeen = null
        free.chat(MedBackRequest("s", listOf(MedBackMessage.user("u")), MedBackTools.catalog()))
        assertEquals("a free endpoint gets no tool list", null, toolsSeen)
    }

    @Test
    fun `native tool calls are read back as calls`() {
        val reply = JsonParser.parseString(
            "{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"call_9\",\"type\":\"function\",\"function\":{\"name\":\"apply_patch\",\"arguments\":\"{\\\"path\\\":\\\"a\\\"}\"}}]}"
        ).asJsonObject
        val parsed = RemoteBackend.parse(reply)
        assertEquals("", parsed.text)
        assertEquals(1, parsed.toolCalls.size)
        assertEquals("apply_patch", parsed.toolCalls[0].name)
        assertEquals("call_9", parsed.toolCalls[0].id)
        assertEquals("{\"path\":\"a\"}", parsed.toolCalls[0].argumentsJson)
    }

    @Test
    fun `a plain answer is text with no calls`() {
        val reply = JsonParser.parseString("{\"role\":\"assistant\",\"content\":\"done\"}").asJsonObject
        val parsed = RemoteBackend.parse(reply)
        assertEquals("done", parsed.text)
        assertTrue(parsed.toolCalls.isEmpty())
    }

    @Test
    fun `the real client sends the tool list on the wire and the loop runs it`() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
                    .setBody(
                        "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[" +
                            "{\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"list_dir\",\"arguments\":\"{\\\"path\\\":\\\".\\\"}\"}}]}}]}"
                    )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json")
                    .setBody("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"There is one file.\"}}]}")
            )
            val client = AgentClient(server.url("/v1").toString(), "test-key", "test-model")
            val backend = RemoteBackend.hosted(client, "test-model")
            assertTrue(backend.supportsNativeTools)

            var ran = ""
            val run = MedBackLoop(backend, MedBackTools.catalog(), { call ->
                ran = call.name
                "a.txt  3b"
            }).run("system", listOf(MedBackMessage.user("what is here")))

            assertEquals("list_dir", ran)
            assertEquals("There is one file.", run.answer)

            val first = server.takeRequest()
            assertEquals("/v1/chat/completions", first.path)
            val body = JsonParser.parseString(first.body.readUtf8()).asJsonObject
            assertNotNull("tools must be on the wire for a keyed provider", body.get("tools"))
            assertEquals(12, body.getAsJsonArray("tools").size())
            assertTrue(first.getHeader("Authorization")!!.startsWith("Bearer "))

            val second = server.takeRequest()
            val secondBody = JsonParser.parseString(second.body.readUtf8()).asJsonObject
            val messages = secondBody.getAsJsonArray("messages")
            val last = messages[messages.size() - 1].asJsonObject
            assertEquals("tool", last.get("role").asString)
            assertTrue(last.get("content").asString.contains("a.txt"))
            // The regression OpenRouter rejected: a tool message must answer a call by id, and the
            // assistant turn it answers must be in the same request with that id on it.
            assertEquals("c1", last.get("tool_call_id").asString)
            val assistant = messages.first { it.asJsonObject.get("role").asString == "assistant" }.asJsonObject
            val call = assistant.getAsJsonArray("tool_calls")[0].asJsonObject
            assertEquals("c1", call.get("id").asString)
            assertEquals("list_dir", call.getAsJsonObject("function").get("name").asString)
        } finally {
            server.shutdown()
        }
    }
    @Test
    fun `a tool message with no id is refused before it reaches the network`() {
        var posted = 0
        val backend = RemoteBackend("https://api.openai.com/v1", "gpt-4o-mini") { _, _ ->
            posted++
            JsonObject().apply { addProperty("content", "ok") }
        }
        val broken = MedBackRequest(
            "s",
            listOf(
                MedBackMessage.user("go"),
                MedBackMessage.assistantWithCalls("", listOf(MedBackToolCall("read_file", "{}", "call_1"))),
                MedBackMessage.tool("read_file", "hello", null),
            ),
            MedBackTools.catalog(),
        )
        val failure = runCatching { backend.chat(broken) }.exceptionOrNull()
        assertTrue("it must fail as a build error", failure is IllegalStateException)
        assertTrue(failure!!.message!!.contains("tool_call_id"))
        assertEquals("nothing may go on the wire", 0, posted)
    }

    @Test
    fun `a result for a call that is not open is refused`() {
        val request = MedBackRequest(
            "s",
            listOf(
                MedBackMessage.assistantWithCalls("", listOf(MedBackToolCall("read_file", "{}", "call_1"))),
                MedBackMessage.tool("read_file", "hello", "call_1"),
                MedBackMessage.tool("read_file", "hello again", "call_1"),
            ),
            MedBackTools.catalog(),
        )
        val failure = runCatching { MedBackWire.validate(request.messages) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(failure!!.message!!.contains("answers no call"))
    }

    @Test
    fun `a free provider never receives a tool message`() {
        var sent: JsonArray? = null
        val backend = RemoteBackend("https://text.pollinations.ai/openai", "openai-fast") { messages, _ ->
            sent = messages
            JsonObject().apply { addProperty("content", "ok") }
        }
        backend.chat(
            MedBackRequest(
                "s",
                listOf(
                    MedBackMessage.user("go"),
                    MedBackMessage.assistant("{\"tool\":\"read_file\",\"args\":{}}"),
                    MedBackMessage.tool("read_file", "hello", null),
                ),
                MedBackTools.catalog(),
            )
        )
        val roles = sent!!.map { it.asJsonObject.get("role").asString }
        assertFalse("no bare tool messages on a free endpoint", roles.contains("tool"))
        assertEquals(listOf("system", "user", "assistant", "user"), roles)
    }

}
