package io.github.abdurazaaqmohammed.medback

import com.google.gson.JsonObject
import java.io.File
import java.util.Locale

/** A write MedBack refuses, with the reason a model can read and act on. */
class MedBackSecurityException(message: String) : Exception(message)

/**
 * The only place MedBack may touch files, and the only way it writes them.
 *
 * <p>Three rules live here in code rather than in the prompt: a path may not leave the project
 * directory, a signing key is never readable or writable, and every write is snapshotted first so
 * [undoLast] can put the file back exactly as it was.</p>
 */
class MedBackWorkspace(val root: File, val snapshots: File) {

    /** A write that already happened, with the preview that was shown for it. */
    data class Written(val path: String, val diff: String, val snapshot: File?)

    private val rootCanonical: File = root.canonicalFile.also { it.mkdirs() }

    /**
     * Resolves a model-supplied path inside the project.
     *
     * @throws MedBackSecurityException when it is absolute, climbs out with .., resolves through a
     * symlink to somewhere else, or names a signing key.
     */
    fun resolve(path: String): File {
        val raw = path.trim()
        if (raw.isEmpty()) throw MedBackSecurityException("the path is empty")
        val normalised = raw.replace('\\', '/')
        if (normalised.startsWith("/") || normalised.matches(Regex("^[A-Za-z]:/.*"))) {
            throw MedBackSecurityException("only paths inside the project are allowed, not " + raw)
        }
        for (segment in normalised.split('/')) {
            if (segment == "..") throw MedBackSecurityException("the path climbs out of the project: " + raw)
        }
        if (isSigningKey(normalised)) throw MedBackSecurityException("signing keys are off limits to MedBack: " + raw)
        val file = File(rootCanonical, normalised)
        val canonical = try {
            file.canonicalFile
        } catch (error: Exception) {
            throw MedBackSecurityException("that path cannot be resolved: " + raw)
        }
        val rootPath = rootCanonical.path
        if (canonical.path != rootPath && !canonical.path.startsWith(rootPath + File.separator)) {
            throw MedBackSecurityException("the path leaves the project: " + raw)
        }
        if (isSigningKey(canonical.name)) throw MedBackSecurityException("signing keys are off limits to MedBack: " + raw)
        return canonical
    }

    /** A relative path for a resolved file, so tool output never leaks the phone's own layout. */
    fun relative(file: File): String {
        val path = file.canonicalFile.path
        val rootPath = rootCanonical.path
        return if (path.startsWith(rootPath + File.separator)) path.substring(rootPath.length + 1) else file.name
    }

    fun read(path: String, fromLine: Int = 1, toLine: Int = Int.MAX_VALUE): String {
        val file = resolve(path)
        if (!file.isFile) throw MedBackSecurityException("no such file: " + path)
        val lines = file.readLines()
        val from = fromLine.coerceAtLeast(1)
        val to = toLine.coerceAtMost(lines.size)
        if (from > lines.size) return ""
        return lines.subList(from - 1, to).joinToString("\n")
    }

    /**
     * Writes a file and returns the diff that was shown for it. The previous content is copied
     * into the snapshot directory first, so an undo needs nothing else.
     */
    fun write(path: String, content: String): Written {
        val file = resolve(path)
        val existed = file.isFile
        val before = if (existed) file.readText() else ""
        val snapshot = snapshot(file, existed, before)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return Written(relative(file), diff(before, content), snapshot)
    }

    /** Puts the newest snapshotted file back. Returns the path restored, or null when there is nothing to undo. */
    fun undoLast(): String? {
        val metas = snapshots.listFiles { f -> f.name.endsWith(".meta.json") }?.sortedByDescending { it.name } ?: return null
        val newest = metas.firstOrNull() ?: return null
        val meta = try {
            com.google.gson.JsonParser.parseString(newest.readText()).asJsonObject
        } catch (error: Exception) {
            newest.delete()
            return null
        }
        val relative = meta.get("path")?.asString ?: return null
        val existed = meta.get("existed")?.asBoolean ?: false
        val target = resolve(relative)
        val backup = File(snapshots, newest.name.removeSuffix(".meta.json") + ".bak")
        if (existed) {
            if (backup.isFile) {
                target.parentFile?.mkdirs()
                target.writeText(backup.readText())
            }
        } else {
            target.delete()
        }
        newest.delete()
        backup.delete()
        return relative
    }

    /** A line diff good enough to preview a change: common head and tail trimmed, the middle shown. */
    fun diff(before: String, after: String): String {
        if (before == after) return "(no change)"
        val old = before.split('\n')
        val new = after.split('\n')
        var head = 0
        while (head < old.size && head < new.size && old[head] == new[head]) head++
        var tail = 0
        while (tail < old.size - head && tail < new.size - head && old[old.size - 1 - tail] == new[new.size - 1 - tail]) tail++
        val removed = old.subList(head, old.size - tail)
        val added = new.subList(head, new.size - tail)
        val sb = StringBuilder()
        sb.append("@@ line ").append(head + 1).append(" @@\n")
        for (line in removed.take(60)) sb.append('-').append(line).append('\n')
        for (line in added.take(60)) sb.append('+').append(line).append('\n')
        if (removed.size > 60 || added.size > 60) sb.append("... (")
            .append(removed.size).append(" lines removed, ").append(added.size).append(" added)\n")
        return sb.toString().trimEnd()
    }

    private fun snapshot(file: File, existed: Boolean, before: String): File? {
        return try {
            snapshots.mkdirs()
            val stamp = String.format(Locale.ROOT, "%013d-%08x", System.currentTimeMillis(), file.path.hashCode())
            val meta = JsonObject().apply {
                addProperty("path", relative(file))
                addProperty("existed", existed)
                addProperty("at", System.currentTimeMillis())
            }
            File(snapshots, stamp + ".meta.json").writeText(meta.toString())
            val backup = File(snapshots, stamp + ".bak")
            if (existed) backup.writeText(before)
            backup
        } catch (ignored: Throwable) {
            null
        }
    }

    companion object {
        private val KEY_EXTENSIONS = listOf(".jks", ".keystore", ".bks", ".p12", ".pfx", ".pem", ".key")

        /** The signing key is the one thing the agent must never touch, whatever it is called. */
        fun isSigningKey(path: String): Boolean {
            val lower = path.lowercase(Locale.ROOT)
            if (KEY_EXTENSIONS.any { lower.endsWith(it) }) return true
            val segments = lower.split('/', '\\')
            return segments.any { it == "keystore" || it == "keystores" || it == "signing" || it.startsWith("keystore.") }
        }
    }
}
