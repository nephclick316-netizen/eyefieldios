@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.ui.calls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitView
import coil3.compose.AsyncImage
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.microphone
import eyefield.sharedui.generated.resources.photo_camera
import eyefield.sharedui.generated.resources.telephone
import eyefield.sharedui.generated.resources.video
import eyefield.sharedui.generated.resources.volume
import eyefield.sharedui.generated.resources.volume_mute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import platform.AVFAudio.AVAudioSession
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.roundToInt

private fun requestCallPermissions(isVideoCall: Boolean, onResult: (Boolean) -> Unit) {
    AVAudioSession.sharedInstance().requestRecordPermission { micGranted ->
        if (!micGranted) {
            dispatch_async(dispatch_get_main_queue()) { onResult(false) }
            return@requestRecordPermission
        }
        if (!isVideoCall) {
            dispatch_async(dispatch_get_main_queue()) { onResult(true) }
            return@requestRecordPermission
        }
        when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> {
                dispatch_async(dispatch_get_main_queue()) { onResult(true) }
            }
            AVAuthorizationStatusNotDetermined -> {
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { camGranted ->
                    dispatch_async(dispatch_get_main_queue()) { onResult(camGranted) }
                }
            }
            else -> dispatch_async(dispatch_get_main_queue()) { onResult(false) }
        }
    }
}

