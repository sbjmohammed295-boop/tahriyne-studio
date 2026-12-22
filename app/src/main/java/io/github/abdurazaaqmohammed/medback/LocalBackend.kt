package io.github.abdurazaaqmohammed.medback

import java.io.File

/**
 * The model on the phone, through llama.cpp.
 *
 * <p>Native tool calls are off by design: a 0.8B or 2B model cannot be trusted with them, so this
 * backend answers through the same JSON text protocol as a free hosted provider and the loop reads
 * it the same way.</p>
 *
 * <p>The native side is four prebuilt libraries (libllama, libggml, libggml-base, libggml-cpu) plus
 * the small bridge in cpp/medback_llama.cpp. When the library is not in the build, [available] says
 * so and nothing pretends to run a model.</p>
 */
class LocalBackend @JvmOverloads constructor(
    private val model: MedBackModel,
    private val modelFile: File,
    private val nCtx: Int = 2048,
    private val threads: Int = 4,
    private val temperature: Float = 0.7f,
    private val topP: Float = 0.9f,
    private val topK: Int = 40,
) : MedBackBackend {

    override val id: String = "local:" + model.id

    /** A phone model answers with the JSON protocol, never with native tool calls. */
    override val supportsNativeTools: Boolean = false

    override val contextTokens: Int = nCtx

    private var handle: Long = 0L

    /** Loads the model once. Returns null on success, or the reason it could not load. */
    fun load(): String? {
        if (!available()) return "the local model library is not in this build"
        if (!modelFile.isFile) return "the model is not downloaded yet"
        if (handle != 0L) return null
        handle = nativeLoad(modelFile.absolutePath, nCtx, threads)
        return if (handle == 0L) nativeLastError().ifBlank { "the model could not be loaded" } else null
    }

    fun close() {
        if (handle != 0L) {
            nativeFree(handle)
            handle = 0L
        }
    }

    override fun chat(request: MedBackRequest, onToken: ((String) -> Unit)?): MedBackReply {
        if (handle == 0L) {
            val refused = load()
            if (refused != null) throw IllegalStateException(refused)
        }
        val sink = if (onToken == null) null else TokenSink { piece -> onToken.invoke(piece) }
        val text = nativeGenerate(
            handle,
            buildPrompt(request),
            request.maxTokens,
            temperature,
            topP,
            topK,
            sink,
        )
        return MedBackReply(text, emptyList(), text)
    }

    /** The piece callback the native loop calls while it is still generating. */
    fun interface TokenSink {
        fun onToken(piece: String)
    }

    private external fun nativeLoad(path: String, nCtx: Int, threads: Int): Long
    private external fun nativeFree(handle: Long)
    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        sink: TokenSink?,
    ): String
    private external fun nativeLastError(): String

    companion object {
        private const val LIBRARY = "medback_llama"

        @Volatile
        private var loaded: Boolean? = null

        /** True when the native bridge is in this build. Never throws. */
        fun available(): Boolean {
            loaded?.let { return it }
            val ok = try {
                System.loadLibrary(LIBRARY)
                true
            } catch (error: Throwable) {
                false
            }
            loaded = ok
            return ok
        }

        /**
         * The prompt in the chat format the pinned models are trained on (ChatML: im_start and
         * im_end around each turn). One place, so a second model family is a change here and not
         * in the loop.
         */
        fun buildPrompt(request: MedBackRequest): String {
            val sb = StringBuilder()
            if (request.systemPrompt.isNotBlank()) {
                sb.append("<|im_start|>system\n").append(request.systemPrompt.trim()).append("<|im_end|>\n")
            }
            for (message in request.messages) {
                val role = when (message.role) {
                    MedBackMessage.SYSTEM -> "system"
                    MedBackMessage.ASSISTANT -> "assistant"
                    MedBackMessage.TOOL -> "user"   // a tool result is context for the model, not a turn of its own
                    else -> "user"
                }
                sb.append("<|im_start|>").append(role).append('\n')
                    .append(message.content.trim()).append("<|im_end|>\n")
            }
            sb.append("<|im_start|>assistant\n")
            return sb.toString()
        }
    }
}
