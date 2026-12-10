package com.nephclick.eyefield.telecom

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import com.nephclick.eyefield.R
import com.nephclick.eyefield.services.IncomingCallService
import com.nephclick.eyefield.services.OngoingCallService
import com.nephclick.eyefield.utils.CallIntentBridge
import com.nephclick.eyefield.utils.NotificationHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridges EyeField's calls (Agora + Supabase call logs) with Android Telecom.
 * Every entry point is a safe no-op below Android 8.0 or if Telecom refuses, so calls always work.
 */
@android.annotation.SuppressLint("NewApi") // every Telecom call is guarded by `supported` (Android 8.0+)
object TelecomHelper : CallIntentBridge.SystemCallHooks {
    private const val TAG = "EyeFieldTelecom"
    private const val SCHEME = "eyefield"
    private const val ACCOUNT_ID = "eyefield_calls"

    const val EXTRA_CALL_KEY = "eyefield_call_key"
    const val EXTRA_CALLER_ID = "eyefield_caller_id"
    const val EXTRA_CALLER_NAME = "eyefield_caller_name"
    const val EXTRA_ROOM_NAME = "eyefield_room_name"
    const val EXTRA_IS_VIDEO = "eyefield_is_video"
    /** The in-app CallScreen is already ringing; Telecom must not open a second ringing screen. */
    const val EXTRA_UI_IN_APP = "eyefield_ui_in_app"

    private var appContext: Context? = null
    private var accountRegistered = false
    private val connections = ConcurrentHashMap<String, EyeFieldConnection>()
    private val pendingIncoming = ConcurrentHashMap<String, Bundle>()
    /** Calls that already ended in EyeField; a connection Telecom creates for them later is closed at once. */
    private val endedKeys = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var ongoingCallKey: String? = null
    @Volatile private var ongoingCallName: String = "EyeField"
    @Volatile private var ongoingCallIsVideo: Boolean = false
    /** The speaker choice made in the call screen, applied to the system call. */
    @Volatile private var desiredSpeaker: Boolean? = null

    private val supported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    fun callUri(callKey: String): Uri = Uri.fromParts(SCHEME, callKey, null)

    private fun telecom(context: Context) = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager

    private fun accountHandle(context: Context) =
        PhoneAccountHandle(ComponentName(context, EyeFieldConnectionService::class.java), ACCOUNT_ID)

