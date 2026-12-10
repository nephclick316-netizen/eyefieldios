package com.nephclick.eyefield

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nephclick.eyefield.services.IncomingCallService
import com.nephclick.eyefield.utils.NotificationHelper
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

class MyFirebaseMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)

        val data = remoteMessage.data
        if (data.isNotEmpty()) {
            val type = data["type"]
            if (type == "incoming_call") {
                val roomName = data["room_name"] ?: data["roomName"] ?: data["channel_name"] ?: data["channelName"] ?: ""
                val callerId = data["caller_id"] ?: data["callerId"] ?: ""
                val callerName = data["caller_name"] ?: data["callerName"] ?: "Incoming Call"
                val isVideoCall = (data["is_video_call"] ?: data["isVideoCall"])?.toBoolean() ?: false
                val callLogId = data["call_log_id"] ?: data["callLogId"] ?: ""

                if (roomName.isNotEmpty() && callerId.isNotEmpty()) {
                    NotificationHelper.wakeAndShowIncomingCall(
                        context = this,
                        roomName = roomName,
                        callerId = callerId,
                        callerName = callerName,
                        isVideoCall = isVideoCall,
                        callLogId = callLogId
                    )
                }
            } else if (type == "call_cancelled" || type == "cancel_call") {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NotificationHelper.CALL_NOTIFICATION_ID)
                stopService(Intent(this, IncomingCallService::class.java))
                val cancelledId = data["call_log_id"] ?: data["callLogId"] ?: ""
                if (cancelledId.isNotBlank()) {
                    com.nephclick.eyefield.telecom.TelecomHelper.endCall(cancelledId, android.telecom.DisconnectCause.MISSED)
                } else {
                    com.nephclick.eyefield.telecom.TelecomHelper.endAllRinging()
                }
            } else if (type == "app_notification") {
                // Badge awarded, reaction, comment... (also listed under the Echoes bell)
                NotificationHelper.showAppNotification(
                    context = this,
                    notificationId = data["notification_id"].orEmpty(),
                    title = data["title"] ?: "EyeField",
                    body = data["body"].orEmpty()
                )
            } else if (type == "new_message" || type == "chat_message") {
                // The message reached this phone: the sender sees two grey ticks ("delivered")
                @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    com.nephclick.eyefield.Supabase.markMessagesDelivered()
                }
                val senderName = data["sender_name"] ?: data["senderName"] ?: "EyeField"
                val roomId = data["room_id"] ?: data["roomId"] ?: "general"
                // Privacy Mode rooms never show message content on the lock screen / notification shade
                val isPrivateRoom = com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_$roomId") != "false"
                val preview = if (isPrivateRoom) "New private message"
                    else (data["message"] ?: data["body"] ?: "New message")
                NotificationHelper.showMessageNotification(this, senderName, preview, roomId)
            }
        } else {
            remoteMessage.notification?.let { n ->
                NotificationHelper.showMessageNotification(
                    this,
                    n.title ?: "EyeField",
                    n.body ?: "New message",
                    "fcm_default"
                )
            }
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        android.util.Log.d("MyFirebaseMessagingService", "FCM New Token: $token")
        getSharedPreferences("eyefield_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pending_fcm_token", token)
            .apply()

        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val userId = Supabase.currentUserId()
                if (userId != null) {
                    Supabase.saveFcmToken(userId, token)
                }
            } catch (e: Exception) {
                android.util.Log.e("MyFirebaseMessagingService", "Failed to save FCM token: ${e.message}")
            }
        }
    }
}
