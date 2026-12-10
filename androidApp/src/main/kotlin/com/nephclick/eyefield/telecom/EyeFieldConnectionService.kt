package com.nephclick.eyefield.telecom

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.annotation.RequiresApi

/**
 * Registers EyeField calls with Android's phone system (self-managed Telecom calls). The app keeps
 * its own call screens; Telecom adds: Bluetooth headset / car / watch answer and hang-up, correct
 * call-waiting and hold when a regular phone call arrives, and Do Not Disturb handling.
 */
@RequiresApi(Build.VERSION_CODES.O)
class EyeFieldConnectionService : ConnectionService() {

    private fun extrasOf(request: ConnectionRequest?, incoming: Boolean): Bundle {
        val raw = request?.extras ?: Bundle()
        return if (incoming) raw.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS) ?: raw else raw
    }

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val extras = extrasOf(request, incoming = true)
        val key = extras.getString(TelecomHelper.EXTRA_CALL_KEY) ?: request?.address?.schemeSpecificPart.orEmpty()
        val connection = EyeFieldConnection(applicationContext, key, extras, isIncoming = true).apply { setRinging() }
        TelecomHelper.onConnectionCreated(key, connection)
        return connection
    }

    override fun onCreateIncomingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ) {
        // e.g. an emergency call is in progress: show EyeField's own incoming-call screen instead
        val extras = extrasOf(request, incoming = true)
        TelecomHelper.onIncomingConnectionFailed(applicationContext, extras)
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val extras = extrasOf(request, incoming = false)
        val key = extras.getString(TelecomHelper.EXTRA_CALL_KEY) ?: request?.address?.schemeSpecificPart.orEmpty()
        val connection = EyeFieldConnection(applicationContext, key, extras, isIncoming = false).apply { setDialing() }
        TelecomHelper.onConnectionCreated(key, connection)
        return connection
    }

    override fun onCreateOutgoingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ) {
        // The EyeField call still goes ahead; it just isn't visible to the phone system.
        android.util.Log.w("EyeFieldTelecom", "Outgoing self-managed connection refused by Telecom")
    }
}

@RequiresApi(Build.VERSION_CODES.O)
class EyeFieldConnection(
    private val context: Context,
    val callKey: String,
    val callExtras: Bundle,
    val isIncoming: Boolean
) : Connection() {

    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        connectionCapabilities = CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD or CAPABILITY_MUTE
        audioModeIsVoip = true
        val name = callExtras.getString(TelecomHelper.EXTRA_CALLER_NAME) ?: "EyeField"
        setAddress(TelecomHelper.callUri(callKey), TelecomManager.PRESENTATION_ALLOWED)
        setCallerDisplayName(name, TelecomManager.PRESENTATION_ALLOWED)
        videoState = if (callExtras.getBoolean(TelecomHelper.EXTRA_IS_VIDEO)) {
            VideoProfile.STATE_BIDIRECTIONAL
        } else {
            VideoProfile.STATE_AUDIO_ONLY
        }
    }

    /** Telecom says it's OK to alert the user: show EyeField's ringing screen + notification. */
    override fun onShowIncomingCallUi() {
        TelecomHelper.showIncomingCallUi(context, this)
    }

    override fun onAnswer() = TelecomHelper.answeredBySystem(context, this)
    override fun onAnswer(videoState: Int) = TelecomHelper.answeredBySystem(context, this)
    override fun onReject() = TelecomHelper.rejectedBySystem(context, this)
    override fun onDisconnect() = TelecomHelper.hungUpBySystem(context, this)
    override fun onAbort() = TelecomHelper.hungUpBySystem(context, this)

    // A regular phone call took over: the call screen mutes EyeField until it is taken off hold.
    override fun onHold() {
        setOnHold()
        com.nephclick.eyefield.utils.CallIntentBridge.systemHold.value = true
    }
    override fun onUnhold() {
        setActive()
        com.nephclick.eyefield.utils.CallIntentBridge.systemHold.value = false
    }

    // ----- Audio route (speaker / earpiece / headset / Bluetooth) -----
    // For calls registered with the phone system, Android owns the audio route: asking only the call
    // engine for the speaker gets overridden back to the earpiece. So the route is requested here.

    @Volatile private var endpoints: List<android.telecom.CallEndpoint> = emptyList()

    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<android.telecom.CallEndpoint>) {
        endpoints = availableEndpoints.toList()
    }

    fun setSpeaker(on: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 34 && endpoints.isNotEmpty()) {
                val wanted = if (on) {
                    endpoints.firstOrNull { it.endpointType == android.telecom.CallEndpoint.TYPE_SPEAKER }
                } else {
                    // Earpiece, unless a wired headset or Bluetooth device is connected
                    endpoints.firstOrNull { it.endpointType == android.telecom.CallEndpoint.TYPE_BLUETOOTH }
                        ?: endpoints.firstOrNull { it.endpointType == android.telecom.CallEndpoint.TYPE_WIRED_HEADSET }
                        ?: endpoints.firstOrNull { it.endpointType == android.telecom.CallEndpoint.TYPE_EARPIECE }
                }
                if (wanted != null) {
                    requestCallEndpointChange(
                        wanted,
                        context.mainExecutor,
                        object : android.os.OutcomeReceiver<Void, android.telecom.CallEndpointException> {
                            override fun onResult(result: Void?) {}
                            override fun onError(error: android.telecom.CallEndpointException) {
                                android.util.Log.w("EyeFieldTelecom", "Endpoint change failed: ${error.message}")
                            }
                        }
                    )
                    return
                }
            }
            @Suppress("DEPRECATION")
            setAudioRoute(
                if (on) android.telecom.CallAudioState.ROUTE_SPEAKER
                else android.telecom.CallAudioState.ROUTE_WIRED_OR_EARPIECE
            )
        } catch (t: Throwable) {
            android.util.Log.w("EyeFieldTelecom", "Audio route change failed: ${t.message}")
        }
    }

    fun finish(cause: Int) {
        try {
            setDisconnected(DisconnectCause(cause))
            destroy()
        } catch (_: Throwable) {}
    }
}
