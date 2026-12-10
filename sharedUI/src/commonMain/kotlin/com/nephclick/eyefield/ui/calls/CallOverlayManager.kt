package com.nephclick.eyefield.ui.calls

import com.nephclick.eyefield.models.Profile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveCallRequest(
    val otherUser: Profile,
    val isVideoCall: Boolean,
    val isIncoming: Boolean = false,
    val existingChannelName: String? = null,
    val existingCallLogId: String? = null,
    val autoAccept: Boolean = false
)

/**
 * Holds the active call rendered as a full-screen overlay above the main Navigator
 * in App.kt. Keeping the underlying Navigator mounted ensures that when a call ends,
 * the user returns to the exact screen, tab, scroll position, and draft state they were on.
 */
object CallOverlayManager {
    private val _activeCall = MutableStateFlow<ActiveCallRequest?>(null)
    val activeCall: StateFlow<ActiveCallRequest?> = _activeCall.asStateFlow()

    /** The call keeps running in a small floating window while the user uses the rest of the app. */
    private val _isMinimized = MutableStateFlow(false)
    val isMinimized: StateFlow<Boolean> = _isMinimized.asStateFlow()

    /** The whole app is shown in Android's picture-in-picture window (user left the app mid-call). */
    private val _isInPictureInPicture = MutableStateFlow(false)
    val isInPictureInPicture: StateFlow<Boolean> = _isInPictureInPicture.asStateFlow()

    val isCallActive: Boolean
        get() = _activeCall.value != null

    fun launch(request: ActiveCallRequest) {
        // Already in a call (e.g. minimized): starting another one would silently cut the first.
        // Bring the current call back instead.
        if (_activeCall.value != null && !request.isIncoming) {
            _isMinimized.value = false
            return
        }
        _isMinimized.value = false
        _activeCall.value = request
    }

    fun dismiss() {
        _activeCall.value = null
        _isMinimized.value = false
    }

    fun minimize() {
        if (_activeCall.value != null) _isMinimized.value = true
    }

    fun expand() {
        _isMinimized.value = false
    }

    fun setInPictureInPicture(inPip: Boolean) {
        _isInPictureInPicture.value = inPip
        // The picture-in-picture window shows the full call screen, not the floating bubble
        if (inPip) _isMinimized.value = false
    }
}
