package com.nephclick.eyefield.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.nephclick.eyefield.MainActivity
import com.nephclick.eyefield.R
import com.nephclick.eyefield.utils.CallIntentBridge

/**
 * Foreground service for an answered call. Android cuts the microphone and camera of apps in the
 * background, so without this the call goes silent (or freezes) when the user leaves the app or
 * closes the picture-in-picture window. Shows an "ongoing call" notification with Hang up.
 */
class OngoingCallService : Service() {

    companion object {
        private const val CHANNEL_ID = "eyefield_ongoing_call_v1"
        private const val NOTIFICATION_ID = 7342
        private const val ACTION_START = "com.nephclick.eyefield.ONGOING_CALL_START"
        private const val ACTION_HANG_UP = "com.nephclick.eyefield.ONGOING_CALL_HANG_UP"
        private const val EXTRA_CALL_KEY = "call_key"
        private const val EXTRA_NAME = "other_name"
        private const val EXTRA_IS_VIDEO = "is_video"

        fun start(context: Context, callKey: String, otherName: String, isVideoCall: Boolean) {
            val intent = Intent(context, OngoingCallService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_KEY, callKey)
                putExtra(EXTRA_NAME, otherName)
                putExtra(EXTRA_IS_VIDEO, isVideoCall)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            } catch (t: Throwable) {
                android.util.Log.w("OngoingCallService", "Could not start: ${t.message}")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, OngoingCallService::class.java))
            } catch (_: Throwable) {}
        }
    }

    private var callKey: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HANG_UP -> {
                val key = intent.getStringExtra(EXTRA_CALL_KEY).orEmpty().ifBlank { callKey }
                // The call screen ends the call and records it; it stops this service through Telecom.
                if (key.isNotBlank()) {
                    CallIntentBridge.emitSystemCallAction(CallIntentBridge.SystemCallAction.HangUp(key))
                }
                stopForegroundCompat()
                stopSelf()
            }
            else -> {
                callKey = intent?.getStringExtra(EXTRA_CALL_KEY).orEmpty()
                val name = intent?.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "EyeField" }
                val isVideo = intent?.getBooleanExtra(EXTRA_IS_VIDEO, false) ?: false
                goForeground(name, isVideo)
            }
        }
        return START_NOT_STICKY
    }

    private fun granted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun goForeground(name: String, isVideo: Boolean) {
        ensureChannel()
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hangUp = PendingIntent.getService(
            this, 1,
            Intent(this, OngoingCallService::class.java).apply {
                action = ACTION_HANG_UP
                putExtra(EXTRA_CALL_KEY, callKey)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle(name)
            .setContentText(getString(if (isVideo) R.string.ongoing_video_call else R.string.ongoing_voice_call))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.hang_up), hangUp)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Only claim the types whose permission is granted (Android 14 refuses the rest)
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            if (granted(Manifest.permission.RECORD_AUDIO) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (isVideo && granted(Manifest.permission.CAMERA) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            val attempts = listOf(types, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
            for (t in attempts) {
                try {
                    startForeground(NOTIFICATION_ID, notification, t)
                    return
                } catch (e: Throwable) {
                    android.util.Log.w("OngoingCallService", "startForeground(type=$t) failed: ${e.message}")
                }
            }
            stopSelf()
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.ongoing_calls_channel), NotificationManager.IMPORTANCE_LOW).apply {
                    description = getString(R.string.ongoing_calls_channel_desc)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }
}
