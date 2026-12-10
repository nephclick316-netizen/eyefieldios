@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nephclick.eyefield.utils

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

internal fun iosTopViewController(): UIViewController? {
    val app = UIApplication.sharedApplication
    var root: UIViewController? = null

    val scenes = app.connectedScenes
    for (scene in scenes) {
        val windowScene = scene as? UIWindowScene ?: continue
        val windows = windowScene.windows
        for (w in windows) {
            val win = w as? UIWindow ?: continue
            if (win.isKeyWindow()) {
                root = win.rootViewController
                break
            }
        }
        if (root != null) break
    }

    if (root == null) {
        @Suppress("DEPRECATION")
        root = app.keyWindow?.rootViewController
    }

    var current = root
    while (current?.presentedViewController != null) {
        current = current.presentedViewController
    }
    return current
}

internal fun ByteArray.toIosNSData(): NSData =
    if (isEmpty()) NSData() else usePinned {
        NSData.create(bytes = it.addressOf(0), length = size.toULong())
    }

internal fun NSData.toIosByteArray(): ByteArray {
    val len = length.toInt()
    if (len <= 0) return ByteArray(0)
    val out = ByteArray(len)
    out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

internal fun openIosUrl(urlString: String) {
    val url = NSURL.URLWithString(urlString) ?: return
    dispatch_async(dispatch_get_main_queue()) {
        UIApplication.sharedApplication.openURL(
            url,
            options = emptyMap<Any?, Any>(),
            completionHandler = null
        )
    }
}
