package com.nephclick.eyefield.utils

import platform.UIKit.UIApplicationOpenSettingsURLString

actual fun openCallSettings(context: Any?) {
    openIosUrl(UIApplicationOpenSettingsURLString)
}
