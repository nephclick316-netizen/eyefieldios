package com.nephclick.eyefield.utils

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberGalleryLauncher(onImagePicked: (ByteArray?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    withContext(Dispatchers.Main) {
                        onImagePicked(bytes)
                    }
                } catch (e: Throwable) {
                    android.util.Log.e("ImagePicker", "Failed to read gallery image", e)
                    withContext(Dispatchers.Main) {
                        onImagePicked(null)
                    }
                }
            }
        } else {
            onImagePicked(null)
        }
    }
    return {
        try {
            launcher.launch("image/*")
        } catch (e: Throwable) {
            android.util.Log.e("ImagePicker", "Failed to launch gallery", e)
        }
    }
}

@Composable
actual fun rememberMediaGalleryLauncher(onMediaPicked: (ByteArray?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    val type = context.contentResolver.getType(uri) ?: ""
                    val ext = if (type.startsWith("video/")) "mp4" else "jpg"
                    withContext(Dispatchers.Main) {
                        onMediaPicked(bytes, ext)
                    }
                } catch (e: Throwable) {
                    android.util.Log.e("ImagePicker", "Failed to read media", e)
                    withContext(Dispatchers.Main) {
                        onMediaPicked(null, null)
                    }
                }
            }
        } else {
            onMediaPicked(null, null)
        }
    }
    return {
        try {
            launcher.launch("*/*")
        } catch (e: Throwable) {
            android.util.Log.e("ImagePicker", "Failed to launch media gallery", e)
        }
    }
}

@Composable
actual fun rememberCameraLauncher(onImagePicked: (ByteArray?) -> Unit): () -> Unit {
    val context = LocalContext.current
    var currentPhotoUriString by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val latestCallback by rememberUpdatedState(onImagePicked)
    
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uriStr = currentPhotoUriString
        if (success && uriStr != null) {
            try {
                val uri = Uri.parse(uriStr)
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                latestCallback(bytes)
            } catch (e: Throwable) {
                android.util.Log.e("CameraLauncher", "Failed to read camera photo", e)
                latestCallback(null)
            }
        } else {
            latestCallback(null)
        }
    }

    val launchCamera = {
        try {
            val imagesDir = File(context.cacheDir, "camera_images")
            if (!imagesDir.exists()) imagesDir.mkdirs()
            val tempFile = File.createTempFile("camera_", ".jpg", imagesDir)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)
            currentPhotoUriString = uri.toString()
            cameraLauncher.launch(uri)
        } catch (e: Throwable) {
            android.util.Log.e("CameraLauncher", "Error launching camera", e)
            Toast.makeText(context, "Cannot open camera: ${e.message}", Toast.LENGTH_SHORT).show()
            latestCallback(null)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            launchCamera()
        } else {
            Toast.makeText(context, "Camera permission is required to take photos", Toast.LENGTH_SHORT).show()
        }
    }

    return {
        try {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                launchCamera()
            } else {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        } catch (e: Throwable) {
            android.util.Log.e("CameraLauncher", "Camera launch failed", e)
            latestCallback(null)
        }
    }
}

internal fun decodeBitmapRespectingExif(bytes: ByteArray, options: BitmapFactory.Options? = null): Bitmap? {
    val decoded = if (options != null) {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    } else {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } ?: return null

    val orientation = try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
                .getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL
                )
        } else {
            android.media.ExifInterface.ORIENTATION_NORMAL
        }
    } catch (_: Throwable) {
        android.media.ExifInterface.ORIENTATION_NORMAL
    }

    val matrix = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return decoded
    }

    return try {
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        rotated
    } catch (_: Throwable) {
        decoded
    }
}

actual fun compressImage(bytes: ByteArray, maxWidth: Int, maxHeight: Int, quality: Int): ByteArray {
    val options = BitmapFactory.Options()
    options.inJustDecodeBounds = true
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)

    var inSampleSize = 1
    if (options.outHeight > maxHeight || options.outWidth > maxWidth) {
        val halfHeight: Int = options.outHeight / 2
        val halfWidth: Int = options.outWidth / 2
        while (halfHeight / inSampleSize >= maxHeight && halfWidth / inSampleSize >= maxWidth) {
            inSampleSize *= 2
        }
    }

    options.inJustDecodeBounds = false
    options.inSampleSize = inSampleSize

    val decodedBitmap = decodeBitmapRespectingExif(bytes, options)
        ?: return bytes // If decoding fails, return original bytes

    val outputStream = ByteArrayOutputStream()
    decodedBitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)
    val compressedBytes = outputStream.toByteArray()
    decodedBitmap.recycle()
    return compressedBytes
}

