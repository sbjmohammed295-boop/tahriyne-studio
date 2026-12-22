package io.github.abdurazaaqmohammed.medback

/**
 * The pieces MedBack passes around: one message, one tool, one call, one request, one reply.
 *
 * Plain data with no Android and no network, so the loop and the protocol can be tested on a
 * desk without a phone.
 */
data class MedBackMessage(val role: String, val content: String) {
    companion object {
        const val SYSTEM = "system"
        const val USER = "user"
        const val ASSISTANT = "assistant"
        const val TOOL = "tool"

        fun user(text: String) = MedBackMessage(USER, text)
        fun assistant(text: String) = MedBackMessage(ASSISTANT, text)

        /** What a tool answered, framed so the model can tell it from something the user said. */
        fun tool(name: String, result: String) = MedBackMessage(TOOL, "result of " + name + ":\n" + result)
    }
}

/** One tool as the model sees it. [params] is a compact one-line schema, not a JSON Schema blob. */
data class MedBackTool(val name: String, val summary: String, val params: String) {
    fun line(): String = "- " + name + "(" + params + "): " + summary
}

/** A call the model asked for. [argumentsJson] is kept raw so a bad call can be reported back as it came. */
data class MedBackToolCall(val name: String, val argumentsJson: String, val id: String? = null)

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
