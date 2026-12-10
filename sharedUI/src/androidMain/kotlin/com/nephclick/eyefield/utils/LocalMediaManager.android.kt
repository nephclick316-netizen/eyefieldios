package com.nephclick.eyefield.utils

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

actual object LocalMediaManager {

    private val appContext: Context? by lazy {
        try {
            java.lang.Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        } catch (_: Exception) {
            null
        }
    }

    // ----- Folders -----

    /** Private, hidden storage: Privacy Mode chats, photos waiting to upload, older downloads. */
    private fun privateDir(): File = File(getAppCacheDir(), "chat_media").apply { if (!exists()) mkdirs() }

    /**
     * Visible EyeField folder, like WhatsApp's: Android/media/com.nephclick.eyefield/EyeField/Media.
     * Needs no storage permission; the user can browse it, and videos show in the gallery.
     */
    private fun publicRoot(): File? {
        val ctx = appContext ?: return null
        val base = try {
            ctx.externalMediaDirs.firstOrNull { it != null && (it.exists() || it.mkdirs()) }
        } catch (_: Throwable) {
            null
        } ?: return null
        return File(base, "EyeField/Media").apply { if (!exists()) mkdirs() }
    }

    private fun folderName(kind: ChatMediaKind): String = when (kind) {
        ChatMediaKind.VIDEO -> "EyeField Video"
        ChatMediaKind.VOICE_NOTE -> "EyeField Voice Notes"
        ChatMediaKind.AUDIO -> "EyeField Audio"
        ChatMediaKind.DOCUMENT -> "EyeField Documents"
        ChatMediaKind.IMAGE -> "EyeField Images"
    }

    private fun prefix(kind: ChatMediaKind): String = when (kind) {
        ChatMediaKind.VIDEO -> "VID"
        ChatMediaKind.VOICE_NOTE -> "PTT"
        ChatMediaKind.AUDIO -> "AUD"
        ChatMediaKind.DOCUMENT -> "DOC"
        ChatMediaKind.IMAGE -> "IMG"
    }

    private fun kindDir(kind: ChatMediaKind, sent: Boolean, isPrivate: Boolean): File {
        val name = folderName(kind)
        val root = if (isPrivate) null else publicRoot()
        if (root == null) {
            return File(privateDir(), if (sent) "sent" else "received").apply { if (!exists()) mkdirs() }
        }
        val dir = File(root, name!!)
        if (!dir.exists()) dir.mkdirs()
        // Keep voice notes out of music players, like WhatsApp does
        if (kind == ChatMediaKind.VOICE_NOTE) {
            try { File(dir, ".nomedia").takeIf { !it.exists() }?.createNewFile() } catch (_: Throwable) {}
        }
        return if (sent) File(dir, "Sent").apply { if (!exists()) mkdirs() } else dir
    }

    private fun cleanExt(extension: String) = extension.lowercase().trimStart('.').ifBlank { "bin" }

    private fun receivedName(mediaUrl: String, kind: ChatMediaKind, extension: String) =
        "${prefix(kind)}-EF${mediaUrl.hashCode().toUInt()}.${cleanExt(extension)}"

    private fun mappingKey(mediaUrl: String) = "media_local_v1_${mediaUrl.hashCode().toUInt()}_${mediaUrl.length}"

    /** Old location (before the EyeField folder existed). */
    private fun legacyFile(mediaUrl: String, extension: String): File =
        File(privateDir(), "media_${mediaUrl.hashCode().toUInt()}.${cleanExt(extension)}")

    private fun File.usable() = exists() && length() > 0

    private fun scan(file: File) {
        val ctx = appContext ?: return
        try {
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(file.absolutePath), null, null)
        } catch (_: Throwable) {}
    }

    // ----- Lookups -----

    actual fun findLocalCopy(mediaUrl: String, extension: String, kind: ChatMediaKind): String? {
        // A message waiting in the outbox points straight at its local file
        if (mediaUrl.startsWith("/")) return File(mediaUrl).takeIf { it.usable() }?.absolutePath
        PersistentCache.getString(mappingKey(mediaUrl))?.let { path ->
            if (path.isNotBlank() && File(path).usable()) return path
        }
        for (isPrivate in listOf(false, true)) {
            val f = File(kindDir(kind, sent = false, isPrivate = isPrivate), receivedName(mediaUrl, kind, extension))
            if (f.usable()) return f.absolutePath
        }
        return legacyFile(mediaUrl, extension).takeIf { it.usable() }?.absolutePath
    }

    actual fun getLocalFilePath(mediaUrl: String, extension: String): String? {
        val kind = when (cleanExt(extension)) {
            "jpg", "jpeg", "png", "webp", "gif", "heic" -> ChatMediaKind.IMAGE
            "mp4", "mov", "mkv", "webm", "3gp" -> ChatMediaKind.VIDEO
            "m4a", "mp3", "wav", "ogg", "aac" -> ChatMediaKind.AUDIO
            else -> ChatMediaKind.DOCUMENT
        }
        return findLocalCopy(mediaUrl, extension, kind)
            ?: if (kind == ChatMediaKind.AUDIO) findLocalCopy(mediaUrl, extension, ChatMediaKind.VOICE_NOTE) else null
    }

    actual fun isDownloaded(mediaUrl: String, extension: String): Boolean =
        getLocalFilePath(mediaUrl, extension) != null

    // ----- Downloads -----

    actual suspend fun downloadChatMedia(
        mediaUrl: String,
        extension: String,
        kind: ChatMediaKind,
        isPrivate: Boolean,
        onProgress: (Float) -> Unit
    ): MediaDownload = withContext(Dispatchers.IO) {
        findLocalCopy(mediaUrl, extension, kind)?.let {
            onProgress(1f)
            return@withContext MediaDownload.Saved(it)
        }
        if (!mediaUrl.startsWith("http")) return@withContext MediaDownload.NotAvailable
        val outFile = File(kindDir(kind, sent = false, isPrivate = isPrivate), receivedName(mediaUrl, kind, extension))
        val tmp = File(outFile.parentFile, outFile.name + ".part")
        try {
            val conn = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                connect()
            }
            val code = conn.responseCode
            if (code == 404 || code == 410 || code == 400 || code == 403) {
                conn.disconnect()
                return@withContext MediaDownload.NotAvailable // removed from the server
            }
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext MediaDownload.Failed
            }
            val total = conn.contentLengthLong.coerceAtLeast(1L)
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        downloaded += read
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
            if (!isPrivate) scan(outFile)
            onProgress(1f)
            MediaDownload.Saved(outFile.absolutePath)
        } catch (t: Throwable) {
            tmp.delete()
            android.util.Log.e("LocalMediaManager", "Download failed: ${t.message}")
            MediaDownload.Failed
        }
    }

    actual suspend fun downloadToDevice(
        mediaUrl: String,
        extension: String,
        onProgress: (Float) -> Unit
    ): String? {
        val kind = when (cleanExt(extension)) {
            "mp4", "mov", "mkv", "webm", "3gp" -> ChatMediaKind.VIDEO
            "m4a", "mp3", "wav", "ogg", "aac" -> ChatMediaKind.AUDIO
            else -> ChatMediaKind.DOCUMENT
        }
        return (downloadChatMedia(mediaUrl, extension, kind, isPrivate = true, onProgress = onProgress) as? MediaDownload.Saved)?.path
    }

    // ----- Sending -----

    actual fun saveOutgoing(bytes: ByteArray, kind: ChatMediaKind, extension: String, id: String, isPrivate: Boolean): String? = try {
        val file = File(kindDir(kind, sent = true, isPrivate = isPrivate), "${prefix(kind)}-EF${id.hashCode().toUInt()}.${cleanExt(extension)}")
        file.writeBytes(bytes)
        if (!isPrivate) scan(file)
        file.absolutePath
    } catch (t: Throwable) {
        android.util.Log.e("LocalMediaManager", "Could not keep sent file: ${t.message}")
        null
    }

    actual fun saveTryOnImage(bytes: ByteArray, extension: String, id: String): String? = try {
        val root = publicRoot() ?: privateDir()
        val dir = File(root, "EyeField Try-On").apply { if (!exists()) mkdirs() }
        val file = File(dir, "TRY-EF${id.hashCode().toUInt()}.${cleanExt(extension)}")
        file.writeBytes(bytes)
        scan(file) // shows in the gallery
        file.absolutePath
    } catch (t: Throwable) {
        android.util.Log.e("LocalMediaManager", "Could not save try-on picture: ${t.message}")
        null
    }

    actual fun registerLocalCopy(mediaUrl: String, localPath: String) {
        PersistentCache.saveString(mappingKey(mediaUrl), localPath)
    }

    actual fun readFile(path: String): ByteArray? = try {
        File(path).takeIf { it.usable() }?.readBytes()
    } catch (_: Throwable) {
        null
    }

    actual fun deleteFile(path: String): Boolean = try {
        File(path).delete()
    } catch (_: Throwable) {
        false
    }

    // ----- Opening / deleting -----

    actual fun openLocalFile(context: Any?, filePath: String, extension: String) {
        val ctx = context as? Context ?: return
        try {
            val file = File(filePath)
            if (!file.exists()) return
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val mime = when (extension.lowercase()) {
                "mp4", "mov", "mkv" -> "video/*"
                "pdf" -> "application/pdf"
                "doc" -> "application/msword"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "jpg", "jpeg", "png", "webp" -> "image/*"
                "mp3", "m4a", "wav", "ogg" -> "audio/*"
                else -> "*/*"
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "Open with"))
        } catch (t: Throwable) {
            android.util.Log.e("LocalMediaManager", "Open local file failed: ${t.message}")
        }
    }

    /** Privacy Mode expiry: removes every local copy of the attachment. */
    actual fun deleteLocalFile(mediaUrl: String, extension: String): Boolean {
        var deleted = false
        for (kind in ChatMediaKind.values()) {
            for (isPrivate in listOf(true, false)) {
                val f = File(kindDir(kind, sent = false, isPrivate = isPrivate), receivedName(mediaUrl, kind, extension))
                if (f.exists() && f.delete()) deleted = true
            }
        }
        PersistentCache.getString(mappingKey(mediaUrl))?.takeIf { it.isNotBlank() }?.let { path ->
            if (File(path).delete()) deleted = true
            PersistentCache.saveString(mappingKey(mediaUrl), "")
        }
        if (legacyFile(mediaUrl, extension).delete()) deleted = true
        return deleted
    }
}
