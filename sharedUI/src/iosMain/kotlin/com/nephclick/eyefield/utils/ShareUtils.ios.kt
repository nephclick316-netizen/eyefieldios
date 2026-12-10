package com.nephclick.eyefield.utils

import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.popoverPresentationController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual fun shareText(context: Any?, text: String) {
    dispatch_async(dispatch_get_main_queue()) {
        val vc = iosTopViewController() ?: return@dispatch_async
        val activityVC = UIActivityViewController(
            activityItems = listOf(text),
            applicationActivities = null
        )
        // Prevent crash on iPad
        activityVC.popoverPresentationController?.sourceView = vc.view
        vc.presentViewController(activityVC, animated = true, completion = null)
    }
}

actual fun openAppSettings(context: Any?) {
    openIosUrl(UIApplicationOpenSettingsURLString)
}
