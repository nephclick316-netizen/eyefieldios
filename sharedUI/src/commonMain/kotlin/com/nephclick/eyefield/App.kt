package com.nephclick.eyefield

import androidx.compose.runtime.*
import androidx.compose.ui.tooling.preview.Preview
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.transitions.SlideTransition
import com.nephclick.eyefield.theme.EyeFieldTheme
import com.nephclick.eyefield.ui.main.MainScreen
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade

import coil3.disk.DiskCache
import okio.Path.Companion.toPath
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.utils.getAppCacheDir
import com.nephclick.eyefield.utils.CrashReporter
import com.nephclick.eyefield.utils.PersistentCache
import androidx.compose.material3.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.logo
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.jan.supabase.auth.auth

@Composable
@Preview
fun App() {
    var showCrashReport by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val pendingCrash = PersistentCache.getString("pending_crash_report")
        if (!pendingCrash.isNullOrEmpty()) {
            showCrashReport = true
        }
    }
    // Outbox: uploads attachments that were sent offline, once the internet is back
    remember {
        Supabase.outboxMediaUploader = { path, mime, ext ->
            val bytes = com.nephclick.eyefield.utils.LocalMediaManager.readFile(path)
                // Deleted from the phone before it could be sent: drop it instead of retrying forever
                ?: throw IllegalStateException("Attachment waiting to be sent was deleted from the phone")
            try {
                val url = com.nephclick.eyefield.utils.R2Uploader.uploadMedia(bytes, "chat", mime, ext)
                com.nephclick.eyefield.utils.LocalMediaManager.registerLocalCopy(url, path)
                url
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null // network problem: the outbox tries again later
            }
        }
        true
    }
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory())
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(getAppCacheDir().toPath().resolve("image_cache"))
                    // Room for the pictures downloaded for offline use (feed, products, chats)
                    .maxSizeBytes(300L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
    }
    EyeFieldTheme {
        if (showCrashReport) {
            AlertDialog(
                onDismissRequest = { 
                    showCrashReport = false 
                    CrashReporter.clearPendingReport()
                },
                title = { Text("App Recovered from Crash") },
                text = { Text("EyeField encountered an unexpected technical error during your last session. Would you like to send a report to our admins so we can fix it?") },
                confirmButton = {
                    Button(onClick = {
                        showCrashReport = false
                        CrashReporter.submitPendingReport {
                            // Optionally show toast
                        }
                    }) {
                        Text("Send Report")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { 
                        showCrashReport = false 
                        CrashReporter.clearPendingReport()
                    }) {
                        Text("Ignore")
                    }
                }
            )
        }

        val rootFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val rootKeyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = androidx.compose.ui.input.pointer.PointerEventPass.Final
                        )
                        if (!down.isConsumed) {
                            val startPos = down.position
                            var movedTooFar = false
                            var upConsumed = false
                            do {
                                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change != null) {
                                    if ((change.position - startPos).getDistance() > 28f) {
                                        movedTooFar = true
                                    }
                                    if (!change.pressed) {
                                        upConsumed = change.isConsumed
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                            if (!movedTooFar && !upConsumed) {
                                rootFocusManager.clearFocus(force = true)
                                rootKeyboardController?.hide()
                            }
                        }
                    }
                }
        ) {
        Navigator(MainScreen()) { navigator ->
            val pendingProductLink = com.nephclick.eyefield.utils.GlobalState.pendingProductDeepLinkId.value
            LaunchedEffect(pendingProductLink) {
                if (!pendingProductLink.isNullOrBlank()) {
                    val targetId = pendingProductLink
                    com.nephclick.eyefield.utils.GlobalState.pendingProductDeepLinkId.value = null
                    navigator.push(com.nephclick.eyefield.ui.home.ProductDetailsScreen(targetId))
                }
            }
            val sessionStatus by Supabase.client.auth.sessionStatus.collectAsState(io.github.jan.supabase.auth.status.SessionStatus.Initializing)
            val isLoggedIn = remember(sessionStatus) { Supabase.isSignedIn() } // also while offline

            // The server writes notifications (badges, reactions...) in the user's app language
            val appLanguage = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value
            LaunchedEffect(isLoggedIn, appLanguage) {
                val uid = Supabase.currentUserId()
                if (isLoggedIn && uid != null) Supabase.setPreferredLanguage(uid, appLanguage)
            }

            // Offline support: download feed, products, chats and their pictures while online (at start,
            // when the internet comes back, then every 15 minutes) so the app works without data.
            val offlineSyncContext = coil3.compose.LocalPlatformContext.current
            val isOnline by com.nephclick.eyefield.utils.NetworkMonitor.isOnline.collectAsState()
            LaunchedEffect(isLoggedIn, isOnline) {
                if (!isOnline) return@LaunchedEffect
                kotlinx.coroutines.delay(3_000) // let the first screen load first
                while (true) {
                    com.nephclick.eyefield.utils.OfflineSync.sync(offlineSyncContext)
                    kotlinx.coroutines.delay(15 * 60_000L)
                }
            }

            // Track call IDs already shown so we never open a duplicate CallScreen
            val shownCallIds = remember { mutableSetOf<String>() }
            val activeCallOverlay by com.nephclick.eyefield.ui.calls.CallOverlayManager.activeCall.collectAsState()

            LaunchedEffect(Unit) {
                com.nephclick.eyefield.utils.CallIntentBridge.incomingCallFlow.collect { callData ->
                    com.nephclick.eyefield.utils.CallIntentBridge.clear()
                    if (!callData.autoAccept && callData.callLogId.isNotEmpty() && shownCallIds.contains(callData.callLogId)) {
                        return@collect
                    }
                    if (!callData.autoAccept && callData.callLogId.isNotEmpty()) {
                        launch { Supabase.markCallRinging(callData.callLogId) }
                    }
                    val profile = Supabase.fetchProfile(callData.callerId) ?: return@collect
                    if (callData.callLogId.isNotEmpty()) shownCallIds.add(callData.callLogId)

                    if (com.nephclick.eyefield.ui.calls.CallOverlayManager.isCallActive && !callData.autoAccept) {
                        return@collect
                    }

                    com.nephclick.eyefield.ui.calls.CallOverlayManager.launch(
                        com.nephclick.eyefield.ui.calls.ActiveCallRequest(
                            otherUser = profile,
                            isVideoCall = callData.isVideoCall,
                            isIncoming = true,
                            existingChannelName = callData.roomName,
                            existingCallLogId = callData.callLogId,
                            autoAccept = callData.autoAccept
                        )
                    )
                }
            }

            LaunchedEffect(isLoggedIn) {
                if (isLoggedIn) {
                    val currentUserId = Supabase.currentUserId()
                    if (currentUserId != null) {
                        // Shows an incoming call once, whichever path finds it first (live update, poll or push)
                        suspend fun handleIncoming(call: com.nephclick.eyefield.models.CallLog) {
                            if (call.callStatus != "initiated" && call.callStatus != "ringing") return
                            if (shownCallIds.contains(call.id)) return
                            if (com.nephclick.eyefield.ui.calls.CallOverlayManager.isCallActive) return
                            shownCallIds.add(call.id) // claimed before any network call, so it never opens twice
                            Supabase.markCallRinging(call.id) // caller's screen: "Calling..." -> "Ringing..."
                            val profile = Supabase.fetchProfile(call.callerId)
                            if (profile == null) {
                                shownCallIds.remove(call.id)
                                return
                            }
                            val callData = com.nephclick.eyefield.utils.IncomingCallData(
                                callerId = call.callerId,
                                roomName = call.channelName,
                                isVideoCall = call.callType == "video",
                                callLogId = call.id,
                                autoAccept = false
                            )
                            val handledByPlatform = com.nephclick.eyefield.utils.CallIntentBridge
                                .onIncomingCallDetectedOnPlatform
                                ?.invoke(callData, profile.displayName()) ?: false
                            if (!handledByPlatform) {
                                com.nephclick.eyefield.ui.calls.CallOverlayManager.launch(
                                    com.nephclick.eyefield.ui.calls.ActiveCallRequest(
                                        otherUser = profile,
                                        isVideoCall = call.callType == "video",
                                        isIncoming = true,
                                        existingChannelName = call.channelName,
                                        existingCallLogId = call.id
                                    )
                                )
                            }
                        }

                        // Live: new calls arrive instantly
                        launch {
                            try {
                                Supabase.observeIncomingCalls(currentUserId).collect { call ->
                                    try { handleIncoming(call) } catch (e: Exception) { println("Incoming call error: ${e.message}") }
                                }
                            } catch (e: Exception) {
                                println("Live incoming calls unavailable, polling only: ${e.message}")
                            }
                        }

                        // Fallback poll (live updates can drop on bad networks)
                        while (true) {
                            try {
                                Supabase.fetchPendingCallsForUser(currentUserId).firstOrNull()?.let { handleIncoming(it) }
                            } catch (e: Exception) {
                                println("Call polling error: ${e.message}")
                            }
                            kotlinx.coroutines.delay(3000)
                        }
                    }
                }
            }

            androidx.compose.foundation.layout.Box(
                modifier = androidx.compose.ui.Modifier.fillMaxSize()
            ) {
                SlideTransition(navigator) { screen ->
                    com.nephclick.eyefield.ui.adaptive.AdaptiveScreenHost(screen)
                }

                // Full-screen Call overlay above the Navigator so the user's current screen,
                // tab, draft post, voice note, or chat stays mounted and returns untouched on hangup.
                activeCallOverlay?.let { callReq ->
                    key(callReq.existingCallLogId, callReq.existingChannelName, callReq.otherUser.id, callReq.autoAccept, callReq.isVideoCall) {
                        com.nephclick.eyefield.ui.calls.CallScreen(
                            otherUser = callReq.otherUser,
                            isVideoCall = callReq.isVideoCall,
                            isIncoming = callReq.isIncoming,
                            existingChannelName = callReq.existingChannelName,
                            existingCallLogId = callReq.existingCallLogId,
                            autoAccept = callReq.autoAccept
                        ).Content()
                    }
                }

                // App-wide snackbar (Saved / Report sent / Undo) above every screen
                com.nephclick.eyefield.ui.components.AppSnackbarHost()

                // First-time launch animated splash screen (EyeField logo + name + Luhande Platforms)
                FirstLaunchSplashOverlay()
            }
        }
        }
    }
}

