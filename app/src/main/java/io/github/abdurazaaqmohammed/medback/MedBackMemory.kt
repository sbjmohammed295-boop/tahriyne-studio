package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonObject
import java.io.File
import java.util.Locale

/**
 * What MedBack remembers between sessions: plain files, nothing else.
 *
 * Layout under files/medback/:
 *   profile.json            who the developer is, in his words
 *   rules/core.md           always in the prompt
 *   rules/learned.md        one rule per line, with a hit count
 *   projects/&lt;pkg&gt;/notes.md
 *   edits.jsonl             one line per change, written by the agent itself
 *   failures.md             what went wrong and what fixed it
 *   snippets/               anything worth keeping verbatim
 *   index.json              what is in here, for a quick listing
 *
 * No database and no retraining: a model does not learn, but these files do grow, and the
 * selection below is what makes the growth visible in a prompt that a phone can afford.
 */
class MedBackMemory(val dir: File) {

    data class Note(val source: String, val text: String, val score: Int)

    fun profile(): String = read(File(dir, "profile.json"))

    fun core(): String = read(File(dir, "rules/core.md"))

    /** Learned rules, one per line, "hits - text". Highest hit count first. */
    fun learned(): List<String> = read(File(dir, "rules/learned.md")).lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .sortedByDescending { it.substringBefore('-').trim().toIntOrNull() ?: 0 }

    fun projectNotes(pkg: String?): String {
        if (pkg.isNullOrBlank()) return ""
        return read(File(dir, "projects/" + safe(pkg) + "/notes.md"))
    }

    fun failures(): String = read(File(dir, "failures.md"))

    /** Appends one edit to the log the agent keeps about itself. */
    fun appendEdit(path: String, diff: String, atMs: Long = System.currentTimeMillis()) {
        append(File(dir, "edits.jsonl"), JsonObject().apply {
            addProperty("at", atMs)
            addProperty("path", path)
            addProperty("diff", clip(diff, 4000))
        }.toString())
    }

    fun appendFailure(text: String, atMs: Long = System.currentTimeMillis()) {
        append(File(dir, "failures.md"), "- " + atMs + " " + text.trim().replace('\n', ' '))
    }

    /** One learned rule, with the hit count that decides whether it survives the next trim. */
    fun addLearnedRule(rule: String) {
        val file = File(dir, "rules/learned.md")
        val existing = read(file).lines().filter { it.isNotBlank() }.toMutableList()
        val hit = existing.indexOfFirst { it.substringAfter('-', "").trim().equals(rule.trim(), ignoreCase = true) }
        if (hit >= 0) {
            val count = existing[hit].substringBefore('-').trim().toIntOrNull() ?: 1
            existing[hit] = (count + 1).toString() + " - " + rule.trim()
        } else {
            existing.add("1 - " + rule.trim())
        }
        write(file, existing.joinToString("\n"))
    }

    fun saveNote(pkg: String?, title: String, body: String) {
        val name = safe(title).ifBlank { "note-" + System.currentTimeMillis() }
        if (pkg.isNullOrBlank()) {
            write(File(dir, "snippets/" + name + ".md"), body)
        } else {
            append(File(dir, "projects/" + safe(pkg) + "/notes.md"), "\n## " + title.trim() + "\n" + body.trim() + "\n")
        }
        write(File(dir, "index.json"), index().toString())
    }

    /**
     * The notes worth spending prompt on: the project's own notes plus any snippet whose words
     * overlap the request, the open file or the build error. Keyword overlap, no embeddings.
     */
    fun topNotes(request: String, pkg: String?, openFile: String?, buildError: String?, limit: Int = 5): List<Note> {
        val words = keywords(request + " " + (openFile ?: "") + " " + (buildError ?: ""))
        val candidates = ArrayList<Note>()
        projectNotes(pkg).takeIf { it.isNotBlank() }?.let {
            candidates.add(Note("projects/" + safe(pkg ?: "") + "/notes.md", it, score(it, words)))
        }
        File(dir, "snippets").listFiles { f -> f.isFile && f.name.endsWith(".md") }?.forEach { file ->
            val text = read(file)
            candidates.add(Note("snippets/" + file.name, text, score(text, words)))
        }
        failures().takeIf { it.isNotBlank() }?.let {
            candidates.add(Note("failures.md", it, score(it, words)))
        }
        return candidates.filter { it.score > 0 }.sortedByDescending { it.score }.take(limit)
    }

    fun index(): JsonObject = JsonObject().apply {
        addProperty("profile", File(dir, "profile.json").isFile)
        addProperty("core", File(dir, "rules/core.md").isFile)
        addProperty("learned", learned().size)
        addProperty("projects", File(dir, "projects").listFiles()?.count { it.isDirectory } ?: 0)
        addProperty("snippets", File(dir, "snippets").listFiles()?.count { it.isFile } ?: 0)
        addProperty("edits", File(dir, "edits.jsonl").takeIf { it.isFile }?.readLines()?.count { it.isNotBlank() } ?: 0)
    }

    private fun score(text: String, words: Set<String>): Int {
        if (words.isEmpty()) return 0
        val lower = text.lowercase(Locale.ROOT)
        return words.count { lower.contains(it) }
    }

    private fun keywords(text: String): Set<String> = text.lowercase(Locale.ROOT)
        .split(Regex("[^a-z0-9_.]+"))
        .filter { it.length >= 3 && it !in STOPWORDS }
        .toSet()

    private fun read(file: File): String = try {
        if (file.isFile) file.readText() else ""
    } catch (ignored: Throwable) {
        ""
    }

    private fun write(file: File, text: String) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(text)
        } catch (ignored: Throwable) {
        }
    }

    private fun append(file: File, text: String) {
        try {
            file.parentFile?.mkdirs()
            file.appendText(if (text.endsWith("\n")) text else text + "\n")
        } catch (ignored: Throwable) {
        }
    }

    private fun safe(name: String): String = name.trim().lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9._-]+"), "-")
        .trim('-')
        .take(60)

    private val STOPWORDS = setOf(
        "the", "and", "for", "was", "were", "are", "this", "that", "with", "from", "you", "your",
        "not", "have", "has", "had", "but", "all", "any", "can", "will", "would", "should", "its",
        "they", "them", "then", "than", "there", "here", "what", "when", "where", "which",
        "into", "out", "our", "his", "her", "she", "him", "how", "why", "does", "did", "doing",
    )

    private fun clip(text: String, max: Int): String = if (text.length <= max) text else text.substring(0, max)
}