@Composable
actual fun rememberVideoGalleryLauncher(onVideoPicked: (ByteArray?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            onVideoPicked(bytes, "mp4")
        } else {
            onVideoPicked(null, null)
        }
    }
    return remember { { launcher.launch("video/*") } }
}

@Composable
actual fun rememberVideoCameraLauncher(onVideoPicked: (ByteArray?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    var currentVideoUri by remember { mutableStateOf<Uri?>(null) }
    
    val contract = object : androidx.activity.result.contract.ActivityResultContract<Uri, Boolean>() {
        override fun createIntent(context: android.content.Context, input: Uri): android.content.Intent {
            return android.content.Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE)
                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, input)
                .putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT, 30)
                .putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY, 0)
        }
        override fun parseResult(resultCode: Int, intent: android.content.Intent?): Boolean {
            return resultCode == android.app.Activity.RESULT_OK
        }
    }

    val videoLauncher = rememberLauncherForActivityResult(contract) { success ->
        if (success && currentVideoUri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(currentVideoUri!!)?.use { it.readBytes() }
                onVideoPicked(bytes, "mp4")
            } catch (e: Exception) {
                android.util.Log.e("VideoCameraLauncher", "Failed to read video", e)
                onVideoPicked(null, null)
            }
        } else {
            onVideoPicked(null, null)
        }
    }

    val launchVideoCamera = {
        try {
            val videosDir = File(context.cacheDir, "camera_videos")
            if (!videosDir.exists()) videosDir.mkdirs()
            val tempFile = File.createTempFile("camera_", ".mp4", videosDir)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)
            currentVideoUri = uri
            videoLauncher.launch(uri)
        } catch (e: Exception) {
            android.util.Log.e("VideoCameraLauncher", "Error launching video camera", e)
            Toast.makeText(context, "Cannot open video camera: ${e.message}", Toast.LENGTH_SHORT).show()
            onVideoPicked(null, null)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            launchVideoCamera()
        } else {
            Toast.makeText(context, "Camera permission is required to record video", Toast.LENGTH_SHORT).show()
        }
    }

    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchVideoCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
}

@Composable
actual fun rememberDocumentPickerLauncher(onDocumentPicked: (ByteArray?, String?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            // Basic extension resolution, ideally you'd use ContentResolver to get mime type and extension
            val type = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val ext = if (type.contains("pdf")) "pdf" else if (type.contains("doc")) "docx" else "bin"
            onDocumentPicked(bytes, type, ext)
        } else {
            onDocumentPicked(null, null, null)
        }
    }
    return remember { { launcher.launch("*/*") } }
}

@Composable
actual fun rememberAudioPickerLauncher(onAudioPicked: (ByteArray?, String?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                val mime = context.contentResolver.getType(uri) ?: "audio/mpeg"
                var displayName = "audio"
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = cursor.getString(idx) ?: displayName
                    }
                }
                val ext = when {
                    displayName.endsWith(".m4a", true) || mime.contains("mp4") || mime.contains("m4a") -> "m4a"
                    displayName.endsWith(".wav", true) || mime.contains("wav") -> "wav"
                    displayName.endsWith(".ogg", true) || mime.contains("ogg") -> "ogg"
                    else -> "mp3"
                }
                onAudioPicked(bytes, displayName, ext)
            } catch (e: Exception) {
                onAudioPicked(null, null, null)
            }
        } else {
            onAudioPicked(null, null, null)
        }
    }
    return remember { { launcher.launch("audio/*") } }
}

