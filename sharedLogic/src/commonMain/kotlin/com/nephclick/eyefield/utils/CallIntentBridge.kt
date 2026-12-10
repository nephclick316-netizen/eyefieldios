package com.nephclick.eyefield.utils

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class IncomingCallData(
    val callerId: String,
    val roomName: String,
    val isVideoCall: Boolean,
    val callLogId: String,
    val autoAccept: Boolean = false
)

object CallIntentBridge {
    private val _incomingCallFlow = MutableSharedFlow<IncomingCallData>(replay = 1)
    val incomingCallFlow = _incomingCallFlow.asSharedFlow()

    /**
     * Platform hook invoked when common polling detects an incoming call.
     * Returns true if the platform handled waking the lockscreen / launching native IncomingCallActivity
     * (because the screen was off, locked, or app was in the background).
     * Returns false if the app is actively visible in the foreground and Compose should push CallScreen directly.
     */
    var onIncomingCallDetectedOnPlatform: ((data: IncomingCallData, callerName: String) -> Boolean)? = null

    // ===== Phone system integration (Android Telecom) =====

    /**
     * Implemented by the platform (Android: TelecomHelper) so the phone's own call system knows about
     * EyeField calls: Bluetooth/car/watch buttons, call-waiting and hold when a regular call comes in.
     * [callKey] is the call log id.
     */
    interface SystemCallHooks {
        fun onOutgoingCallStarted(callKey: String, otherName: String, isVideoCall: Boolean)
        fun onIncomingCallRinging(callKey: String, callerId: String, callerName: String, roomName: String, isVideoCall: Boolean)
        fun onCallConnected(callKey: String, isVideoCall: Boolean)
        fun onCallEnded(callKey: String)
        /** Speaker / earpiece chosen in the call screen; the phone system must route the audio. */
        fun onSpeakerChanged(speakerOn: Boolean)
        /** Mic/camera permission was just granted in the call screen (first call ever). */
        fun onCallMediaPermissionsGranted()
    }

    /**
     * True while the phone system has put the EyeField call on hold (e.g. the user answered a
     * regular phone call). The call screen mutes both directions meanwhile.
     */
    val systemHold = kotlinx.coroutines.flow.MutableStateFlow(false)
    var systemCallHooks: SystemCallHooks? = null

    /** Requests from the phone system (e.g. Bluetooth headset button, car screen, smartwatch). */
    sealed class SystemCallAction {
        abstract val callKey: String
        data class Answer(override val callKey: String) : SystemCallAction()
        data class HangUp(override val callKey: String) : SystemCallAction()
    }
    private val _systemCallActions = MutableSharedFlow<SystemCallAction>(extraBufferCapacity = 8)
    val systemCallActions = _systemCallActions.asSharedFlow()
    fun emitSystemCallAction(action: SystemCallAction) { _systemCallActions.tryEmit(action) }

    /** Call keys whose CallScreen is currently on screen (so system answers go to it directly). */
    val visibleCallKeys = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

    fun triggerIncomingCall(data: IncomingCallData) {
        _incomingCallFlow.tryEmit(data)
    }

    fun clear() {
        _incomingCallFlow.resetReplayCache()
    }
}
