@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSJSONSerialization
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithURL
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private const val IOS_BUNDLE_ID = "com.nephclick.eyefield"
private const val APP_STORE_SEARCH_URL = "https://apps.apple.com/search?term=EyeField"

private fun currentIosVersionInfo(): AppVersionInfo {
    val info = NSBundle.mainBundle.infoDictionary
    val versionName = (info?.get("CFBundleShortVersionString") as? String)?.ifBlank { null } ?: "1.0.43"
    val buildStr = (info?.get("CFBundleVersion") as? String)?.trim()
    val versionCode = buildStr?.toLongOrNull() ?: 43L
    return AppVersionInfo(versionName = versionName, versionCode = versionCode)
}

private fun isNewerVersion(storeVersion: String, currentVersion: String): Boolean {
    val sParts = storeVersion.split(".").map { it.toIntOrNull() ?: 0 }
    val cParts = currentVersion.split(".").map { it.toIntOrNull() ?: 0 }
    val maxLen = maxOf(sParts.size, cParts.size)
    for (i in 0 until maxLen) {
        val sv = sParts.getOrElse(i) { 0 }
        val cv = cParts.getOrElse(i) { 0 }
        if (sv != cv) return sv > cv
    }
    return false
}

@Composable
actual fun rememberAppVersionInfo(): AppVersionInfo {
    return remember { currentIosVersionInfo() }
}

@Composable
actual fun rememberPlayStoreUpdateChecker(
    onResult: (UpdateCheckResult) -> Unit
): () -> Unit {
    return remember(onResult) {
        {
            onResult(UpdateCheckResult.Checking)
            val current = currentIosVersionInfo()
            val lookupUrl = NSURL.URLWithString("https://itunes.apple.com/lookup?bundleId=$IOS_BUNDLE_ID")
            if (lookupUrl == null) {
                onResult(UpdateCheckResult.UpToDate)
                return@remember
            }
            val task = NSURLSession.sharedSession.dataTaskWithURL(lookupUrl) { data: NSData?, _, error ->
                dispatch_async(dispatch_get_main_queue()) {
                    if (error != null || data == null) {
                        openIosUrl(APP_STORE_SEARCH_URL)
                        onResult(UpdateCheckResult.OpenedStore("Opened App Store to check for updates."))
                        return@dispatch_async
                    }
                    try {
                        @Suppress("UNCHECKED_CAST")
                        val json = NSJSONSerialization.JSONObjectWithData(data, options = 0u, error = null) as? Map<String, Any?>
                        @Suppress("UNCHECKED_CAST")
                        val results = json?.get("results") as? List<Map<String, Any?>>
                        val appEntry = results?.firstOrNull()
                        val storeVersion = appEntry?.get("version") as? String
                        val trackViewUrl = appEntry?.get("trackViewUrl") as? String
                        if (storeVersion != null && isNewerVersion(storeVersion, current.versionName)) {
                            onResult(UpdateCheckResult.UpdateAvailable((current.versionCode + 1).toInt()))
                            openIosUrl(trackViewUrl ?: APP_STORE_SEARCH_URL)
                        } else {
                            onResult(UpdateCheckResult.UpToDate)
                        }
                    } catch (_: Throwable) {
                        onResult(UpdateCheckResult.UpToDate)
                    }
                }
            }
            task.resume()
        }
    }
}

@Composable
actual fun rememberOpenAppStore(): () -> Unit {
    return remember {
        { openIosUrl(APP_STORE_SEARCH_URL) }
    }
}
