package com.nephclick.eyefield

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.utils.CallIntentBridge
import com.nephclick.eyefield.utils.CrashReporter
import com.nephclick.eyefield.utils.IncomingCallData
import com.nephclick.eyefield.utils.LanguageSettings
import com.nephclick.eyefield.utils.NotificationHelper
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import java.util.Collections
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@android.annotation.SuppressLint("InvalidFragmentVersionForActivityResult", "BatteryLife")
class MainActivity : ComponentActivity() {

    @Volatile
    private var isActivityResumed: Boolean = false
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e("MainActivity", "Caught coroutine exception", throwable)
    }
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineExceptionHandler)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + coroutineExceptionHandler)
    private var backgroundCallWatchJob: Job? = null
    private val wokenCallIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf<String>())
    private val notifiedRoomTimestamps: MutableMap<String, String> = Collections.synchronizedMap(mutableMapOf<String, String>())

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply the user's saved or system language before UI inflation
        try {
            LanguageSettings(this).getLanguage()
        } catch (_: Throwable) {}

        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        super.onCreate(savedInstanceState)

        // Setup global crash handler before starting background tasks:
        // Never kill the entire app for a non-fatal background worker exception.
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, exception ->
            exception.printStackTrace()
            android.util.Log.e("MainActivity", "Uncaught exception on thread ${thread.name}", exception)
            try {
                CrashReporter.handleCrash(exception)
            } catch (_: Throwable) {}

            if (thread == android.os.Looper.getMainLooper().thread) {
                if (previousHandler != null) {
                    previousHandler.uncaughtException(thread, exception)
                } else {
                    exitProcess(0)
                }
            }
        }

        // Offline support: saved server data lives in files; track whether the phone is online
        com.nephclick.eyefield.utils.OfflineStore.backend = com.nephclick.eyefield.utils.AndroidOfflineStore(this)
        startNetworkMonitor()

        // Register EyeField calls with Android's phone system (Telecom)
        com.nephclick.eyefield.telecom.TelecomHelper.init(this)

        // Ensure call & message notification channels are ready immediately
        NotificationHelper.ensureCallChannel(this)
        NotificationHelper.ensureMessageChannel(this)

        // Request permissions required for reliable lock-screen call wakeups
        ensureCallWakePermissions()

        // Hook up platform call wake bridge so Compose polling also wakes the screen/lockscreen
        CallIntentBridge.onIncomingCallDetectedOnPlatform = { callData, callerName ->
            if (callData.callLogId.isNotEmpty()) {
                wokenCallIds.add(callData.callLogId)
            }
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val isScreenOffOrLocked = !pm.isInteractive || km.isKeyguardLocked

            if (isScreenOffOrLocked) {
                NotificationHelper.wakeScreen(this@MainActivity, 45_000L)
                runOnUiThread {
                    enableLockScreenDisplay()
                }
            }

            val preferPopupNotification = com.nephclick.eyefield.utils.PersistentCache.getString("incoming_call_display_style") == "popup"
            if (isScreenOffOrLocked || !isActivityResumed || preferPopupNotification) {
                NotificationHelper.wakeAndShowIncomingCall(
                    context = applicationContext,
                    roomName = callData.roomName,
                    callerId = callData.callerId,
                    callerName = callerName,
                    isVideoCall = callData.isVideoCall,
                    callLogId = callData.callLogId
                )
                true
            } else {
                false
            }
        }

        // Start a lifecycle-independent background watcher so calls wake the phone even when
        // the screen is off and Compose UI is stopped.
        startBackgroundCallWatcher()

        handleSupabaseDeeplinkSafely(intent)
        handleCallIntent(intent)
        handleOpenNotificationsIntent(intent)
        handleAppDeepLink(intent)

        // Register FCM token with Supabase so this device can receive call notifications
        registerFcmToken()
        mainScope.launch {
            try {
                Supabase.client.auth.sessionStatus.collect { status ->
                    if (status is io.github.jan.supabase.auth.status.SessionStatus.Authenticated) {
                        registerFcmToken()
                    }
                }
            } catch (e: Throwable) {
                android.util.Log.e("MainActivity", "Session status listener error", e)
            }
        }

        setContent {
            App()
        }

        // During a call, leaving the app (Home / app switcher) shrinks it into a picture-in-picture
        // window instead of hiding it, so the call stays visible and keeps its camera and mic.
        mainScope.launch {
            com.nephclick.eyefield.ui.calls.CallOverlayManager.activeCall.collect { call ->
                updatePictureInPictureParams(callActive = call != null)
            }
        }
    }

    private val supportsPictureInPicture: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun buildPictureInPictureParams(callActive: Boolean): android.app.PictureInPictureParams? {
        if (!supportsPictureInPicture) return null
        val builder = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(9, 16))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: the system animates into PiP on the Home gesture by itself
            builder.setAutoEnterEnabled(callActive)
            builder.setSeamlessResizeEnabled(false)
        }
        return builder.build()
    }

    private fun updatePictureInPictureParams(callActive: Boolean) {
        try {
            buildPictureInPictureParams(callActive)?.let { setPictureInPictureParams(it) }
        } catch (t: Throwable) {
            android.util.Log.w("MainActivity", "PiP params not applied: ${t.message}")
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8-11 have no auto-enter: enter picture-in-picture manually when leaving mid-call
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            com.nephclick.eyefield.ui.calls.CallOverlayManager.isCallActive
        ) {
            try {
                buildPictureInPictureParams(callActive = true)?.let { enterPictureInPictureMode(it) }
            } catch (t: Throwable) {
                android.util.Log.w("MainActivity", "Could not enter PiP: ${t.message}")
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        com.nephclick.eyefield.ui.calls.CallOverlayManager.setInPictureInPicture(isInPictureInPictureMode)
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        try {
            LanguageSettings(this).getLanguage()
        } catch (_: Throwable) {}
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private var lastShownOnline: Boolean? = null

    /**
     * Feeds NetworkMonitor and shows "You're offline" / "Back online". Offline, the app keeps showing
     * the data saved on the phone; back online, screens refresh on their next sync.
     */
    private fun startNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
        fun hasInternet(): Boolean {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            // Not NET_CAPABILITY_VALIDATED: Android's validation (a test request to Google) fails on
            // some networks, ISPs, VPNs and private DNS even though the internet works, which made
            // the app think it was offline and queue taps (applause, reactions) instead of sending them.
            return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        fun update() {
            val online = hasInternet()
            com.nephclick.eyefield.utils.NetworkMonitor.setOnline(online)
            runOnUiThread {
                val previous = lastShownOnline
                lastShownOnline = online
                // No message at app start when online; always tell the user when they lose or regain internet
                if (previous == null && online) return@runOnUiThread
                if (previous == online) return@runOnUiThread
                android.widget.Toast.makeText(
                    this,
                    getString(if (online) R.string.network_back_online else R.string.network_offline),
                    if (online) android.widget.Toast.LENGTH_SHORT else android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) = update()
            override fun onLost(network: android.net.Network) = update()
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) = update()
            override fun onUnavailable() = update()
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (t: Throwable) {
            android.util.Log.w("MainActivity", "Network monitor unavailable: ${t.message}")
        }
        update()
    }

    override fun onDestroy() {
        networkCallback?.let { cb ->
            try {
                (getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {}
        }
        backgroundCallWatchJob?.cancel()
        backgroundScope.cancel()
        mainScope.cancel()
        super.onDestroy()
    }

    private fun handleSupabaseDeeplinkSafely(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "eyefield" && data.host == "login-callback") {
            try {
                com.nephclick.eyefield.Supabase.client.handleDeeplinks(intent)
                // Clear data after handling so configuration changes don't re-import the same token
                intent.data = null
            } catch (t: Throwable) {
                android.util.Log.e("MainActivity", "Error handling Supabase deeplink", t)
            }
        }
    }

    private fun ensureCallWakePermissions() {
        // Request POST_NOTIFICATIONS on Android 13+ without interrupting OAuth/Onboarding flows
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                val requestPermissionLauncher = registerForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { isGranted: Boolean ->
                    if (!isGranted) {
                        android.util.Log.w("MainActivity", "POST_NOTIFICATIONS permission not granted")
                    }
                }
                try {
                    requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Throwable) {}
            }
        }
    }

    private fun startBackgroundCallWatcher() {
        backgroundCallWatchJob?.cancel()
        backgroundCallWatchJob = backgroundScope.launch {
            while (isActive) {
                try {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    val isScreenOffOrLocked = !pm.isInteractive || km.isKeyguardLocked

                    // Poll actively when screen is off, locked, or activity is in the background
                    if (isScreenOffOrLocked || !isActivityResumed) {
                        val currentUserId = Supabase.currentUserId()
                        if (!currentUserId.isNullOrEmpty()) {
                            val pendingCalls = Supabase.fetchPendingCallsForUser(currentUserId)
                            if (pendingCalls.isNotEmpty()) {
                                val call = pendingCalls.first()
                                if (call.id.isNotEmpty() && !wokenCallIds.contains(call.id)) {
                                    wokenCallIds.add(call.id)
                                    val profile = Supabase.fetchProfile(call.callerId)
                                    val callerName = profile?.displayName() ?: "Incoming Call"
                                    NotificationHelper.wakeAndShowIncomingCall(
                                        context = applicationContext,
                                        roomName = call.channelName,
                                        callerId = call.callerId,
                                        callerName = callerName,
                                        isVideoCall = call.callType == "video",
                                        callLogId = call.id
                                    )
                                }
                            }
                            // Also check for newly received chat messages while in background/locked
                            try {
                                val rooms = Supabase.fetchChatRooms(currentUserId)
                                for (room in rooms) {
                                    val ts = room.lastMessageTime ?: continue
                                    val lastSeenTs = notifiedRoomTimestamps[room.id]
                                    if (lastSeenTs == null) {
                                        notifiedRoomTimestamps[room.id] = ts
                                    } else if (ts > lastSeenTs) {
                                        notifiedRoomTimestamps[room.id] = ts
                                        val isMuted = com.nephclick.eyefield.utils.PersistentCache.getString("muted_room_${room.id}") == "true"
                                        if (!isMuted) {
                                            val otherId = if (room.user1Id == currentUserId) room.user2Id else room.user1Id
                                            val senderName = Supabase.getCachedProfile(otherId)?.displayName()
                                                ?: Supabase.fetchProfile(otherId)?.displayName()
                                                ?: "EyeField"
                                            val isPrivate = com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_${room.id}") != "false"
                                            val preview = if (isPrivate) "New private message" else (room.lastMessage ?: "New message")
                                            NotificationHelper.showMessageNotification(
                                                context = applicationContext,
                                                senderName = senderName,
                                                messagePreview = preview,
                                                roomId = room.id
                                            )
                                        }
                                    }
                                }
                            } catch (_: Throwable) {}
                        }
                    }
                } catch (t: Throwable) {
                    android.util.Log.w("MainActivity", "Background call watcher error: ${t.message}")
                }
                delay(1500L)
            }
        }
    }

    private fun enableLockScreenDisplay() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                keyguardManager.requestDismissKeyguard(this, null)
            } else {
                @Suppress("DEPRECATION")
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                )
            }
        } catch (_: Throwable) {}
    }

    private fun registerFcmToken() {
        val prefs = getSharedPreferences("eyefield_prefs", Context.MODE_PRIVATE)
        val cachedToken = prefs.getString("pending_fcm_token", null)

        val syncToken: (String) -> Unit = { tokenToSave ->
            backgroundScope.launch {
                try {
                    val userId = Supabase.currentUserId()
                    if (userId != null) {
                        if (Supabase.saveFcmToken(userId, tokenToSave)) {
                            prefs.edit().remove("pending_fcm_token").apply()
                        }
                    }
                } catch (e: Throwable) {
                    android.util.Log.e("MainActivity", "Failed to save FCM token", e)
                }
            }
        }

        if (!cachedToken.isNullOrEmpty()) {
            syncToken(cachedToken)
        }

        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().token
                .addOnCompleteListener { task ->
                    if (!task.isSuccessful) {
                        android.util.Log.w("MainActivity", "Fetching FCM token failed", task.exception)
                        return@addOnCompleteListener
                    }
                    val token = task.result as? String ?: return@addOnCompleteListener
                    android.util.Log.d("MainActivity", "FCM Token: $token")
                    syncToken(token)
                }
        } catch (t: Throwable) {
            android.util.Log.w("MainActivity", "FirebaseMessaging token fetch skipped", t)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSupabaseDeeplinkSafely(intent)
        handleCallIntent(intent)
        handleOpenNotificationsIntent(intent)
        handleAppDeepLink(intent)
    }

    private fun handleAppDeepLink(intent: Intent?) {
        val uri = intent?.data ?: return
        val scheme = uri.scheme?.lowercase() ?: return
        val host = uri.host?.lowercase() ?: ""
        val segments = uri.pathSegments.orEmpty()
        try {
            when {
                // https://eyefield.pro/product/<id> or https://www.eyefield.pro/product/<id>
                (scheme == "https" || scheme == "http") && segments.size >= 2 && segments[0].equals("product", ignoreCase = true) -> {
                    val productId = segments[1].trim()
                    if (productId.isNotEmpty()) {
                        com.nephclick.eyefield.utils.GlobalState.pendingProductDeepLinkId.value = productId
                    }
                }
                // eyefield://product/<id>
                scheme == "eyefield" && host == "product" && segments.isNotEmpty() -> {
                    val productId = segments[0].trim()
                    if (productId.isNotEmpty()) {
                        com.nephclick.eyefield.utils.GlobalState.pendingProductDeepLinkId.value = productId
                    }
                }
                // https://eyefield.pro/post/<id> or eyefield://post/<id>
                (scheme == "https" || scheme == "http") && segments.size >= 2 && segments[0].equals("post", ignoreCase = true) -> {
                    val postId = segments[1].trim()
                    if (postId.isNotEmpty()) {
                        com.nephclick.eyefield.utils.GlobalState.pendingPostDeepLinkId.value = postId
                    }
                }
                scheme == "eyefield" && host == "post" && segments.isNotEmpty() -> {
                    val postId = segments[0].trim()
                    if (postId.isNotEmpty()) {
                        com.nephclick.eyefield.utils.GlobalState.pendingPostDeepLinkId.value = postId
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("MainActivity", "Deep link parse failed: ${t.message}")
        }
    }

    /** Tapped an EyeField notification (badge, reaction...): open Echoes' notifications panel. */
    private fun handleOpenNotificationsIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_notifications", false) == true) {
            intent.removeExtra("open_notifications")
            com.nephclick.eyefield.utils.GlobalState.openNotificationsRequest.value = true
        }
    }

    private fun handleCallIntent(intent: Intent?) {
        if (intent == null) return
        val isIncomingCall = intent.getBooleanExtra("is_incoming_call", false) ||
            intent.getBooleanExtra("isIncomingCall", false)
        if (isIncomingCall) {
            val roomName = intent.getStringExtra("room_name")
                ?: intent.getStringExtra("roomName")
                ?: intent.getStringExtra("channel_name")
                ?: intent.getStringExtra("channelName")
                ?: ""
            val callerId = intent.getStringExtra("caller_id")
                ?: intent.getStringExtra("callerId")
                ?: ""
            val isVideoCall = intent.getBooleanExtra("is_video_call", false) ||
                intent.getBooleanExtra("isVideoCall", false)
            val callLogId = intent.getStringExtra("call_log_id")
                ?: intent.getStringExtra("callLogId")
                ?: ""
            val autoAccept = intent.getBooleanExtra("accepted_from_notification", false)

            if (roomName.isNotEmpty() && callerId.isNotEmpty()) {
                if (callLogId.isNotEmpty()) {
                    wokenCallIds.add(callLogId)
                }
                enableLockScreenDisplay()
                CallIntentBridge.triggerIncomingCall(
                    IncomingCallData(
                        callerId = callerId,
                        roomName = roomName,
                        isVideoCall = isVideoCall,
                        callLogId = callLogId,
                        autoAccept = autoAccept
                    )
                )
            }
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
