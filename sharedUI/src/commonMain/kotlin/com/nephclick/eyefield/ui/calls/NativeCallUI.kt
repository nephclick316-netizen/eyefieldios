package com.nephclick.eyefield.ui.calls

import androidx.compose.runtime.Composable

@Composable
expect fun NativeCallUI(
    roomName: String,
    token: String,
    appId: String,
    userAccount: String,
    isVideoCall: Boolean,
    otherUserName: String = "User",
    otherUserAvatarUrl: String? = null,
    initialSpeakerOn: Boolean = isVideoCall,
    onCallEnded: () -> Unit
)

/** System back button / gesture while a call is on screen (Android); no-op elsewhere. */
@Composable
expect fun CallBackHandler(enabled: Boolean, onBack: () -> Unit)
