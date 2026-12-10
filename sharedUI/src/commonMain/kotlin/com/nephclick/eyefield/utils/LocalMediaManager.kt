package com.nephclick.eyefield.utils

/** What kind of chat attachment a file is; decides its folder. */
enum class ChatMediaKind { IMAGE, VIDEO, VOICE_NOTE, AUDIO, DOCUMENT }

/** Result of downloading a chat attachment. */
sealed class MediaDownload {
    data class Saved(val path: String) : MediaDownload()
    /** The file is gone from the server (deleted / expired): only the sender can send it again. */
    data object NotAvailable : MediaDownload()
    /** Network problem: try again later. */
    data object Failed : MediaDownload()
}

/**
 * On-device storage for chat attachments, like WhatsApp:
 * - Normal chats: photos, videos, voice notes, audio files and documents (sent and received) are kept
 *   in a visible EyeField folder on the phone (Android: Android/media/<app>/EyeField/Media/...;
 *   iPhone: Files app > On My iPhone > EyeField > Media), so they open
 *   offline. If the user deletes one there, it can be downloaded again while the server still has
 *   it, or the sender can be asked to send it again.
 * - Privacy Mode chats: files stay in private app storage and are deleted when the message expires.
 */
expect object LocalMediaManager {
    fun getLocalFilePath(mediaUrl: String, extension: String): String?
    fun isDownloaded(mediaUrl: String, extension: String): Boolean
    suspend fun downloadToDevice(mediaUrl: String, extension: String, onProgress: (Float) -> Unit = {}): String?
    fun openLocalFile(context: Any?, filePath: String, extension: String)
    fun deleteLocalFile(mediaUrl: String, extension: String): Boolean

    /** The file for this attachment on this phone, if it is still there (sent or received). */
    fun findLocalCopy(mediaUrl: String, extension: String, kind: ChatMediaKind): String?

    /** Downloads a received attachment into the EyeField folder (or private storage in Privacy Mode). */
    suspend fun downloadChatMedia(
        mediaUrl: String,
        extension: String,
        kind: ChatMediaKind,
        isPrivate: Boolean,
        onProgress: (Float) -> Unit = {}
    ): MediaDownload

    /** Keeps a copy of an attachment being sent ("Sent" folder). Returns its path. */
    fun saveOutgoing(bytes: ByteArray, kind: ChatMediaKind, extension: String, id: String, isPrivate: Boolean): String?

    /** Remembers that [localPath] is this phone's copy of [mediaUrl] (after uploading it). */
    fun registerLocalCopy(mediaUrl: String, localPath: String)

    /**
     * Saves a picture made by Endocard ("Try it on" / "See it in your space") in the visible
     * EyeField Try-On folder, only when the user taps Save. Returns its path.
     */
    fun saveTryOnImage(bytes: ByteArray, extension: String, id: String): String?

    fun readFile(path: String): ByteArray?
    fun deleteFile(path: String): Boolean
}