@Composable
actual fun NativeCallUI(
    roomName: String,
    token: String,
    appId: String,
    userAccount: String,
    isVideoCall: Boolean,
    otherUserName: String,
    otherUserAvatarUrl: String?,
    initialSpeakerOn: Boolean,
    onCallEnded: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val engine = remember { IosAgoraBridge.engine }

    val localVideoView = remember {
        UIView(frame = CGRectMake(0.0, 0.0, 120.0, 160.0)).apply {
            backgroundColor = UIColor.blackColor
        }
    }
    val remoteVideoView = remember {
        UIView(frame = CGRectMake(0.0, 0.0, 360.0, 640.0)).apply {
            backgroundColor = UIColor.blackColor
        }
    }

    var isMicMuted by remember { mutableStateOf(false) }
    var isCameraOff by remember { mutableStateOf(!isVideoCall) }
    var isSpeakerOn by remember { mutableStateOf(initialSpeakerOn) }
    var isConnected by remember { mutableStateOf(false) }
    var remoteUid by remember { mutableStateOf<Int?>(null) }
    var isRemoteVideoMuted by remember { mutableStateOf(false) }
    var isReconnecting by remember { mutableStateOf(false) }
    var isRemoteReconnecting by remember { mutableStateOf(false) }
    var isRemoteLeft by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var callDuration by remember { mutableStateOf(0) }
    var remoteDropJob by remember { mutableStateOf<Job?>(null) }

    // PiP draggable offset
    var pipOffsetX by remember { mutableStateOf(0f) }
    var pipOffsetY by remember { mutableStateOf(0f) }

    fun endCallCleanly() {
        remoteDropJob?.cancel()
        engine?.leaveChannel()
        onCallEnded()
    }

    // Keep screen awake during call & join Agora channel after permissions
    DisposableEffect(roomName, token, appId) {
        try {
            UIApplication.sharedApplication.setIdleTimerDisabled(true)
        } catch (_: Throwable) {}

        val listener = object : IosAgoraCallListener {
            override fun onJoinChannelSuccess(uid: Int) {
                scope.launch {
                    isConnected = true
                    engine?.setMicMuted(isMicMuted)
                    engine?.setSpeakerOn(isSpeakerOn)
                }
            }

            override fun onUserJoined(uid: Int) {
                scope.launch {
                    remoteDropJob?.cancel()
                    remoteDropJob = null
                    isRemoteReconnecting = false
                    remoteUid = uid
                    isRemoteLeft = false
                    if (isVideoCall) {
                        engine?.attachRemoteVideo(uid, remoteVideoView)
                    }
                }
            }

            override fun onUserOffline(uid: Int, dropped: Boolean) {
                scope.launch {
                    if (remoteUid == uid || remoteUid == null) {
                        if (dropped) {
                            isRemoteReconnecting = true
                            remoteDropJob?.cancel()
                            remoteDropJob = scope.launch {
                                delay(20_000)
                                if (isRemoteReconnecting) {
                                    isRemoteReconnecting = false
                                    remoteUid = null
                                    isRemoteLeft = true
                                    delay(1500)
                                    endCallCleanly()
                                }
                            }
                            return@launch
                        }
                        remoteUid = null
                        isRemoteLeft = true
                        delay(1500)
                        endCallCleanly()
                    }
                }
            }

            override fun onUserMuteVideo(uid: Int, muted: Boolean) {
                scope.launch {
                    if (uid == remoteUid) {
                        isRemoteVideoMuted = muted
                    }
                }
            }

            override fun onConnectionStateChanged(reconnecting: Boolean, failed: Boolean) {
                scope.launch {
                    isReconnecting = reconnecting
                    if (failed) {
                        endCallCleanly()
                    }
                }
            }

            override fun onNetworkQuality(uid: Int, quality: Int) {}

            override fun onError(code: Int) {}
        }

        requestCallPermissions(isVideoCall) { granted ->
            if (granted) {
                engine?.joinChannel(
                    appId = appId,
                    token = token,
                    channelName = roomName,
                    userAccount = userAccount,
                    isVideoCall = isVideoCall,
                    speakerOn = initialSpeakerOn,
                    localView = localVideoView,
                    listener = listener
                )
            } else {
                permissionDenied = true
            }
        }

        onDispose {
            remoteDropJob?.cancel()
            engine?.leaveChannel()
            try {
                UIApplication.sharedApplication.setIdleTimerDisabled(false)
            } catch (_: Throwable) {}
        }
    }

    // Call duration timer
    LaunchedEffect(isConnected, remoteUid) {
        if (!isConnected && remoteUid == null) return@LaunchedEffect
        while (true) {
            delay(1000)
            callDuration++
        }
    }

    fun formatDuration(seconds: Int): String {
        val mins = seconds / 60
        val secs = seconds % 60
        return if (mins >= 60) {
            val hrs = mins / 60
            val remMins = mins % 60
            "${hrs.toString().padStart(2, '0')}:${remMins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
        } else {
            "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
        }
    }

    val statusText = when {
        permissionDenied -> "Microphone/Camera permission denied"
        isRemoteLeft -> "Call ended"
        isReconnecting -> "Reconnecting..."
        isRemoteReconnecting -> "Waiting for $otherUserName to reconnect..."
        remoteUid != null -> formatDuration(callDuration)
        isConnected -> "Connected"
        else -> "Connecting..."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0F172A), Color(0xFF1E293B), Color(0xFF0B1120))
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (isVideoCall) showControls = !showControls
            }
    ) {
        // Full-screen remote video when in video call and remote user is streaming video
        if (isVideoCall && remoteUid != null && !isRemoteVideoMuted) {
            UIKitView(
                factory = { remoteVideoView },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Audio call or remote video paused: show avatar & caller info
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(160.dp)
                        .clip(CircleShape)
                        .border(3.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .background(Color(0xFF334155)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!otherUserAvatarUrl.isNullOrEmpty()) {
                        AsyncImage(
                            model = otherUserAvatarUrl,
                            contentDescription = "Avatar",
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(
                            text = otherUserName.take(1).uppercase(),
                            color = Color.White,
                            fontSize = 56.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Local camera Picture-in-Picture preview for video calls
        if (isVideoCall && !isCameraOff) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 80.dp, end = 16.dp)
                    .offset { IntOffset(pipOffsetX.roundToInt(), pipOffsetY.roundToInt()) }
                    .size(width = 112.dp, height = 156.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(2.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            pipOffsetX += dragAmount.x
                            pipOffsetY += dragAmount.y
                        }
                    }
            ) {
                UIKitView(
                    factory = { localVideoView },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Top Header Overlay
        AnimatedVisibility(
            visible = !isVideoCall || showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 20.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.35f)
                ) {
                    Text(
                        text = if (isVideoCall) "Video Call" else "Voice Call",
                        color = if (isReconnecting || isRemoteReconnecting || permissionDenied) Color(0xFFFBBF24) else Color(0xFF4ADE80),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = otherUserName,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }

        // Bottom Controls Overlay
        AnimatedVisibility(
            visible = !isVideoCall || showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 32.dp, start = 16.dp, end = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(32.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(vertical = 14.dp, horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Mute Button
                IconButton(
                    onClick = {
                        isMicMuted = !isMicMuted
                        engine?.setMicMuted(isMicMuted)
                    },
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(if (isMicMuted) Color.White.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.15f))
                ) {
                    Image(
                        painter = painterResource(Res.drawable.microphone),
                        contentDescription = "Mute",
                        modifier = Modifier.size(24.dp),
                        colorFilter = ColorFilter.tint(if (isMicMuted) Color(0xFFEF4444) else Color.White)
                    )
                }

                // Video Toggle & Switch Camera (Video Calls)
                if (isVideoCall) {
                    IconButton(
                        onClick = {
                            isCameraOff = !isCameraOff
                            engine?.setCameraOff(isCameraOff)
                        },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(if (isCameraOff) Color.White.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.15f))
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.video),
                            contentDescription = "Toggle Camera",
                            modifier = Modifier.size(24.dp),
                            colorFilter = ColorFilter.tint(if (isCameraOff) Color(0xFFEF4444) else Color.White)
                        )
                    }

                    IconButton(
                        onClick = { engine?.switchCamera() },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.15f))
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.photo_camera),
                            contentDescription = "Switch Camera",
                            modifier = Modifier.size(24.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                    }
                }

                // Speaker Button
                IconButton(
                    onClick = {
                        isSpeakerOn = !isSpeakerOn
                        engine?.setSpeakerOn(isSpeakerOn)
                    },
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(if (isSpeakerOn) Color.White.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.15f))
                ) {
                    Image(
                        painter = painterResource(if (isSpeakerOn) Res.drawable.volume else Res.drawable.volume_mute),
                        contentDescription = "Speaker",
                        modifier = Modifier.size(24.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }

                // End Call Button
                IconButton(
                    onClick = { endCallCleanly() },
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444))
                ) {
                    Image(
                        painter = painterResource(Res.drawable.telephone),
                        contentDescription = "End Call",
                        modifier = Modifier.size(30.dp).rotate(135f),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }
        }
    }
}

@Composable
actual fun CallBackHandler(enabled: Boolean, onBack: () -> Unit) {}