@Composable
actual fun rememberLocationPickerLauncher(onLocationPicked: (Double?, Double?, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    fun fetchLastLocation() {
        try {
            val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager
            val providers = listOf(
                android.location.LocationManager.GPS_PROVIDER,
                android.location.LocationManager.NETWORK_PROVIDER,
                android.location.LocationManager.PASSIVE_PROVIDER
            )
            var best: android.location.Location? = null
            for (p in providers) {
                try {
                    val loc = lm?.getLastKnownLocation(p)
                    if (loc != null && (best == null || loc.time > best.time)) {
                        best = loc
                    }
                } catch (_: SecurityException) {}
            }
            if (best != null) {
                val label = try {
                    @Suppress("DEPRECATION")
                    val addrs = android.location.Geocoder(context, java.util.Locale.getDefault()).getFromLocation(best.latitude, best.longitude, 1)
                    val a = addrs?.firstOrNull()
                    listOfNotNull(a?.thoroughfare, a?.locality, a?.countryName).joinToString(", ").ifBlank { "Shared Location" }
                } catch (_: Exception) {
                    "Shared Location"
                }
                onLocationPicked(best.latitude, best.longitude, label)
            } else {
                Toast.makeText(context, "Unable to get GPS location. Please enable Location services.", Toast.LENGTH_SHORT).show()
                onLocationPicked(null, null, null)
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Location error: ${e.message}", Toast.LENGTH_SHORT).show()
            onLocationPicked(null, null, null)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchLastLocation()
        } else {
            Toast.makeText(context, "Location permission is required to share your location", Toast.LENGTH_SHORT).show()
            onLocationPicked(null, null, null)
        }
    }

    return {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            fetchLastLocation()
        } else {
            permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
}

actual fun openLocationInMaps(context: Any?, lat: Double, lng: Double, label: String) {
    val ctx = context as? android.content.Context ?: return
    try {
        val encoded = android.net.Uri.encode(label)
        val geoUri = android.net.Uri.parse("geo:$lat,$lng?q=$lat,$lng($encoded)")
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, geoUri).apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    } catch (_: Exception) {
        try {
            val webUri = android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")
            val webIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, webUri).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(webIntent)
        } catch (_: Exception) {}
    }
}

actual class AudioRecorder actual constructor() {
    private var recorder: android.media.MediaRecorder? = null
    private var outputFile: File? = null
    private var isStarted: Boolean = false

    actual fun startRecording() {
        try {
            stopSilently()
            val cacheDir = File(getAppCacheDir(), "voice_notes").apply { if (!exists()) mkdirs() }
            outputFile = File(cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            val r = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val appCtx = try {
                    Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication")
                        .invoke(null) as? android.content.Context
                } catch (_: Throwable) { null }
                if (appCtx != null) android.media.MediaRecorder(appCtx) else @Suppress("DEPRECATION") android.media.MediaRecorder()
            } else {
                @Suppress("DEPRECATION")
                android.media.MediaRecorder()
            }
            r.apply {
                setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96000)
                setAudioSamplingRate(44100)
                setOutputFile(outputFile?.absolutePath)
                prepare()
                start()
            }
            recorder = r
            isStarted = true
        } catch (e: Throwable) {
            android.util.Log.e("AudioRecorder", "startRecording failed", e)
            isStarted = false
            stopSilently()
        }
    }

    actual fun stopRecording(onResult: (ByteArray?) -> Unit) {
        val file = outputFile
        try {
            if (isStarted) {
                recorder?.stop()
            }
        } catch (e: Throwable) {
            android.util.Log.w("AudioRecorder", "stop() error (too short?): ${e.message}")
        } finally {
            try { recorder?.release() } catch (_: Throwable) {}
            recorder = null
            isStarted = false
        }
        try {
            if (file != null && file.exists() && file.length() > 256) {
                val bytes = file.readBytes()
                file.delete()
                onResult(bytes)
            } else {
                file?.delete()
                onResult(null)
            }
        } catch (e: Throwable) {
            android.util.Log.e("AudioRecorder", "Failed reading recorded file", e)
            onResult(null)
        }
    }

    actual fun getMaxAmplitude(): Int {
        return try {
            if (isStarted) recorder?.maxAmplitude ?: 0 else 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun stopSilently() {
        try { recorder?.reset() } catch (_: Throwable) {}
        try { recorder?.release() } catch (_: Throwable) {}
        recorder = null
        isStarted = false
    }
}

@Composable
actual fun rememberHasAudioPermission(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}

actual fun applyImageAdjustments(
    bytes: ByteArray,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    cropAspect: Float?,
    warmth: Float,
    hue: Float,
    vignette: Float,
    skinSmooth: Float,
    presetId: String,
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float
): ByteArray {
    return try {
        val decoded = decodeBitmapRespectingExif(bytes) ?: return bytes
        val w = decoded.width
        val h = decoded.height
        val hasCustomCrop = cropLeft > 0.005f || cropTop > 0.005f || cropRight < 0.995f || cropBottom < 0.995f
        val cropped = if (hasCustomCrop) {
            val l = (cropLeft.coerceIn(0f, 0.95f) * w).toInt().coerceIn(0, w - 1)
            val t = (cropTop.coerceIn(0f, 0.95f) * h).toInt().coerceIn(0, h - 1)
            val r = (cropRight.coerceIn(0.05f, 1f) * w).toInt().coerceIn(l + 1, w)
            val b = (cropBottom.coerceIn(0.05f, 1f) * h).toInt().coerceIn(t + 1, h)
            Bitmap.createBitmap(decoded, l, t, (r - l).coerceAtLeast(1), (b - t).coerceAtLeast(1))
        } else if (cropAspect != null && cropAspect > 0f) {
            val currentAspect = w.toFloat() / h.toFloat()
            val (cropW, cropH) = if (currentAspect > cropAspect) {
                (h * cropAspect).toInt().coerceAtLeast(1) to h
            } else {
                w to (w / cropAspect).toInt().coerceAtLeast(1)
            }
            val startX = ((w - cropW) / 2).coerceAtLeast(0)
            val startY = ((h - cropH) / 2).coerceAtLeast(0)
            Bitmap.createBitmap(decoded, startX, startY, cropW.coerceAtMost(w - startX), cropH.coerceAtMost(h - startY))
        } else {
            decoded
        }

        val out = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

        // Preset color matrix multipliers
        val presetMatrix = when (presetId) {
            "bw_noir" -> android.graphics.ColorMatrix().apply {
                setSaturation(0f)
                postConcat(android.graphics.ColorMatrix(floatArrayOf(
                    1.22f, 0f, 0f, 0f, -22f,
                    0f, 1.22f, 0f, 0f, -22f,
                    0f, 0f, 1.22f, 0f, -22f,
                    0f, 0f, 0f, 1f, 0f
                )))
            }
            "rose_pink" -> android.graphics.ColorMatrix(floatArrayOf(
                1.12f, 0.06f, 0f, 0f, 14f,
                0f, 0.96f, 0.04f, 0f, 4f,
                0.08f, 0.02f, 1.06f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            ))
            "skin_smooth" -> android.graphics.ColorMatrix(floatArrayOf(
                1.05f, 0.02f, 0f, 0f, 10f,
                0f, 1.03f, 0f, 0f, 8f,
                0f, 0f, 1.01f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f
            ))
            "golden_hour" -> android.graphics.ColorMatrix(floatArrayOf(
                1.16f, 0.04f, 0f, 0f, 12f,
                0f, 1.04f, 0f, 0f, 4f,
                0f, 0f, 0.84f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f
            ))
            "cinematic" -> android.graphics.ColorMatrix(floatArrayOf(
                1.08f, 0f, -0.04f, 0f, 4f,
                0f, 1.02f, 0.02f, 0f, 0f,
                -0.02f, 0.06f, 1.12f, 0f, 6f,
                0f, 0f, 0f, 1f, 0f
            ))
            "vivid" -> android.graphics.ColorMatrix().apply { setSaturation(1.42f) }
            "vintage" -> android.graphics.ColorMatrix(floatArrayOf(
                0.95f, 0.14f, 0.05f, 0f, 16f,
                0.04f, 0.92f, 0.04f, 0f, 12f,
                0.02f, 0.06f, 0.78f, 0f, 14f,
                0f, 0f, 0f, 1f, 0f
            ))
            "cool_ice" -> android.graphics.ColorMatrix(floatArrayOf(
                0.90f, 0f, 0.04f, 0f, -4f,
                0f, 1.02f, 0.04f, 0f, 4f,
                0.04f, 0.06f, 1.16f, 0f, 12f,
                0f, 0f, 0f, 1f, 0f
            ))
            else -> android.graphics.ColorMatrix()
        }

        val combined = android.graphics.ColorMatrix()
        combined.postConcat(presetMatrix)

        // Saturation
        val satMatrix = android.graphics.ColorMatrix().apply { setSaturation(saturation) }
        combined.postConcat(satMatrix)

        // Warmth (shifts Red/Blue balance)
        if (warmth != 0f) {
            val w = warmth.coerceIn(-1f, 1f)
            combined.postConcat(android.graphics.ColorMatrix(floatArrayOf(
                1f + w * 0.18f, 0f, 0f, 0f, w * 14f,
                0f, 1f + w * 0.04f, 0f, 0f, 0f,
                0f, 0f, 1f - w * 0.18f, 0f, -w * 14f,
                0f, 0f, 0f, 1f, 0f
            )))
        }

        // Hue rotation (degrees -180..180)
        if (hue != 0f) {
            val rad = Math.toRadians(hue.toDouble())
            val cosVal = Math.cos(rad).toFloat()
            val sinVal = Math.sin(rad).toFloat()
            val lumR = 0.213f; val lumG = 0.715f; val lumB = 0.072f
            combined.postConcat(android.graphics.ColorMatrix(floatArrayOf(
                lumR + cosVal * (1 - lumR) + sinVal * (-lumR), lumG + cosVal * (-lumG) + sinVal * (-lumG), lumB + cosVal * (-lumB) + sinVal * (1 - lumB), 0f, 0f,
                lumR + cosVal * (-lumR) + sinVal * (0.143f), lumG + cosVal * (1 - lumG) + sinVal * (0.140f), lumB + cosVal * (-lumB) + sinVal * (-0.283f), 0f, 0f,
                lumR + cosVal * (-lumR) + sinVal * (-(1 - lumR)), lumG + cosVal * (-lumG) + sinVal * (lumG), lumB + cosVal * (1 - lumB) + sinVal * (lumB), 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )))
        }

        // Brightness & Contrast
        val translate = (-.5f * contrast + .5f) * 255f + (brightness * 255f)
        combined.postConcat(android.graphics.ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )))

        paint.colorFilter = android.graphics.ColorMatrixColorFilter(combined)
        canvas.drawBitmap(cropped, 0f, 0f, paint)

        // Skin Smooth / Beauty Soft-Glow overlay (downscale + upscale soft light blend)
        val effectiveSmooth = if (presetId == "skin_smooth") maxOf(skinSmooth, 0.45f) else skinSmooth
        if (effectiveSmooth > 0.02f) {
            val scale = (1f / (4f + effectiveSmooth * 6f)).coerceIn(0.08f, 0.25f)
            val smallW = (out.width * scale).toInt().coerceAtLeast(8)
            val smallH = (out.height * scale).toInt().coerceAtLeast(8)
            val blurredSmall = Bitmap.createScaledBitmap(out, smallW, smallH, true)
            val blurredFull = Bitmap.createScaledBitmap(blurredSmall, out.width, out.height, true)
            val glowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                alpha = (effectiveSmooth.coerceIn(0f, 1f) * 105).toInt()
            }
            canvas.drawBitmap(blurredFull, 0f, 0f, glowPaint)
            blurredSmall.recycle()
            blurredFull.recycle()
        }

        // Vignette radial darkening
        if (vignette > 0.02f) {
            val cx = out.width / 2f
            val cy = out.height / 2f
            val radius = Math.hypot(cx.toDouble(), cy.toDouble()).toFloat().coerceAtLeast(1f)
            val vigPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.RadialGradient(
                    cx, cy, radius,
                    intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.argb((vignette.coerceIn(0f, 1f) * 200).toInt(), 0, 0, 0)),
                    floatArrayOf(0.55f, 1.0f),
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), vigPaint)
        }

        val stream = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 88, stream)
        stream.toByteArray()
    } catch (e: Throwable) {
        android.util.Log.e("ImageAdjustments", "Failed adjusting image", e)
        bytes
    }
}