@Composable
private fun FirstLaunchSplashOverlay() {
    var showSplash by remember {
        mutableStateOf(PersistentCache.getString("seen_first_launch_splash") != "true")
    }
    var visible by remember { mutableStateOf(true) }

    if (!showSplash) return

    val logoScale = remember { Animatable(0.65f) }
    val logoAlpha = remember { Animatable(0f) }
    val nameAlpha = remember { Animatable(0f) }
    val nameOffsetY = remember { Animatable(24f) }
    val footerAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(
                1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        delay(280)
        launch {
            nameAlpha.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        }
        launch {
            nameOffsetY.animateTo(0f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        }
        delay(350)
        footerAlpha.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        delay(1300)
        PersistentCache.saveString("seen_first_launch_splash", "true")
        visible = false
        delay(420)
        showSplash = false
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(400))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(Res.drawable.logo),
                    contentDescription = "EyeField",
                    modifier = Modifier
                        .size(116.dp)
                        .scale(logoScale.value)
                        .alpha(logoAlpha.value)
                        .clip(RoundedCornerShape(28.dp))
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "EyeField",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 34.sp,
                        letterSpacing = 0.5.sp
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .offset(y = nameOffsetY.value.dp)
                        .alpha(nameAlpha.value)
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp)
                    .alpha(footerAlpha.value),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "from",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Luhande Platforms",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}
