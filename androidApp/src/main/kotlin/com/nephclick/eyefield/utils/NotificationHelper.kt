package com.nephclick.eyefield.utils

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.launch
import androidx.core.app.Person
import com.nephclick.eyefield.services.IncomingCallService
import com.nephclick.eyefield.ui.IncomingCallActivity

object NotificationHelper {
    const val CALL_CHANNEL_ID = "incoming_calls_channel_v5"
    const val CALL_NOTIFICATION_ID = 102
    const val MESSAGE_CHANNEL_ID = "eyefield_messages_channel_v1"

    const val APP_CHANNEL_ID = "eyefield_app_notifications_v1"

    /**
     * Badges awarded, reactions, comments, follows... (rows of the notifications table, pushed by
     * the send-notification-push function). Tapping opens the app on Echoes' notifications.
     */
    fun showAppNotification(context: Context, notificationId: String, title: String, body: String) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(APP_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(APP_CHANNEL_ID, "EyeField notifications", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Badges, reactions, comments and other activity"
                    }
                )
            }
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_notifications", true)
            }
            val pendingIntent = launchIntent?.let {
                PendingIntent.getActivity(context, notificationId.hashCode(), it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            val notif = NotificationCompat.Builder(context, APP_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle(title.ifBlank { "EyeField" })
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setAutoCancel(true)
                .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
                .build()
            nm.notify(5000 + (notificationId.hashCode() and 0x7FFF), notif)
        } catch (t: Throwable) {
            android.util.Log.w("NotificationHelper", "Failed showing app notification: ${t.message}")
        }
    }

    fun ensureMessageChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(MESSAGE_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    MESSAGE_CHANNEL_ID,
                    "Messages",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Incoming EyeField chat messages"
                    enableLights(true)
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun showMessageNotification(
        context: Context,
        senderName: String,
        messagePreview: String,
        roomId: String
    ) {
        try {
            ensureMessageChannel(context)
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("chat_room_id", roomId)
            }
            val pendingIntent = if (launchIntent != null) {
                PendingIntent.getActivity(
                    context,
                    roomId.hashCode(),
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else null

            val notif = NotificationCompat.Builder(context, MESSAGE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(senderName.ifBlank { "EyeField" })
                .setContentText(messagePreview.ifBlank { "New message" })
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(2000 + (roomId.hashCode() and 0x7FFF), notif)
        } catch (t: Throwable) {
            android.util.Log.w("NotificationHelper", "Failed showing message notification: ${t.message}")
        }
    }

    fun ensureCallChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = nm.getNotificationChannel(CALL_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CALL_CHANNEL_ID,
                    "Incoming Calls",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Incoming Call Alerts and Full-Screen Ringing"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                    enableLights(true)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 1000, 500, 1000, 500, 1000)
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .build()
                    )
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    /**
     * How an incoming call is shown when EyeField isn't on screen:
     * - "auto" (default, like WhatsApp): a popup banner with Answer/Decline while the phone is
     *   unlocked and in use; the full-screen call screen when it is locked or the screen is off.
     * - "popup": always the banner.  - "fullscreen": always the full-screen call screen.
     */
    fun incomingCallStyle(): String =
        com.nephclick.eyefield.utils.PersistentCache.getString("incoming_call_display_style")
            ?.takeIf { it == "popup" || it == "fullscreen" || it == "auto" } ?: "auto"

    fun isPhoneLockedOrScreenOff(context: Context): Boolean = try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val screenOff = !pm.isInteractive
        screenOff || km.isKeyguardLocked
    } catch (_: Throwable) {
        true
    }

    fun shouldShowFullScreenCall(context: Context): Boolean = when (incomingCallStyle()) {
        "fullscreen" -> true
        "popup" -> false
        else -> isPhoneLockedOrScreenOff(context)
    }

    /** High-importance channel (so the banner pops up) without sound: IncomingCallService rings. */
    private const val POPUP_CHANNEL_ID = "eyefield_incoming_calls_popup_v1"

    private fun ensurePopupChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(POPUP_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(POPUP_CHANNEL_ID, "Incoming call popup", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Answer / Decline banner for incoming calls while you use your phone"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    fun wakeScreen(context: Context, durationMs: Long = 30_000L) {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "eyefield:incoming_call_screen_wake"
            )
            wl.acquire(durationMs)
        } catch (t: Throwable) {
            android.util.Log.w("NotificationHelper", "Failed to acquire screen wake lock: ${t.message}")
        }
    }

    fun buildCallNotification(
        context: Context,
        roomName: String,
        callerId: String,
        callerName: String,
        isVideoCall: Boolean,
        callLogId: String
    ): Notification {
        ensureCallChannel(context)

        val fullScreenIntent = Intent(context, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(IncomingCallService.EXTRA_CALLER_NAME, callerName)
            putExtra(IncomingCallService.EXTRA_ROOM_NAME, roomName)
            putExtra(IncomingCallService.EXTRA_CALLER_ID, callerId)
            putExtra(IncomingCallService.EXTRA_IS_VIDEO_CALL, isVideoCall)
            putExtra(IncomingCallService.EXTRA_CALL_LOG_ID, callLogId)
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            callLogId.hashCode(),
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val acceptIntent = Intent(context, IncomingCallService::class.java).apply {
            action = IncomingCallService.ACTION_ACCEPT_CALL
            putExtra(IncomingCallService.EXTRA_CALLER_NAME, callerName)
            putExtra(IncomingCallService.EXTRA_ROOM_NAME, roomName)
            putExtra(IncomingCallService.EXTRA_CALLER_ID, callerId)
            putExtra(IncomingCallService.EXTRA_IS_VIDEO_CALL, isVideoCall)
            putExtra(IncomingCallService.EXTRA_CALL_LOG_ID, callLogId)
        }
        val acceptPendingIntent = PendingIntent.getService(
            context,
            1,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(context, IncomingCallService::class.java).apply {
            action = IncomingCallService.ACTION_DECLINE_CALL
            putExtra(IncomingCallService.EXTRA_CALL_LOG_ID, callLogId)
        }
        val declinePendingIntent = PendingIntent.getService(
            context,
            2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callTypeLabel = context.getString(
            if (isVideoCall) com.nephclick.eyefield.R.string.incoming_video_call else com.nephclick.eyefield.R.string.incoming_voice_call
        )
        val useFullScreenMode = shouldShowFullScreenCall(context)

        // When user chose Full-Screen mode, use a quiet low-importance ongoing channel so Android
        // does NOT also drop a duplicate heads-up notification popup on top of the full-screen call UI.
        val effectiveChannelId = if (useFullScreenMode) {
            val quietChannelId = "eyefield_incoming_calls_ongoing_quiet"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(quietChannelId) == null) {
                    val quietChannel = NotificationChannel(
                        quietChannelId,
                        "Ongoing Incoming Call",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Silent foreground service indicator when full-screen call is displayed"
                        setSound(null, null)
                        enableVibration(false)
                    }
                    nm.createNotificationChannel(quietChannel)
                }
            }
            quietChannelId
        } else {
            ensurePopupChannel(context)
            POPUP_CHANNEL_ID
        }

        val builder = NotificationCompat.Builder(context, effectiveChannelId)
            .setSmallIcon(com.nephclick.eyefield.R.drawable.ic_call_accept)
            .setContentTitle(callerName)
            .setContentText(callTypeLabel)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(true)

        if (useFullScreenMode) {
            // Full-screen mode: no heads-up popup banner, just silent ongoing notification + lockscreen intent
            builder
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(fullScreenPendingIntent)
                .setSilent(true)
        } else {
            // Popup banner (like WhatsApp): heads-up CallStyle with Answer / Decline, the app stays where
            // the user is. Tapping the banner body opens the full call screen.
            builder.setPriority(NotificationCompat.PRIORITY_MAX)
                .setContentIntent(fullScreenPendingIntent)
            if (incomingCallStyle() == "auto") {
                // A full-screen intent keeps the banner on screen until answered/declined (instead of
                // sliding away after a few seconds), and shows the full call screen if the phone locks.
                // Android shows it as a banner while the phone is unlocked and in use.
                builder.setFullScreenIntent(fullScreenPendingIntent, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setStyle(
                    NotificationCompat.CallStyle.forIncomingCall(
                        Person.Builder().setName(callerName).setImportant(true).build(),
                        declinePendingIntent,
                        acceptPendingIntent
                    ).setIsVideo(isVideoCall)
                )
            } else {
                builder.addAction(com.nephclick.eyefield.R.drawable.ic_call_decline, context.getString(com.nephclick.eyefield.R.string.decline), declinePendingIntent)
                builder.addAction(com.nephclick.eyefield.R.drawable.ic_call_accept, context.getString(com.nephclick.eyefield.R.string.accept), acceptPendingIntent)
            }
        }

        return builder.build()
    }

    fun showDirectCallNotification(
        context: Context,
        roomName: String,
        callerId: String,
        callerName: String,
        isVideoCall: Boolean,
        callLogId: String
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = buildCallNotification(
            context = context,
            roomName = roomName,
            callerId = callerId,
            callerName = callerName,
            isVideoCall = isVideoCall,
            callLogId = callLogId
        )
        nm.notify(CALL_NOTIFICATION_ID, notification)
    }

    /**
     * Wakes the screen immediately, starts IncomingCallService (which posts the foreground
     * CallStyle notification with FullScreenIntent and plays ringtone/vibration), and directly
     * launches IncomingCallActivity over the lockscreen.
     */
    fun wakeAndShowIncomingCall(
        context: Context,
        roomName: String,
        callerId: String,
        callerName: String,
        isVideoCall: Boolean,
        callLogId: String
    ) {
        // This phone is online and got the call: the caller's screen switches to "Ringing..."
        if (callLogId.isNotBlank()) {
            @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
            kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                com.nephclick.eyefield.Supabase.markCallRinging(callLogId)
            }
        }
        // Register the call with Android's phone system first. Telecom then asks us to show the ringing
        // UI (EyeFieldConnection.onShowIncomingCallUi -> showIncomingCallUi). Falls back to showing it directly.
        val handledByTelecom = com.nephclick.eyefield.telecom.TelecomHelper.reportIncomingCall(
            context, callLogId, callerId, callerName, roomName, isVideoCall
        )
        if (!handledByTelecom) showIncomingCallUi(context, roomName, callerId, callerName, isVideoCall, callLogId)
    }

    /** Rings: starts IncomingCallService, and opens IncomingCallActivity when the phone is locked. */
    fun showIncomingCallUi(
        context: Context,
        roomName: String,
        callerId: String,
        callerName: String,
        isVideoCall: Boolean,
        callLogId: String
    ) {
        // Only wake a sleeping screen; never interrupt someone using the phone with a full-screen takeover
        if (isPhoneLockedOrScreenOff(context)) wakeScreen(context, 45_000L)
        ensureCallChannel(context)

        val serviceIntent = Intent(context, IncomingCallService::class.java).apply {
            action = IncomingCallService.ACTION_START_CALL
            putExtra(IncomingCallService.EXTRA_CALLER_NAME, callerName)
            putExtra(IncomingCallService.EXTRA_ROOM_NAME, roomName)
            putExtra(IncomingCallService.EXTRA_CALLER_ID, callerId)
            putExtra(IncomingCallService.EXTRA_IS_VIDEO_CALL, isVideoCall)
            putExtra(IncomingCallService.EXTRA_CALL_LOG_ID, callLogId)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (e: Exception) {
            android.util.Log.e("NotificationHelper", "startForegroundService failed, falling back to direct notification: ${e.message}", e)
            showDirectCallNotification(context, roomName, callerId, callerName, isVideoCall, callLogId)
        }

        // Respect user's Incoming Call Display preference:
        // Only open IncomingCallActivity full-screen when "fullscreen" mode is selected (never in "popup" mode).
        // Only take over the whole screen when the phone is locked / screen off (or the user chose
        // full screen). While they are using the phone, the popup banner is shown instead.
        if (shouldShowFullScreenCall(context)) {
            try {
                val activityIntent = Intent(context, IncomingCallActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    putExtra(IncomingCallService.EXTRA_CALLER_NAME, callerName)
                    putExtra(IncomingCallService.EXTRA_ROOM_NAME, roomName)
                    putExtra(IncomingCallService.EXTRA_CALLER_ID, callerId)
                    putExtra(IncomingCallService.EXTRA_IS_VIDEO_CALL, isVideoCall)
                    putExtra(IncomingCallService.EXTRA_CALL_LOG_ID, callLogId)
                }
                context.startActivity(activityIntent)
            } catch (t: Throwable) {
                android.util.Log.w("NotificationHelper", "Direct IncomingCallActivity launch blocked by OS: ${t.message}")
            }
        }
    }
}
