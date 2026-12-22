package io.github.abdurazaaqmohammed.medback

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * The models MedBack can run on the phone, pinned by revision and by file hash.
 *
 * A phone model is a file, and a file that arrives wrong is worse than no file: every entry here
 * names the exact repository revision and the sha256 the finished download must have before the
 * runtime is allowed to load it.
 */
data class MedBackModel(
    val id: String,
    val name: String,
    val repo: String,
    val revision: String,
    val fileName: String,
    val bytes: Long,
    val sha256: String,
    val quantization: String,
    val licence: String,
    val parameters: String,
    /** False for a model that is listed but not offered yet: the 2B waits until the 0.8B is proven. */
    val offered: Boolean,
) {
    fun downloadUrl(): String = "https://huggingface.co/" + repo + "/resolve/" + revision + "/" + fileName

    fun sizeLabel(): String = when {
        bytes >= 1_000_000_000L -> String.format(java.util.Locale.ROOT, "%.2f GB", bytes / 1_000_000_000.0)
        else -> String.format(java.util.Locale.ROOT, "%.0f MB", bytes / 1_000_000.0)
    }
}

object MedBackCatalog {

    /** First step: small enough to download over a phone connection and to prove the pipeline. */
    val QWEN_08B = MedBackModel(
        id = "qwen3.5-0.8b-q4km",
        name = "Qwen3.5 0.8B",
        repo = "unsloth/Qwen3.5-0.8B-GGUF",
        revision = "6ab461498e2023f6e3c1baea90a8f0fe38ab64d0",
        fileName = "Qwen3.5-0.8B-Q4_K_M.gguf",
        bytes = 532_517_120L,
        sha256 = "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517",
        quantization = "Q4_K_M",
        licence = "Apache-2.0",
        parameters = "0.8B",
        offered = true,
    )

    /** The upgrade, listed so it is not lost, not offered until the small one is proven on his phone. */
    val QWEN_2B = MedBackModel(
        id = "qwen3.5-2b-q4km",
        name = "Qwen3.5 2B",
        repo = "unsloth/Qwen3.5-2B-GGUF",
        revision = "f6d5376be1edb4d416d56da11e5397a961aca8ae",
        fileName = "Qwen3.5-2B-Q4_K_M.gguf",
        bytes = 1_280_835_840L,
        sha256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
        quantization = "Q4_K_M",
        licence = "Apache-2.0",
        parameters = "2B",
        offered = false,
    )

    fun all(): List<MedBackModel> = listOf(QWEN_08B, QWEN_2B)

    fun offered(): List<MedBackModel> = all().filter { it.offered }

    fun byId(id: String?): MedBackModel? = all().firstOrNull { it.id == id }

    /** The model the app uses when nothing else is chosen. */
    fun default(): MedBackModel = QWEN_08B
}

/**
 * Where a model file lives and what state it is in.
 *
 * The file is downloaded to a .part name and only becomes the real file after its sha256 matches,
 * so a half download or a corrupted one can never be loaded by the runtime.
 */
class MedBackModelStore(private val dir: File, private val freeSpace: () -> Long = { Long.MAX_VALUE }) {

    enum class State { NOT_DOWNLOADED, DOWNLOADING, VERIFYING, READY, FAILED }

    data class Status(val state: State, val downloadedBytes: Long, val totalBytes: Long, val reason: String = "") {
        fun line(): String = when (state) {
            State.NOT_DOWNLOADED -> "not downloaded"
            State.DOWNLOADING -> "downloading " + percent() + "%"
            State.VERIFYING -> "checking the file"
            State.READY -> "ready"
            State.FAILED -> if (reason.isBlank()) "failed" else "failed: " + reason
        }

        fun percent(): Int = if (totalBytes <= 0) 0 else ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
    }

    fun file(model: MedBackModel): File = File(dir, model.fileName)

    fun partFile(model: MedBackModel): File = File(dir, model.fileName + ".part")

    /** What is on disk right now, without contacting anything. */
    fun status(model: MedBackModel): Status {
        if (file(model).isFile) return Status(State.READY, model.bytes, model.bytes)
        val part = partFile(model)
        if (part.isFile) return Status(State.DOWNLOADING, part.length(), model.bytes)
        return Status(State.NOT_DOWNLOADED, 0, model.bytes)
    }

    /**
     * The space check before a download starts: the file plus a margin, so the phone does not fill
     * up halfway through.
     */
    fun canDownload(model: MedBackModel): String? {
        val need = model.bytes + model.bytes / 10
        val have = freeSpace()
        if (have >= need) return null
        return "not enough free space: needs about " + (need / 1_000_000) + " MB, " + (have / 1_000_000) + " MB free"
    }

    /**
     * Checks the finished download and only then lets it become the real file.
     * Returns null on success, or the reason it was rejected.
     */
    fun verifyAndInstall(model: MedBackModel): String? {
        val part = partFile(model)
        if (!part.isFile) return "the download is not there"
        if (part.length() != model.bytes) {
            return "wrong size: " + part.length() + " bytes, expected " + model.bytes
        }
        val digest = sha256(part)
        if (!digest.equals(model.sha256, ignoreCase = true)) {
            return "checksum does not match: " + digest
        }
        val target = file(model)
        if (target.exists()) target.delete()
        return if (part.renameTo(target)) null else "the checked file could not be moved into place"
    }

    fun delete(model: MedBackModel): Boolean {
        var removed = false
        if (file(model).exists()) removed = file(model).delete() || removed
        if (partFile(model).exists()) removed = partFile(model).delete() || removed
        return removed
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val bytes = digest.digest()
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) out.append(String.format(java.util.Locale.ROOT, "%02x", byte))
        return out.toString()
    }
}
