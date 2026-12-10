package com.nephclick.eyefield.utils

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataTaskWithURL
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentInteractionController
import platform.UIKit.UIDocumentInteractionControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume

/**
 * iPhone version of the EyeField media folder:
 * Files app > On My iPhone > EyeField > Media > EyeField Images / Video / Voice Notes / Audio /
 * Documents (each with a "Sent" folder), for normal chats. Privacy Mode files stay in the hidden
 * Caches folder and are deleted when the message expires.
 * (The Files app shows the app's Documents folder thanks to UIFileSharingEnabled and
 * LSSupportsOpeningDocumentsInPlace in Info.plist.)
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
actual object LocalMediaManager {

    private val fm: NSFileManager get() = NSFileManager.defaultManager

    // ----- Folders -----

    private fun ensureDir(path: String): String {
        if (!fm.fileExistsAtPath(path)) {
            fm.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        }
        return path
    }

    private fun documentsDir(): String =
        (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).firstOrNull() as? String).orEmpty()

    private fun privateDir(): String = ensureDir("${getAppCacheDir()}/chat_media")

    private fun publicRoot(): String? {
        val docs = documentsDir()
        if (docs.isBlank()) return null
        return ensureDir("$docs/EyeField/Media")
    }

    private fun folderName(kind: ChatMediaKind): String = when (kind) {
        ChatMediaKind.IMAGE -> "EyeField Images"
        ChatMediaKind.VIDEO -> "EyeField Video"
        ChatMediaKind.VOICE_NOTE -> "EyeField Voice Notes"
        ChatMediaKind.AUDIO -> "EyeField Audio"
        ChatMediaKind.DOCUMENT -> "EyeField Documents"
    }

    private fun prefix(kind: ChatMediaKind): String = when (kind) {
        ChatMediaKind.IMAGE -> "IMG"
        ChatMediaKind.VIDEO -> "VID"
        ChatMediaKind.VOICE_NOTE -> "PTT"
        ChatMediaKind.AUDIO -> "AUD"
        ChatMediaKind.DOCUMENT -> "DOC"
    }

    private fun kindDir(kind: ChatMediaKind, sent: Boolean, isPrivate: Boolean): String {
        val root = if (isPrivate) null else publicRoot()
        if (root == null) return ensureDir("${privateDir()}/${if (sent) "sent" else "received"}")
        val dir = ensureDir("$root/${folderName(kind)}")
        return if (sent) ensureDir("$dir/Sent") else dir
    }

    private fun cleanExt(extension: String) = extension.lowercase().trimStart('.').ifBlank { "bin" }

    private fun receivedName(mediaUrl: String, kind: ChatMediaKind, extension: String) =
        "${prefix(kind)}-EF${mediaUrl.hashCode().toUInt()}.${cleanExt(extension)}"

    private fun mappingKey(mediaUrl: String) = "media_local_v1_${mediaUrl.hashCode().toUInt()}_${mediaUrl.length}"

    private fun legacyPath(mediaUrl: String, extension: String) =
        "${privateDir()}/media_${mediaUrl.hashCode().toUInt()}.${cleanExt(extension)}"

    private fun usable(path: String): Boolean {
        if (!fm.fileExistsAtPath(path)) return false
        val attrs = fm.attributesOfItemAtPath(path, error = null) ?: return false
        val size = (attrs[NSFileSize] as? NSNumber)?.longLongValue ?: 0L
        return size > 0L
    }

    // ----- Bytes <-> NSData -----

    private fun ByteArray.toNSData(): NSData =
        if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

    private fun NSData.toByteArray(): ByteArray {
        val len = length.toInt()
        val out = ByteArray(len)
        if (len > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
    }

    // ----- Lookups -----

    actual fun findLocalCopy(mediaUrl: String, extension: String, kind: ChatMediaKind): String? {
        if (mediaUrl.startsWith("/")) return mediaUrl.takeIf { usable(it) }
        PersistentCache.getString(mappingKey(mediaUrl))?.let { path ->
            if (path.isNotBlank() && usable(path)) return path
        }
        for (isPrivate in listOf(false, true)) {
            val path = "${kindDir(kind, sent = false, isPrivate = isPrivate)}/${receivedName(mediaUrl, kind, extension)}"
            if (usable(path)) return path
        }
        return legacyPath(mediaUrl, extension).takeIf { usable(it) }
    }

    private fun kindForExtension(extension: String): ChatMediaKind = when (cleanExt(extension)) {
        "jpg", "jpeg", "png", "webp", "gif", "heic" -> ChatMediaKind.IMAGE
        "mp4", "mov", "mkv", "webm", "3gp", "m4v" -> ChatMediaKind.VIDEO
        "m4a", "mp3", "wav", "ogg", "aac" -> ChatMediaKind.AUDIO
        else -> ChatMediaKind.DOCUMENT
    }

    actual fun getLocalFilePath(mediaUrl: String, extension: String): String? {
        val kind = kindForExtension(extension)
        return findLocalCopy(mediaUrl, extension, kind)
            ?: if (kind == ChatMediaKind.AUDIO) findLocalCopy(mediaUrl, extension, ChatMediaKind.VOICE_NOTE) else null
    }

    actual fun isDownloaded(mediaUrl: String, extension: String): Boolean =
        getLocalFilePath(mediaUrl, extension) != null

    // ----- Downloads -----

    /** HTTP status (-1 = network error) and body. */
    private suspend fun httpGet(url: String): Pair<Int, NSData?> = suspendCancellableCoroutine { cont ->
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            cont.resume(-1 to null)
            return@suspendCancellableCoroutine
        }
        val task = NSURLSession.sharedSession.dataTaskWithURL(nsUrl) { data, response, error ->
            val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: -1
            if (cont.isActive) cont.resume(if (error != null) (-1 to null) else (code to data))
        }
        cont.invokeOnCancellation { task.cancel() }
        task.resume()
    }

    actual suspend fun downloadChatMedia(
        mediaUrl: String,
        extension: String,
        kind: ChatMediaKind,
        isPrivate: Boolean,
        onProgress: (Float) -> Unit
    ): MediaDownload {
        findLocalCopy(mediaUrl, extension, kind)?.let {
            onProgress(1f)
            return MediaDownload.Saved(it)
        }
        if (!mediaUrl.startsWith("http")) return MediaDownload.NotAvailable
        onProgress(0.05f)
        val (code, data) = httpGet(mediaUrl)
        if (code == 404 || code == 410 || code == 400 || code == 403) return MediaDownload.NotAvailable
        if (code !in 200..299 || data == null || data.length.toLong() == 0L) return MediaDownload.Failed
        return withContext(Dispatchers.IO) {
            val path = "${kindDir(kind, sent = false, isPrivate = isPrivate)}/${receivedName(mediaUrl, kind, extension)}"
            if (data.writeToFile(path, atomically = true)) {
                onProgress(1f)
                MediaDownload.Saved(path)
            } else {
                MediaDownload.Failed
            }
        }
    }

    actual suspend fun downloadToDevice(mediaUrl: String, extension: String, onProgress: (Float) -> Unit): String? =
        (downloadChatMedia(mediaUrl, extension, kindForExtension(extension), isPrivate = true, onProgress = onProgress) as? MediaDownload.Saved)?.path

    // ----- Sending -----

    actual fun saveOutgoing(bytes: ByteArray, kind: ChatMediaKind, extension: String, id: String, isPrivate: Boolean): String? {
        val path = "${kindDir(kind, sent = true, isPrivate = isPrivate)}/${prefix(kind)}-EF${id.hashCode().toUInt()}.${cleanExt(extension)}"
        return if (bytes.toNSData().writeToFile(path, atomically = true)) path else null
    }

    actual fun saveTryOnImage(bytes: ByteArray, extension: String, id: String): String? {
        val root = publicRoot() ?: privateDir()
        val dir = ensureDir("$root/EyeField Try-On")
        val path = "$dir/TRY-EF${id.hashCode().toUInt()}.${cleanExt(extension)}"
        return if (bytes.toNSData().writeToFile(path, atomically = true)) path else null
    }

    actual fun registerLocalCopy(mediaUrl: String, localPath: String) {
        PersistentCache.saveString(mappingKey(mediaUrl), localPath)
    }

    actual fun readFile(path: String): ByteArray? =
        if (usable(path)) NSData.dataWithContentsOfFile(path)?.toByteArray() else null

    actual fun deleteFile(path: String): Boolean = fm.removeItemAtPath(path, error = null)

    // ----- Opening / deleting -----

    private var documentController: UIDocumentInteractionController? = null

    private val previewDelegate = object : NSObject(), UIDocumentInteractionControllerDelegateProtocol {
        override fun documentInteractionControllerViewControllerForPreview(
            controller: UIDocumentInteractionController
        ): UIViewController = topViewController() ?: UIViewController()
    }

    private fun topViewController(): UIViewController? {
        @Suppress("DEPRECATION")
        var vc = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (vc?.presentedViewController != null) vc = vc.presentedViewController
        return vc
    }

    /** Opens the file in iOS's built-in viewer (PDF, Word, photos, videos, audio), or the "Open in" menu. */
    actual fun openLocalFile(context: Any?, filePath: String, extension: String) {
        if (!usable(filePath)) return
        val controller = UIDocumentInteractionController.interactionControllerWithURL(NSURL.fileURLWithPath(filePath))
        controller.delegate = previewDelegate
        documentController = controller // keep it alive while it is on screen
        if (!controller.presentPreviewAnimated(true)) {
            val view = topViewController()?.view ?: return
            controller.presentOptionsMenuFromRect(view.bounds, inView = view, animated = true)
        }
    }

    /** Privacy Mode expiry: removes every local copy of the attachment. */
    actual fun deleteLocalFile(mediaUrl: String, extension: String): Boolean {
        var deleted = false
        for (kind in ChatMediaKind.entries) {
            for (isPrivate in listOf(true, false)) {
                val path = "${kindDir(kind, sent = false, isPrivate = isPrivate)}/${receivedName(mediaUrl, kind, extension)}"
                if (fm.fileExistsAtPath(path) && fm.removeItemAtPath(path, error = null)) deleted = true
            }
        }
        PersistentCache.getString(mappingKey(mediaUrl))?.takeIf { it.isNotBlank() }?.let { path ->
            if (fm.removeItemAtPath(path, error = null)) deleted = true
            PersistentCache.saveString(mappingKey(mediaUrl), "")
        }
        val legacy = legacyPath(mediaUrl, extension)
        if (fm.fileExistsAtPath(legacy) && fm.removeItemAtPath(legacy, error = null)) deleted = true
        return deleted
    }
}
