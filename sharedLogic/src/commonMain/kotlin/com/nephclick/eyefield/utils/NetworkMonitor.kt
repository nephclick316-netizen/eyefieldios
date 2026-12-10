package com.nephclick.eyefield.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the phone currently has a working internet connection. The platform feeds it (Android:
 * ConnectivityManager in MainActivity). While offline, server reads answer straight from the data
 * saved on the phone instead of waiting for network timeouts.
 */
object NetworkMonitor {
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    fun setOnline(online: Boolean) {
        _isOnline.value = online
    }
}
