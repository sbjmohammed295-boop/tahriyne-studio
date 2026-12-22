package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonObject
import java.io.File

/**
 * Every tool call and what it answered, appended as one JSON line.
 *
 * The point is that a change on his phone can always be traced back to the call that made it,
 * whether or not anyone was watching the screen.
 */
class MedBackAudit(private val file: File?) {

    private val lock = Any()

    fun record(tool: String, argumentsJson: String, result: String, ok: Boolean = true, atMs: Long = System.currentTimeMillis()) {
        if (file == null) return
        val line = JsonObject().apply {
            addProperty("at", atMs)
            addProperty("tool", tool)
            addProperty("args", clip(argumentsJson, 2000))
            addProperty("ok", ok)
            addProperty("result", clip(result, 2000))
        }.toString()
        synchronized(lock) {
            try {
                file.parentFile?.mkdirs()
                file.appendText(line + "\n")
            } catch (ignored: Throwable) {
                // An unwritable audit file must not cost the user a turn.
            }
        }
    }

    fun lines(): List<String> = try {
        if (file == null || !file.isFile) emptyList() else file.readLines().filter { it.isNotBlank() }
    } catch (ignored: Throwable) {
        emptyList()
    }

    private fun clip(text: String, max: Int): String = if (text.length <= max) text else text.substring(0, max) + "..."
}
