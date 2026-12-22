package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * The twelve tools a phone-sized model gets, and the code that runs them.
 *
 * Deliberately small. The hosted side keeps the app's 78 tools through the MCP registry; the
 * local model gets the ones a 0.8B or 2B model can actually choose between, described in one line
 * each so the tool block stays inside its context.
 *
 * Every path goes through MedBackWorkspace, so the agent cannot write outside the project or
 * touch a signing key, whatever the model asks for.
 */
object MedBackTools {

    fun catalog(): List<MedBackTool> = listOf(
        MedBackTool("list_dir", "list a folder in the project", "path=\".\""),
        MedBackTool("read_file", "read lines of a file", "path, from=1, to=200"),
        MedBackTool("search", "find text in project files", "query, path=\".\""),
        MedBackTool("write_file", "write a whole file, snapshot taken first", "path, content"),
        MedBackTool("apply_patch", "replace one exact occurrence in a file", "path, find, replace"),
        MedBackTool("build_apk", "build the project into an APK", "task=\"assembleDebug\""),
        MedBackTool("sign_apk", "sign the built APK with the app's own signer", "path"),
        MedBackTool("get_build_errors", "the last build errors, verbatim", "none"),
        MedBackTool("undo_last", "put back the last file MedBack wrote", "none"),
        MedBackTool("ask_user", "ask him one question and wait for the answer", "question"),
        MedBackTool("note_save", "remember something for later", "title, body"),
        MedBackTool("note_search", "find something remembered earlier", "query"),
    )

    fun names(): Set<String> = catalog().map { it.name }.toSet()
}

/**
 * What the build, the signer and the user do while the agent waits.
 *
 * Stage 0 defines the seam and nothing behind it: the phone build pipeline is wired in stage 1,
 * and until then these answer "not available" rather than pretending a build happened.
 */
interface MedBackDevice {
    fun build(task: String): String
    fun sign(path: String): String
    fun buildErrors(): String
    fun ask(question: String): String
}

/** The honest default: the loop works, the device side is not connected yet. */
object MedBackDeviceUnavailable : MedBackDevice {
    private const val NO = "not available in this build yet: the device side is wired in the next stage"
    override fun build(task: String) = NO
    override fun sign(path: String) = NO
    override fun buildErrors() = NO
    override fun ask(question: String) = NO
}

