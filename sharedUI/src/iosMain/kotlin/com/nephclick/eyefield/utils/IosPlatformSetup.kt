package com.nephclick.eyefield.utils

import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.network_back_online
import eyefield.sharedui.generated.resources.network_offline
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.darwin.dispatch_get_main_queue

/** iPhone set-up for offline support, run once when the app starts (see MainViewController). */
object IosPlatformSetup {
    private var started = false

    fun start() {
        if (started) return
        started = true
        OfflineStore.backend = IosOfflineStore
        IosNetworkMonitor.start()
        showConnectionChanges()
    }

    /** "You're offline" / "Back online", like the Android toasts. */
    private fun showConnectionChanges() {
        MainScope().launch {
            var previous: Boolean? = null
            NetworkMonitor.isOnline.collect { online ->
                val before = previous
                previous = online
                if (before == null && online) return@collect // no message at start when online
                if (before == online) return@collect
                com.nephclick.eyefield.ui.components.AppSnackbar.show(
                    getString(if (online) Res.string.network_back_online else Res.string.network_offline)
                )
            }
        }
    }
}

/** Saved server data as files in Application Support (not visible to the user, kept by iOS). */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private object IosOfflineStore : OfflineStore.Backend {
    private val dir: String by lazy {
        val base = (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String).orEmpty()
        val path = "$base/offline_data"
        NSFileManager.defaultManager.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        path
    }

    private fun pathFor(key: String): String {
        val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        return "$dir/${safe}_${key.hashCode().toUInt()}.json"
    }

    override fun write(key: String, value: String) {
        NSString.create(string = value).writeToFile(pathFor(key), atomically = true, encoding = NSUTF8StringEncoding, error = null)
    }

    override fun read(key: String): String? {
        val path = pathFor(key)
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return null
        return NSString.stringWithContentsOfFile(path, encoding = NSUTF8StringEncoding, error = null)
    }

    override fun clear() {
        NSFileManager.defaultManager.removeItemAtPath(dir, error = null)
    }
}

/** Tells NetworkMonitor whether the iPhone has internet (Apple's Network framework). */
private object IosNetworkMonitor {
    private var monitor: Any? = null

    fun start() {
        if (monitor != null) return
        val m = nw_path_monitor_create()
        nw_path_monitor_set_update_handler(m) { path ->
            NetworkMonitor.setOnline(nw_path_get_status(path) == nw_path_status_satisfied)
        }
        nw_path_monitor_set_queue(m, dispatch_get_main_queue())
        nw_path_monitor_start(m)
        monitor = m
    }
}
