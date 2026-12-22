package io.github.abdurazaaqmohammed.medback

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File

/**
 * The download itself, through Android's own DownloadManager so it survives the app being closed
 * and keeps going in the notification shade.
 *
 * It writes to the .part name the model store watches, so the file is never the model until the
 * store has checked its size and its sha256. Wi-Fi only is the default: a 533 MB file on mobile
 * data is not something to start by accident.
 */
class MedBackDownloads(private val context: Context, private val store: MedBackModelStore) {

    private val manager: DownloadManager
        get() = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    /** Queues the model and returns the download id, or a reason it did not start. */
    fun start(model: MedBackModel, wifiOnly: Boolean = true): Result {
        val refused = store.canDownload(model)
        if (refused != null) return Result.Refused(refused)
        if (store.status(model).state == MedBackModelStore.State.READY) return Result.Refused("already downloaded")
        val part = store.partFile(model)
        part.parentFile?.mkdirs()
        if (part.exists()) part.delete()
        return try {
            val request = DownloadManager.Request(Uri.parse(model.downloadUrl()))
                .setTitle(model.name)
                .setDescription(model.sizeLabel() + " - " + model.quantization)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(!wifiOnly)
                .setAllowedOverRoaming(false)
                .setDestinationUri(Uri.fromFile(part))
            Result.Started(manager.enqueue(request), part)
        } catch (error: Throwable) {
            Result.Refused(error.message ?: "the download could not be started")
        }
    }

    /**
     * What the screen shows: the store's own state, plus how far the running download has got.
     * A finished download is checked here, and only a checked file becomes the model.
     */
    fun status(model: MedBackModel, downloadId: Long?): MedBackModelStore.Status {
        val onDisk = store.status(model)
        if (onDisk.state == MedBackModelStore.State.READY) return onDisk
        if (downloadId == null || downloadId < 0) return onDisk
        val cursor = try {
            manager.query(DownloadManager.Query().setFilterById(downloadId))
        } catch (error: Throwable) {
            return onDisk
        }
        cursor.use {
            if (!it.moveToFirst()) return onDisk
            val statusIndex = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val soFar = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val total = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val status = if (statusIndex >= 0) it.getInt(statusIndex) else -1
            val downloaded = if (soFar >= 0) it.getLong(soFar) else 0L
            val size = if (total >= 0 && it.getLong(total) > 0) it.getLong(total) else model.bytes
            return when (status) {
                DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING ->
                    MedBackModelStore.Status(MedBackModelStore.State.DOWNLOADING, downloaded, size)
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val problem = store.verifyAndInstall(model)
                    if (problem == null) MedBackModelStore.Status(MedBackModelStore.State.READY, model.bytes, model.bytes)
                    else MedBackModelStore.Status(MedBackModelStore.State.FAILED, downloaded, size, problem)
                }
                DownloadManager.STATUS_FAILED -> MedBackModelStore.Status(
                    MedBackModelStore.State.FAILED, downloaded, size,
                    "the download failed; it can be started again",
                )
                else -> MedBackModelStore.Status(MedBackModelStore.State.DOWNLOADING, downloaded, size)
            }
        }
    }

    fun cancel(downloadId: Long) {
        try {
            manager.remove(downloadId)
        } catch (ignored: Throwable) {
        }
    }

    sealed class Result {
        data class Started(val downloadId: Long, val part: File) : Result()
        data class Refused(val reason: String) : Result()
    }

    companion object {
        /** The app-private store, with the free space the download has to fit in. */
        fun storeFor(context: Context): MedBackModelStore {
            val dir = File(context.filesDir, "medback/models")
            dir.mkdirs()
            val stat = android.os.StatFs(dir.absolutePath)
            return MedBackModelStore(dir) { stat.availableBytes }
        }

        fun folderFor(context: Context): File = File(context.filesDir, "medback/models")
    }
}
