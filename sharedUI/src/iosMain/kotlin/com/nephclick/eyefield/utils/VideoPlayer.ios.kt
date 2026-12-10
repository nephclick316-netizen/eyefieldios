@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.ic_mute
import eyefield.sharedui.generated.resources.ic_volume
import org.jetbrains.compose.resources.painterResource
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSURL
import platform.UIKit.UIColor
import platform.UIKit.UIView

@Composable
actual fun VideoPlayer(
    url: String,
    modifier: Modifier,
    autoPlay: Boolean,
    onClick: (() -> Unit)?
) {
    var isMuted by remember { mutableStateOf(autoPlay) }

    val player = remember(url) {
        val nsUrl = if (url.startsWith("/")) NSURL.fileURLWithPath(url) else NSURL.URLWithString(url)
        if (nsUrl != null) {
            AVPlayer.playerWithURL(nsUrl).apply {
                muted = isMuted
                if (autoPlay) play()
            }
        } else {
            AVPlayer()
        }
    }

    LaunchedEffect(isMuted) {
        player.muted = isMuted
    }

    DisposableEffect(url) {
        onDispose {
            player.pause()
        }
    }

    Box(
        modifier = if (onClick != null) {
            modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
        } else {
            modifier
        }
    ) {
        UIKitView(
            factory = {
                val controller = AVPlayerViewController().apply {
                    this.player = player
                    showsPlaybackControls = true
                    videoGravity = AVLayerVideoGravityResizeAspect
                }
                val container = object : UIView(frame = controller.view.frame) {
                    val vc = controller // strongly retain controller
                    override fun layoutSubviews() {
                        super.layoutSubviews()
                        vc.view.setFrame(bounds)
                    }
                }
                container.backgroundColor = UIColor.blackColor
                container.addSubview(controller.view)
                container
            },
            modifier = Modifier.matchParentSize(),
            onRelease = {
                player.pause()
            }
        )

        IconButton(
            onClick = { isMuted = !isMuted },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 60.dp, end = 16.dp)
                .size(36.dp)
                .shadow(elevation = 4.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f))
        ) {
            Image(
                painter = painterResource(if (isMuted) Res.drawable.ic_mute else Res.drawable.ic_volume),
                contentDescription = if (isMuted) "Unmute" else "Mute",
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
