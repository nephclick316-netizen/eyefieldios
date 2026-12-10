package com.nephclick.eyefield.ui.calls

import platform.UIKit.UIView

interface IosAgoraCallListener {
    fun onJoinChannelSuccess(uid: Int)
    fun onUserJoined(uid: Int)
    fun onUserOffline(uid: Int, dropped: Boolean)
    fun onUserMuteVideo(uid: Int, muted: Boolean)
    fun onConnectionStateChanged(reconnecting: Boolean, failed: Boolean)
    fun onNetworkQuality(uid: Int, quality: Int)
    fun onError(code: Int)
}

interface IosAgoraCallEngine {
    fun joinChannel(
        appId: String,
        token: String,
        channelName: String,
        userAccount: String,
        isVideoCall: Boolean,
        speakerOn: Boolean,
        localView: UIView,
        listener: IosAgoraCallListener
    )

    fun attachRemoteVideo(uid: Int, view: UIView)
    fun setMicMuted(muted: Boolean)
    fun setCameraOff(off: Boolean)
    fun setSpeakerOn(on: Boolean)
    fun switchCamera()
    fun leaveChannel()
}

object IosAgoraBridge {
    var engine: IosAgoraCallEngine? = null
        private set

    fun register(engine: IosAgoraCallEngine) {
        this.engine = engine
    }
}
