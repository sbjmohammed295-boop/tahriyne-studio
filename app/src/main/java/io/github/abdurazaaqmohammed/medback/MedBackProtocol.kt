package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * The text tool protocol: how the tools are described to a model that has no native tool calling,
 * and how its answer is read back.
 *
 * One JSON object per turn, nothing around it. A model that wraps the object in prose or in a
 * code fence is answered once with the parse error; if it still cannot produce the object, its
 * text is taken as the answer, which is what it meant anyway.
 */
object MedBackProtocol {

    const val OBJECT_KEY = "tool"
    const val ARGS_KEY = "args"

    /** The part of the system prompt that teaches the protocol. Kept short: small models lose long rules. */
    fun rules(): String = buildString {
        append("Answer with exactly one JSON object and nothing else when you want a tool:\n")
        append("{\"tool\":\"name\",\"args\":{...}}\n")
        append("One tool per turn. No prose before or after it, no code fence. The result comes back to you, then you either call the next tool or answer the user in plain text.\n")
        append("When you have the answer, write it as normal text with no JSON in it.\n")
        append("If a tool fails, read the error and fix the call instead of repeating it unchanged.\n")
    }

    /** The compact tool block. One line per tool; the model reads this, not a JSON Schema. */
    fun toolBlock(tools: List<MedBackTool>): String {
        val sb = StringBuilder("Tools, as name(args): what it does\n")
        for (tool in tools) sb.append(tool.line()).append('\n')
        return sb.toString()
    }

    sealed class Turn {
        data class Call(val call: MedBackToolCall) : Turn()
        data class Prose(val text: String) : Turn()

        /** Starts like an object but cannot be read as one. [error] goes back to the model verbatim. */
        data class Invalid(val text: String, val error: String) : Turn()
    }

    /** What the loop sends after a broken turn: the error, and the shape again. */
    fun repairPrompt(error: String): String = buildString {
        append("That reply could not be read as a tool call: ").append(error).append('\n')
        append("Send exactly one JSON object like {\"tool\":\"name\",\"args\":{...}} and nothing else, ")
        append("or answer in plain text if you are done.")
    }

    /**
     * Reads one model turn. Only a reply that begins with { is treated as an attempted tool call;
     * anything else is prose, which is the model answering.
     */
    fun parse(text: String, known: Set<String>): Turn {
        val trimmed = stripFence(text).trim()
        if (trimmed.isEmpty()) return Turn.Invalid(text, "the reply was empty")
        if (!trimmed.startsWith("{")) return Turn.Prose(trimmed)
        val json = try {
            JsonParser.parseString(trimmed)
        } catch (error: Exception) {
            return Turn.Invalid(text, "not valid JSON (" + (error.message ?: "parse error") + ")")
        }
        if (!json.isJsonObject) return Turn.Invalid(text, "the reply is not a JSON object")
        val root: JsonObject = json.asJsonObject
        val name = root.get(OBJECT_KEY)
        if (name == null || !name.isJsonPrimitive) {
            return Turn.Invalid(text, "the object has no \"" + OBJECT_KEY + "\" string")
        }
        val tool = name.asString.trim()
        if (tool.isEmpty()) return Turn.Invalid(text, "\"" + OBJECT_KEY + "\" is empty")
        if (known.isNotEmpty() && tool !in known) {
            return Turn.Invalid(text, "there is no tool called \"" + tool + "\"; use one from the list")
        }
        val args = root.get(ARGS_KEY)
        val argsJson = when {
            args == null -> "{}"
            args.isJsonObject -> args.toString()
            else -> return Turn.Invalid(text, "\"" + ARGS_KEY + "\" must be a JSON object")
        }
        return Turn.Call(MedBackToolCall(tool, argsJson))
    }

    /** A fence around the whole reply is a formatting habit, not a different answer. */
    private fun stripFence(text: String): String {
        val t = text.trim()
        if (!t.startsWith("```")) return t
        val firstLine = t.indexOf('\n')
        if (firstLine < 0) return t
        val end = t.lastIndexOf("```")
        if (end <= firstLine) return t
        return t.substring(firstLine + 1, end).trim()
    }
}
