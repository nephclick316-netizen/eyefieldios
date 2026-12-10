package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable

data class AppVersionInfo(
    val versionName: String,
    val versionCode: Long
)

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Checking : UpdateCheckResult()
    data class UpdateAvailable(val availableVersionCode: Int? = null) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data class OpenedStore(val message: String) : UpdateCheckResult()
}

@Composable
expect fun rememberAppVersionInfo(): AppVersionInfo

@Composable
expect fun rememberPlayStoreUpdateChecker(
    onResult: (UpdateCheckResult) -> Unit
): () -> Unit

@Composable
expect fun rememberOpenAppStore(): () -> Unit
