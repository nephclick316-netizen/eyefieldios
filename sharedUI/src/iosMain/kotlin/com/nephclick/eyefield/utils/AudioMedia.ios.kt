@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nephclick.eyefield.utils

import platform.AVFAudio.AVAudioQualityHigh
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionModeVoiceChat
import platform.AVFAudio.AVAudioSessionPortOverrideNone
import platform.AVFAudio.AVAudioSessionPortOverrideSpeaker
import platform.AVFAudio.AVEncoderAudioQualityKey
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.seekToTime
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObjectProtocol
import kotlin.math.pow

actual class AudioRecorder actual constructor() {
    private var recorder: AVAudioRecorder? = null
    private var outputPath: String? = null
    private var isStarted: Boolean = false

    actual fun startRecording() {
        try {
            stopSilently()
            val session = AVAudioSession.sharedInstance()
            session.setCategory(
                AVAudioSessionCategoryPlayAndRecord,
                withOptions = AVAudioSessionCategoryOptionDefaultToSpeaker,
                error = null
            )
            session.setActive(true, error = null)

            val dir = "${getAppCacheDir()}/voice_notes"
            val fm = NSFileManager.defaultManager
            if (!fm.fileExistsAtPath(dir)) {
                fm.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
            }
            val ts = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
            val path = "$dir/voice_$ts.m4a"
            outputPath = path
            val url = NSURL.fileURLWithPath(path)

            val settings: Map<Any?, Any?> = mapOf(
                AVFormatIDKey to NSNumber(unsignedInt = kAudioFormatMPEG4AAC),
                AVSampleRateKey to NSNumber(double = 44100.0),
                AVNumberOfChannelsKey to NSNumber(int = 1),
                AVEncoderBitRateKey to NSNumber(int = 96000),
                AVEncoderAudioQualityKey to NSNumber(long = AVAudioQualityHigh)
            )
            val rec = AVAudioRecorder(uRL = url, settings = settings, error = null)
            rec.meteringEnabled = true
            rec.prepareToRecord()
            if (rec.record()) {
                recorder = rec
                isStarted = true
            } else {
                stopSilently()
            }
        } catch (_: Throwable) {
            isStarted = false
            stopSilently()
        }
    }

    actual fun stopRecording(onResult: (ByteArray?) -> Unit) {
        val path = outputPath
        try {
            if (isStarted) {
                recorder?.stop()
            }
        } catch (_: Throwable) {
        } finally {
            recorder = null
            isStarted = false
            try {
                AVAudioSession.sharedInstance().setActive(false, error = null)
            } catch (_: Throwable) {}
        }

        try {
            val fm = NSFileManager.defaultManager
            if (path != null && fm.fileExistsAtPath(path)) {
                val data = NSData.dataWithContentsOfFile(path)
                val bytes = data?.toIosByteArray()
                fm.removeItemAtPath(path, error = null)
                if (bytes != null && bytes.size > 256) {
                    onResult(bytes)
                } else {
                    onResult(null)
                }
            } else {
                onResult(null)
            }
        } catch (_: Throwable) {
            onResult(null)
        }
    }

    actual fun getMaxAmplitude(): Int {
        if (!isStarted) return 0
        return try {
            val rec = recorder ?: return 0
            rec.updateMeters()
            val db = rec.averagePowerForChannel(0u).toDouble() // -160 dB (silence) to 0 dB (max)
            val clamped = db.coerceIn(-60.0, 0.0)
            val linear = 10.0.pow(clamped / 20.0) // 0.001 .. 1.0
            (linear * 32767.0).toInt().coerceIn(0, 32767)
        } catch (_: Throwable) {
            0
        }
    }

    private fun stopSilently() {
        try { recorder?.stop() } catch (_: Throwable) {}
        recorder = null
        isStarted = false
    }
}

