package com.nephclick.eyefield.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability

private const val PLAY_STORE_PACKAGE = "com.nephclick.eyefield"
private const val PLAY_STORE_HTTPS = "https://play.google.com/store/apps/details?id=$PLAY_STORE_PACKAGE"

private fun openGooglePlayStore(context: Context) {
    try {
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PLAY_STORE_PACKAGE")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(marketIntent)
    } catch (_: Throwable) {
        try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_STORE_HTTPS)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
        } catch (_: Throwable) {}
    }
}

@Composable
actual fun rememberAppVersionInfo(): AppVersionInfo {
    val context = LocalContext.current
    return remember(context) {
        try {
            val pm = context.packageManager
            val pkgInfo = pm.getPackageInfo(context.packageName, 0)
            val vName = pkgInfo.versionName ?: "1.0.43"
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            AppVersionInfo(versionName = vName, versionCode = vCode)
        } catch (_: Throwable) {
            AppVersionInfo(versionName = "1.0.43", versionCode = 43L)
        }
    }
}

@Composable
actual fun rememberPlayStoreUpdateChecker(
    onResult: (UpdateCheckResult) -> Unit
): () -> Unit {
    val context = LocalContext.current
    return remember(context, onResult) {
        {
            onResult(UpdateCheckResult.Checking)
            try {
                val manager = AppUpdateManagerFactory.create(context)
                manager.appUpdateInfo
                    .addOnSuccessListener { info ->
                        if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
                            onResult(UpdateCheckResult.UpdateAvailable(info.availableVersionCode()))
                            openGooglePlayStore(context)
                        } else {
                            onResult(UpdateCheckResult.UpToDate)
                        }
                    }
                    .addOnFailureListener {
                        openGooglePlayStore(context)
                        onResult(UpdateCheckResult.OpenedStore("Opened Google Play Store to check for updates."))
                    }
            } catch (_: Throwable) {
                openGooglePlayStore(context)
                onResult(UpdateCheckResult.OpenedStore("Opened Google Play Store to check for updates."))
            }
        }
    }
}

@Composable
actual fun rememberOpenAppStore(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { openGooglePlayStore(context) }
    }
}
