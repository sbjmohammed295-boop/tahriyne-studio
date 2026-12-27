package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.abdurazaaqmohammed.agent.AgentClient
import io.github.abdurazaaqmohammed.agent.ProviderCatalog
import io.github.abdurazaaqmohammed.agent.ProviderRequestPolicy

/**
 * The hosted side: any OpenAI-compatible chat/completions endpoint.
 *
 * <p>It sends the same conversation the app already sends, through [AgentClient], so the free
 * providers keep their pacing, their single request in flight and their one retry. What is new is
 * the shape it answers in: text plus tool calls, behind the same interface the local model will
 * implement.</p>
 *
 * <p>Streaming: AgentClient reads the whole reply, so [onToken] is called once with the finished
 * text. The interface is ready for a streaming transport; this one does not pretend to have it.</p>
 */
class RemoteBackend(
    private val baseUrl: String,
    val model: String,
    private val transport: MedBackTransport,
) : MedBackBackend {

    /** What actually goes on the wire. A test stands in for it; the app passes an [AgentClient]. */
    fun interface MedBackTransport {
        fun post(messages: JsonArray, tools: JsonArray?): JsonObject
    }

    override val id: String = "hosted:" + model

    /**
     * Native tool calls only where the provider takes tools at all. The free shared endpoints
     * reject a request that carries them, which is exactly what 2.8 got wrong.
     */
    override val supportsNativeTools: Boolean
        get() = ProviderRequestPolicy.sendsTools(ProviderRequestPolicy.isFreeProvider(baseUrl))

    /**
     * A conservative budget, not a vendor figure: enough to decide when history must be trimmed,
     * small enough that a wrong guess only means trimming early.
     */
    override val contextTokens: Int
        get() = if (ProviderRequestPolicy.isFreeProvider(baseUrl)) 8_192 else 32_768

    override fun chat(request: MedBackRequest, onToken: ((String) -> Unit)?): MedBackReply {
        val nativeTools = supportsNativeTools
        // The rules are checked here, once, before a single byte goes out: a tool message without
        // its call id is a bug in this app, not something to discover from a provider's 400.
        if (nativeTools) MedBackWire.validate(request.messages)
        val messages = JsonArray()
        if (request.systemPrompt.isNotBlank()) {
            messages.add(JsonObject().apply {
                addProperty("role", MedBackMessage.SYSTEM)
                addProperty("content", request.systemPrompt)
            })
        }
        for (message in request.messages) {
            messages.add(JsonObject().apply {
                if (!nativeTools && message.role == MedBackMessage.TOOL) {
                    // Without the native protocol there is no tool_call_id to answer, and a bare
                    // "tool" message is either refused or silently mis-associated. Send the result
                    // as plain context instead, the same shape the on-device model sees.
                    addProperty("role", MedBackMessage.USER)
                } else {
                    addProperty("role", message.role)
                }
                addProperty("content", message.content)
                if (nativeTools && message.toolCalls.isNotEmpty()) {
                    add("tool_calls", openAiCalls(message.toolCalls))
                }
                if (nativeTools && message.role == MedBackMessage.TOOL) {
                    addProperty("tool_call_id", message.toolCallId)
                }
            })
        }
        val tools = if (supportsNativeTools && request.tools.isNotEmpty()) openAiTools(request.tools) else null
        val message = transport.post(messages, tools)
        val reply = parse(message)
        if (onToken != null && reply.text.isNotEmpty()) onToken(reply.text)
        return reply
    }

    /** The assistant's calls in the shape an OpenAI-compatible endpoint expects. */
    fun openAiCalls(calls: List<MedBackToolCall>): JsonArray {
        val array = JsonArray()
        for (call in calls) {
            array.add(JsonObject().apply {
                addProperty("id", call.id)
                addProperty("type", "function")
                add("function", JsonObject().apply {
                    addProperty("name", call.name)
                    addProperty("arguments", call.argumentsJson)
                })
            })
        }
        return array
    }

    /** The tool list in the shape an OpenAI-compatible endpoint expects. */
    fun openAiTools(tools: List<MedBackTool>): JsonArray {
        val array = JsonArray()
        for (tool in tools) {
            val parameters = JsonObject().apply {
                addProperty("type", "object")
                add("properties", JsonObject())
                addProperty("additionalProperties", true)
            }
            array.add(JsonObject().apply {
                addProperty("type", "function")
                add("function", JsonObject().apply {
                    addProperty("name", tool.name)
                    addProperty("description", tool.summary + " Arguments: " + tool.params)
                    add("parameters", parameters)
                })
            })
        }
        return array
    }

    companion object {

        /** The app's own route: the existing client, with its free-provider policy intact. */
        fun hosted(client: AgentClient, model: String): RemoteBackend =
            RemoteBackend(client.baseUrl, model) { messages, tools -> client.chat(messages, tools) }

        /** Reads one assistant message into text plus tool calls, tolerating either being absent. */
        fun parse(message: JsonObject): MedBackReply {
            val text = message.get("content")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
            val calls = ArrayList<MedBackToolCall>()
            val array = message.getAsJsonArray("tool_calls")
            if (array != null) {
                for (element in array) {
                    if (!element.isJsonObject) continue
                    val call = element.asJsonObject
                    val function = call.getAsJsonObject("function") ?: continue
                    val name = function.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                    val arguments = function.get("arguments")
                    val raw = when {
                        arguments == null || arguments.isJsonNull -> "{}"
                        arguments.isJsonPrimitive -> arguments.asString
                        else -> arguments.toString()
                    }
                    val id = call.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                    calls.add(MedBackToolCall(name, raw, id))
                }
            }
            return MedBackReply(text, calls, message.toString())
        }

        /** For a settings screen or a test: which provider this URL belongs to, or null. */
        fun providerOf(baseUrl: String): ProviderCatalog.Provider? = ProviderCatalog.byUrl(baseUrl)

        /** Kept so a caller can check a hand-written JSON string without a JsonParser import. */
        fun parseJson(raw: String) = JsonParser.parseString(raw)
    }
}