actual class AudioPlayer actual constructor() {
    private var player: AVPlayer? = null
    private var endObserver: NSObjectProtocol? = null
    private var currentSpeed: Float = 1f
    private var callToneRouteActive: Boolean = false

    private fun resolveUrl(url: String): NSURL? {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return NSURL.URLWithString(url)
        }
        if (url.startsWith("/")) {
            return NSURL.fileURLWithPath(url)
        }
        // Check bundled Compose resource files
        val bundle = NSBundle.mainBundle
        val nameNoExt = url.substringBeforeLast(".")
        val ext = url.substringAfterLast(".", "")
        bundle.URLForResource(
            name = "compose-resources/composeResources/eyefield.sharedui.generated.resources/files/$nameNoExt",
            withExtension = ext.ifBlank { null }
        )?.let { return it }
        bundle.URLForResource(name = nameNoExt, withExtension = ext.ifBlank { null })?.let { return it }
        return NSURL.URLWithString(url)
    }

    private fun startPlayback(url: String, looping: Boolean, isCallTone: Boolean, speakerOn: Boolean) {
        try {
            releasePlayer()
            val nsUrl = resolveUrl(url) ?: return
            val session = AVAudioSession.sharedInstance()
            if (isCallTone) {
                callToneRouteActive = true
                session.setCategory(AVAudioSessionCategoryPlayAndRecord, mode = AVAudioSessionModeVoiceChat, options = 0u, error = null)
                session.setActive(true, error = null)
                session.overrideOutputAudioPort(
                    if (speakerOn) AVAudioSessionPortOverrideSpeaker else AVAudioSessionPortOverrideNone,
                    error = null
                )
            } else {
                session.setCategory(AVAudioSessionCategoryPlayback, mode = AVAudioSessionModeDefault, options = 0u, error = null)
                session.setActive(true, error = null)
            }

            val item = AVPlayerItem.playerItemWithURL(nsUrl)
            val avPlayer = AVPlayer.playerWithPlayerItem(item)
            player = avPlayer

            if (looping) {
                endObserver = NSNotificationCenter.defaultCenter.addObserverForName(
                    name = AVPlayerItemDidPlayToEndTimeNotification,
                    `object` = item,
                    queue = null
                ) { _ ->
                    avPlayer.seekToTime(CMTimeMake(0, 1))
                    avPlayer.play()
                }
            }

            avPlayer.play()
            if (currentSpeed != 1f) {
                avPlayer.rate = currentSpeed
            }
        } catch (_: Throwable) {}
    }

    actual fun play(url: String, isRingtone: Boolean) {
        startPlayback(url = url, looping = isRingtone, isCallTone = false, speakerOn = true)
    }

    actual fun playCallTone(url: String, speakerOn: Boolean) {
        startPlayback(url = url, looping = true, isCallTone = true, speakerOn = speakerOn)
    }

    actual fun setCallToneSpeaker(on: Boolean) {
        try {
            val session = AVAudioSession.sharedInstance()
            callToneRouteActive = true
            session.setCategory(AVAudioSessionCategoryPlayAndRecord, mode = AVAudioSessionModeVoiceChat, options = 0u, error = null)
            session.setActive(true, error = null)
            session.overrideOutputAudioPort(
                if (on) AVAudioSessionPortOverrideSpeaker else AVAudioSessionPortOverrideNone,
                error = null
            )
        } catch (_: Throwable) {}
    }

    actual fun pause() {
        player?.pause()
    }

    actual fun resume() {
        player?.play()
        if (currentSpeed != 1f) {
            player?.rate = currentSpeed
        }
    }

    actual fun setSpeed(speed: Float) {
        currentSpeed = speed
        val p = player ?: return
        if (p.rate > 0f) {
            p.rate = speed
        }
    }

    actual fun stop() {
        releasePlayer()
        if (callToneRouteActive) {
            callToneRouteActive = false
            try {
                val session = AVAudioSession.sharedInstance()
                session.overrideOutputAudioPort(AVAudioSessionPortOverrideNone, error = null)
                session.setActive(false, error = null)
            } catch (_: Throwable) {}
        }
    }

    private fun releasePlayer() {
        endObserver?.let {
            NSNotificationCenter.defaultCenter.removeObserver(it)
            endObserver = null
        }
        try {
            player?.pause()
        } catch (_: Throwable) {}
        player = null
    }
}