    /** Registers the EyeField phone account and installs the call hooks. Safe to call repeatedly. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        CallIntentBridge.systemCallHooks = this
        if (!supported || accountRegistered) return
        try {
            val account = PhoneAccount.builder(accountHandle(ctx), "EyeField")
                .setCapabilities(
                    PhoneAccount.CAPABILITY_SELF_MANAGED or
                        PhoneAccount.CAPABILITY_VIDEO_CALLING or
                        PhoneAccount.CAPABILITY_SUPPORTS_VIDEO_CALLING
                )
                .setSupportedUriSchemes(listOf(SCHEME))
                .setIcon(Icon.createWithResource(ctx, R.mipmap.ic_launcher))
                .build()
            telecom(ctx)?.registerPhoneAccount(account)
            accountRegistered = true
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "PhoneAccount registration failed: ${t.message}")
        }
    }

    private fun extras(callKey: String, callerId: String, callerName: String, roomName: String, isVideo: Boolean, uiInApp: Boolean) =
        Bundle().apply {
            putString(EXTRA_CALL_KEY, callKey)
            putString(EXTRA_CALLER_ID, callerId)
            putString(EXTRA_CALLER_NAME, callerName)
            putString(EXTRA_ROOM_NAME, roomName)
            putBoolean(EXTRA_IS_VIDEO, isVideo)
            putBoolean(EXTRA_UI_IN_APP, uiInApp)
        }

    /**
     * Reports an incoming call to Telecom. Returns true when Telecom takes over showing it (it then
     * calls [showIncomingCallUi]); false means the caller should show the ringing UI itself.
     */
    fun reportIncomingCall(
        context: Context,
        callKey: String,
        callerId: String,
        callerName: String,
        roomName: String,
        isVideo: Boolean,
        uiInApp: Boolean = false
    ): Boolean {
        if (!supported || callKey.isBlank()) return false
        init(context)
        if (callKey in endedKeys) return true // already over: don't ring again
        if (connections.containsKey(callKey) || pendingIncoming.containsKey(callKey)) return true
        val callExtras = extras(callKey, callerId, callerName, roomName, isVideo, uiInApp)
        return try {
            val tm = telecom(context) ?: return false
            pendingIncoming[callKey] = callExtras
            tm.addNewIncomingCall(accountHandle(context), Bundle().apply {
                putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, callUri(callKey))
                putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, callExtras)
                if (isVideo) putInt(TelecomManager.EXTRA_INCOMING_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
            })
            // Safety net: if Telecom never creates the connection, ring through the app as before
            main.postDelayed({
                val stillPending = pendingIncoming.remove(callKey)
                if (stillPending != null && !connections.containsKey(callKey)) {
                    android.util.Log.w(TAG, "Telecom did not create incoming connection; showing app UI")
                    showIncomingCallUiFromExtras(context, stillPending)
                }
            }, 4_000L)
            true
        } catch (t: Throwable) {
            pendingIncoming.remove(callKey)
            android.util.Log.w(TAG, "addNewIncomingCall failed: ${t.message}")
            false
        }
    }

    internal fun onConnectionCreated(callKey: String, connection: EyeFieldConnection) {
        pendingIncoming.remove(callKey)
        if (callKey in endedKeys) {
            main.post { connection.finish(DisconnectCause.LOCAL) }
            return
        }
        connections.put(callKey, connection)?.takeIf { it !== connection }?.finish(DisconnectCause.OTHER)
        desiredSpeaker?.let { on -> main.postDelayed({ connection.setSpeaker(on) }, 300L) }
    }

    internal fun onIncomingConnectionFailed(context: Context, extras: Bundle) {
        val key = extras.getString(EXTRA_CALL_KEY).orEmpty()
        pendingIncoming.remove(key)
        showIncomingCallUiFromExtras(context, extras)
    }

    internal fun showIncomingCallUi(context: Context, connection: EyeFieldConnection) {
        showIncomingCallUiFromExtras(context, connection.callExtras)
    }

    private fun showIncomingCallUiFromExtras(context: Context, extras: Bundle) {
        if (extras.getBoolean(EXTRA_UI_IN_APP)) return // the in-app CallScreen is already ringing
        NotificationHelper.showIncomingCallUi(
            context = context,
            roomName = extras.getString(EXTRA_ROOM_NAME).orEmpty(),
            callerId = extras.getString(EXTRA_CALLER_ID).orEmpty(),
            callerName = extras.getString(EXTRA_CALLER_NAME) ?: "Incoming Call",
            isVideoCall = extras.getBoolean(EXTRA_IS_VIDEO),
            callLogId = extras.getString(EXTRA_CALL_KEY).orEmpty()
        )
    }

    private fun isOnScreen(callKey: String) = callKey in CallIntentBridge.visibleCallKeys.value

    private fun serviceIntent(context: Context, action: String, connection: EyeFieldConnection) =
        Intent(context, IncomingCallService::class.java).apply {
            this.action = action
            putExtra(IncomingCallService.EXTRA_ROOM_NAME, connection.callExtras.getString(EXTRA_ROOM_NAME).orEmpty())
            putExtra(IncomingCallService.EXTRA_CALLER_ID, connection.callExtras.getString(EXTRA_CALLER_ID).orEmpty())
            putExtra(IncomingCallService.EXTRA_CALLER_NAME, connection.callExtras.getString(EXTRA_CALLER_NAME).orEmpty())
            putExtra(IncomingCallService.EXTRA_IS_VIDEO_CALL, connection.callExtras.getBoolean(EXTRA_IS_VIDEO))
            putExtra(IncomingCallService.EXTRA_CALL_LOG_ID, connection.callKey)
        }

    // ----- Requests coming FROM the phone system (headset, car, watch, call-waiting screen) -----

    internal fun answeredBySystem(context: Context, connection: EyeFieldConnection) {
        connection.setActive()
        if (isOnScreen(connection.callKey)) {
            CallIntentBridge.emitSystemCallAction(CallIntentBridge.SystemCallAction.Answer(connection.callKey))
        } else {
            try {
                context.startService(serviceIntent(context, IncomingCallService.ACTION_ACCEPT_CALL, connection))
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "Could not forward system answer: ${t.message}")
            }
        }
    }

    internal fun rejectedBySystem(context: Context, connection: EyeFieldConnection) {
        forwardHangUp(context, connection)
        connections.remove(connection.callKey)
        connection.finish(DisconnectCause.REJECTED)
    }

    internal fun hungUpBySystem(context: Context, connection: EyeFieldConnection) {
        forwardHangUp(context, connection)
        connections.remove(connection.callKey)
        connection.finish(DisconnectCause.LOCAL)
    }

    private fun forwardHangUp(context: Context, connection: EyeFieldConnection) {
        if (isOnScreen(connection.callKey)) {
            CallIntentBridge.emitSystemCallAction(CallIntentBridge.SystemCallAction.HangUp(connection.callKey))
        } else if (connection.isIncoming) {
            // Still ringing in the background: decline (updates the call log and stops the ringtone)
            try {
                context.startService(serviceIntent(context, IncomingCallService.ACTION_DECLINE_CALL, connection))
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "Could not forward system decline: ${t.message}")
            }
        }
    }

    // ----- Calls ending inside EyeField (declined, missed, cancelled by the caller) -----

    fun endCall(callKey: String, cause: Int = DisconnectCause.LOCAL) {
        if (callKey.isBlank()) return
        if (callKey == ongoingCallKey) {
            ongoingCallKey = null
            desiredSpeaker = null
            CallIntentBridge.systemHold.value = false
            appContext?.let { OngoingCallService.stop(it) }
        }
        endedKeys += callKey
        pendingIncoming.remove(callKey)
        connections.remove(callKey)?.finish(cause)
        if (connections.isEmpty()) desiredSpeaker = null
    }

    /** The caller cancelled before we answered (push without a call id). */
    fun endAllRinging(cause: Int = DisconnectCause.REMOTE) {
        connections.values.filter { it.isIncoming && it.state == android.telecom.Connection.STATE_RINGING }
            .forEach { endCall(it.callKey, cause) }
    }

    // ----- CallIntentBridge.SystemCallHooks (driven by the shared CallScreen) -----

    override fun onOutgoingCallStarted(callKey: String, otherName: String, isVideoCall: Boolean) {
        val ctx = appContext ?: return
        if (!supported || callKey.isBlank() || connections.containsKey(callKey)) return
        try {
            val tm = telecom(ctx) ?: return
            val handle = accountHandle(ctx)
            if (!tm.isOutgoingCallPermitted(handle)) return
            tm.placeCall(callUri(callKey), Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                putInt(
                    TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE,
                    if (isVideoCall) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY
                )
                putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, extras(callKey, "", otherName, "", isVideoCall, uiInApp = true))
            })
        } catch (t: Throwable) {
            android.util.Log.w(TAG, "placeCall failed: ${t.message}")
        }
    }

    override fun onIncomingCallRinging(callKey: String, callerId: String, callerName: String, roomName: String, isVideoCall: Boolean) {
        val ctx = appContext ?: return
        reportIncomingCall(ctx, callKey, callerId, callerName, roomName, isVideoCall, uiInApp = true)
    }

    override fun onSpeakerChanged(speakerOn: Boolean) {
        desiredSpeaker = speakerOn
        main.post { connections.values.forEach { it.setSpeaker(speakerOn) } }
    }

    override fun onCallConnected(callKey: String, isVideoCall: Boolean) {
        main.post {
            connections[callKey]?.let { connection ->
                connection.setActive()
                // Going active can reset the route; re-apply what the user chose while it was ringing
                desiredSpeaker?.let { on -> main.postDelayed({ connection.setSpeaker(on) }, 300L) }
            }
        }
        // Keep the call's mic/camera alive when the user leaves the app (works even if Telecom
        // refused the system call). Started now, while the app is on screen, as Android requires.
        val ctx = appContext ?: return
        ongoingCallKey = callKey
        val name = connections[callKey]?.callExtras?.getString(EXTRA_CALLER_NAME) ?: "EyeField"
        ongoingCallName = name
        ongoingCallIsVideo = isVideoCall
        OngoingCallService.start(ctx, callKey, name, isVideoCall)
    }

    override fun onCallMediaPermissionsGranted() {
        // On the very first call the mic/camera permission arrives after the service started without
        // them; restart it so it now also covers the mic/camera in the background.
        val ctx = appContext ?: return
        val key = ongoingCallKey ?: return
        OngoingCallService.start(ctx, key, ongoingCallName, ongoingCallIsVideo)
    }

    override fun onCallEnded(callKey: String) {
        // The ringing screen is replaced by the in-call screen for the same call when answering from a
        // notification; only end the system call if no screen for it comes back.
        main.postDelayed({ if (!isOnScreen(callKey)) endCall(callKey, DisconnectCause.LOCAL) }, 1_500L)
    }
}
