@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.useContents
import org.jetbrains.skia.Image
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIGraphicsBeginImageContextWithOptions
import platform.UIKit.UIGraphicsEndImageContext
import platform.UIKit.UIGraphicsGetImageFromCurrentImageContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImageOrientation
import kotlin.math.max
import kotlin.math.min

/**
 * Redraws a UIImage with orientation baked into pixel data (equivalent to Android's EXIF rotation)
 * and downscales to at most [maxDim] on the longest side to avoid excessive memory usage.
 */
internal fun normalizeIosImage(bytes: ByteArray, maxDim: Int = 1600): UIImage? {
    val img = UIImage(data = bytes.toIosNSData()) ?: return null
    val (origW, origH) = img.size.useContents { width to height }
    if (origW <= 0.0 || origH <= 0.0) return null

    val scaleDown = min(1.0, maxDim.toDouble() / max(origW, origH))
    val targetW = (origW * scaleDown).coerceAtLeast(1.0)
    val targetH = (origH * scaleDown).coerceAtLeast(1.0)

    if (scaleDown >= 0.999 && img.imageOrientation == UIImageOrientation.UIImageOrientationUp) {
        return img
    }

    UIGraphicsBeginImageContextWithOptions(CGSizeMake(targetW, targetH), false, 1.0)
    img.drawInRect(CGRectMake(0.0, 0.0, targetW, targetH))
    val normalized = UIGraphicsGetImageFromCurrentImageContext()
    UIGraphicsEndImageContext()
    return normalized ?: img
}

actual fun byteArrayToImageBitmap(bytes: ByteArray): ImageBitmap? {
    return try {
        val normalized = normalizeIosImage(bytes, 1200)
        val encoded = if (normalized != null) {
            UIImageJPEGRepresentation(normalized, 0.92)?.toIosByteArray() ?: bytes
        } else {
            bytes
        }
        Image.makeFromEncoded(encoded).toComposeImageBitmap()
    } catch (_: Throwable) {
        try {
            Image.makeFromEncoded(bytes).toComposeImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }
}

actual fun cropImage(
    imageBytes: ByteArray,
    offsetX: Float,
    offsetY: Float,
    scale: Float,
    viewportSize: Int
): ByteArray? {
    return try {
        val original = normalizeIosImage(imageBytes, 1600) ?: return imageBytes
        val cgImage = original.CGImage ?: return imageBytes

        val (w, h) = original.size.useContents { width.toFloat() to height.toFloat() }
        val v = viewportSize.toFloat().coerceAtLeast(50f)

        val s0 = max(v / w, v / h)
        val s = (s0 * scale).coerceAtLeast(0.001f)

        val ws = w * s
        val hs = h * s

        val xImg = (v - ws) / 2f + offsetX
        val yImg = (v - hs) / 2f + offsetY

        var cropX = (-xImg) / s
        var cropY = (-yImg) / s
        val cropSizeOriginal = v / s

        cropX = cropX.coerceIn(0f, (w - 2f).coerceAtLeast(0f))
        cropY = cropY.coerceIn(0f, (h - 2f).coerceAtLeast(0f))
        val maxW = (w - cropX).coerceAtLeast(1f)
        val maxH = (h - cropY).coerceAtLeast(1f)
        val finalCropSize = min(cropSizeOriginal, min(maxW, maxH))
            .coerceIn(1f, min(w, h))

        val cropRect = CGRectMake(
            cropX.toDouble(),
            cropY.toDouble(),
            finalCropSize.toDouble(),
            finalCropSize.toDouble()
        )
        val croppedCg = CGImageCreateWithImageInRect(cgImage, cropRect) ?: return imageBytes
        val croppedImage = UIImage.imageWithCGImage(croppedCg)

        val targetSize = min(finalCropSize.toDouble(), 800.0)
        UIGraphicsBeginImageContextWithOptions(CGSizeMake(targetSize, targetSize), true, 1.0)
        croppedImage.drawInRect(CGRectMake(0.0, 0.0, targetSize, targetSize))
        val finalImage = UIGraphicsGetImageFromCurrentImageContext()
        UIGraphicsEndImageContext()

        val resultImage = finalImage ?: croppedImage
        UIImageJPEGRepresentation(resultImage, 0.85)?.toIosByteArray() ?: imageBytes
    } catch (_: Throwable) {
        imageBytes
    }
}
