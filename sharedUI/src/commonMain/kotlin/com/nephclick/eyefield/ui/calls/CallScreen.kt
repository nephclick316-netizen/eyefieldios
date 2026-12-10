package com.nephclick.eyefield.ui.calls

import androidx.compose.foundation.BorderStroke
import com.nephclick.eyefield.ui.components.UserAvatar
import androidx.compose.animation.core.*
import com.nephclick.eyefield.ui.adaptive.rememberAdaptive
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import coil3.compose.AsyncImage
import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.displayName
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import eyefield.sharedui.generated.resources.*
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

class CallScreen(
    val otherUser: Profile,
    val isVideoCall: Boolean,
    val isIncoming: Boolean,
    val existingChannelName: String? = null,
    val existingCallLogId: String? = null,
    val autoAccept: Boolean = false
) : Screen {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val coroutineScope = rememberCoroutineScope()
        val dismissCall: () -> Unit = {
            if (CallOverlayManager.isCallActive) CallOverlayManager.dismiss() else navigator?.pop()
        }

        var callState by remember {
            mutableStateOf(
                when {
                    isIncoming && autoAccept -> "accepted"
                    isIncoming -> "ringing"
                    else -> "calling"
                }
            )
        }
        var token by remember { mutableStateOf<String?>(null) }
        var appId by remember { mutableStateOf<String?>(null) }
        var roomName by remember { mutableStateOf(existingChannelName ?: "") }
        var currentCallLogId by remember { mutableStateOf(existingCallLogId) }
        var isSpeakerOn by remember { mutableStateOf(isVideoCall) }

        val audioPlayer = remember { com.nephclick.eyefield.utils.AudioPlayer() }
        val currentUserId = remember {
            com.nephclick.eyefield.Supabase.currentUserId() ?: ""
        }

        // Live call status from the server (Supabase Realtime): the other phone ringing, answering,
        // declining or hanging up shows up instantly. A slower poll stays as a fallback.
        val liveCallLogs = remember { mutableStateMapOf<String, com.nephclick.eyefield.models.CallLog>() }
        LaunchedEffect(currentCallLogId) {
            val id = currentCallLogId
            if (id.isNullOrBlank()) return@LaunchedEffect
            try {
                com.nephclick.eyefield.Supabase.observeCallLog(id).collect { liveCallLogs[id] = it }
            } catch (e: Exception) {
                println("CallScreen: live call updates unavailable, polling only: ${e.message}")
            }
        }
        /** Latest known state of the call: live update, or a server fetch every [POLL_EVERY_TICKS] ticks. */
        suspend fun latestCallLog(id: String, tick: Int): com.nephclick.eyefield.models.CallLog? {
            val live = liveCallLogs[id]
            if (tick % POLL_EVERY_TICKS != 0) return live
            return try { com.nephclick.eyefield.Supabase.fetchCallLogById(id) } catch (_: Exception) { null } ?: live
        }

        // Live remote hangup/cancel watcher even after call is accepted/connected
        LaunchedEffect(currentCallLogId, callState) {
            val id = currentCallLogId ?: return@LaunchedEffect
            if (id.isBlank()) return@LaunchedEffect
            if (callState == "accepted" || callState == "connected") {
                var tick = 0
                while (callState == "accepted" || callState == "connected") {
                    delay(TICK_MS)
                    tick++
                    try {
                        val latest = latestCallLog(id, tick)
                        if (latest != null && (latest.callStatus == "ended" || latest.callStatus == "declined" || latest.callStatus == "missed")) {
                            callState = "ended"
                            audioPlayer.stop()
                            dismissCall()
                            break
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        DisposableEffect(Unit) {
            onDispose {
                audioPlayer.stop()
                // Always finalize the call log on dispose if it was still calling/ringing/accepted/connected
                if (callState != "ended") {
                    val finalStatus = when {
                        callState == "calling" -> "missed"
                        callState == "ringing" -> if (isIncoming) "declined" else "missed"
                        else -> "ended"
                    }
                    callState = "ended"
                    val logIdSnapshot = currentCallLogId
                    val roomSnapshot = roomName
                    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                    kotlinx.coroutines.GlobalScope.launch {
                        try {
                            com.nephclick.eyefield.Supabase.cancelCallByIdOrChannel(
                                callLogId = logIdSnapshot,
                                channelName = roomSnapshot,
                                finalStatus = finalStatus
                            )
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        }

        // Setup call session
        LaunchedEffect(currentUserId) {
            if (currentUserId.isEmpty()) return@LaunchedEffect
            if (!isIncoming) {
                // Waiting tone for the caller, on the call audio channel so the speaker button moves it
                audioPlayer.playCallTone("dragon_studio_phone_ringing.mp3", speakerOn = isSpeakerOn)
                com.nephclick.eyefield.utils.CallIntentBridge.systemCallHooks?.onSpeakerChanged(isSpeakerOn)

                // Caller: create channel and DB call log
                if (roomName.isBlank()) {
                    roomName = com.nephclick.eyefield.Supabase.generateChannelName(currentUserId, otherUser.id)
                }
                val newLog = com.nephclick.eyefield.models.CallLogInsert(
                    callerId = currentUserId,
                    receiverId = otherUser.id,
                    callType = if (isVideoCall) "video" else "voice",
                    // "initiated" = not delivered yet (shows "Calling..."). The other phone switches it to
                    // "ringing" as soon as it receives the call (shows "Ringing...").
                    callStatus = "initiated",
                    channelName = roomName
                )

                val created = com.nephclick.eyefield.Supabase.createCallLog(newLog)
                if (created != null) {
                    currentCallLogId = created.id
                    com.nephclick.eyefield.utils.CallIntentBridge.systemCallHooks?.onOutgoingCallStarted(
                        created.id, otherUser.displayName(), isVideoCall
                    )
                    // Send FCM push to wake receiver's device
                    val callerProfile = com.nephclick.eyefield.Supabase.fetchProfile(currentUserId)
                    val callerDisplayName = callerProfile?.displayName() ?: "Someone"
                    com.nephclick.eyefield.Supabase.sendCallNotification(
                        receiverId = otherUser.id,
                        callerId = currentUserId,
                        callerName = callerDisplayName,
                        roomName = roomName,
                        isVideoCall = isVideoCall,
                        callLogId = created.id
                    )

                    // Poll until accepted, declined, or 60-second timeout (Signal-fast response)
                    var elapsedMs = 0L
                    val timeoutMs = 60_000L
                    var tick = 0
                    while (callState == "calling" || callState == "ringing") {
                        delay(TICK_MS)
                        elapsedMs += TICK_MS
                        tick++
                        if (elapsedMs >= timeoutMs) {
                            callState = "ended"
                            audioPlayer.stop()
                            try {
                                com.nephclick.eyefield.Supabase.updateCallLog(
                                    created.id,
                                    com.nephclick.eyefield.models.CallLogUpdate(callStatus = "missed")
                                )
                            } catch (e: Exception) { e.printStackTrace() }
                            dismissCall()
                            break
                        }

                        try {
                            val updated = latestCallLog(created.id, tick)
                            if (updated != null) {
                                when (updated.callStatus) {
                                    // The other phone is online and ringing
                                    "ringing" -> if (callState == "calling") callState = "ringing"
                                    "accepted" -> {
                                        callState = "connected"
                                        audioPlayer.stop()
                                        if (roomName.isBlank()) roomName = updated.channelName
                                        // Retry token fetch up to 3 times
                                        for (attempt in 1..3) {
                                            val tk = com.nephclick.eyefield.Supabase.getAgoraToken(roomName, currentUserId)
                                            if (tk != null && tk.token.isNotBlank() && tk.appId.isNotBlank()) {
                                                token = tk.token
                                                appId = tk.appId
                                                break
                                            }
                                            delay(600)
                                        }
                                        if (token == null) {
                                            println("ERROR CallScreen: Failed to get Agora token for caller. roomName=$roomName")
                                            callState = "failed"
                                        }
                                        break
                                    }
                                    "declined", "missed", "ended" -> {
                                        callState = "ended"
                                        audioPlayer.stop()
                                        dismissCall()
                                        break
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            println("ERROR CallScreen: Poll error: ${e.message}")
                        }
                    }
                } else {
                    callState = "failed"
                    audioPlayer.stop()
                    dismissCall()
                }
            } else {
                // Incoming call — resolve channel name
                if (roomName.isBlank() && !currentCallLogId.isNullOrBlank()) {
                    try {
                        val log = com.nephclick.eyefield.Supabase.fetchCallLogById(currentCallLogId!!)
                        if (log != null && log.channelName.isNotBlank()) {
                            roomName = log.channelName
                        }
                    } catch (e: Exception) {
                        println("ERROR CallScreen: Failed to load channel name: ${e.message}")
                    }
                }

                if (autoAccept) {
                    callState = "accepted"
                    audioPlayer.stop()
                    currentCallLogId?.let { id ->
                        if (id.isNotBlank()) {
                            try {
                                com.nephclick.eyefield.Supabase.updateCallLog(
                                    id,
                                    com.nephclick.eyefield.models.CallLogUpdate(
                                        callStatus = "accepted",
                                        startedAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                    )
                                )
                            } catch (e: Exception) {
                                println("ERROR CallScreen: Failed to update accepted status: ${e.message}")
                            }
                        }
                    }
                    var effectiveRoomName = roomName
                    if (effectiveRoomName.isBlank()) {
                        effectiveRoomName = com.nephclick.eyefield.Supabase.generateChannelName(otherUser.id, currentUserId)
                        roomName = effectiveRoomName
                    }
                    for (attempt in 1..3) {
                        val tk = com.nephclick.eyefield.Supabase.getAgoraToken(effectiveRoomName, currentUserId)
                        if (tk != null && tk.token.isNotBlank() && tk.appId.isNotBlank()) {
                            token = tk.token
                            appId = tk.appId
                            break
                        }
                        delay(600)
                    }
                    if (token == null) {
                        println("ERROR CallScreen: Agora token null or blank for auto-accepted receiver")
                        callState = "failed"
                    }
                } else {
                    // First verify the caller hasn't ALREADY cancelled before we even start ringing!
                    val preCheck = try {
                        val idNow = currentCallLogId
                        if (!idNow.isNullOrBlank()) com.nephclick.eyefield.Supabase.fetchCallLogById(idNow)
                        else com.nephclick.eyefield.Supabase.fetchLatestCallLogByChannel(roomName)
                    } catch (_: Exception) { null }
                    if (preCheck != null && preCheck.callStatus in listOf("missed", "ended", "declined", "cancelled")) {
                        callState = "ended"
                        audioPlayer.stop()
                        dismissCall()
                        return@LaunchedEffect
                    }

                    // Play ringing sound
                    audioPlayer.play("soynoviembre_classic_phone_ringtone.mp3", isRingtone = true)

                    // Tell the caller this phone is ringing ("Calling..." becomes "Ringing..." on their side)
                    currentCallLogId?.let { com.nephclick.eyefield.Supabase.markCallRinging(it) }
                    // Watch for the caller cancelling while ringing (direct 1s server check by id OR channel)
                    while (callState == "ringing") {
                        delay(1000L)
                        try {
                            val idNow = currentCallLogId
                            val live = if (!idNow.isNullOrBlank()) liveCallLogs[idNow] else null
                            val updated = if (live != null && live.callStatus in listOf("missed", "ended", "declined", "cancelled")) {
                                live
                            } else if (!idNow.isNullOrBlank()) {
                                com.nephclick.eyefield.Supabase.fetchCallLogById(idNow)
                            } else {
                                com.nephclick.eyefield.Supabase.fetchLatestCallLogByChannel(roomName)
                            }
                            if (updated != null && updated.callStatus in listOf("missed", "ended", "declined", "cancelled")) {
                                callState = "ended"
                                audioPlayer.stop()
                                dismissCall()
                                break
                            }
                        } catch (e: Exception) {
                            println("ERROR CallScreen: Receiver poll error: ${e.message}")
                        }
                    }
                }
            }
        }

        // Accepting an incoming call (Accept button, or the phone system: Bluetooth headset, car, watch)
        val acceptIncomingCall: () -> Unit = {
            if (callState == "ringing") {
                callState = "accepted"
                audioPlayer.stop()
                coroutineScope.launch {
                    val id = currentCallLogId
                    if (id != null) {
                        try {
                            com.nephclick.eyefield.Supabase.updateCallLog(
                                id,
                                com.nephclick.eyefield.models.CallLogUpdate(
                                    callStatus = "accepted",
                                    startedAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                )
                            )
                        } catch (e: Exception) {
                            println("ERROR CallScreen: updateCallLog accepted failed: ${e.message}")
                        }
                    }
                    val uid = if (currentUserId.isNotEmpty()) currentUserId else {
                        com.nephclick.eyefield.Supabase.currentUserId() ?: ""
                    }
                    if (uid.isEmpty()) {
                        callState = "failed"
                        return@launch
                    }
                    var effectiveRoomName = roomName
                    if (effectiveRoomName.isBlank() && id != null) {
                        try {
                            val log = com.nephclick.eyefield.Supabase.fetchCallLogById(id)
                            if (log != null && log.channelName.isNotBlank()) {
                                effectiveRoomName = log.channelName
                                roomName = effectiveRoomName
                            }
                        } catch (e: Exception) {
                            println("ERROR CallScreen: Failed to resolve roomName: ${e.message}")
                        }
                    }
                    if (effectiveRoomName.isBlank()) {
                        effectiveRoomName = com.nephclick.eyefield.Supabase.generateChannelName(otherUser.id, uid)
                        roomName = effectiveRoomName
                    }

                    for (attempt in 1..3) {
                        val tk = com.nephclick.eyefield.Supabase.getAgoraToken(effectiveRoomName, uid)
                        if (tk != null && tk.token.isNotBlank() && tk.appId.isNotBlank()) {
                            token = tk.token
                            appId = tk.appId
                            break
                        }
                        delay(600)
                    }
                    if (token == null) {
                        println("ERROR CallScreen: Agora token null or blank for receiver")
                        callState = "failed"
                    }
                }
            }
        }

        // ===== Phone system integration (Android Telecom; no-op where not supported) =====
        val callKeyForSystem = currentCallLogId
        DisposableEffect(callKeyForSystem) {
            val key = callKeyForSystem
            if (!key.isNullOrBlank()) {
                com.nephclick.eyefield.utils.CallIntentBridge.visibleCallKeys.value += key
                if (isIncoming && callState == "ringing") {
                    com.nephclick.eyefield.utils.CallIntentBridge.systemCallHooks?.onIncomingCallRinging(
                        key, otherUser.id, otherUser.displayName(), roomName, isVideoCall
                    )
                }
            }
            onDispose {
                if (!key.isNullOrBlank()) {
                    com.nephclick.eyefield.utils.CallIntentBridge.visibleCallKeys.value -= key
                    com.nephclick.eyefield.utils.CallIntentBridge.systemCallHooks?.onCallEnded(key)
                }
            }
        }
        LaunchedEffect(token, callKeyForSystem) {
            val key = callKeyForSystem
            if (token != null && !key.isNullOrBlank()) {
                com.nephclick.eyefield.utils.CallIntentBridge.systemCallHooks?.onCallConnected(key, isVideoCall)
            }
        }
        LaunchedEffect(Unit) {
            com.nephclick.eyefield.utils.CallIntentBridge.systemCallActions.collect { action ->
                if (action.callKey != currentCallLogId) return@collect
                when (action) {
                    is com.nephclick.eyefield.utils.CallIntentBridge.SystemCallAction.Answer -> acceptIncomingCall()
                    // Hung up from a headset/car/watch, or the system ended it. Disposing the screen
                    // records the right status (ended / declined / missed).
                    is com.nephclick.eyefield.utils.CallIntentBridge.SystemCallAction.HangUp -> {
                        audioPlayer.stop()
                        dismissCall()
                    }
                }
            }
        }

        val isMinimized by CallOverlayManager.isMinimized.collectAsState()
        // Back during "Calling…" / "Ringing" keeps the call going in a small bar instead of closing
        // the app (which used to end the call). Once connected, NativeCallUI handles Back itself.
        CallBackHandler(enabled = token == null && !isMinimized && CallOverlayManager.isCallActive) {
            CallOverlayManager.minimize()
        }

        if (token != null && appId != null) {
            // Hand off to the Native Agora UI
            val otherDisplayName = otherUser.displayName()
            NativeCallUI(
                roomName = roomName,
                token = token!!,
                appId = appId!!,
                userAccount = currentUserId,
                isVideoCall = isVideoCall,
                otherUserName = otherDisplayName,
                otherUserAvatarUrl = otherUser.avatarUrl,
                initialSpeakerOn = isSpeakerOn,
                onCallEnded = {
                    currentCallLogId?.let { logId ->
                        @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                        kotlinx.coroutines.GlobalScope.launch {
                            try {
                                com.nephclick.eyefield.Supabase.updateCallLog(
                                    logId,
                                    com.nephclick.eyefield.models.CallLogUpdate(
                                        callStatus = "ended",
                                        endedAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                    )
                                )
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                    dismissCall()
                }
            )
        } else if (isMinimized) {
            MinimizedCallBar(
                otherUserName = otherUser.displayName(),
                statusText = when (callState) {
                    "ringing" -> stringResource(if (isIncoming) Res.string.call_incoming_short else Res.string.call_ringing)
                    "accepted", "connected" -> stringResource(Res.string.connecting_dots)
                    "failed" -> stringResource(Res.string.call_failed_short)
                    else -> stringResource(Res.string.call_calling)
                },
                statusColor = Color(0xFFFBBF24),
                onExpand = { CallOverlayManager.expand() },
                onHangUp = {
                    val logId = currentCallLogId
                    val status = if (isIncoming) "declined" else "missed"
                    callState = "ended"
                    audioPlayer.stop()
                    if (logId != null) {
                        @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                        kotlinx.coroutines.GlobalScope.launch {
                            try {
                                com.nephclick.eyefield.Supabase.updateCallLog(
                                    logId,
                                    com.nephclick.eyefield.models.CallLogUpdate(
                                        callStatus = status,
                                        endedAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                    )
                                )
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                    dismissCall()
                }
            )
        } else {
            // ==========================================
            // PROFESSIONAL PRE-CALL / RINGING UI
            // ==========================================
            val infiniteTransition = rememberInfiniteTransition()
            val pulseScale by infiniteTransition.animateFloat(
                initialValue = 1f,
                targetValue = 1.25f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                )
            )
            val pulseAlpha by infiniteTransition.animateFloat(
                initialValue = 0.4f,
                targetValue = 0.05f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                )
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF0F172A),
                                Color(0xFF1E293B),
                                Color(0xFF0B1120)
                            )
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Header info
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(top = 24.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White.copy(alpha = 0.12f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(
                                    painter = painterResource(if (isVideoCall) Res.drawable.video else Res.drawable.telephone),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    colorFilter = ColorFilter.tint(Color.White)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isVideoCall) "EyeField Video Call" else "EyeField Voice Call",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = otherUser.displayName(),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = when (callState) {
                                "ringing" -> if (isIncoming) {
                                    stringResource(if (isVideoCall) Res.string.call_incoming_video else Res.string.call_incoming_voice)
                                } else {
                                    // The other phone received the call and is ringing
                                    stringResource(Res.string.call_ringing)
                                }
                                // Not delivered yet (the other phone is offline / has no data)
                                "calling" -> stringResource(if (isVideoCall) Res.string.call_calling_video else Res.string.call_calling)
                                "failed" -> stringResource(Res.string.failed_to_connect)
                                else -> stringResource(Res.string.connecting_dots)
                            },
                            fontSize = 16.sp,
                            color = if (callState == "failed") Color(0xFFEF4444) else Color.White.copy(alpha = 0.7f)
                        )
                    }

                    // Avatar with breathing ringing wave (scales with screen size)
                    val adaptive = rememberAdaptive()
                    val avatarFactor = when {
                        adaptive.isLandscapePhone -> 0.55f
                        adaptive.isNarrow || adaptive.height < 640.dp -> 0.8f
                        adaptive.isCompact -> 1f
                        else -> 1.25f
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(220.dp * avatarFactor)
                    ) {
                        // Pulsing Wave Ring
                        Box(
                            modifier = Modifier
                                .size(175.dp * avatarFactor)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(
                                    if (isVideoCall) Color(0xFF8B5CF6).copy(alpha = pulseAlpha)
                                    else Color(0xFF3B82F6).copy(alpha = pulseAlpha)
                                )
                        )

                        // Avatar
                        UserAvatar(
                            avatarUrl = otherUser.avatarUrl,
                            name = otherUser.displayName(),
                            size = 145.dp * avatarFactor,
                            border = BorderStroke(3.5.dp, Color.White.copy(alpha = 0.4f))
                        )
                    }

                    // Action buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 32.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isIncoming && callState == "ringing") {
                            // Decline Button
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = {
                                        val logId = currentCallLogId
                                        callState = "ended"
                                        audioPlayer.stop()
                                        if (logId != null) {
                                            @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                                            kotlinx.coroutines.GlobalScope.launch {
                                                try {
                                                    com.nephclick.eyefield.Supabase.updateCallLog(
                                                        logId,
                                                        com.nephclick.eyefield.models.CallLogUpdate(callStatus = "declined")
                                                    )
                                                } catch (e: Exception) {
                                                    e.printStackTrace()
                                                }
                                            }
                                        }
                                        dismissCall()
                                    },
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF4444))
                                ) {
                                    androidx.compose.material3.Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.Phone,
                                        contentDescription = "Decline",
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp).rotate(135f)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(Res.string.call_decline), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                            }

                            // Accept Button
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = acceptIncomingCall,
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF22C55E))
                                ) {
                                    androidx.compose.material3.Icon(
                                        imageVector = if (isVideoCall) com.nephclick.eyefield.ui.components.AppIcons.VideoCam else com.nephclick.eyefield.ui.components.AppIcons.Phone,
                                        contentDescription = "Accept",
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(Res.string.call_accept), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                            }

                            // Speakerphone toggle while receiving (User B)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = { isSpeakerOn = !isSpeakerOn },
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSpeakerOn) Color(0xFF3B82F6) else Color.White.copy(alpha = 0.16f)
                                        )
                                ) {
                                    Image(
                                        painter = painterResource(if (isSpeakerOn) Res.drawable.volume else Res.drawable.volume_mute),
                                        contentDescription = "Speaker",
                                        modifier = Modifier.size(26.dp),
                                        colorFilter = ColorFilter.tint(Color.White)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (isSpeakerOn) stringResource(Res.string.route_speaker) else stringResource(Res.string.route_earpiece),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            // Outgoing Call: Speakerphone toggle (User A) + End / Cancel Button
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = {
                                        isSpeakerOn = !isSpeakerOn
                                        // Move the waiting tone between earpiece and loudspeaker right away
                                        if (!isIncoming && (callState == "calling" || callState == "ringing")) {
                                            audioPlayer.setCallToneSpeaker(isSpeakerOn)
                                            com.nephclick.eyefield.utils.CallIntentBridge.systemCallHooks?.onSpeakerChanged(isSpeakerOn)
                                        }
                                    },
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSpeakerOn) Color(0xFF3B82F6) else Color.White.copy(alpha = 0.16f)
                                        )
                                ) {
                                    Image(
                                        painter = painterResource(if (isSpeakerOn) Res.drawable.volume else Res.drawable.volume_mute),
                                        contentDescription = "Speaker",
                                        modifier = Modifier.size(26.dp),
                                        colorFilter = ColorFilter.tint(Color.White)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (isSpeakerOn) stringResource(Res.string.route_speaker) else stringResource(Res.string.route_earpiece),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 13.sp
                                )
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = {
                                        val logId = currentCallLogId
                                        val status = if (isIncoming) "declined" else "missed"
                                        callState = "ended"
                                        audioPlayer.stop()
                                        if (logId != null) {
                                            @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                                            kotlinx.coroutines.GlobalScope.launch {
                                                try {
                                                    com.nephclick.eyefield.Supabase.updateCallLog(
                                                        logId,
                                                        com.nephclick.eyefield.models.CallLogUpdate(
                                                            callStatus = status,
                                                            endedAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                                        )
                                                    )
                                                } catch (e: Exception) {
                                                    e.printStackTrace()
                                                }
                                            }
                                        }
                                        dismissCall()
                                    },
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF4444))
                                ) {
                                    Image(
                                        painter = painterResource(Res.drawable.telephone),
                                        contentDescription = stringResource(Res.string.end_call),
                                        modifier = Modifier.size(32.dp).rotate(135f),
                                        colorFilter = ColorFilter.tint(Color.White)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (callState == "failed") stringResource(Res.string.call_close) else stringResource(Res.string.end_call),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** How often call loops wake up to check for a live status change. */
private const val TICK_MS = 400L
/** Server fetch every 5 ticks (2s), as a fallback when live updates are not connected. */
private const val POLL_EVERY_TICKS = 5
