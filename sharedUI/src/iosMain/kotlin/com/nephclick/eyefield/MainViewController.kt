package com.nephclick.eyefield

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    // Offline data, internet detection and the offline / back-online messages
    com.nephclick.eyefield.utils.IosPlatformSetup.start()
    return ComposeUIViewController { App() }
}