/** Runs one tool call and answers with text the model can read. Never throws at the loop. */
class MedBackToolHost(
    private val workspace: MedBackWorkspace,
    private val memory: MedBackMemory,
    private val audit: MedBackAudit? = null,
    private val device: MedBackDevice = MedBackDeviceUnavailable,
    private val packageName: String? = null,
) {

    fun execute(call: MedBackToolCall): String = try {
        val args = parse(call.argumentsJson)
        when (call.name) {
            "list_dir" -> listDir(args.string("path", "."))
            "read_file" -> workspace.read(
                args.string("path", ""),
                args.int("from", 1),
                args.int("to", 200),
            )
            "search" -> search(args.string("query", ""), args.string("path", "."))
            "write_file" -> {
                val written = workspace.write(args.string("path", ""), args.string("content", ""))
                memory.appendEdit(written.path, written.diff)
                "wrote " + written.path + "\n" + written.diff
            }
            "apply_patch" -> applyPatch(args.string("path", ""), args.string("find", ""), args.string("replace", ""))
            "build_apk" -> device.build(args.string("task", "assembleDebug"))
            "sign_apk" -> device.sign(args.string("path", ""))
            "get_build_errors" -> device.buildErrors()
            "undo_last" -> workspace.undoLast()?.let { "restored " + it } ?: "nothing to undo"
            "ask_user" -> device.ask(args.string("question", ""))
            "note_save" -> {
                memory.saveNote(packageName, args.string("title", "note"), args.string("body", ""))
                "saved"
            }
            "note_search" -> {
                val found = memory.topNotes(args.string("query", ""), packageName, null, null, 5)
                if (found.isEmpty()) "nothing remembered about that" else found.joinToString("\n\n") { it.source + ":\n" + it.text }
            }
            else -> "error: there is no tool called " + call.name
        }
    } catch (refused: MedBackSecurityException) {
        audit?.record(call.name, call.argumentsJson, refused.message ?: "refused", false)
        "refused: " + (refused.message ?: "not allowed")
    } catch (error: Throwable) {
        audit?.record(call.name, call.argumentsJson, error.message ?: error.javaClass.simpleName, false)
        "error: " + (error.message ?: error.javaClass.simpleName)
    }

    private fun listDir(path: String): String {
        val dir = workspace.resolve(path)
        if (!dir.isDirectory) throw MedBackSecurityException("no such folder: " + path)
        val entries = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        if (entries.isEmpty()) return "(empty)"
        return entries.joinToString("\n") { file ->
            val name = if (file.isDirectory) file.name + "/" else file.name
            name + "  " + (if (file.isDirectory) "" else file.length().toString() + "b")
        }
    }

    private fun search(query: String, path: String): String {
        if (query.isBlank()) throw MedBackSecurityException("the query is empty")
        val start = workspace.resolve(path)
        val hits = ArrayList<String>()
        val needle = query.lowercase()
        val files = if (start.isFile) listOf(start) else start.walkTopDown()
            .filter { it.isFile && it.length() < 512 * 1024 }
            .take(2000)
            .toList()
        for (file in files) {
            if (MedBackWorkspace.isSigningKey(file.name)) continue
            val lines = try {
                file.readLines()
            } catch (ignored: Throwable) {
                continue
            }
            for ((index, line) in lines.withIndex()) {
                if (line.lowercase().contains(needle)) {
                    hits.add(workspace.relative(file) + ":" + (index + 1) + ": " + line.trim().take(200))
                    if (hits.size >= 60) break
                }
            }
            if (hits.size >= 60) break
        }
        return if (hits.isEmpty()) "no match for " + query else hits.joinToString("\n")
    }

    private fun applyPatch(path: String, find: String, replace: String): String {
        if (find.isEmpty()) throw MedBackSecurityException("nothing to find")
        val file = workspace.resolve(path)
        if (!file.isFile) throw MedBackSecurityException("no such file: " + path)
        val text = file.readText()
        val first = text.indexOf(find)
        if (first < 0) throw MedBackSecurityException("that text is not in " + path + "; read the file again and copy it exactly")
        if (text.indexOf(find, first + 1) >= 0) {
            throw MedBackSecurityException("that text appears more than once in " + path + "; include more of the line so it is unique")
        }
        val updated = text.substring(0, first) + replace + text.substring(first + find.length)
        val written = workspace.write(path, updated)
        memory.appendEdit(written.path, written.diff)
        return "patched " + written.path + "\n" + written.diff
    }

    private fun parse(raw: String): JsonObject = try {
        JsonParser.parseString(raw.ifBlank { "{}" }).asJsonObject
    } catch (error: Exception) {
        throw MedBackSecurityException("the arguments are not a JSON object: " + (error.message ?: "parse error"))
    }

    private fun JsonObject.string(key: String, fallback: String): String {
        val element = get(key) ?: return fallback
        return if (element.isJsonPrimitive) element.asString else fallback
    }

    private fun JsonObject.int(key: String, fallback: Int): Int {
        val element = get(key) ?: return fallback
        return if (element.isJsonPrimitive) element.asInt else fallback
    }

    companion object {
        fun defaultWorkspace(filesDir: File): MedBackWorkspace =
            MedBackWorkspace(File(filesDir, "medback/workspace"), File(filesDir, "medback/snapshots"))

        fun defaultMemory(filesDir: File): MedBackMemory = MedBackMemory(File(filesDir, "medback"))

        fun defaultAudit(filesDir: File): MedBackAudit = MedBackAudit(File(filesDir, "medback/audit.jsonl"))
    }
}
