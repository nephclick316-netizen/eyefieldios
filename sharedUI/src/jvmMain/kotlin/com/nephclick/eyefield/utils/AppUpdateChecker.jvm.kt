package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable

@Composable
actual fun rememberAppVersionInfo(): AppVersionInfo = AppVersionInfo(versionName = "1.0.43", versionCode = 43L)

@Composable
actual fun rememberPlayStoreUpdateChecker(
    onResult: (UpdateCheckResult) -> Unit
): () -> Unit = {
    onResult(UpdateCheckResult.UpToDate)
}

@Composable
actual fun rememberOpenAppStore(): () -> Unit = {}
