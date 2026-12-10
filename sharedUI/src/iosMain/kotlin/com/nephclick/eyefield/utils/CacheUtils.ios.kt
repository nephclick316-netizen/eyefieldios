@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile

actual fun getAppCacheDir(): String {
    val paths = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true)
    return paths.firstOrNull() as? String ?: ""
}

actual fun saveTempPreviewFile(bytes: ByteArray, extension: String): String? {
    return try {
        val base = getAppCacheDir()
        if (base.isBlank()) return null
        val dir = "$base/studio_preview"
        val fm = NSFileManager.defaultManager
        if (!fm.fileExistsAtPath(dir)) {
            fm.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
        }
        val ts = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
        val ext = extension.lowercase().trimStart('.').ifBlank { "bin" }
        val path = "$dir/preview_$ts.$ext"
        if (bytes.toIosNSData().writeToFile(path, atomically = true)) path else null
    } catch (_: Throwable) {
        null
    }
}
