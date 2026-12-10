package com.nephclick.eyefield.services

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.nephclick.eyefield.MainActivity
import com.nephclick.eyefield.utils.CallIntentBridge
import com.nephclick.eyefield.utils.IncomingCallData
import com.nephclick.eyefield.utils.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class IncomingCallService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    companion object {
        const val ACTION_START_CALL = "com.nephclick.eyefield.ACTION_START_CALL"
        const val ACTION_ACCEPT_CALL = "com.nephclick.eyefield.ACTION_ACCEPT_CALL"
        const val ACTION_DECLINE_CALL = "com.nephclick.eyefield.ACTION_DECLINE_CALL"
        const val EXTRA_CALLER_NAME = "extra_caller_name"
        const val EXTRA_IS_VIDEO_CALL = "extra_is_video_call"
        const val EXTRA_ROOM_NAME = "extra_room_name"
        const val EXTRA_CALLER_ID = "extra_caller_id"
        const val EXTRA_CALL_LOG_ID = "extra_call_log_id"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_CALL -> {
                val callerName = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Unknown Caller"
                val roomName = intent.getStringExtra(EXTRA_ROOM_NAME) ?: ""
                val callerId = intent.getStringExtra(EXTRA_CALLER_ID) ?: ""
                val isVideoCall = intent.getBooleanExtra(EXTRA_IS_VIDEO_CALL, false)
                val callLogId = intent.getStringExtra(EXTRA_CALL_LOG_ID) ?: ""

                NotificationHelper.ensureCallChannel(this)
                val notification = NotificationHelper.buildCallNotification(
                    context = this,
                    roomName = roomName,
                    callerId = callerId,
                    callerName = callerName,
                    isVideoCall = isVideoCall,
                    callLogId = callLogId
                )

                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NotificationHelper.CALL_NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                        )
                    } else {
                        startForeground(NotificationHelper.CALL_NOTIFICATION_ID, notification)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("IncomingCallService", "startForeground with phoneCall type failed: ${e.message}", e)
                    try {
                        startForeground(NotificationHelper.CALL_NOTIFICATION_ID, notification)
                    } catch (e2: Exception) {
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NotificationHelper.CALL_NOTIFICATION_ID, notification)
                    }
                }

                // Acquire wake lock to turn screen on and keep it on while ringing (up to 45s)
                try {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    releaseWakeLock()
                    @Suppress("DEPRECATION")
                    wakeLock = pm.newWakeLock(
                        PowerManager.FULL_WAKE_LOCK or
                            PowerManager.ACQUIRE_CAUSES_WAKEUP or
                            PowerManager.ON_AFTER_RELEASE,
                        "eyefield:incoming_call_wake_lock"
                    ).apply {
                        acquire(45_000L)
                    }
                } catch (t: Throwable) {
                    android.util.Log.w("IncomingCallService", "Failed to acquire wake lock: ${t.message}")
                }

                startRingingAndVibrating()
                startCallStatusMonitor(callLogId, roomName)
            }

            ACTION_ACCEPT_CALL -> {
                stopRingingAndVibrating()
                releaseWakeLock()
                val roomName = intent.getStringExtra(EXTRA_ROOM_NAME) ?: ""
                val callerId = intent.getStringExtra(EXTRA_CALLER_ID) ?: ""
                val isVideoCall = intent.getBooleanExtra(EXTRA_IS_VIDEO_CALL, false)
                val callLogId = intent.getStringExtra(EXTRA_CALL_LOG_ID) ?: ""

                if (roomName.isNotEmpty() && callerId.isNotEmpty()) {
                    CallIntentBridge.triggerIncomingCall(
                        IncomingCallData(
                            callerId = callerId,
                            roomName = roomName,
                            isVideoCall = isVideoCall,
                            callLogId = callLogId,
                            autoAccept = true
                        )
                    )
                }

                val mainIntent = Intent(this, MainActivity::class.java).apply {
                    this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("is_incoming_call", true)
                    putExtra("room_name", roomName)
                    putExtra("caller_id", callerId)
                    putExtra("is_video_call", isVideoCall)
                    putExtra("call_log_id", callLogId)
                    putExtra("accepted_from_notification", true)
                }
                startActivity(mainIntent)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NotificationHelper.CALL_NOTIFICATION_ID)
                stopSelf()
            }

            ACTION_DECLINE_CALL -> {
                stopRingingAndVibrating()
                releaseWakeLock()
                val callLogId = intent.getStringExtra(EXTRA_CALL_LOG_ID)
                com.nephclick.eyefield.telecom.TelecomHelper.endCall(callLogId.orEmpty(), android.telecom.DisconnectCause.REJECTED)
                if (!callLogId.isNullOrBlank()) {
                    @OptIn(DelicateCoroutinesApi::class)
                    GlobalScope.launch(Dispatchers.IO) {
                        try {
                            com.nephclick.eyefield.Supabase.updateCallLog(
                                callLogId,
                                com.nephclick.eyefield.models.CallLogUpdate(callStatus = "declined")
                            )
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NotificationHelper.CALL_NOTIFICATION_ID)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startRingingAndVibrating() {
        stopRingingAndVibrating()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                play()
            }
        } catch (t: Throwable) {
            android.util.Log.w("IncomingCallService", "Failed to play ringtone: ${t.message}")
        }

        try {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val pattern = longArrayOf(0, 1000, 800, 1000, 800)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        } catch (t: Throwable) {
            android.util.Log.w("IncomingCallService", "Failed to start vibration: ${t.message}")
        }
    }

    private fun stopRingingAndVibrating() {
        try {
            ringtone?.stop()
            ringtone = null
        } catch (_: Throwable) {}
        try {
            vibrator?.cancel()
            vibrator = null
        } catch (_: Throwable) {}
    }

    private fun startCallStatusMonitor(callLogId: String, roomName: String = "") {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            var elapsedMs = 0L
            while (isActive && elapsedMs < 50_000L) {
                if (elapsedMs > 0L) delay(1000L)
                elapsedMs += 1000L
                if (callLogId.isNotBlank() || roomName.isNotBlank()) {
                    try {
                        val updated = if (callLogId.isNotBlank()) {
                            com.nephclick.eyefield.Supabase.fetchCallLogById(callLogId)
                        } else {
                            com.nephclick.eyefield.Supabase.fetchLatestCallLogByChannel(roomName)
                        }
                        if (updated != null && updated.callStatus in listOf("missed", "ended", "declined", "cancelled", "accepted")) {
                            if (updated.callStatus != "accepted") {
                                // Caller hung up / call missed: remove it from the phone system too
                                com.nephclick.eyefield.telecom.TelecomHelper.endCall(callLogId.ifBlank { updated.id }, android.telecom.DisconnectCause.MISSED)
                            }
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            nm.cancel(NotificationHelper.CALL_NOTIFICATION_ID)
                            stopSelf()
                            break
                        }
                    } catch (_: Throwable) {}
                }
            }
            if (elapsedMs >= 50_000L) {
                com.nephclick.eyefield.telecom.TelecomHelper.endCall(callLogId, android.telecom.DisconnectCause.MISSED)
                if (callLogId.isNotBlank()) {
                    try {
                        com.nephclick.eyefield.Supabase.updateCallLog(
                            callLogId,
                            com.nephclick.eyefield.models.CallLogUpdate(callStatus = "missed")
                        )
                    } catch (_: Throwable) {}
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NotificationHelper.CALL_NOTIFICATION_ID)
                stopSelf()
            }
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        stopRingingAndVibrating()
        releaseWakeLock()
        super.onDestroy()
    }
}
