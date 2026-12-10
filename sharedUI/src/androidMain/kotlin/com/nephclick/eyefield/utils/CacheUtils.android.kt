package com.nephclick.eyefield.utils

import android.content.Context

actual fun getAppCacheDir(): String {
    val ctx = try { java.lang.Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context } catch (_: Exception) { null }
    return ctx?.cacheDir?.absolutePath ?: ""
}

actual fun saveTempPreviewFile(bytes: ByteArray, extension: String): String? {
    return try {
        val dir = java.io.File(getAppCacheDir(), "studio_preview").apply { if (!exists()) mkdirs() }
        val f = java.io.File(dir, "preview_${System.currentTimeMillis()}.$extension")
        f.writeBytes(bytes)
        f.absolutePath
    } catch (_: Exception) {
        null
    }
}