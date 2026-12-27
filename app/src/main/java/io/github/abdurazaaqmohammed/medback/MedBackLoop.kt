package io.github.abdurazaaqmohammed.medback

/**
 * The agent loop: ask the model, run what it asked for, hand the result back, stop when it answers.
 *
 * <p>It does not know or care which backend it is talking to. A hosted model may answer with
 * native tool calls; a local one answers with the JSON object from [MedBackProtocol]. Both end in
 * the same place: a tool runs, its result goes back, and the model gets another turn.</p>
 *
 * <p>Two limits keep a weak model from looping forever: [maxSteps] turns, and a single repair
 * retry per broken turn before its text is taken as the answer.</p>
 */
class MedBackLoop(
    private val backend: MedBackBackend,
    private val tools: List<MedBackTool>,
    private val executor: (MedBackToolCall) -> String,
    private val maxSteps: Int = 8,
    private val audit: MedBackAudit? = null,
    private val maxTokens: Int = 1024,
) {

    /** Java-friendly constructor: the app's chat screen is Java and should not juggle Kotlin lambdas. */
    constructor(
        backend: MedBackBackend,
        tools: List<MedBackTool>,
        executor: java.util.function.Function<MedBackToolCall, String>,
        maxSteps: Int,
        audit: MedBackAudit?,
    ) : this(backend, tools, { call -> executor.apply(call) }, maxSteps, audit)

    data class Step(val tool: String, val argumentsJson: String, val result: String)

    data class Run(val answer: String, val steps: List<Step>, val turns: Int, val stopped: Boolean)

    @JvmOverloads
    fun run(
        systemPrompt: String,
        history: List<MedBackMessage>,
        onToken: ((String) -> Unit)? = null,
        onTool: ((MedBackToolCall, String) -> Unit)? = null,
    ): Run {
        val messages = ArrayList(history)
        val steps = ArrayList<Step>()
        val known = tools.map { it.name }.toSet()
        var repaired = false
        var turns = 0
        var lastText = ""

        while (turns < maxSteps) {
            turns++
            // The conversation is checked against the protocol before every request: a tool result
            // with no call id is a bug here, and it should stop the turn, not become a provider 400.
            if (backend.supportsNativeTools) MedBackWire.validate(messages)
            // A copy: a backend that keeps the request must not see the messages this loop adds later.
            val reply = backend.chat(MedBackRequest(systemPrompt, messages.toList(), tools, maxTokens), onToken)
            lastText = reply.text
            val native = backend.supportsNativeTools && reply.toolCalls.isNotEmpty()
            val calls: List<MedBackToolCall>
            if (native) {
                // Every call needs an id before it can be answered: the provider normally sends
                // one, and when it does not, the id is made here and travels back in the assistant
                // turn below, so the tool results that follow always have something to point at.
                calls = withIds(reply.toolCalls, turns)
                // The assistant turn is recorded with its calls, not just its text: the request
                // that follows carries it back, and a tool result without it answers nothing.
                messages.add(MedBackMessage.assistantWithCalls(reply.text, calls))
            } else {
                when (val turn = MedBackProtocol.parse(reply.text, known)) {
                    is MedBackProtocol.Turn.Prose -> return Run(turn.text, steps, turns, false)
                    is MedBackProtocol.Turn.Invalid -> {
                        if (repaired) {
                            // Second failure: it is trying to answer, so take the text as the answer.
                            return Run(turn.text.trim(), steps, turns, false)
                        }
                        repaired = true
                        messages.add(MedBackMessage.assistant(turn.text))
                        messages.add(MedBackMessage.user(MedBackProtocol.repairPrompt(turn.error)))
                        continue
                    }
                    is MedBackProtocol.Turn.Call -> {
                        calls = listOf(turn.call)
                        messages.add(MedBackMessage.assistant(turn.call.let {
                            "{\"tool\":\"" + it.name + "\",\"args\":" + it.argumentsJson + "}"
                        }))
                    }
                }
            }
            repaired = false
            for (call in calls) {
                val result = try {
                    executor(call)
                } catch (error: Throwable) {
                    "error: " + (error.message ?: error.javaClass.simpleName)
                }
                audit?.record(call.name, call.argumentsJson, result)
                steps.add(Step(call.name, call.argumentsJson, result))
                onTool?.invoke(call, result)
                if (native) {
                    messages.add(MedBackMessage.tool(call.name, result, call.id))
                } else {
                    // No native protocol on this backend: the result goes back as context, never as
                    // a "tool" message with no id to answer.
                    messages.add(MedBackMessage.user("result of " + call.name + ":\n" + result))
                }
            }
        }
        return Run(lastText.trim(), steps, turns, true)
    }

    private companion object {
        /**
         * One id per call, unique inside the turn: the provider's own when it sent one, a generated
         * one otherwise, and a suffix when a provider repeats an id (which would make two results
         * point at the same call).
         */
        fun withIds(calls: List<MedBackToolCall>, turn: Int): List<MedBackToolCall> {
            val used = HashSet<String>()
            val out = ArrayList<MedBackToolCall>(calls.size)
            for ((index, call) in calls.withIndex()) {
                var id = call.id?.takeIf { it.isNotBlank() } ?: "call_" + turn + "_" + (index + 1)
                if (!used.add(id)) {
                    var suffix = 2
                    while (!used.add(id + "_" + suffix)) suffix++
                    id = id + "_" + suffix
                }
                out.add(call.withId(id))
            }
            return out
        }
    }
}
