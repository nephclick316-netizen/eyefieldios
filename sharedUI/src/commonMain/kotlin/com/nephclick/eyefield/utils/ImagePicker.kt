package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable

@Composable
expect fun rememberCameraLauncher(onImagePicked: (ByteArray?) -> Unit): () -> Unit

@Composable
expect fun rememberGalleryLauncher(onImagePicked: (ByteArray?) -> Unit): () -> Unit

@Composable
expect fun rememberMediaGalleryLauncher(onMediaPicked: (ByteArray?, String?) -> Unit): () -> Unit

expect fun compressImage(bytes: ByteArray, maxWidth: Int = 1024, maxHeight: Int = 1024, quality: Int = 60): ByteArray

@Composable
expect fun rememberVideoCameraLauncher(onVideoPicked: (ByteArray?, String?) -> Unit): () -> Unit

@Composable
expect fun rememberVideoGalleryLauncher(onVideoPicked: (ByteArray?, String?) -> Unit): () -> Unit

@Composable
expect fun rememberDocumentPickerLauncher(onDocumentPicked: (ByteArray?, String?, String?) -> Unit): () -> Unit

@Composable
expect fun rememberAudioPickerLauncher(onAudioPicked: (ByteArray?, String?, String?) -> Unit): () -> Unit

@Composable
expect fun rememberLocationPickerLauncher(onLocationPicked: (Double?, Double?, String?) -> Unit): () -> Unit

expect fun openLocationInMaps(context: Any?, lat: Double, lng: Double, label: String)

@Composable
expect fun rememberAudioPermissionLauncher(onGranted: () -> Unit, onDenied: () -> Unit): () -> Unit

@Composable
expect fun rememberHasAudioPermission(): Boolean

@Composable
expect fun rememberOpenDocumentWithChooser(): (String, String) -> Unit

expect fun applyImageAdjustments(
    bytes: ByteArray,
    brightness: Float = 0f,
    contrast: Float = 1f,
    saturation: Float = 1f,
    cropAspect: Float? = null,
    warmth: Float = 0f,
    hue: Float = 0f,
    vignette: Float = 0f,
    skinSmooth: Float = 0f,
    presetId: String = "original",
    cropLeft: Float = 0f,
    cropTop: Float = 0f,
    cropRight: Float = 1f,
    cropBottom: Float = 1f
): ByteArray

expect class AudioRecorder() {
    fun startRecording()
    fun stopRecording(onResult: (ByteArray?) -> Unit)
    fun getMaxAmplitude(): Int
}

expect class AudioPlayer() {
    fun play(url: String, isRingtone: Boolean = false)
    /** Caller's waiting tone on the voice-call channel; follows the speaker/earpiece choice. */
    fun playCallTone(url: String, speakerOn: Boolean)
    fun setCallToneSpeaker(on: Boolean)
    fun pause()
    fun resume()
    fun stop()
    fun setSpeed(speed: Float)
}
