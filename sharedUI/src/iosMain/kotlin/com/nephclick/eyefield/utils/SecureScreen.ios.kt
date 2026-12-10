package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationUserDidTakeScreenshotNotification
import platform.UIKit.UIScreen
import platform.UIKit.UIScreenCapturedDidChangeNotification

@Composable
actual fun SecureScreen(enabled: Boolean) {
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose {}

        val center = NSNotificationCenter.defaultCenter
        val screenshotObserver = center.addObserverForName(
            name = UIApplicationUserDidTakeScreenshotNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { _ ->
            com.nephclick.eyefield.ui.components.AppSnackbar.show(
                "Privacy Mode: Screenshot detected"
            )
        }
        val captureObserver = center.addObserverForName(
            name = UIScreenCapturedDidChangeNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue
        ) { _ ->
            if (UIScreen.mainScreen.isCaptured()) {
                com.nephclick.eyefield.ui.components.AppSnackbar.show(
                    "Privacy Mode: Screen recording detected"
                )
            }
        }

        onDispose {
            center.removeObserver(screenshotObserver)
            center.removeObserver(captureObserver)
        }
    }
}
