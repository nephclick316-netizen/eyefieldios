package com.nephclick.eyefield.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nephclick.eyefield.utils.GlobalState
import kotlin.math.abs

/**
 * Dynamic aspect-ratio image popup viewer:
 * - Hugs the natural aspect ratio of the image (no black letterbox bars).
 * - Supports 2-finger pinch-to-zoom (1x..4x), pan while zoomed, double-tap to zoom/reset,
 *   and swipe-down to dismiss when at 1x.
 * - Optional [headerContent] (e.g., author bar) and [footerContent] (e.g., caption & actions)
 *   rendered cleanly on the card below/above the image instead of overlapping it.
 */
@Composable
fun DynamicZoomableImageDialog(
    imageUrl: String,
    contentDescription: String = "Image",
    onDismiss: () -> Unit,
    initialAspectRatio: Float? = null,
    headerContent: (@Composable () -> Unit)? = null,
    footerContent: (@Composable () -> Unit)? = null
) {
    val isDark = GlobalState.isDarkMode.value ?: isSystemInDarkTheme()
    val cardBg = if (isDark) Color(0xFF141821) else MaterialTheme.colorScheme.surface

    var aspectRatio by remember(imageUrl) {
        mutableStateOf(initialAspectRatio?.coerceIn(0.45f, 2.2f) ?: 1f)
    }
    var scale by remember(imageUrl) { mutableStateOf(1f) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }
    var dismissDragY by remember(imageUrl) { mutableStateOf(0f) }
    var imageBoxSize by remember { mutableStateOf(IntSize.Zero) }

    val animatedDismissY by animateFloatAsState(targetValue = dismissDragY, label = "dismissDragY")
    val scrimAlpha = (0.78f - (abs(animatedDismissY) / 900f)).coerceIn(0.25f, 0.78f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 16.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = if (footerContent != null || headerContent != null) cardBg else Color.Transparent,
                tonalElevation = if (footerContent != null || headerContent != null) 6.dp else 0.dp,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .graphicsLayer {
                        translationY = animatedDismissY
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {} // Consume taps on card so only outside taps dismiss
                    )
            ) {
                Column(modifier = Modifier.fillMaxWidth().wrapContentHeight()) {
                    if (headerContent != null) {
                        headerContent()
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = if (footerContent != null) 420.dp else 600.dp)
                            .aspectRatio(aspectRatio, matchHeightConstraintsFirst = false)
                            .clip(
                                if (headerContent == null && footerContent == null) RoundedCornerShape(22.dp)
                                else if (headerContent == null) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                                else if (footerContent == null) RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                                else RoundedCornerShape(0.dp)
                            )
                            .background(if (isDark) Color(0xFF0E1117) else Color(0xFF1A1D24))
                            .onSizeChanged { imageBoxSize = it },
                        contentAlignment = Alignment.Center
                    ) {
                        // Zoomable / swipeable image layer (separate from close button so taps on close always register)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(imageUrl) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            if (scale > 1.1f) {
                                                scale = 1f
                                                offset = Offset.Zero
                                            } else {
                                                scale = 2.5f
                                            }
                                        }
                                    )
                                }
                                .pointerInput(imageUrl) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        var totalDragY = 0f
                                        var wasMultiTouch = false
                                        do {
                                            val event = awaitPointerEvent()
                                            val pointerCount = event.changes.count { it.pressed }
                                            if (pointerCount >= 2) {
                                                wasMultiTouch = true
                                                val zoomChange = event.calculateZoom()
                                                val panChange = event.calculatePan()
                                                val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                                                scale = newScale
                                                if (newScale > 1.02f) {
                                                    val maxX = (imageBoxSize.width * (newScale - 1f)) / 2f
                                                    val maxY = (imageBoxSize.height * (newScale - 1f)) / 2f
                                                    offset = Offset(
                                                        x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                                        y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                                    )
                                                } else {
                                                    offset = Offset.Zero
                                                }
                                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                            } else if (pointerCount == 1) {
                                                val panChange = event.calculatePan()
                                                if (scale > 1.05f) {
                                                    val maxX = (imageBoxSize.width * (scale - 1f)) / 2f
                                                    val maxY = (imageBoxSize.height * (scale - 1f)) / 2f
                                                    offset = Offset(
                                                        x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                                        y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                                    )
                                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                } else if (!wasMultiTouch && abs(panChange.y) > abs(panChange.x) * 0.8f) {
                                                    totalDragY += panChange.y
                                                    dismissDragY = totalDragY
                                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })

                                        if (scale <= 1.05f && abs(dismissDragY) > 160f) {
                                            onDismiss()
                                        } else {
                                            dismissDragY = 0f
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = contentDescription,
                                contentScale = ContentScale.Fit,
                                onSuccess = { state ->
                                    val size = state.painter.intrinsicSize
                                    if (size.width > 0f && size.height > 0f) {
                                        aspectRatio = (size.width / size.height).coerceIn(0.45f, 2.2f)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    }
                            )
                        }

                        // Close button pill in top-right (sibling ABOVE gesture layer so taps always fire!)
                        if (headerContent == null) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.65f))
                            ) {
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "Close",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    if (footerContent != null) {
                        footerContent()
                    }
                }
            }
        }
    }
}
