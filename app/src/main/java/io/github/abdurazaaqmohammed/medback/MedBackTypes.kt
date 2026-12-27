package io.github.abdurazaaqmohammed.medback

/**
 * The pieces MedBack passes around: one message, one tool, one call, one request, one reply.
 *
 * Plain data with no Android and no network, so the loop and the protocol can be tested on a
 * desk without a phone.
 */
data class MedBackMessage @JvmOverloads constructor(
    val role: String,
    val content: String,
    /**
     * The calls the assistant asked for in this turn, in the order it asked for them. Only an
     * assistant message carries them, and every one of them has an id.
     */
    val toolCalls: List<MedBackToolCall> = emptyList(),
    /**
     * On a tool message: the id of the call it answers. The OpenAI-compatible protocol requires it,
     * and OpenRouter rejects the whole request without it.
     */
    val toolCallId: String? = null,
) {
    companion object {
        const val SYSTEM = "system"
        const val USER = "user"
        const val ASSISTANT = "assistant"
        const val TOOL = "tool"

        fun user(text: String) = MedBackMessage(USER, text)
        fun assistant(text: String) = MedBackMessage(ASSISTANT, text)

        /** The assistant turn that asked for tools: its text (may be empty) plus the calls. */
        fun assistantWithCalls(text: String, calls: List<MedBackToolCall>) =
            MedBackMessage(ASSISTANT, text, toolCalls = calls)

        /** What a tool answered, framed so the model can tell it from something the user said. */
        fun tool(name: String, result: String, callId: String? = null) =
            MedBackMessage(TOOL, "result of " + name + ":\n" + result, toolCallId = callId)
    }
}

/** One tool as the model sees it. [params] is a compact one-line schema, not a JSON Schema blob. */
data class MedBackTool(val name: String, val summary: String, val params: String) {
    fun line(): String = "- " + name + "(" + params + "): " + summary
}

/** A call the model asked for. [argumentsJson] is kept raw so a bad call can be reported back as it came. */
data class MedBackToolCall(val name: String, val argumentsJson: String, val id: String? = null) {
    /** The same call with an id, for a provider that answered without one. */
    fun withId(newId: String): MedBackToolCall = copy(id = newId)
}

/**
 * The protocol rules, checked before anything goes on the wire.
 *
 * <p>A request that breaks them is a bug in this app, not a provider error to report to the user:
 * a `tool` message without a non-empty `tool_call_id`, or one whose id matches no call in the
 * assistant turn before it, is refused here instead of costing a round trip and a 400.</p>
 */
object MedBackWire {

    /** True when this backend speaks the native tool protocol on the wire. */
    fun native(backend: MedBackBackend): Boolean = backend.supportsNativeTools

    /**
     * Throws [IllegalStateException] naming the offending message when the array is not a valid
     * OpenAI-compatible conversation. Does nothing for a conversation with no tool messages.
     */
    fun validate(messages: List<MedBackMessage>) {
        var open = LinkedHashSet<String>()
        for (index in messages.indices) {
            val message = messages[index]
            when (message.role) {
                MedBackMessage.ASSISTANT -> {
                    open = LinkedHashSet()
                    for (call in message.toolCalls) {
                        val id = call.id
                        if (id.isNullOrBlank()) {
                            throw IllegalStateException(
                                "messages[$index]: assistant tool call '${call.name}' has no id"
                            )
                        }
                        if (!open.add(id)) {
                            throw IllegalStateException("messages[$index]: duplicate tool call id '$id'")
                        }
                    }
                }
                MedBackMessage.TOOL -> {
                    val id = message.toolCallId
                    if (id.isNullOrBlank()) {
                        throw IllegalStateException("messages[$index]: tool result has no tool_call_id")
                    }
                    if (!open.remove(id)) {
                        throw IllegalStateException(
                            "messages[$index]: tool_call_id '$id' answers no call in the assistant turn before it"
                        )
                    }
                }
                else -> open = LinkedHashSet()
            }
        }
    }
}

data class MedBackRequest(
    val systemPrompt: String,
    val messages: List<MedBackMessage>,
    val tools: List<MedBackTool>,
    val maxTokens: Int = 1024,
)

data class MedBackReply(
    val text: String,
    val toolCalls: List<MedBackToolCall> = emptyList(),
    val raw: String = "",
)

/**
 * One model behind one shape. The hosted OpenAI-compatible route and the on-device llama.cpp
 * route both answer through this, so the loop never learns which one it is talking to.
 */
interface MedBackBackend {
    val id: String

    /** False for the small local models: a 2B model cannot be trusted with native tool calls. */
    val supportsNativeTools: Boolean

    /** A conservative budget for prompt plus answer, used to decide when to trim history. */
    val contextTokens: Int

    /**
     * One turn. [onToken] receives text as it arrives when the backend can stream; a backend that
     * cannot stream calls it once with the whole answer, so callers never need two code paths.
     */
    fun chat(request: MedBackRequest, onToken: ((String) -> Unit)? = null): MedBackReply
}