@Composable
actual fun rememberAudioPermissionLauncher(onGranted: () -> Unit, onDenied: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            onGranted()
        } else {
            onDenied()
        }
    }
    return remember { { launcher.launch(android.Manifest.permission.RECORD_AUDIO) } }
}

@Composable
actual fun rememberOpenDocumentWithChooser(): (String, String) -> Unit {
    val context = LocalContext.current
    return remember {
        { url, ext ->
            try {
                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                val uri = android.net.Uri.parse(url)
                val mimeType = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) ?: "*/*"
                intent.setDataAndType(uri, mimeType)
                intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                
                val chooser = android.content.Intent.createChooser(intent, "Open with")
                context.startActivity(chooser)
            } catch (e: Exception) {
                e.printStackTrace()
                // Fallback to browser if no app can handle it
                val browserIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                context.startActivity(browserIntent)
            }
        }
    }
}

actual class AudioPlayer actual constructor() {
    private var mediaPlayer: android.media.MediaPlayer? = null
    /** True while a call tone (ringback) has put the phone in call-audio mode; undone by [stop]. */
    private var callToneRouteActive = false

    private fun appContext(): android.content.Context? = try {
        java.lang.Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? android.content.Context
    } catch (e: Exception) {
        null
    }

    actual fun play(url: String, isRingtone: Boolean) {
        startPlayer(
            url = url,
            usage = if (isRingtone) android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE else android.media.AudioAttributes.USAGE_MEDIA,
            contentType = if (isRingtone) android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION else android.media.AudioAttributes.CONTENT_TYPE_MUSIC,
            looping = isRingtone
        )
    }

    /**
     * Plays the caller's "waiting for the other person" tone on the voice-call channel, so it follows
     * the earpiece/speaker choice (like a normal phone) and isn't silenced by vibrate/Do Not Disturb.
     */
    actual fun playCallTone(url: String, speakerOn: Boolean) {
        setCallToneSpeaker(speakerOn)
        startPlayer(
            url = url,
            usage = android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION,
            contentType = android.media.AudioAttributes.CONTENT_TYPE_SPEECH,
            looping = true
        )
    }

    actual fun setCallToneSpeaker(on: Boolean) {
        val am = appContext()?.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        try {
            am.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
            callToneRouteActive = true
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                if (on) {
                    am.availableCommunicationDevices
                        .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                        ?.let { am.setCommunicationDevice(it) }
                } else {
                    // Back to the default: earpiece, or a connected headset / Bluetooth device
                    am.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = on
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun resetCallToneRoute() {
        if (!callToneRouteActive) return
        callToneRouteActive = false
        val am = appContext()?.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            // The call engine (Agora) sets its own call-audio mode when it joins.
            am.mode = android.media.AudioManager.MODE_NORMAL
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startPlayer(url: String, usage: Int, contentType: Int, looping: Boolean) {
        try {
            releasePlayer()
            mediaPlayer = android.media.MediaPlayer().apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setContentType(contentType)
                        .setUsage(usage)
                        .build()
                )
                if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("/")) {
                    setDataSource(url)
                } else {
                    val context = appContext()
                    if (context != null) {
                        val assetPath = "composeResources/eyefield.sharedui.generated.resources/files/$url"
                        try {
                            val afd = context.assets.openFd(assetPath)
                            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                            afd.close()
                        } catch (e: Exception) {
                            // Fallback to copying to temp file
                            val tempFile = java.io.File(context.cacheDir, url)
                            context.assets.open(assetPath).use { input ->
                                java.io.FileOutputStream(tempFile).use { output ->
                                    input.copyTo(output)
                                }
                            }
                            setDataSource(tempFile.absolutePath)
                        }
                    } else {
                        setDataSource(url)
                    }
                }
                setOnPreparedListener {
                    it.isLooping = looping
                    it.start()
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releasePlayer() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        mediaPlayer = null
    }

    actual fun pause() {
        mediaPlayer?.takeIf { it.isPlaying }?.pause()
    }

    actual fun resume() {
        mediaPlayer?.start()
    }

    actual fun stop() {
        releasePlayer()
        resetCallToneRoute()
    }

    actual fun setSpeed(speed: Float) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            try {
                mediaPlayer?.let {
                    if (it.isPlaying) {
                        val params = it.playbackParams
                        params.speed = speed
                        it.playbackParams = params
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
