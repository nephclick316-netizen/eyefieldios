@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import com.nephclick.eyefield.ui.components.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAssetExportPresetPassthrough
import platform.AVFoundation.AVAssetExportSession
import platform.AVFoundation.AVAssetExportSessionStatusCompleted
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMutableComposition
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.addMutableTrackWithMediaType
import platform.AVFoundation.currentTime
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.preferredTransform
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setTimeRange
import platform.AVFoundation.tracksWithMediaType
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimeRangeMake
import platform.CoreMedia.kCMPersistentTrackID_Invalid
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.UIKit.UIColor
import platform.UIKit.UIView
import kotlin.coroutines.resume

private fun videoEditorDir(): String {
    val dir = "${getAppCacheDir()}/video_editor"
    val fm = NSFileManager.defaultManager
    if (!fm.fileExistsAtPath(dir)) {
        fm.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
    }
    return dir
}

actual suspend fun writeTempVideoFile(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
    try {
        val dir = videoEditorDir()
        val ts = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
        val path = "$dir/src_$ts.mp4"
        if (bytes.toIosNSData().writeToFile(path, atomically = true)) path else null
    } catch (_: Throwable) {
        null
    }
}

actual fun localVideoDurationSeconds(path: String): Float? {
    return try {
        val url = NSURL.fileURLWithPath(path)
        val asset = AVURLAsset.URLAssetWithURL(url, options = null)
        val secs = CMTimeGetSeconds(asset.duration)
        if (secs.isNaN() || secs.isInfinite() || secs <= 0.0) null else secs.toFloat()
    } catch (_: Throwable) {
        null
    }
}

actual suspend fun trimVideo(
    inputBytes: ByteArray,
    startTimeSeconds: Float,
    endTimeSeconds: Float,
    removeAudio: Boolean
): ByteArray? = withContext(Dispatchers.IO) {
    val fm = NSFileManager.defaultManager
    val dir = videoEditorDir()
    val ts = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
    val srcPath = "$dir/trim_in_$ts.mp4"
    val outPath = "$dir/trim_out_$ts.mp4"

    try {
        if (!inputBytes.toIosNSData().writeToFile(srcPath, atomically = true)) return@withContext null
        if (fm.fileExistsAtPath(outPath)) fm.removeItemAtPath(outPath, error = null)

        val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(srcPath), options = null)
        val start = CMTimeMakeWithSeconds(startTimeSeconds.toDouble().coerceAtLeast(0.0), 600)
        val dur = CMTimeMakeWithSeconds((endTimeSeconds - startTimeSeconds).toDouble().coerceAtLeast(0.1), 600)
        val range = CMTimeRangeMake(start, dur)

        val exportAsset = if (removeAudio) {
            val composition = AVMutableComposition()
            val videoTracks = asset.tracksWithMediaType(AVMediaTypeVideo)
            val srcVideo = videoTracks.firstOrNull() as? AVAssetTrack
            if (srcVideo != null) {
                val compVideo = composition.addMutableTrackWithMediaType(
                    AVMediaTypeVideo,
                    preferredTrackID = kCMPersistentTrackID_Invalid
                )
                compVideo?.preferredTransform = srcVideo.preferredTransform
                compVideo?.insertTimeRange(range, ofTrack = srcVideo, atTime = CMTimeMake(0, 600), error = null)
            }
            composition
        } else {
            asset
        }

        val session = AVAssetExportSession(asset = exportAsset, presetName = AVAssetExportPresetPassthrough)
            ?: return@withContext null
        session.outputURL = NSURL.fileURLWithPath(outPath)
        session.outputFileType = AVFileTypeMPEG4
        session.shouldOptimizeForNetworkUse = true
        if (!removeAudio) {
            session.setTimeRange(range)
        }

        val completed = suspendCancellableCoroutine<Boolean> { cont ->
            cont.invokeOnCancellation { session.cancelExport() }
            session.exportAsynchronouslyWithCompletionHandler {
                if (cont.isActive) {
                    cont.resume(session.status == AVAssetExportSessionStatusCompleted)
                }
            }
        }

        if (completed && fm.fileExistsAtPath(outPath)) {
            NSData.dataWithContentsOfFile(outPath)?.toIosByteArray()
        } else {
            null
        }
    } catch (_: Throwable) {
        null
    } finally {
        fm.removeItemAtPath(srcPath, error = null)
        fm.removeItemAtPath(outPath, error = null)
    }
}

@Composable
actual fun VideoClipPreview(
    path: String,
    clipStartMs: Long,
    clipEndMs: Long,
    muted: Boolean,
    modifier: Modifier
) {
    var isPlaying by remember { mutableStateOf(true) }
    val player = remember(path) {
        val url = if (path.startsWith("/")) NSURL.fileURLWithPath(path) else NSURL.URLWithString(path)
        if (url != null) {
            AVPlayer.playerWithURL(url).apply {
                this.muted = muted
                play()
            }
        } else {
            AVPlayer()
        }
    }

    DisposableEffect(player) {
        onDispose { player.pause() }
    }
    LaunchedEffect(muted) { player.muted = muted }
    LaunchedEffect(isPlaying) {
        if (isPlaying) player.play() else player.pause()
    }
    LaunchedEffect(clipStartMs) {
        player.seekToTime(CMTimeMake(clipStartMs, 1000))
    }
    LaunchedEffect(player, clipStartMs, clipEndMs) {
        while (isActive) {
            val posMs = (CMTimeGetSeconds(player.currentTime()) * 1000.0).toLong()
            if (clipEndMs > clipStartMs && (posMs >= clipEndMs || posMs < clipStartMs - 250)) {
                player.seekToTime(CMTimeMake(clipStartMs, 1000))
                if (isPlaying) player.play()
            }
            delay(100)
        }
    }

    Box(
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
        ) { isPlaying = !isPlaying },
        contentAlignment = Alignment.Center
    ) {
        UIKitView(
            factory = {
                val layer = AVPlayerLayer.playerLayerWithPlayer(player).apply {
                    videoGravity = AVLayerVideoGravityResizeAspect
                }
                object : UIView(frame = platform.CoreGraphics.CGRectMake(0.0, 0.0, 100.0, 100.0)) {
                    init {
                        backgroundColor = UIColor.blackColor
                        this.layer.addSublayer(layer)
                    }

                    override fun layoutSubviews() {
                        super.layoutSubviews()
                        layer.frame = bounds
                    }
                }
            },
            modifier = Modifier.matchParentSize(),
            onRelease = { player.pause() }
        )

        if (!isPlaying) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    AppIcons.Play,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}
