package com.nephclick.eyefield.ui.chat

import org.jetbrains.compose.resources.stringResource
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import com.nephclick.eyefield.ui.components.AppIcons
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import coil3.compose.AsyncImage
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.ChatMessage
import com.nephclick.eyefield.models.CallLog
import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.models.generateUUID
import com.nephclick.eyefield.models.getIsoTimestamp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import com.nephclick.eyefield.utils.PersistentCache

import com.nephclick.eyefield.ui.components.UserAvatar
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.*

sealed interface ChatTimelineEntry {
    val id: String
    val createdAt: String?

    data class MessageItem(val message: ChatMessage) : ChatTimelineEntry {
        override val id: String get() = message.id
        override val createdAt: String? get() = message.createdAt
    }

    data class CallItem(val callLog: CallLog) : ChatTimelineEntry {
        override val id: String get() = "call_${callLog.id}"
        override val createdAt: String? get() = callLog.createdAt
    }
}

class ChatDetailScreen(
    val roomId: String,
    val otherUser: Profile,
    val forceNormalMode: Boolean = false
) : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val scope = rememberCoroutineScope()
        var messages by remember {
            val cachedJson = com.nephclick.eyefield.utils.PersistentCache.getString("cached_chat_messages_$roomId")
            val initial = if (!cachedJson.isNullOrEmpty()) {
                try {
                    kotlinx.serialization.json.Json.decodeFromString<List<ChatMessage>>(cachedJson)
                } catch (e: Exception) {
                    emptyList()
                }
            } else emptyList()
            mutableStateOf(initial)
        }
        var callLogs by remember {
            val uid = Supabase.currentUserId() ?: ""
            // Apply the same Privacy Mode rules as the network refresh BEFORE the first frame, so
            // call logs that were already deleted never flash on screen and then disappear.
            val privacyOn = !forceNormalMode &&
                com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_${roomId}") != "false"
            val hiddenIds = com.nephclick.eyefield.utils.PersistentCache.getString("privacy_hidden_$roomId")
                .orEmpty().split(",").filter { it.isNotBlank() }.toSet()
            val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
            val initialCalls = if (uid.isNotBlank()) {
                Supabase.getCachedCallLogs(uid).filter {
                    (it.callerId == uid && it.receiverId == otherUser.id) ||
                        (it.callerId == otherUser.id && it.receiverId == uid)
                }.filter { log ->
                    if ("call_${log.id}" in hiddenIds) return@filter false
                    if (!privacyOn || log.callStatus in listOf("initiated", "ringing") || log.callStatus == "accepted") return@filter true
                    val endMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt).takeIf { it > 0L }
                        ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
                    !(endMs > 0L && nowMs - endMs >= 5_000L)
                }.sortedBy { it.createdAt }
            } else emptyList()
            mutableStateOf<List<CallLog>>(initialCalls)
        }
        var messageText by remember { mutableStateOf("") }
        var searchQuery by remember { mutableStateOf("") }
        var selectedDateFilter by remember { mutableStateOf<String?>(null) }
        var isOtherUserOnline by remember {
            mutableStateOf(
                try {
                    val lastSeenTime = com.nephclick.eyefield.utils.parseIsoToEpochMillis(otherUser.lastSeen)
                    val now = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                    lastSeenTime > 0L && (now - lastSeenTime) <= 5 * 60 * 1000
                } catch (e: Exception) { false }
            )
        }
        var showSearchPopup by remember { mutableStateOf(false) }
        var showAttachmentPopup by remember { mutableStateOf(false) }
        var showMessageOptions by remember { mutableStateOf<ChatMessage?>(null) }
        var showClearConfirmation by remember { mutableStateOf(false) }
        var showImageSourceDialog by remember { mutableStateOf(false) }
        var showVideoSourceDialog by remember { mutableStateOf(false) }
        var isUploadingMedia by remember { mutableStateOf(false) }
        var chatUploadProgress by remember { mutableStateOf(0f) }
        var uploadingMediaType by remember { mutableStateOf("media") }
        var isRecording by remember { mutableStateOf(false) }
        var isRecordingLocked by remember { mutableStateOf(false) }
        var recordingDragOffsetX by remember { mutableStateOf(0f) }
        var recordingDragOffsetY by remember { mutableStateOf(0f) }
        val waveformBars = remember { mutableStateListOf<Float>().apply { repeat(18) { add(0.25f) } } }
        var showDatePicker by remember { mutableStateOf(false) }
        var clearConfirmationText by remember { mutableStateOf("") }
        var expandedMenu by remember { mutableStateOf(false) }
        var showReportDialog by remember { mutableStateOf(false) }
        var reportReason by remember { mutableStateOf("") }
        var customReportReason by remember { mutableStateOf("") }
        var showReasonDropdown by remember { mutableStateOf(false) }
        var showReportToast by remember { mutableStateOf(false) }
        var selectedSearchTab by remember { mutableStateOf(0) }
        val searchTabs = listOf(
            stringResource(Res.string.tab_text), 
            stringResource(Res.string.tab_images), 
            stringResource(Res.string.tab_video), 
            stringResource(Res.string.tab_documents), 
            stringResource(Res.string.tab_voice_notes), 
            stringResource(Res.string.tab_others)
        )
        var replyReference by remember { mutableStateOf<ChatMessage?>(null) }
        var fullScreenImageUrl by remember { mutableStateOf<String?>(null) }
        var fullScreenVideoUrl by remember { mutableStateOf<String?>(null) }
        var showContactPickerDialog by remember { mutableStateOf(false) }
        var shareContactsList by remember { mutableStateOf<List<Profile>>(emptyList()) }
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
        val audioRecorder = remember { com.nephclick.eyefield.utils.AudioRecorder() }
        var recordingSeconds by remember { mutableStateOf(0) }
        val initialAudioPerm = com.nephclick.eyefield.utils.rememberHasAudioPermission()
        var hasAudioPermission by remember(initialAudioPerm) { mutableStateOf(initialAudioPerm) }
        val audioPermissionLauncher = com.nephclick.eyefield.utils.rememberAudioPermissionLauncher(
            onGranted = { hasAudioPermission = true },
            onDenied = { hasAudioPermission = false }
        )
        val openDocumentWithChooser = com.nephclick.eyefield.utils.rememberOpenDocumentWithChooser()
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        val speechNarrator = com.nephclick.eyefield.utils.rememberSpeechNarrator()
        var showPrivacyOnboarding by remember {
            mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString("seen_privacy_onboarding") != "true")
        }
        var isNarrationMuted by remember { mutableStateOf(false) }

        LaunchedEffect(isRecording) {
            if (isRecording) {
                recordingSeconds = 0
                var tick = 0
                while (true) {
                    kotlinx.coroutines.delay(120)
                    tick++
                    if (tick % 8 == 0) recordingSeconds++
                    val amp = audioRecorder.getMaxAmplitude()
                    val normalized = if (amp > 0) {
                        (amp.toFloat() / 16000f).coerceIn(0.18f, 1.0f)
                    } else {
                        (0.2f + kotlin.random.Random.nextFloat() * 0.45f)
                    }
                    // Shift waveform bars left and append real live amplitude on right
                    if (waveformBars.isNotEmpty()) {
                        waveformBars.removeAt(0)
                        waveformBars.add(normalized)
                    }
                }
            }
        }
        val currentUserId = Supabase.currentUserId() ?: "" // remembered while offline too
        val isDarkMode = com.nephclick.eyefield.utils.GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()

        // Privacy Mode is ON by default unless explicitly disabled or opened via Seller Chat (forceNormalMode)
        var isPrivacyMode by remember {
            mutableStateOf(
                if (forceNormalMode) false
                else com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_${roomId}") != "false"
            )
        }
        // Boundary timestamp: ONLY messages/calls created AFTER Privacy Mode was explicitly turned on from OFF will auto-delete.
        // Default is 0L when Privacy Mode is active by default so incoming messages sent before opening the room still count down cleanly.
        var privacyActivatedAt by remember(roomId) {
            val savedTs = com.nephclick.eyefield.utils.PersistentCache.getString("privacy_activated_at_$roomId")?.toLongOrNull() ?: 0L
            mutableStateOf(savedTs)
        }
        // End-to-end encryption status for this chat (null while checking)
        var isEndToEndEncrypted by remember(roomId) { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(roomId, currentUserId) {
            if (currentUserId.isNotBlank()) {
                isEndToEndEncrypted = try { Supabase.isRoomE2EEncrypted(roomId, currentUserId) } catch (_: Exception) { null }
            }
        }
        // Sync this user's privacy state to chat_rooms so we know if BOTH sides have Privacy Mode active
        LaunchedEffect(roomId, isPrivacyMode, currentUserId) {
            if (currentUserId.isNotBlank()) {
                Supabase.setRoomPrivacyMode(roomId, currentUserId, isPrivacyMode)
                if (!isPrivacyMode) {
                    // When switching OFF Privacy Mode, immediately reload normal call logs so they are never hidden
                    try {
                        callLogs = Supabase.fetchCallLogsBetween(currentUserId, otherUser.id)
                    } catch (_: Exception) {}
                }
            }
        }
        // Privacy countdown start times are saved on the device (and the server stamps seen_at), so
        // leaving the chat and coming back continues each countdown where it was instead of restarting it.
        fun loadTimes(key: String): Map<String, Long> =
            com.nephclick.eyefield.utils.PersistentCache.getString(key).orEmpty()
                .split(",")
                .mapNotNull { entry ->
                    val id = entry.substringBefore(":", "")
                    val ts = entry.substringAfter(":", "").toLongOrNull()
                    if (id.isNotBlank() && ts != null) id to ts else null
                }.toMap()
        fun saveTimes(key: String, times: Map<String, Long>) {
            com.nephclick.eyefield.utils.PersistentCache.saveString(
                key,
                times.entries.toList().takeLast(300).joinToString(",") { "${it.key}:${it.value}" }
            )
        }
        val messageReadTimes = remember(roomId) {
            mutableStateMapOf<String, Long>().apply { putAll(loadTimes("privacy_seen_$roomId")) }
        }
        val senderSentTimes = remember(roomId) {
            mutableStateMapOf<String, Long>().apply { putAll(loadTimes("privacy_sent_$roomId")) }
        }
        val recordReadTime: (String, Long) -> Unit = { id, ts ->
            if (id !in messageReadTimes) {
                messageReadTimes[id] = ts
                saveTimes("privacy_seen_$roomId", messageReadTimes)
            }
        }
        // When the recipient first saw a private message: server seen_at wins, then this device's record.
        val privacySeenAt: (ChatMessage) -> Long? = { msg ->
            com.nephclick.eyefield.utils.parseIsoToEpochMillis(msg.seenAt).takeIf { it > 0L }
                ?: messageReadTimes[msg.id]
        }
        val playingVoiceNoteIds = remember { mutableStateMapOf<String, Boolean>() }
        // Persist hidden/expired message IDs across screen exits so disappeared messages NEVER flash back
        val sentAndHiddenIds = remember(roomId) {
            val saved = com.nephclick.eyefield.utils.PersistentCache.getString("privacy_hidden_$roomId")
            val initialIds = if (!saved.isNullOrBlank()) saved.split(",").filter { it.isNotBlank() } else emptyList()
            mutableStateListOf<String>().apply { addAll(initialIds) }
        }
        val persistHiddenId: (String) -> Unit = { id ->
            if (id.isNotBlank() && id !in sentAndHiddenIds) {
                sentAndHiddenIds.add(id)
                com.nephclick.eyefield.utils.PersistentCache.saveString(
                    "privacy_hidden_$roomId",
                    sentAndHiddenIds.takeLast(1000).joinToString(",")
                )
            }
        }
        var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
        var editMessageText by remember { mutableStateOf("") }
        var currentClockTime by remember { mutableStateOf(com.nephclick.eyefield.utils.getCurrentTimeMillis()) }

        val handlePostSendDisappear: (ChatMessage) -> Unit = { sentMsg ->
            if (isPrivacyMode) {
                // Sender side: disappears after 5 seconds (still delivered to the recipient). The send time is
                // saved, and the 1-second ticker below hides it, so leaving the chat doesn't cancel the countdown.
                senderSentTimes[sentMsg.id] = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                saveTimes("privacy_sent_$roomId", senderSentTimes)
                // Two-sided privacy: let the server expire this message even if nobody's app is open
                scope.launch {
                    if (Supabase.isBothUsersPrivacyActive(roomId)) Supabase.markMessagePrivate(sentMsg.id)
                }
            }
        }

        // Block screenshots / screen recording while Privacy Mode is on (Android FLAG_SECURE)
        com.nephclick.eyefield.utils.SecureScreen(enabled = isPrivacyMode)

        // Tell the server which incoming private messages were seen, so it deletes them 60s later
        // even if this app is closed before the local timer runs.
        val incomingCountForSeen = messages.count { it.senderId != currentUserId }
        LaunchedEffect(isPrivacyMode, incomingCountForSeen) {
            if (isPrivacyMode && incomingCountForSeen > 0) Supabase.markPrivateMessagesSeen(roomId)
        }

        // Immediately stamp first-seen time for incoming private messages so the 60s countdown starts right away
        LaunchedEffect(messages, isPrivacyMode, privacyActivatedAt) {
            if (isPrivacyMode) {
                val now = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                messages.forEach { msg ->
                    if (msg.senderId != currentUserId && msg.id !in messageReadTimes) {
                        val createdMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(msg.createdAt)
                        if (createdMs == 0L || createdMs >= privacyActivatedAt) {
                            recordReadTime(msg.id, privacySeenAt(msg) ?: now)
                        }
                    }
                }
            }
        }

        LaunchedEffect(isPrivacyMode, privacyActivatedAt) {
            while (true) {
                kotlinx.coroutines.delay(1000)
                currentClockTime = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                if (isPrivacyMode) {
                    // 1. Incoming messages created AFTER privacyActivatedAt: delete 60s after read (waiting for playing voice notes)
                    val incoming = messages.filter { msg ->
                        if (msg.senderId == currentUserId) return@filter false
                        val createdMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(msg.createdAt)
                        // Protect all normal-mode messages created before Privacy Mode was turned on
                        createdMs == 0L || createdMs >= privacyActivatedAt
                    }
                    val toDelete = mutableListOf<ChatMessage>()
                    for (msg in incoming) {
                        val firstSeen = privacySeenAt(msg) ?: currentClockTime.also { recordReadTime(msg.id, it) }
                        val elapsed = (currentClockTime - firstSeen) / 1000
                        val isVoiceCurrentlyPlaying = playingVoiceNoteIds[msg.id] == true
                        val serverExpired = com.nephclick.eyefield.utils.parseIsoToEpochMillis(msg.expiresAt)
                            .let { it > 0L && it <= currentClockTime }
                        if ((elapsed >= 60 || serverExpired) && !isVoiceCurrentlyPlaying) {
                            toDelete.add(msg)
                        }
                    }
                    // Sender side: own private messages disappear 5s after sending (countdown survives leaving the chat)
                    val ownExpired = messages.filter { msg ->
                        if (msg.senderId != currentUserId) return@filter false
                        val sentAt = senderSentTimes[msg.id] ?: return@filter false
                        currentClockTime - sentAt >= 5_000L
                    }
                    if (ownExpired.isNotEmpty()) {
                        val ownIds = ownExpired.map { it.id }.toSet()
                        ownIds.forEach { persistHiddenId(it) }
                        ownIds.forEach { senderSentTimes.remove(it) }
                        saveTimes("privacy_sent_$roomId", senderSentTimes)
                        messages = messages.filter { it.id !in ownIds }
                        try {
                            com.nephclick.eyefield.utils.PersistentCache.saveString(
                                "cached_chat_messages_$roomId",
                                kotlinx.serialization.json.Json.encodeToString(messages)
                            )
                        } catch (_: Exception) {}
                    }
                    if (toDelete.isNotEmpty()) {
                        val ids = toDelete.map { it.id }.toSet()
                        ids.forEach { persistHiddenId(it) }
                        // Always delete locally downloaded media files on this device when Privacy Mode expires them
                        toDelete.forEach { msg ->
                            val url = msg.mediaUrl
                            if (!url.isNullOrBlank()) {
                                val ext = url.substringAfterLast(".", "jpg").take(5)
                                com.nephclick.eyefield.utils.LocalMediaManager.deleteLocalFile(url, ext)
                            }
                        }
                        messages = messages.filter { it.id !in ids }
                        try {
                            com.nephclick.eyefield.utils.PersistentCache.saveString(
                                "cached_chat_messages_$roomId",
                                kotlinx.serialization.json.Json.encodeToString(messages)
                            )
                        } catch (_: Exception) {}
                        // The recipient has Privacy Mode on: the expired message is deleted from the server
                        // (row + media file), so it can never come back on any device or after a reinstall.
                        scope.launch {
                            toDelete.forEach { msg ->
                                try {
                                    Supabase.deletePrivateMessageEverywhere(msg)
                                } catch (_: Exception) {}
                            }
                        }
                    }
                    // 2. Call logs under Privacy Mode: 5-second countdown after call ends, then auto-delete locally & in Supabase
                    val expiredCalls = callLogs.filter { log ->
                        if (log.callStatus in listOf("initiated", "ringing") || log.callStatus == "accepted") false
                        else {
                            val endMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt)
                                .takeIf { it > 0L }
                                ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
                            val elapsed = (currentClockTime - endMs).coerceAtLeast(0L)
                            endMs > 0L && elapsed >= 5_000L
                        }
                    }
                    if (expiredCalls.isNotEmpty()) {
                        val expiredIds = expiredCalls.map { it.id }.toSet()
                        expiredIds.forEach { persistHiddenId("call_$it") }
                        callLogs = callLogs.filter { it.id !in expiredIds }
                        // Always delete Privacy Mode call logs from the Supabase database as well as locally
                        scope.launch {
                            expiredIds.forEach { cid ->
                                try {
                                    Supabase.deleteCallLog(cid)
                                } catch (_: Exception) {}
                            }
                        }
                    }
                }
            }
        }

        val pendingIds = remember { mutableStateListOf<String>() }
        // Messages written offline that wait in the outbox: kept on screen with a clock icon
        val outboxCount by com.nephclick.eyefield.Supabase.outboxCount.collectAsState()
        val outboxQueuedIds = remember(outboxCount, messages) {
            com.nephclick.eyefield.Supabase.pendingOutboxMessages(roomId).map { it.id }.toSet()
        }

        LaunchedEffect(roomId) {
            // Immediately filter any previously hidden/deleted messages from local cache before render
            messages = messages.filter { it.id !in sentAndHiddenIds }
            // Signal-style protocol: Instant local cache + server history sync + live updates
            try {
                // null = offline / failed: keep showing the messages saved on this phone
                val fetched = Supabase.fetchChatMessagesOrNull(roomId)
                    ?.filter { it.id !in sentAndHiddenIds }
                if (fetched != null && (fetched.isNotEmpty() || messages.isNotEmpty())) {
                    val serverIds = fetched.map { it.id }.toSet()
                    val queued = com.nephclick.eyefield.Supabase.pendingOutboxMessages(roomId)
                    val queuedIds = queued.map { it.id }.toSet()
                    val pending = messages.filter { (it.id in pendingIds || it.id in queuedIds) && it.id !in serverIds && it.id !in sentAndHiddenIds }
                    val queuedMissing = queued.filter { q -> q.id !in serverIds && pending.none { it.id == q.id } }
                    val merged = (fetched + pending + queuedMissing).sortedBy { it.createdAt }
                    messages = merged
                    try {
                        com.nephclick.eyefield.utils.PersistentCache.saveString(
                            "cached_chat_messages_$roomId",
                            kotlinx.serialization.json.Json.encodeToString(merged)
                        )
                    } catch (_: Exception) {}
                }
                if (currentUserId.isNotEmpty()) {
                    Supabase.markRoomMessagesReceived(roomId, currentUserId)
                    val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                    val fetchedCalls = Supabase.fetchCallLogsBetween(currentUserId, otherUser.id).filter { log ->
                        if ("call_${log.id}" in sentAndHiddenIds) return@filter false
                        if (!isPrivacyMode) true
                        else if (log.callStatus in listOf("initiated", "ringing") || log.callStatus == "accepted") true
                        else {
                            val endMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt)
                                .takeIf { it > 0L }
                                ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
                            val elapsed = (nowMs - endMs).coerceAtLeast(0L)
                            if (endMs > 0L && elapsed >= 5_000L) {
                                persistHiddenId("call_${log.id}")
                                scope.launch { try { Supabase.deleteCallLog(log.id) } catch (_: Exception) {} }
                                false
                            } else true
                        }
                    }
                    callLogs = fetchedCalls
                }
            } catch (e: Exception) {
                println("Initial chat fetch failed: ${e.message}")
            }
            if (messages.isNotEmpty()) {
                listState.scrollToItem(messages.lastIndex)
            }

            fun isMessageAlreadyExpired(msg: ChatMessage, nowMs: Long): Boolean {
                if (msg.id in sentAndHiddenIds) return true
                if (!isPrivacyMode) return false
                if (msg.senderId == currentUserId) {
                    val sentAt = senderSentTimes[msg.id]
                    if (sentAt != null && (nowMs - sentAt) >= 5_000L) return true
                } else {
                    val firstSeen = messageReadTimes[msg.id]
                    val isPlaying = playingVoiceNoteIds[msg.id] == true
                    if (firstSeen != null && !isPlaying && (nowMs - firstSeen) >= 60_000L) return true
                }
                return false
            }

            // Sync polling loop without mutating Compose state destructively
            while (true) {
                kotlinx.coroutines.delay(3000)
                try {
                    // null = offline / failed: keep what is on screen and try again on the next tick
                    val fetchedRaw = Supabase.fetchChatMessagesOrNull(roomId)
                    val nowPoll = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                    // Re-check sentAndHiddenIds and local expiry AFTER network returns to prevent race-condition flickering
                    val fetched = fetchedRaw?.filter { !isMessageAlreadyExpired(it, nowPoll) }
                    if (fetched != null && (fetched.isNotEmpty() || messages.isNotEmpty())) {
                        val serverIds = fetched.map { it.id }.toSet()
                        val queued = com.nephclick.eyefield.Supabase.pendingOutboxMessages(roomId)
                        val queuedIds = queued.map { it.id }.toSet()
                        val pending = messages.filter { (it.id in pendingIds || it.id in queuedIds) && it.id !in serverIds && !isMessageAlreadyExpired(it, nowPoll) }
                        val queuedMissing = queued.filter { q -> q.id !in serverIds && pending.none { it.id == q.id } }
                        val merged = (fetched + pending + queuedMissing)
                            .filter { !isMessageAlreadyExpired(it, nowPoll) }
                            .sortedBy { it.createdAt }
                        if (merged != messages) {
                            messages = merged
                            try {
                                com.nephclick.eyefield.utils.PersistentCache.saveString(
                                    "cached_chat_messages_$roomId",
                                    kotlinx.serialization.json.Json.encodeToString(merged)
                                )
                            } catch (_: Exception) {}
                        }
                    }
                    val incomingUnread = messages.any { it.senderId != currentUserId && !it.isRead }
                    if (incomingUnread && currentUserId.isNotEmpty()) {
                        Supabase.markRoomMessagesReceived(roomId, currentUserId)
                    }
                    if (currentUserId.isNotEmpty()) {
                        val fetchedCalls = Supabase.fetchCallLogsBetween(currentUserId, otherUser.id).filter { log ->
                            if ("call_${log.id}" in sentAndHiddenIds) return@filter false
                            if (!isPrivacyMode) true
                            else if (log.callStatus in listOf("initiated", "ringing") || log.callStatus == "accepted") true
                            else {
                                val endMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt)
                                    .takeIf { it > 0L }
                                    ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
                                // Keep completed call logs visible only during the 5-second self-delete countdown
                                val elapsed = (com.nephclick.eyefield.utils.getCurrentTimeMillis() - endMs).coerceAtLeast(0L)
                                if (endMs > 0L && elapsed >= 5_000L) {
                                    persistHiddenId("call_${log.id}")
                                    scope.launch { try { Supabase.deleteCallLog(log.id) } catch (_: Exception) {} }
                                    false
                                } else true
                            }
                        }
                        if (fetchedCalls != callLogs) {
                            callLogs = fetchedCalls
                        }
                        // Refresh otherUser online status in real time
                        val refreshedOther = Supabase.fetchProfile(otherUser.id)
                        if (refreshedOther != null) {
                            val lastSeenMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(refreshedOther.lastSeen)
                            val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                            isOtherUserOnline = lastSeenMs > 0L && (nowMs - lastSeenMs) <= 5 * 60 * 1000
                        }
                    }
                } catch (e: Exception) {
                    println("Chat sync error: ${e.message}")
                }
            }
        }

        val strWillSendOnline = stringResource(Res.string.chat_will_send_online)
        val strAttachFailed = stringResource(Res.string.chat_attachment_failed)

        /**
         * Sends a photo / video / document / audio file / voice note. A copy is kept on the phone
         * (EyeField folder for normal chats, private storage in Privacy Mode). Uploaded right away when
         * online; offline, or if the upload fails because of the network, the message waits in the
         * outbox (clock icon) and is uploaded and sent when the internet is back.
         */
        suspend fun sendChatMedia(
            bytes: ByteArray,
            mime: String,
            ext: String,
            kind: com.nephclick.eyefield.utils.ChatMediaKind,
            text: String,
            uploadType: String
        ) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { uploadingMediaType = uploadType; chatUploadProgress = 0f; isUploadingMedia = true }
            try {
                val msgId = generateUUID()
                val localPath = com.nephclick.eyefield.utils.LocalMediaManager.saveOutgoing(bytes, kind, ext, msgId, isPrivacyMode)
                var url: String? = null
                // Always try: with no connection it fails at once and the message goes to the outbox
                run {
                    url = try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            com.nephclick.eyefield.utils.R2Uploader.uploadMedia(bytes, "chat", mime, ext) { sent, total ->
                                val pct = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                                kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { chatUploadProgress = pct } }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        println("Upload failed, will send later: ${e.message}")
                        null
                    }
                }
                if (url == null && localPath == null) {
                    com.nephclick.eyefield.ui.components.AppSnackbar.show(strAttachFailed)
                    return
                }
                if (url != null && localPath != null) {
                    // Privacy Mode keeps nothing on the phone once it is on the server
                    if (isPrivacyMode) com.nephclick.eyefield.utils.LocalMediaManager.deleteFile(localPath)
                    else com.nephclick.eyefield.utils.LocalMediaManager.registerLocalCopy(url, localPath)
                }
                val msg = ChatMessage(
                    id = msgId,
                    roomId = roomId,
                    senderId = currentUserId,
                    text = text,
                    mediaUrl = url ?: localPath,
                    createdAt = getIsoTimestamp()
                )
                pendingIds.add(msg.id)
                val updated = messages + msg
                messages = updated
                try {
                    com.nephclick.eyefield.utils.PersistentCache.saveString(
                        "cached_chat_messages_$roomId",
                        kotlinx.serialization.json.Json.encodeToString(updated)
                    )
                } catch (_: Exception) {}
                if (url != null) {
                    com.nephclick.eyefield.Supabase.sendMessage(msg, isPrivate = isPrivacyMode)
                    pendingIds.remove(msg.id)
                    handlePostSendDisappear(msg)
                } else {
                    com.nephclick.eyefield.Supabase.queueMediaMessage(msg, localPath!!, mime, ext, isPrivacyMode)
                    pendingIds.remove(msg.id) // the outbox keeps it marked as sending (clock icon)
                    com.nephclick.eyefield.ui.components.AppSnackbar.show(strWillSendOnline)
                }
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingMedia = false }
            }
        }

        val strResendRequested = stringResource(Res.string.media_resend_requested)
        /** Sends a short text message (used to ask the other person to send a file again). */
        val sendQuickText: (String) -> Unit = { text ->
            val msg = ChatMessage(
                id = generateUUID(),
                roomId = roomId,
                senderId = currentUserId,
                text = text,
                createdAt = getIsoTimestamp()
            )
            pendingIds.add(msg.id)
            val updated = messages + msg
            messages = updated
            try {
                com.nephclick.eyefield.utils.PersistentCache.saveString(
                    "cached_chat_messages_$roomId",
                    kotlinx.serialization.json.Json.encodeToString(updated)
                )
            } catch (_: Exception) {}
            scope.launch {
                com.nephclick.eyefield.Supabase.sendMessage(msg, isPrivate = isPrivacyMode)
                pendingIds.remove(msg.id)
                handlePostSendDisappear(msg)
                com.nephclick.eyefield.ui.components.AppSnackbar.show(strResendRequested)
            }
        }

        val handleImagePicked: (ByteArray?) -> Unit = { bytes ->
            if (bytes != null) {
                scope.launch {
                    try {
                        val compressed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.nephclick.eyefield.utils.compressImage(bytes) }
                        sendChatMedia(compressed, "image/jpeg", "jpg", com.nephclick.eyefield.utils.ChatMediaKind.IMAGE, "Image Attachment", "image")
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        println("Attachment send failed: ${e.message}")
                    }
                }
            }
        }
        val cameraLauncher = com.nephclick.eyefield.utils.rememberCameraLauncher(onImagePicked = handleImagePicked)
        val galleryLauncher = com.nephclick.eyefield.utils.rememberGalleryLauncher(onImagePicked = handleImagePicked)

        val handleVideoPicked: (ByteArray?, String?) -> Unit = { bytes, ext ->
            if (bytes != null && ext != null) {
                scope.launch {
                    try {
                        sendChatMedia(bytes, "video/mp4", ext, com.nephclick.eyefield.utils.ChatMediaKind.VIDEO, "Video Attachment", "video")
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        println("Attachment send failed: ${e.message}")
                    }
                }
            }
        }
        val videoCameraLauncher = com.nephclick.eyefield.utils.rememberVideoCameraLauncher(onVideoPicked = handleVideoPicked)
        val videoGalleryLauncher = com.nephclick.eyefield.utils.rememberVideoGalleryLauncher(onVideoPicked = handleVideoPicked)

        val handleDocumentPicked: (ByteArray?, String?, String?) -> Unit = { bytes, type, ext ->
            if (bytes != null && type != null && ext != null) {
                scope.launch {
                    try {
                        sendChatMedia(bytes, type, ext, com.nephclick.eyefield.utils.ChatMediaKind.DOCUMENT, "Document Attachment", "document")
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        println("Attachment send failed: ${e.message}")
                    }
                }
            }
        }
        val documentLauncher = com.nephclick.eyefield.utils.rememberDocumentPickerLauncher(onDocumentPicked = handleDocumentPicked)

        val handleAudioPicked: (ByteArray?, String?, String?) -> Unit = { bytes, displayName, ext ->
            if (bytes != null && ext != null) {
                scope.launch {
                    try {
                        val mime = when (ext.lowercase()) {
                            "m4a" -> "audio/mp4"
                            "wav" -> "audio/wav"
                            "ogg" -> "audio/ogg"
                            else -> "audio/mpeg"
                        }
                        val safeName = (displayName ?: "Audio.$ext").replace("|", " ")
                        sendChatMedia(bytes, mime, ext, com.nephclick.eyefield.utils.ChatMediaKind.AUDIO, "Audio: $safeName", "audio")
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        println("Attachment send failed: ${e.message}")
                    }
                }
            }
        }
        val audioPickerLauncher = com.nephclick.eyefield.utils.rememberAudioPickerLauncher(onAudioPicked = handleAudioPicked)

        val locationPickerLauncher = com.nephclick.eyefield.utils.rememberLocationPickerLauncher { lat, lng, label ->
            if (lat != null && lng != null) {
                scope.launch {
                    val safeLabel = (label ?: "Shared Location").replace("|", " ").replace("]", "")
                    val locMsg = ChatMessage(
                        id = generateUUID(),
                        roomId = roomId,
                        senderId = currentUserId,
                        text = "[LOCATION:$lat|$lng|$safeLabel]",
                        createdAt = getIsoTimestamp()
                    )
                    pendingIds.add(locMsg.id)
                    val updated = messages + locMsg
                    messages = updated
                    try {
                        com.nephclick.eyefield.utils.PersistentCache.saveString(
                            "cached_chat_messages_$roomId",
                            kotlinx.serialization.json.Json.encodeToString(updated)
                        )
                    } catch (_: Exception) {}
                    com.nephclick.eyefield.Supabase.sendMessage(locMsg, isPrivate = isPrivacyMode)
                    pendingIds.remove(locMsg.id)
                    handlePostSendDisappear(locMsg)
                }
            }
        }

        val filteredMessages = messages.filter { msg ->
            val matchesSearch = searchQuery.isBlank() || msg.text.contains(searchQuery, ignoreCase = true)
            val matchesDate = selectedDateFilter == null || msg.createdAt?.startsWith(selectedDateFilter!!) == true
            val matchesTab = when (selectedSearchTab) {
                0 -> true // Text
                1 -> msg.mediaUrl?.endsWith(".jpg") == true || msg.mediaUrl?.endsWith(".png") == true // Images
                2 -> msg.mediaUrl?.endsWith(".mp4") == true // Video
                3 -> msg.mediaUrl?.endsWith(".pdf") == true || msg.mediaUrl?.endsWith(".doc") == true // Documents
                4 -> msg.text == "Field Voice Note" || msg.mediaUrl?.endsWith(".mp3") == true // Voice Notes
                else -> false // Others
            }
            matchesSearch && matchesDate && (if (showSearchPopup) matchesTab else true)
        }

        val timelineEntries = remember(filteredMessages, callLogs, searchQuery, selectedDateFilter) {
            val messageEntries = filteredMessages.map { ChatTimelineEntry.MessageItem(it) }
            val filteredCallLogs = if (searchQuery.isNotBlank()) {
                emptyList()
            } else {
                callLogs.filter { call ->
                    selectedDateFilter == null || call.createdAt?.startsWith(selectedDateFilter!!) == true
                }
            }
            val callEntries = filteredCallLogs.map { ChatTimelineEntry.CallItem(it) }
            (messageEntries + callEntries).sortedBy { it.createdAt ?: "" }
        }

        LaunchedEffect(timelineEntries.size) {
            if (timelineEntries.isNotEmpty()) {
                listState.animateScrollToItem(timelineEntries.lastIndex)
            }
        }

        val performSendMessage: () -> Unit = {
            val textToSend = messageText.trim()
            if (textToSend.isNotEmpty()) {
                messageText = ""
                val prefix = if (replyReference != null) "> Replying to: ${replyReference!!.text.take(20)}...\n\n" else ""
                val finalMessageText = "$prefix$textToSend"
                replyReference = null
                val msgId = generateUUID()
                val nowIso = getIsoTimestamp()
                val newMessage = ChatMessage(
                    id = msgId,
                    roomId = roomId,
                    senderId = currentUserId,
                    text = finalMessageText,
                    mediaUrl = null,
                    isRead = false,
                    createdAt = nowIso
                )
                pendingIds.add(newMessage.id)
                val updated = messages + newMessage
                messages = updated
                try {
                    com.nephclick.eyefield.utils.PersistentCache.saveString(
                        "cached_chat_messages_$roomId",
                        kotlinx.serialization.json.Json.encodeToString(updated)
                    )
                } catch (_: Exception) {}
                scope.launch {
                    try {
                        com.nephclick.eyefield.Supabase.sendMessage(newMessage, isPrivate = isPrivacyMode)
                        pendingIds.remove(newMessage.id)
                        handlePostSendDisappear(newMessage)
                        if (timelineEntries.isNotEmpty()) {
                            listState.animateScrollToItem(timelineEntries.lastIndex)
                        }
                    } catch (e: Exception) {
                        println("Error sending message: ${e.message}")
                    }
                }
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { navigator?.pop() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { navigator?.push(com.nephclick.eyefield.ui.profile.ProfileScreen(otherUser.id)) }
                        ) {
                            UserAvatar(
                                avatarUrl = otherUser.avatarUrl,
                                name = otherUser.displayName(),
                                size = 36.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    otherUser.displayName(),
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (isOtherUserOnline) stringResource(Res.string.online) else stringResource(Res.string.offline),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = if (isOtherUserOnline) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    maxLines = 1
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        // Privacy Mode Toggle Button (Disappearing Messages - Vector Icon)
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                isPrivacyMode = !isPrivacyMode
                                val flag = if (isPrivacyMode) "true" else "false"
                                com.nephclick.eyefield.utils.PersistentCache.saveString("privacy_mode_${roomId}", flag)
                                com.nephclick.eyefield.utils.PersistentCache.saveString("privacy_mode_user_${otherUser.id}", flag)
                                if (isPrivacyMode) {
                                    // Set boundary timestamp (with 30s clock-skew grace) so earlier Normal-Mode messages are protected
                                    val now = (com.nephclick.eyefield.utils.getCurrentTimeMillis() - 30_000L).coerceAtLeast(0L)
                                    privacyActivatedAt = now
                                    com.nephclick.eyefield.utils.PersistentCache.saveString("privacy_activated_at_$roomId", now.toString())
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isPrivacyMode) Color(0xFF10B981).copy(alpha = 0.2f) else Color.Transparent,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.ShieldLock,
                                        contentDescription = stringResource(Res.string.privacy_mode),
                                        tint = if (isPrivacyMode) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                com.nephclick.eyefield.ui.calls.CallOverlayManager.launch(
                                    com.nephclick.eyefield.ui.calls.ActiveCallRequest(otherUser, isVideoCall = false, isIncoming = false)
                                )
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            androidx.compose.foundation.Image(
                                org.jetbrains.compose.resources.painterResource(Res.drawable.phone_call),
                                contentDescription = stringResource(Res.string.voice_call),
                                modifier = Modifier.size(20.dp),
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.primary)
                            )
                        }
                        IconButton(
                            onClick = {
                                com.nephclick.eyefield.ui.calls.CallOverlayManager.launch(
                                    com.nephclick.eyefield.ui.calls.ActiveCallRequest(otherUser, isVideoCall = true, isIncoming = false)
                                )
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            androidx.compose.foundation.Image(
                                org.jetbrains.compose.resources.painterResource(Res.drawable.zoom_video),
                                contentDescription = stringResource(Res.string.video_call),
                                modifier = Modifier.size(20.dp),
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.primary)
                            )
                        }
                        IconButton(
                            onClick = { showSearchPopup = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Search,
                                contentDescription = stringResource(Res.string.search_messages),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { expandedMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.MoreVertical,
                                    contentDescription = stringResource(Res.string.more_options),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = expandedMenu,
                                onDismissRequest = { expandedMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (isPrivacyMode) stringResource(Res.string.disable_privacy_mode) else stringResource(Res.string.enable_privacy_mode)) },
                                    onClick = {
                                        expandedMenu = false
                                        isPrivacyMode = !isPrivacyMode
                                        com.nephclick.eyefield.utils.PersistentCache.saveString(
                                            "privacy_mode_${roomId}",
                                            if (isPrivacyMode) "true" else "false"
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.clear_messages)) },
                                    onClick = {
                                        expandedMenu = false
                                        showClearConfirmation = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.report_user)) },
                                    onClick = {
                                        expandedMenu = false
                                        showReportDialog = true
                                    }
                                )
                            }
                        }
                    }
                    if (isPrivacyMode) {
                        Surface(
                            color = Color(0xFF10B981).copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.ShieldLock,
                                    contentDescription = null,
                                    tint = Color(0xFF059669),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(Res.string.privacy_mode_banner),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFF059669)
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                        if (replyReference != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Replying to ${if (replyReference!!.senderId == currentUserId) stringResource(Res.string.replying_to_yourself) else otherUser.username}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(replyReference!!.text.take(30) + if (replyReference!!.text.length > 30) "..." else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { replyReference = null }, modifier = Modifier.size(24.dp)) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = stringResource(Res.string.cancel),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        if (isRecording) {
                            // Live animated recording bar with pulsing dot, equalizer, slide-to-cancel shimmer & growing trash icon
                            val recAnim = rememberInfiniteTransition(label = "recBarAnim")
                            val recDotAlpha by recAnim.animateFloat(
                                initialValue = 0.25f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(tween(550, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                                label = "recDotAlpha"
                            )
                            val slideHintOffset by recAnim.animateFloat(
                                initialValue = 4f,
                                targetValue = -6f,
                                animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                                label = "slideHintOffset"
                            )
                            val cancelProgress = (-recordingDragOffsetX / 120f).coerceIn(0f, 1f)
                            val isFrRec = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = if (cancelProgress > 0.65f) Color(0xFFEF4444).copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                                border = androidx.compose.foundation.BorderStroke(
                                    width = if (cancelProgress > 0.5f) 1.5.dp else 1.dp,
                                    color = Color(0xFFEF4444).copy(alpha = 0.45f + cancelProgress * 0.45f)
                                ),
                                modifier = Modifier.fillMaxWidth().height(54.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (cancelProgress > 0.25f && !isRecordingLocked) {
                                            // Growing trash icon as user slides left to cancel
                                            val trashScale = 0.75f + (cancelProgress * 0.55f)
                                            Icon(
                                                imageVector = AppIcons.Trash,
                                                contentDescription = stringResource(Res.string.cancel),
                                                tint = Color(0xFFEF4444),
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .graphicsLayer {
                                                        scaleX = trashScale
                                                        scaleY = trashScale
                                                        rotationZ = -cancelProgress * 18f
                                                    }
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFEF4444).copy(alpha = recDotAlpha))
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "${recordingSeconds / 60}:${(recordingSeconds % 60).toString().padStart(2, '0')}",
                                            color = Color(0xFFEF4444),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                    }
                                    // Live animated waveform bars
                                    Row(
                                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)
                                    ) {
                                        waveformBars.forEach { level ->
                                            val barH by animateFloatAsState(
                                                targetValue = (8f + (level * 22f)),
                                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                                label = "waveBarH"
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(barH.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(if (cancelProgress > 0.65f) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary)
                                            )
                                        }
                                    }
                                    if (isRecordingLocked) {
                                        IconButton(
                                            onClick = {
                                                isRecording = false
                                                isRecordingLocked = false
                                                audioRecorder.stopRecording { _ -> }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.Trash,
                                                contentDescription = stringResource(Res.string.cancel),
                                                tint = Color(0xFFEF4444),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = if (cancelProgress > 0.65f) {
                                                if (isFrRec) "Relâcher pour annuler" else "Release to cancel"
                                            } else {
                                                if (isFrRec) "◀ Glisser pour annuler" else "◀ Slide to cancel"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (cancelProgress > 0.65f) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            modifier = Modifier.graphicsLayer {
                                                translationX = slideHintOffset + (recordingDragOffsetX * 0.18f).coerceIn(-24f, 0f)
                                                alpha = (1f - cancelProgress * 0.35f).coerceIn(0.65f, 1f)
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                        OutlinedTextField(
                            value = messageText,
                            onValueChange = { messageText = it },
                            placeholder = { Text(stringResource(Res.string.message_dots), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                IconButton(onClick = { showAttachmentPopup = true }) {
                                    androidx.compose.foundation.Image(
                                        painter = org.jetbrains.compose.resources.painterResource(Res.drawable.plus),
                                        contentDescription = stringResource(Res.string.add_media),
                                        modifier = Modifier.size(24.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurface)
                                    )
                                }
                            },
                            trailingIcon = {
                                IconButton(onClick = { cameraLauncher() }) {
                                    androidx.compose.foundation.Image(
                                        painter = org.jetbrains.compose.resources.painterResource(Res.drawable.photo_camera_new),
                                        contentDescription = stringResource(Res.string.camera),
                                        modifier = Modifier.size(24.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurface)
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Send,
                                keyboardType = KeyboardType.Text
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = { performSendMessage() }
                            ),
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    val stopAndSendVoiceNote: () -> Unit = {
                        isRecording = false
                        isRecordingLocked = false
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        audioRecorder.stopRecording { bytes ->
                            if (bytes != null && bytes.isNotEmpty()) {
                                scope.launch {
                                    try {
                                        sendChatMedia(bytes, "audio/mp4", "m4a", com.nephclick.eyefield.utils.ChatMediaKind.VOICE_NOTE, "Field Voice Note", "voice")
                                        if (timelineEntries.isNotEmpty()) {
                                            listState.animateScrollToItem(timelineEntries.lastIndex)
                                        }
                                    } catch (e: Exception) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        println("Attachment send failed: ${e.message}")
                                    }
                                }
                            }
                        }
                    }
                    if (messageText.isNotBlank() || isRecordingLocked) {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            shadowElevation = 2.dp
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable {
                                        if (isRecordingLocked) stopAndSendVoiceNote() else performSendMessage()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.foundation.Image(
                                    painter = org.jetbrains.compose.resources.painterResource(Res.drawable.send_3),
                                    contentDescription = stringResource(Res.string.send),
                                    modifier = Modifier.size(22.dp).padding(start = 3.dp),
                                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onPrimary)
                                )
                            }
                        }
                    } else {
                        val micScale by animateFloatAsState(
                            targetValue = if (isRecording) 1.24f else 1f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                            label = "micScale"
                        )
                        val micPulseTransition = rememberInfiniteTransition(label = "micPulse")
                        val pulseRing1 by micPulseTransition.animateFloat(
                            initialValue = 1f,
                            targetValue = 1.65f,
                            animationSpec = infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Restart),
                            label = "pulseRing1"
                        )
                        val pulseRingAlpha by micPulseTransition.animateFloat(
                            initialValue = 0.45f,
                            targetValue = 0f,
                            animationSpec = infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Restart),
                            label = "pulseRingAlpha"
                        )
                        val lockProgress = (-recordingDragOffsetY / 90f).coerceIn(0f, 1f)
                        val micOffsetX by animateFloatAsState(
                            targetValue = if (isRecording && !isRecordingLocked) recordingDragOffsetX.coerceIn(-70f, 0f) * 0.45f else 0f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "micOffsetX"
                        )
                        val micOffsetY by animateFloatAsState(
                            targetValue = if (isRecording && !isRecordingLocked) recordingDragOffsetY.coerceIn(-60f, 0f) * 0.45f else 0f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "micOffsetY"
                        )
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            // Floating Slide-Up-to-Lock pill above mic button while recording
                            if (isRecording && !isRecordingLocked) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (lockProgress > 0.7f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    shadowElevation = 6.dp,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (lockProgress > 0.7f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .graphicsLayer {
                                            translationY = -175f - (lockProgress * 36f)
                                            scaleX = 0.92f + lockProgress * 0.22f
                                            scaleY = 0.92f + lockProgress * 0.22f
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Lock,
                                            contentDescription = "Lock",
                                            tint = if (lockProgress > 0.7f) Color.White else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "▲",
                                            fontSize = 8.sp,
                                            color = if (lockProgress > 0.7f) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                // Expanding pulsing red ripple ring
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .graphicsLayer {
                                            scaleX = pulseRing1
                                            scaleY = pulseRing1
                                            translationX = micOffsetX
                                            translationY = micOffsetY
                                        }
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF4444).copy(alpha = pulseRingAlpha))
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .graphicsLayer {
                                        scaleX = micScale
                                        scaleY = micScale
                                        translationX = micOffsetX
                                        translationY = micOffsetY
                                    },
                                shape = CircleShape,
                                color = if (isRecording) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary,
                                shadowElevation = if (isRecording) 8.dp else 2.dp
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(hasAudioPermission) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                if (!hasAudioPermission) {
                                                    audioPermissionLauncher()
                                                    return@awaitEachGesture
                                                }
                                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                isRecording = true
                                                isRecordingLocked = false
                                                recordingDragOffsetX = 0f
                                                recordingDragOffsetY = 0f
                                                audioRecorder.startRecording()

                                                var locked = false
                                                var cancelled = false
                                                drag(down.id) { change ->
                                                    val dx = change.position.x - change.previousPosition.x
                                                    val dy = change.position.y - change.previousPosition.y
                                                    recordingDragOffsetX += dx
                                                    recordingDragOffsetY += dy
                                                    if (recordingDragOffsetY < -90f && !locked) {
                                                        // Dragged up: lock hands-free recording!
                                                        locked = true
                                                        isRecordingLocked = true
                                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                    } else if (recordingDragOffsetX < -120f && !locked) {
                                                        // Dragged left: cancel recording
                                                        cancelled = true
                                                        isRecording = false
                                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                        audioRecorder.stopRecording { _ -> }
                                                    }
                                                }

                                                recordingDragOffsetX = 0f
                                                recordingDragOffsetY = 0f
                                                if (!locked && !cancelled && isRecording) {
                                                    stopAndSendVoiceNote()
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    androidx.compose.foundation.Image(
                                        painter = org.jetbrains.compose.resources.painterResource(Res.drawable.microphone),
                                        contentDescription = stringResource(Res.string.voice_note),
                                        modifier = Modifier.size(24.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (isRecording) Color.White else MaterialTheme.colorScheme.onPrimary)
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }
        ) { paddingValues ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                // Unique adaptive WhatsApp-style abstract geometric wallpaper that changes with Light/Dark & Accent Palette
                val wallpaperTint = MaterialTheme.colorScheme.primary.copy(alpha = if (isDarkMode) 0.08f else 0.065f)
                val wallpaperSecondaryTint = MaterialTheme.colorScheme.secondary.copy(alpha = if (isDarkMode) 0.06f else 0.055f)
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 128f
                    val cols = (size.width / step).toInt() + 2
                    val rows = (size.height / step).toInt() + 2
                    for (r in 0..rows) {
                        for (c in 0..cols) {
                            val cx = c * step + if (r % 2 == 0) 0f else step * 0.5f
                            val cy = r * step
                            val motif = (r * 3 + c) % 4
                            when (motif) {
                                0 -> {
                                    // Abstract chat bubble outline
                                    drawRoundRect(
                                        color = wallpaperTint,
                                        topLeft = androidx.compose.ui.geometry.Offset(cx - 18f, cy - 12f),
                                        size = androidx.compose.ui.geometry.Size(36f, 24f),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.4f)
                                    )
                                }
                                1 -> {
                                    // Concentric pulse rings
                                    drawCircle(
                                        color = wallpaperSecondaryTint,
                                        radius = 16f,
                                        center = androidx.compose.ui.geometry.Offset(cx, cy),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f)
                                    )
                                    drawCircle(
                                        color = wallpaperTint,
                                        radius = 6f,
                                        center = androidx.compose.ui.geometry.Offset(cx, cy)
                                    )
                                }
                                2 -> {
                                    // 4-point sparkle diamond
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(cx, cy - 16f)
                                        lineTo(cx + 5f, cy - 5f)
                                        lineTo(cx + 16f, cy)
                                        lineTo(cx + 5f, cy + 5f)
                                        lineTo(cx, cy + 16f)
                                        lineTo(cx - 5f, cy + 5f)
                                        lineTo(cx - 16f, cy)
                                        lineTo(cx - 5f, cy - 5f)
                                        close()
                                    }
                                    drawPath(
                                        path = path,
                                        color = wallpaperTint,
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f)
                                    )
                                }
                                else -> {
                                    // Soft diagonal wave arc
                                    drawArc(
                                        color = wallpaperSecondaryTint,
                                        startAngle = 200f,
                                        sweepAngle = 140f,
                                        useCenter = false,
                                        topLeft = androidx.compose.ui.geometry.Offset(cx - 18f, cy - 14f),
                                        size = androidx.compose.ui.geometry.Size(36f, 28f),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.4f)
                                    )
                                }
                            }
                        }
                    }
                }
                val maxBubbleWidth = maxWidth * 0.82f
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    state = listState
                ) {
                    isEndToEndEncrypted?.let { encrypted ->
                        item(key = "e2e_notice") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (encrypted) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.widthIn(max = 340.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.ShieldLock,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = if (encrypted) MaterialTheme.colorScheme.onSecondaryContainer
                                            else MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (encrypted) stringResource(Res.string.e2e_chat_encrypted, otherUser.displayName())
                                            else stringResource(Res.string.e2e_chat_not_encrypted, otherUser.displayName()),
                                            style = MaterialTheme.typography.labelSmall,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            color = if (encrypted) MaterialTheme.colorScheme.onSecondaryContainer
                                            else MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        items = timelineEntries,
                        key = { index, entry ->
                            if (entry.id.isNotBlank()) entry.id else "entry_${index}_${entry.createdAt}"
                        }
                    ) { index, entry ->
                        // Date header separator between days
                        val entryDate = entry.createdAt?.take(10) ?: ""
                        val prevDate = if (index > 0) timelineEntries[index - 1].createdAt?.take(10) ?: "" else ""
                        if (entryDate.isNotBlank() && (index == 0 || entryDate != prevDate)) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                                    shadowElevation = 1.dp,
                                    border = androidx.compose.foundation.BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Text(
                                        text = entryDate,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        when (entry) {
                            is ChatTimelineEntry.CallItem -> {
                                val callLog = entry.callLog
                                val isOutgoing = callLog.callerId == currentUserId
                                val isMissed = (callLog.callStatus == "missed" || callLog.callStatus == "declined") && !isOutgoing

                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shadowElevation = 1.dp,
                                        border = androidx.compose.foundation.BorderStroke(
                                            0.5.dp,
                                            if (isMissed) Color(0xFFEF4444).copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .widthIn(min = 190.dp, max = maxBubbleWidth)
                                            .clickable {
                                                com.nephclick.eyefield.ui.calls.CallOverlayManager.launch(
                                                    com.nephclick.eyefield.ui.calls.ActiveCallRequest(
                                                        otherUser = otherUser,
                                                        isVideoCall = callLog.callType == "video",
                                                        isIncoming = false
                                                    )
                                                )
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isMissed) Color(0xFFEF4444).copy(alpha = 0.15f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                androidx.compose.foundation.Image(
                                                    painter = org.jetbrains.compose.resources.painterResource(
                                                        if (callLog.callType == "video") Res.drawable.zoom_video else Res.drawable.phone_call
                                                    ),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                                                        if (isMissed) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                                                    )
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = when {
                                                        isMissed -> if (callLog.callType == "video") "Missed video call" else "Missed voice call"
                                                        isOutgoing -> if (callLog.callType == "video") "Outgoing video call" else "Outgoing voice call"
                                                        else -> if (callLog.callType == "video") "Incoming video call" else "Incoming voice call"
                                                    },
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isMissed) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                val callEndMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(callLog.endedAt)
                                                    .takeIf { it > 0L }
                                                    ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(callLog.createdAt)
                                                val callRemainingSecs = if (
                                                    isPrivacyMode &&
                                                    callLog.callStatus !in listOf("initiated", "ringing") &&
                                                    callLog.callStatus != "accepted" &&
                                                    callEndMs > 0L
                                                ) {
                                                    val elapsed = (currentClockTime - callEndMs).coerceAtLeast(0L)
                                                    ((5_000L - elapsed + 999L) / 1000L).coerceIn(0L, 5L)
                                                } else null
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    androidx.compose.material3.Icon(imageVector = if (isOutgoing) com.nephclick.eyefield.ui.components.AppIcons.ArrowUpRight else com.nephclick.eyefield.ui.components.AppIcons.ArrowDownLeft, contentDescription = null, tint = if (isMissed) Color(0xFFEF4444) else Color.Gray, modifier = Modifier.size(12.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    if (callRemainingSecs != null) {
                                                        Icon(
                                                            imageVector = AppIcons.Timer,
                                                            contentDescription = null,
                                                            tint = if (callRemainingSecs <= 10L) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(3.dp))
                                                        Text(
                                                            text = "${callRemainingSecs}s · ",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (callRemainingSecs <= 10L) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    Text(
                                                        text = try {
                                                            val str = callLog.createdAt ?: ""
                                                            if (str.length >= 16 && str.contains("T")) {
                                                                str.substringAfter("T").substring(0, 5)
                                                            } else str
                                                        } catch (e: Exception) { "" },
                                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    val duration = callLog.durationSeconds
                                                    if (duration != null && duration > 0) {
                                                        Text(
                                                            text = " • ${duration / 60}m ${duration % 60}s",
                                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            is ChatTimelineEntry.MessageItem -> {
                                val message = entry.message
                                val isMine = message.senderId == currentUserId
                        var rawSwipeX by remember(message.id) { mutableStateOf(0f) }
                        var replyTriggered by remember(message.id) { mutableStateOf(false) }
                        val animatedSwipeX by animateFloatAsState(
                            targetValue = rawSwipeX,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "replySwipeX"
                        )
                        val replyProgress = (animatedSwipeX / 68f).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            // Animated circular Reply badge that scales & fades in behind the sliding bubble
                            if (animatedSwipeX > 4f) {
                                val badgeScale = 0.45f + (replyProgress * 0.65f)
                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .size(34.dp)
                                        .graphicsLayer {
                                            scaleX = badgeScale
                                            scaleY = badgeScale
                                            alpha = replyProgress
                                        }
                                        .clip(CircleShape)
                                        .background(
                                            if (replyProgress >= 0.92f) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AppIcons.ArrowForward,
                                        contentDescription = "Reply",
                                        tint = if (replyProgress >= 0.92f) Color.White else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { translationX = animatedSwipeX },
                            horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                modifier = Modifier
                                    .widthIn(min = 60.dp, max = maxBubbleWidth)
                                    .pointerInput(message.id) {
                                        detectTapGestures(
                                            onLongPress = {
                                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                showMessageOptions = message
                                            }
                                        )
                                    }
                                    .pointerInput(message.id) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                if (rawSwipeX >= 58f || replyTriggered) {
                                                    replyReference = message
                                                }
                                                rawSwipeX = 0f
                                                replyTriggered = false
                                            },
                                            onDragCancel = {
                                                rawSwipeX = 0f
                                                replyTriggered = false
                                            },
                                            onHorizontalDrag = { _, dragAmount ->
                                                val next = (rawSwipeX + dragAmount * 0.85f).coerceIn(0f, 84f)
                                                rawSwipeX = next
                                                if (next >= 62f && !replyTriggered) {
                                                    replyTriggered = true
                                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                }
                                            }
                                        )
                                    },
                                shape = RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = if (isMine) 18.dp else 4.dp,
                                    bottomEnd = if (isMine) 4.dp else 18.dp
                                ),
                                color = if (isMine) {
                                    val activePalette = com.nephclick.eyefield.theme.currentAccentPalette()
                                    if (isDarkMode) activePalette.darkSenderBubble else activePalette.lightSenderBubble
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                shadowElevation = 1.dp,
                                border = androidx.compose.foundation.BorderStroke(
                                    0.5.dp,
                                    if (isMine) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                                ) {
                                    if (message.text == "Field Voice Note" || message.mediaUrl?.endsWith(".mp3") == true || message.mediaUrl?.endsWith(".m4a") == true || message.mediaUrl?.endsWith(".wav") == true || message.mediaUrl?.endsWith(".ogg") == true) {
                                        val isSharedAudioFile = message.text.startsWith("Audio:") || message.text != "Field Voice Note"
                                        val mediaUrl = message.mediaUrl
                                        val ext = mediaUrl?.substringAfterLast(".", "mp3") ?: "mp3"
                                        val audioKind = if (isSharedAudioFile) com.nephclick.eyefield.utils.ChatMediaKind.AUDIO else com.nephclick.eyefield.utils.ChatMediaKind.VOICE_NOTE
                                        var localAudioPath by remember(mediaUrl) {
                                            mutableStateOf(
                                                if (mediaUrl != null) com.nephclick.eyefield.utils.LocalMediaManager.findLocalCopy(mediaUrl, ext, audioKind) else null
                                            )
                                        }
                                        var isDownloadingAudio by remember(mediaUrl) { mutableStateOf(false) }
                                        var audioDlProgress by remember(mediaUrl) { mutableStateOf(0f) }
                                        var audioUnavailable by remember(mediaUrl) { mutableStateOf(false) }
                                        val audioResendText = stringResource(if (isSharedAudioFile) Res.string.resend_request_audio else Res.string.resend_request_voice)
                                        // Normal chats keep voice notes on the phone (EyeField folder) so they play offline
                                        LaunchedEffect(mediaUrl, isPrivacyMode) {
                                            if (mediaUrl != null && localAudioPath == null && !isPrivacyMode && !isSharedAudioFile &&
                                                mediaUrl.startsWith("http") && com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value
                                            ) {
                                                when (val r = com.nephclick.eyefield.utils.LocalMediaManager.downloadChatMedia(mediaUrl, ext, audioKind, isPrivate = false)) {
                                                    is com.nephclick.eyefield.utils.MediaDownload.Saved -> localAudioPath = r.path
                                                    com.nephclick.eyefield.utils.MediaDownload.NotAvailable -> audioUnavailable = true
                                                    else -> {}
                                                }
                                            }
                                        }

                                        if (audioUnavailable && localAudioPath == null) {
                                            MediaUnavailableNotice(isMine = isMine, otherName = otherUser.displayName(), onAskResend = { sendQuickText(audioResendText) })
                                        } else
                                        // Receiver downloads shared audio files first (WhatsApp-style); sender & voice notes play inline immediately
                                        if (!isMine && isSharedAudioFile && localAudioPath == null && mediaUrl != null) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        if (!isDownloadingAudio) {
                                                            isDownloadingAudio = true
                                                            scope.launch {
                                                                when (val r = com.nephclick.eyefield.utils.LocalMediaManager.downloadChatMedia(mediaUrl, ext, audioKind, isPrivacyMode) { p -> audioDlProgress = p }) {
                                                                    is com.nephclick.eyefield.utils.MediaDownload.Saved -> localAudioPath = r.path
                                                                    com.nephclick.eyefield.utils.MediaDownload.NotAvailable -> audioUnavailable = true
                                                                    else -> {}
                                                                }
                                                                isDownloadingAudio = false
                                                            }
                                                        }
                                                    }
                                                    .padding(vertical = 4.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                                        modifier = Modifier.size(40.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = AppIcons.Download,
                                                                contentDescription = stringResource(Res.string.download_audio),
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                    }
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = message.text.removePrefix("Audio:").trim().ifBlank { stringResource(Res.string.audio_file) },
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontSize = 13.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (isDownloadingAudio) {
                                                            Spacer(modifier = Modifier.height(4.dp))
                                                            LinearProgressIndicator(progress = { audioDlProgress }, modifier = Modifier.fillMaxWidth().height(4.dp))
                                                            Text("${(audioDlProgress * 100).toInt()}%", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        } else {
                                                            Text(
                                                                text = stringResource(Res.string.download_audio),
                                                                fontSize = 11.sp,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            val audioPlayer = remember { com.nephclick.eyefield.utils.AudioPlayer() }
                                            var isPlaying by remember { mutableStateOf(false) }
                                            var progress by remember { mutableStateOf(0f) }
                                            var speedMultiplier by remember { mutableStateOf(1f) }
                                            val playbackSource = localAudioPath ?: mediaUrl

                                            DisposableEffect(message.id) {
                                                onDispose {
                                                    playingVoiceNoteIds[message.id] = false
                                                    audioPlayer.stop()
                                                }
                                            }

                                            LaunchedEffect(isPlaying) {
                                                playingVoiceNoteIds[message.id] = isPlaying
                                                if (isPlaying) {
                                                    if (progress == 0f) {
                                                        playbackSource?.let { audioPlayer.play(it) }
                                                    } else {
                                                        audioPlayer.resume()
                                                    }
                                                    audioPlayer.setSpeed(speedMultiplier)
                                                    while (progress < 1f) {
                                                        kotlinx.coroutines.delay((100 / speedMultiplier).toLong())
                                                        progress += 0.01f
                                                    }
                                                    isPlaying = false
                                                    playingVoiceNoteIds[message.id] = false
                                                    progress = 0f
                                                    audioPlayer.stop()
                                                } else {
                                                    audioPlayer.pause()
                                                }
                                            }
                                            LaunchedEffect(speedMultiplier) {
                                                if (isPlaying) audioPlayer.setSpeed(speedMultiplier)
                                            }

                                            Column {
                                                if (message.text.startsWith("Audio:")) {
                                                    Text(
                                                        text = message.text.removePrefix("Audio:").trim(),
                                                        color = if (isMine) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurface,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                }
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    if (message.text.startsWith("Audio:")) {
                                                        Icon(
                                                            imageVector = AppIcons.MusicNote,
                                                            contentDescription = stringResource(Res.string.audio_file),
                                                            tint = if (isMine) Color.White else MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    } else {
                                                        androidx.compose.foundation.Image(
                                                            painter = org.jetbrains.compose.resources.painterResource(Res.drawable.microphone),
                                                            contentDescription = stringResource(Res.string.voice_note),
                                                            modifier = Modifier.size(20.dp),
                                                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (isMine) Color.White else MaterialTheme.colorScheme.onSurface)
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    IconButton(onClick = { isPlaying = !isPlaying }, modifier = Modifier.size(28.dp)) {
                                                        Icon(
                                                            imageVector = if (isPlaying) AppIcons.Pause else AppIcons.Play,
                                                            contentDescription = if (isPlaying) "Pause" else "Play",
                                                            tint = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                    Slider(
                                                        value = progress,
                                                        onValueChange = { progress = it },
                                                        modifier = Modifier.weight(1f, fill = false).widthIn(min = 60.dp, max = 110.dp),
                                                        colors = SliderDefaults.colors(
                                                            thumbColor = if (isMine) Color.White else MaterialTheme.colorScheme.primary,
                                                            activeTrackColor = if (isMine) Color.LightGray else MaterialTheme.colorScheme.primary
                                                        )
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    TextButton(
                                                        onClick = { speedMultiplier = if (speedMultiplier == 1f) 2f else 1f },
                                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                                        modifier = Modifier.height(28.dp)
                                                    ) {
                                                        Text("x${speedMultiplier.toInt()}", color = if (isMine) Color.White else MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
                                    } else if (message.mediaUrl?.endsWith(".jpg") == true || message.mediaUrl?.endsWith(".png") == true) {
                                        val imageUrl = message.mediaUrl!!
                                        val imageExt = imageUrl.substringAfterLast(".", "jpg")
                                        var localImage by remember(imageUrl) {
                                            mutableStateOf(com.nephclick.eyefield.utils.LocalMediaManager.findLocalCopy(imageUrl, imageExt, com.nephclick.eyefield.utils.ChatMediaKind.IMAGE))
                                        }
                                        var imageUnavailable by remember(imageUrl) { mutableStateOf(false) }
                                        val photoResendText = stringResource(Res.string.resend_request_photo)
                                        // Normal chats save photos in the EyeField Images folder (like WhatsApp), so they show offline
                                        LaunchedEffect(imageUrl, isPrivacyMode) {
                                            if (localImage == null && !isPrivacyMode && imageUrl.startsWith("http") &&
                                                com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value
                                            ) {
                                                when (val r = com.nephclick.eyefield.utils.LocalMediaManager.downloadChatMedia(imageUrl, imageExt, com.nephclick.eyefield.utils.ChatMediaKind.IMAGE, isPrivate = false)) {
                                                    is com.nephclick.eyefield.utils.MediaDownload.Saved -> localImage = r.path
                                                    com.nephclick.eyefield.utils.MediaDownload.NotAvailable -> imageUnavailable = true
                                                    else -> {}
                                                }
                                            }
                                        }
                                        if (imageUnavailable && localImage == null) {
                                            MediaUnavailableNotice(isMine = isMine, otherName = otherUser.displayName(), onAskResend = { sendQuickText(photoResendText) })
                                        } else {
                                            val imageSource = localImage ?: imageUrl
                                            AsyncImage(
                                                model = imageSource,
                                                contentDescription = stringResource(Res.string.image_attachment),
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 220.dp).clip(RoundedCornerShape(8.dp)).clickable { fullScreenImageUrl = imageSource },
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                    } else if (message.mediaUrl?.endsWith(".mp4") == true) {
                                        val mediaUrl = message.mediaUrl!!
                                        var localPath by remember(mediaUrl) { mutableStateOf(com.nephclick.eyefield.utils.LocalMediaManager.findLocalCopy(mediaUrl, "mp4", com.nephclick.eyefield.utils.ChatMediaKind.VIDEO)) }
                                        var isDownloading by remember(mediaUrl) { mutableStateOf(false) }
                                        var dlProgress by remember(mediaUrl) { mutableStateOf(0f) }
                                        var videoUnavailable by remember(mediaUrl) { mutableStateOf(false) }
                                        val videoResendText = stringResource(Res.string.resend_request_video)

                                        // Saved on the phone (EyeField folder) -> plays offline. Not on the phone: the sender streams
                                        // it, the receiver downloads it first (again, if they deleted it from their storage).
                                        if (videoUnavailable && localPath == null) {
                                            MediaUnavailableNotice(isMine = isMine, otherName = otherUser.displayName(), onAskResend = { sendQuickText(videoResendText) })
                                        } else if ((isMine && mediaUrl.startsWith("http")) || localPath != null) {
                                            val videoSource = localPath ?: mediaUrl
                                            Box(
                                                modifier = Modifier
                                                    .widthIn(min = 210.dp, max = 260.dp)
                                                    .height(175.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color.Black)
                                            ) {
                                                com.nephclick.eyefield.utils.VideoPlayer(
                                                    url = videoSource,
                                                    modifier = Modifier.fillMaxSize(),
                                                    autoPlay = false
                                                )
                                                Surface(
                                                    color = Color.Black.copy(alpha = 0.55f),
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                        .clickable { fullScreenVideoUrl = videoSource }
                                                ) {
                                                    androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.Expand, contentDescription = "Full screen", tint = Color.White, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp).size(14.dp))
                                                }
                                            }
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier
                                                    .widthIn(min = 200.dp, max = 240.dp)
                                                    .height(140.dp)
                                                    .clickable {
                                                        if (!isDownloading) {
                                                            isDownloading = true
                                                            scope.launch {
                                                                when (val r = com.nephclick.eyefield.utils.LocalMediaManager.downloadChatMedia(mediaUrl, "mp4", com.nephclick.eyefield.utils.ChatMediaKind.VIDEO, isPrivacyMode) { p -> dlProgress = p }) {
                                                                    is com.nephclick.eyefield.utils.MediaDownload.Saved -> localPath = r.path
                                                                    com.nephclick.eyefield.utils.MediaDownload.NotAvailable -> videoUnavailable = true
                                                                    else -> {}
                                                                }
                                                                isDownloading = false
                                                            }
                                                        }
                                                    }
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxSize().padding(14.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center
                                                ) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = AppIcons.Download,
                                                                contentDescription = stringResource(Res.string.download_video),
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(24.dp)
                                                            )
                                                        }
                                                    }
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                    if (isDownloading) {
                                                        LinearProgressIndicator(progress = { dlProgress }, modifier = Modifier.fillMaxWidth(0.8f).height(4.dp))
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text("${(dlProgress * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurface, fontSize = 11.sp)
                                                    } else {
                                                        Text(
                                                            text = stringResource(Res.string.download_video),
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontSize = 13.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else if (message.mediaUrl?.endsWith(".pdf") == true || message.mediaUrl?.endsWith(".doc") == true || message.mediaUrl?.endsWith(".docx") == true) {
                                        val mediaUrl = message.mediaUrl!!
                                        val ext = mediaUrl.substringAfterLast(".", "pdf")
                                        val platformCtx = com.nephclick.eyefield.ui.home.LocalPlatformContext()
                                        var localPath by remember(mediaUrl) { mutableStateOf(com.nephclick.eyefield.utils.LocalMediaManager.findLocalCopy(mediaUrl, ext, com.nephclick.eyefield.utils.ChatMediaKind.DOCUMENT)) }
                                        var isDownloading by remember(mediaUrl) { mutableStateOf(false) }
                                        var dlProgress by remember(mediaUrl) { mutableStateOf(0f) }
                                        var docUnavailable by remember(mediaUrl) { mutableStateOf(false) }
                                        val docResendText = stringResource(Res.string.resend_request_document)
                                        if (docUnavailable && localPath == null) {
                                            MediaUnavailableNotice(isMine = isMine, otherName = otherUser.displayName(), onAskResend = { sendQuickText(docResendText) })
                                        } else Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                if (localPath != null) {
                                                    com.nephclick.eyefield.utils.LocalMediaManager.openLocalFile(platformCtx, localPath!!, ext)
                                                } else if (!isDownloading) {
                                                    isDownloading = true
                                                    scope.launch {
                                                        when (val r = com.nephclick.eyefield.utils.LocalMediaManager.downloadChatMedia(mediaUrl, ext, com.nephclick.eyefield.utils.ChatMediaKind.DOCUMENT, isPrivacyMode) { p -> dlProgress = p }) {
                                                            is com.nephclick.eyefield.utils.MediaDownload.Saved -> {
                                                                localPath = r.path
                                                                com.nephclick.eyefield.utils.LocalMediaManager.openLocalFile(platformCtx, r.path, ext)
                                                            }
                                                            com.nephclick.eyefield.utils.MediaDownload.NotAvailable -> docUnavailable = true
                                                            else -> {}
                                                        }
                                                        isDownloading = false
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.Document,
                                                contentDescription = stringResource(Res.string.open_document),
                                                tint = if (isMine) Color.White else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(38.dp)
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            if (isDownloading) {
                                                LinearProgressIndicator(progress = { dlProgress }, modifier = Modifier.fillMaxWidth(0.75f).height(4.dp))
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text("${(dlProgress * 100).toInt()}%", color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface, fontSize = 11.sp)
                                            } else {
                                                Text(
                                                    text = if (localPath != null) stringResource(Res.string.open_document) else stringResource(Res.string.download_to_open),
                                                    color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    } else if (message.text.startsWith("[CONTACT:")) {
                                        val payload = message.text.substringAfter("[CONTACT:").substringBefore("]")
                                        val parts = payload.split("|")
                                        val cId = parts.getOrNull(0) ?: ""
                                        val cName = parts.getOrNull(1) ?: "Contact"
                                        val cAvatar = parts.getOrNull(2)?.ifBlank { null }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isMine) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                                            border = androidx.compose.foundation.BorderStroke(0.5.dp, if (isMine) Color.White.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier.widthIn(min = 190.dp, max = 250.dp)
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    com.nephclick.eyefield.ui.components.UserAvatar(
                                                        avatarUrl = cAvatar,
                                                        name = cName,
                                                        size = 42.dp
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = cName,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 14.sp,
                                                            color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = stringResource(Res.string.share_contact_item),
                                                            fontSize = 11.sp,
                                                            color = if (isMine) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                if (cId.isNotBlank()) {
                                                    HorizontalDivider(color = if (isMine) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.outlineVariant)
                                                    TextButton(
                                                        onClick = { navigator?.push(com.nephclick.eyefield.ui.profile.ProfileScreen(cId)) },
                                                        modifier = Modifier.fillMaxWidth().height(34.dp),
                                                        contentPadding = PaddingValues(0.dp)
                                                    ) {
                                                        Text(
                                                            text = stringResource(Res.string.view_profile),
                                                            color = if (isMine) Color.White else MaterialTheme.colorScheme.primary,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.sp
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else if (message.text.startsWith("[LOCATION:")) {
                                        val payload = message.text.substringAfter("[LOCATION:").substringBefore("]")
                                        val parts = payload.split("|")
                                        val lat = parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0
                                        val lng = parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                                        val locLabel = parts.getOrNull(2)?.ifBlank { "Shared Location" } ?: "Shared Location"
                                        val platformCtx = com.nephclick.eyefield.ui.home.LocalPlatformContext()
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isMine) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                                            border = androidx.compose.foundation.BorderStroke(0.5.dp, if (isMine) Color.White.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier
                                                .widthIn(min = 200.dp, max = 250.dp)
                                                .clickable { com.nephclick.eyefield.utils.openLocationInMaps(platformCtx, lat, lng, locLabel) }
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = Color(0xFFEF4444).copy(alpha = 0.18f),
                                                        modifier = Modifier.size(38.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = AppIcons.MapPin,
                                                                contentDescription = locLabel,
                                                                tint = Color(0xFFEF4444),
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                    }
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = locLabel,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 13.sp,
                                                            color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = "${((lat * 10000).toInt() / 10000.0)}, ${((lng * 10000).toInt() / 10000.0)}",
                                                            fontSize = 11.sp,
                                                            color = if (isMine) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                HorizontalDivider(color = if (isMine) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.outlineVariant)
                                                Text(
                                                    text = stringResource(Res.string.open_in_maps),
                                                    color = if (isMine) Color.White else MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                                )
                                            }
                                        }
                                    } else if (message.text.startsWith("[PRODUCT_INQUIRY:")) {
                                        val headerLine = message.text.substringAfter("[PRODUCT_INQUIRY:").substringBefore("]")
                                        val bodyText = message.text.substringAfter("]\n", "")
                                        val parts = headerLine.split("|")
                                        val pId = parts.getOrNull(0) ?: ""
                                        val pName = parts.getOrNull(1) ?: "Product"
                                        val pPrice = parts.getOrNull(2) ?: ""
                                        val pThumb = parts.getOrNull(3) ?: ""

                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (isMine) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                                                border = androidx.compose.foundation.BorderStroke(0.5.dp, if (isMine) Color.White.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        if (pId.isNotBlank()) {
                                                            navigator?.push(com.nephclick.eyefield.ui.home.ProductDetailsScreen(pId))
                                                        }
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (pThumb.isNotBlank()) {
                                                        AsyncImage(
                                                            model = pThumb,
                                                            contentDescription = pName,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                                        )
                                                        Spacer(modifier = Modifier.width(10.dp))
                                                    }
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = pName,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 14.sp,
                                                            color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (pPrice.isNotBlank()) {
                                                            Text(
                                                                text = pPrice,
                                                                fontWeight = FontWeight.Bold,
                                                                fontSize = 12.sp,
                                                                color = Color(0xFFFF9800)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (bodyText.isNotBlank()) {
                                                Text(
                                                    text = bodyText,
                                                    color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                    fontSize = 14.sp
                                                )
                                            }
                                            if (pId.isNotBlank()) {
                                                Button(
                                                    onClick = { navigator?.push(com.nephclick.eyefield.ui.home.ProductDetailsScreen(pId)) },
                                                    shape = RoundedCornerShape(14.dp),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFFFF9800),
                                                        contentColor = Color.White
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(
                                                        text = stringResource(Res.string.view_product_details),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 12.sp
                                                    )
                                                }
                                            }
                                        }
                                    } else if (message.text.startsWith("> Replying to: ")) {
                                        val lines = message.text.split("\n\n", limit = 2)
                                        val replyPart = lines.getOrNull(0) ?: ""
                                        val actualText = lines.getOrNull(1) ?: ""
                                        
                                        Column {
                                            Row(
                                                modifier = Modifier.clickable {
                                                    val snippet = replyPart.removePrefix("> Replying to: ").removeSuffix("...")
                                                    val origIndex = filteredMessages.indexOfFirst { it.text.contains(snippet) }
                                                    if (origIndex != -1) {
                                                        scope.launch { listState.animateScrollToItem(origIndex) }
                                                    }
                                                }.padding(bottom = 6.dp)
                                                .background(
                                                    if (isMine) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .border(
                                                    width = 0.5.dp,
                                                    color = if (isMine) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.outlineVariant,
                                                    shape = RoundedCornerShape(6.dp)
                                                )
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(3.dp)
                                                        .height(20.dp)
                                                        .background(if (isMine) Color.White else MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    replyPart.removePrefix("> "),
                                                    color = if (isMine) Color.White else MaterialTheme.colorScheme.primary,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            
                                            val isLink = actualText.contains("http://") || actualText.contains("https://")
                                            val textMod = if (isLink) Modifier.clickable { 
                                                val url = actualText.split(" ").firstOrNull { it.startsWith("http") }
                                                if (url != null) uriHandler.openUri(url)
                                            } else Modifier
                                            Text(
                                                text = actualText,
                                                color = if (isLink) MaterialTheme.colorScheme.primary else if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                fontSize = 15.sp,
                                                modifier = textMod
                                            )
                                        }
                                    } else {
                                        val isLink = message.text.contains("http://") || message.text.contains("https://")
                                        val textMod = if (isLink) Modifier.clickable { 
                                            val url = message.text.split(" ").firstOrNull { it.startsWith("http") }
                                            if (url != null) uriHandler.openUri(url)
                                        } else Modifier
                                        Text(
                                            text = message.text,
                                            color = if (isLink) MaterialTheme.colorScheme.primary else if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                            fontSize = 15.sp,
                                            modifier = textMod
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = com.nephclick.eyefield.utils.formatIsoToLocalDisplay(message.createdAt, relative = false),
                                            color = if (isMine) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                            fontSize = 10.sp
                                        )
                                        if (isMine) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            val isSentToServer = message.id !in pendingIds && message.id !in outboxQueuedIds
                                            // True receipts (not guessed from "online"): one tick = sent, two grey =
                                            // delivered to their phone, two blue = read, clock = still sending.
                                            val receipt = com.nephclick.eyefield.models.messageReceipt(
                                                isRead = message.isRead,
                                                deliveredAt = message.deliveredAt,
                                                isOnServer = isSentToServer
                                            )
                                            val checkIcon = when (receipt) {
                                                com.nephclick.eyefield.models.MessageReceipt.READ,
                                                com.nephclick.eyefield.models.MessageReceipt.DELIVERED -> AppIcons.DoubleCheck
                                                com.nephclick.eyefield.models.MessageReceipt.SENT -> AppIcons.SingleCheck
                                                com.nephclick.eyefield.models.MessageReceipt.PENDING -> AppIcons.Timer
                                            }
                                            val checkTint = if (receipt == com.nephclick.eyefield.models.MessageReceipt.READ) Color(0xFF34B7F1) else Color.White.copy(alpha = 0.78f)
                                            Icon(
                                                imageVector = checkIcon,
                                                contentDescription = stringResource(Res.string.read_receipt),
                                                tint = checkTint,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        if (isPrivacyMode) {
                                            if (!isMine) {
                                                val msgCreatedMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(message.createdAt)
                                                val isExpiringMsg = msgCreatedMs == 0L || msgCreatedMs >= privacyActivatedAt
                                                if (isExpiringMsg) {
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    val readTime = privacySeenAt(message) ?: currentClockTime
                                                    val remainingSec = (60 - ((currentClockTime - readTime).coerceAtLeast(0L) / 1000)).coerceIn(0, 60)
                                                    Icon(
                                                        imageVector = AppIcons.Timer,
                                                        contentDescription = null,
                                                        tint = Color(0xFFEF4444),
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(2.dp))
                                                    Text(
                                                        text = "${remainingSec}s",
                                                        color = Color(0xFFEF4444),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            } else {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                val sentAt = senderSentTimes[message.id]
                                                if (sentAt != null) {
                                                    val remainingSenderSec = (5 - (currentClockTime - sentAt) / 1000).coerceIn(0, 5)
                                                    Icon(
                                                        imageVector = AppIcons.Timer,
                                                        contentDescription = null,
                                                        tint = Color(0xFFF4EE8A),
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(2.dp))
                                                    Text(
                                                        text = "${remainingSenderSec}s",
                                                        color = Color(0xFFF4EE8A),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = AppIcons.ShieldLock,
                                                        contentDescription = null,
                                                        tint = Color.White.copy(alpha = 0.75f),
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                        }
                    }
                }

                if (isUploadingMedia) {
                    item(key = "uploading_media_sender_bubble") {
                        LaunchedEffect(isUploadingMedia) {
                            val targetIdx = timelineEntries.size
                            if (targetIdx >= 0) {
                                try { listState.animateScrollToItem(targetIdx) } catch (_: Exception) {}
                            }
                        }
                        val isDark = com.nephclick.eyefield.utils.GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()
                        val bubbleBg = if (isDark) Color(0xFF132A1E) else MaterialTheme.colorScheme.primary
                        val bubbleBorder = if (isDark) androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2D6A4F).copy(alpha = 0.7f)) else null
                        val accentColor = if (isDark) Color(0xFF4ADE80) else Color.White
                        val mediaFrameBg = if (isDark) Color(0xFF0B1410) else Color(0xFF0F172A)

                        val infiniteTransition = rememberInfiniteTransition(label = "uploadAnim")
                        val wavePhase by infiniteTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = (2.0 * kotlin.math.PI).toFloat(),
                            animationSpec = infiniteRepeatable(
                                animation = tween(1100, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            ),
                            label = "wavePhase"
                        )
                        val shimmerPos by infiniteTransition.animateFloat(
                            initialValue = -0.4f,
                            targetValue = 1.4f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(1500, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            ),
                            label = "shimmerPos"
                        )
                        val pulseScale by infiniteTransition.animateFloat(
                            initialValue = 0.92f,
                            targetValue = 1.08f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(700, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "pulseScale"
                        )

                        val pct = (chatUploadProgress.coerceIn(0f, 1f) * 100).toInt()
                        val isVideo = uploadingMediaType == "video"
                        val isPhoto = uploadingMediaType == "image"
                        val isVoiceOrAudio = uploadingMediaType == "voice" || uploadingMediaType == "audio"
                        val isFrUpload = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
                        val uploadIcon = when (uploadingMediaType) {
                            "voice", "audio" -> AppIcons.Mic
                            "video" -> AppIcons.VideoCam
                            "document" -> AppIcons.Document
                            else -> AppIcons.Camera
                        }
                        val uploadLabel = when (uploadingMediaType) {
                            "voice" -> if (isFrUpload) (if (pct < 100) "Note vocale" else "Finalisation...") else (if (pct < 100) "Voice note" else "Finalizing...")
                            "audio" -> if (isFrUpload) (if (pct < 100) "Audio" else "Finalisation...") else (if (pct < 100) "Audio" else "Finalizing...")
                            "video" -> if (isFrUpload) (if (pct < 100) "Envoi vidéo..." else "Finalisation...") else (if (pct < 100) "Sending video..." else "Finalizing video...")
                            "document" -> if (isFrUpload) (if (pct < 100) "Envoi fichier..." else "Finalisation...") else (if (pct < 100) "Sending document..." else "Finalizing...")
                            else -> if (isFrUpload) (if (pct < 100) "Envoi photo..." else "Finalisation...") else (if (pct < 100) "Sending photo..." else "Finalizing...")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Surface(
                                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                                color = bubbleBg,
                                border = bubbleBorder,
                                shadowElevation = 3.dp,
                                modifier = Modifier.widthIn(min = 220.dp, max = maxBubbleWidth)
                            ) {
                                if (isVideo) {
                                    // VIDEO: Dark cinema frame with animated filmstrip dots, sweeping shimmer & glowing ring
                                    Column(modifier = Modifier.padding(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(168.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    androidx.compose.ui.graphics.Brush.linearGradient(
                                                        colors = listOf(
                                                            mediaFrameBg,
                                                            Color(0xFF1B4332).copy(alpha = 0.55f),
                                                            mediaFrameBg
                                                        ),
                                                        start = androidx.compose.ui.geometry.Offset(shimmerPos * 420f - 180f, 0f),
                                                        end = androidx.compose.ui.geometry.Offset(shimmerPos * 420f + 180f, 220f)
                                                    )
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            // Animated filmstrip sprocket bars top & bottom
                                            Row(
                                                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                repeat(8) { idx ->
                                                    val lit = ((shimmerPos * 8f).toInt() % 8 == idx)
                                                    Box(
                                                        modifier = Modifier
                                                            .width(14.dp)
                                                            .height(5.dp)
                                                            .clip(RoundedCornerShape(2.dp))
                                                            .background(if (lit) accentColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.16f))
                                                    )
                                                }
                                            }
                                            // Cancel button (top-right)
                                            IconButton(
                                                onClick = { isUploadingMedia = false },
                                                modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 6.dp).size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                                            ) {
                                                Icon(imageVector = AppIcons.Close, contentDescription = "Cancel", tint = Color.White, modifier = Modifier.size(14.dp))
                                            }
                                            // Center glowing progress ring
                                            Box(
                                                modifier = Modifier
                                                    .size(66.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.65f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (chatUploadProgress > 0.01f) {
                                                    CircularProgressIndicator(
                                                        progress = { chatUploadProgress.coerceIn(0.03f, 1f) },
                                                        modifier = Modifier.size(56.dp),
                                                        color = accentColor,
                                                        trackColor = Color.White.copy(alpha = 0.2f),
                                                        strokeWidth = 3.5.dp
                                                    )
                                                } else {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(56.dp),
                                                        color = accentColor,
                                                        trackColor = Color.White.copy(alpha = 0.2f),
                                                        strokeWidth = 3.5.dp
                                                    )
                                                }
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Icon(imageVector = AppIcons.VideoCam, contentDescription = null, tint = accentColor, modifier = Modifier.size(15.dp))
                                                    Text(text = "$pct%", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(8.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color.Black.copy(alpha = 0.6f))
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(imageVector = uploadIcon, contentDescription = null, tint = accentColor, modifier = Modifier.size(13.dp))
                                                Text(text = uploadLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                    }
                                } else if (isPhoto) {
                                    // IMAGE: Soft vertical scan-beam reveal shimmer + circular progress ring
                                    Column(modifier = Modifier.padding(6.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(164.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    androidx.compose.ui.graphics.Brush.verticalGradient(
                                                        colors = listOf(
                                                            mediaFrameBg,
                                                            Color(0xFF1E3A5F).copy(alpha = 0.55f),
                                                            mediaFrameBg
                                                        ),
                                                        startY = shimmerPos * 320f - 110f,
                                                        endY = shimmerPos * 320f + 110f
                                                    )
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            IconButton(
                                                onClick = { isUploadingMedia = false },
                                                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                                            ) {
                                                Icon(imageVector = AppIcons.Close, contentDescription = "Cancel", tint = Color.White, modifier = Modifier.size(14.dp))
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(62.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.6f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (chatUploadProgress > 0.01f) {
                                                    CircularProgressIndicator(
                                                        progress = { chatUploadProgress.coerceIn(0.03f, 1f) },
                                                        modifier = Modifier.size(52.dp),
                                                        color = accentColor,
                                                        trackColor = Color.White.copy(alpha = 0.22f),
                                                        strokeWidth = 3.5.dp
                                                    )
                                                } else {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(52.dp),
                                                        color = accentColor,
                                                        trackColor = Color.White.copy(alpha = 0.22f),
                                                        strokeWidth = 3.5.dp
                                                    )
                                                }
                                                Text(text = "$pct%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(8.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color.Black.copy(alpha = 0.58f))
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(imageVector = uploadIcon, contentDescription = null, tint = accentColor, modifier = Modifier.size(13.dp))
                                                Text(text = uploadLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                    }
                                } else if (isVoiceOrAudio) {
                                    // VOICE NOTE / AUDIO: Live dancing equalizer waveform bars + pulsing mic ring
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(accentColor.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (chatUploadProgress > 0.01f) {
                                                CircularProgressIndicator(
                                                    progress = { chatUploadProgress.coerceIn(0.04f, 1f) },
                                                    modifier = Modifier.size(38.dp),
                                                    color = accentColor,
                                                    trackColor = Color.White.copy(alpha = 0.22f),
                                                    strokeWidth = 3.dp
                                                )
                                            } else {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(38.dp),
                                                    color = accentColor,
                                                    trackColor = Color.White.copy(alpha = 0.22f),
                                                    strokeWidth = 3.dp
                                                )
                                            }
                                            Icon(
                                                imageVector = AppIcons.Mic,
                                                contentDescription = null,
                                                tint = accentColor,
                                                modifier = Modifier.size((16f * pulseScale).dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().height(26.dp),
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                val baseBars = listOf(0.35f, 0.7f, 0.5f, 0.9f, 0.45f, 0.8f, 0.6f, 0.95f, 0.4f, 0.75f, 0.55f, 0.85f, 0.4f, 0.65f, 0.5f, 0.7f)
                                                val filledCount = ((chatUploadProgress.coerceIn(0f, 1f)) * baseBars.size).toInt()
                                                baseBars.forEachIndexed { idx, baseH ->
                                                    val dynamicWave = (kotlin.math.sin(wavePhase.toDouble() + idx * 0.65).toFloat() * 0.28f)
                                                    val animatedH = (baseH + dynamicWave).coerceIn(0.22f, 1f)
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight(animatedH)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(
                                                                if (idx <= filledCount) accentColor else Color.White.copy(alpha = 0.30f)
                                                            )
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "$uploadLabel · $pct%",
                                                color = Color.White.copy(alpha = 0.9f),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        IconButton(onClick = { isUploadingMedia = false }, modifier = Modifier.size(24.dp)) {
                                            Icon(imageVector = AppIcons.Close, contentDescription = "Cancel", tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(14.dp))
                                        }
                                    }
                                } else {
                                    // DOCUMENT / LARGE FILE: Pulsing document icon + animated streaming linear progress bar
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(accentColor.copy(alpha = 0.16f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = AppIcons.Document,
                                                    contentDescription = null,
                                                    tint = accentColor,
                                                    modifier = Modifier.size((20f * pulseScale).dp)
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(uploadLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                Text("$pct%", color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                            IconButton(onClick = { isUploadingMedia = false }, modifier = Modifier.size(24.dp)) {
                                                Icon(imageVector = AppIcons.Close, contentDescription = "Cancel", tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(14.dp))
                                            }
                                        }
                                        // Animated streaming progress bar
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(Color.White.copy(alpha = 0.18f))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(chatUploadProgress.coerceIn(0.06f, 1f))
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(
                                                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                            colors = listOf(
                                                                accentColor.copy(alpha = 0.7f),
                                                                Color.White,
                                                                accentColor
                                                            ),
                                                            startX = shimmerPos * 300f - 100f,
                                                            endX = shimmerPos * 300f + 100f
                                                        )
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        if (showSearchPopup) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showSearchPopup = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth(0.93f)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        // Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = AppIcons.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(Res.string.search_messages_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(32.dp).clickable { showSearchPopup = false }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = stringResource(Res.string.close),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Rounded Pill Search Bar + Calendar Date Filter
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        stringResource(Res.string.search_messages),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 14.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = AppIcons.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = AppIcons.Close,
                                                contentDescription = "Clear",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (selectedDateFilter != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (selectedDateFilter != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.size(52.dp).clickable { showDatePicker = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    androidx.compose.foundation.Image(
                                        painter = org.jetbrains.compose.resources.painterResource(Res.drawable.calendar),
                                        contentDescription = stringResource(Res.string.select_date),
                                        modifier = Modifier.size(22.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                                            if (selectedDateFilter != null) Color.White else MaterialTheme.colorScheme.primary
                                        )
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Pill Filter Chips (EyeField sage/forest design language)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            searchTabs.forEachIndexed { index, title ->
                                val isSelected = selectedSearchTab == index
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier.clickable { selectedSearchTab = index }
                                ) {
                                    Text(
                                        text = title,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Results list
                        if (filteredMessages.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth().height(150.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(16.dp),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "${stringResource(Res.string.no_results_found_for)}${searchTabs[selectedSearchTab]}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 290.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(filteredMessages) { message ->
                                    val index = filteredMessages.indexOf(message)
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
                                        border = androidx.compose.foundation.BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                replyReference = message
                                                showSearchPopup = false
                                                scope.launch { listState.animateScrollToItem(index) }
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            when {
                                                message.mediaUrl?.endsWith(".jpg") == true || message.mediaUrl?.endsWith(".png") == true -> {
                                                    AsyncImage(
                                                        model = message.mediaUrl,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }
                                                message.mediaUrl?.endsWith(".mp4") == true -> {
                                                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), modifier = Modifier.size(36.dp)) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(imageVector = AppIcons.VideoCam, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                                        }
                                                    }
                                                }
                                                message.mediaUrl?.endsWith(".pdf") == true || message.mediaUrl?.endsWith(".doc") == true || message.mediaUrl?.endsWith(".docx") == true -> {
                                                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), modifier = Modifier.size(36.dp)) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(imageVector = AppIcons.Document, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                                        }
                                                    }
                                                }
                                                message.mediaUrl?.endsWith(".mp3") == true || message.mediaUrl?.endsWith(".m4a") == true -> {
                                                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), modifier = Modifier.size(36.dp)) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(imageVector = AppIcons.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                                        }
                                                    }
                                                }
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                val previewText = when {
                                                    message.mediaUrl?.endsWith(".jpg") == true || message.mediaUrl?.endsWith(".png") == true -> stringResource(Res.string.image_attachment)
                                                    message.mediaUrl?.endsWith(".mp4") == true -> stringResource(Res.string.video_attachment)
                                                    message.mediaUrl?.endsWith(".pdf") == true || message.mediaUrl?.endsWith(".doc") == true || message.mediaUrl?.endsWith(".docx") == true -> stringResource(Res.string.document_attachment)
                                                    message.mediaUrl?.endsWith(".mp3") == true || message.mediaUrl?.endsWith(".m4a") == true -> "Voice Note"
                                                    else -> message.text
                                                }
                                                Text(
                                                    text = previewText,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = message.createdAt?.take(16)?.replace("T", " ") ?: "",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = { showSearchPopup = false },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Text(stringResource(Res.string.close), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (showDatePicker) {
            val datePickerState = androidx.compose.material3.rememberDatePickerState()
            androidx.compose.material3.DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            selectedDateFilter = com.nephclick.eyefield.utils.formatEpochToIsoDate(selectedMillis)
                        } else {
                            selectedDateFilter = null
                        }
                        showDatePicker = false
                    }) { Text(stringResource(Res.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false; selectedDateFilter = null }) { Text(stringResource(Res.string.clear)) }
                }
            ) {
                androidx.compose.material3.DatePicker(state = datePickerState)
            }
        }

        if (showAttachmentPopup) {
            ModalBottomSheet(
                onDismissRequest = { showAttachmentPopup = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle() }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = stringResource(Res.string.share_media),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        // Camera
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                cameraLauncher()
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.Camera,
                                        contentDescription = stringResource(Res.string.camera),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.camera), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        // Gallery Image
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                galleryLauncher()
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF10B981).copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    androidx.compose.foundation.Image(
                                        painter = org.jetbrains.compose.resources.painterResource(Res.drawable.image_new),
                                        contentDescription = stringResource(Res.string.image),
                                        modifier = Modifier.size(26.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFF10B981))
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.image), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        // Video
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                showVideoSourceDialog = true
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF8B5CF6).copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    androidx.compose.foundation.Image(
                                        painter = org.jetbrains.compose.resources.painterResource(Res.drawable.clapperboard),
                                        contentDescription = stringResource(Res.string.tab_video),
                                        modifier = Modifier.size(26.dp),
                                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFF8B5CF6))
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.tab_video), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        // Audio File
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                audioPickerLauncher()
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFEC4899).copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.MusicNote,
                                        contentDescription = stringResource(Res.string.audio_file),
                                        tint = Color(0xFFEC4899),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.audio_file), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        // Document
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                documentLauncher()
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.Document,
                                        contentDescription = stringResource(Res.string.document),
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.document), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        // Share Contact
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                showContactPickerDialog = true
                                scope.launch {
                                    if (shareContactsList.isEmpty() && currentUserId.isNotBlank()) {
                                        shareContactsList = try {
                                            com.nephclick.eyefield.Supabase.fetchFollowers(currentUserId)
                                        } catch (_: Exception) { emptyList() }
                                    }
                                }
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF0EA5E9).copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.ContactUser,
                                        contentDescription = stringResource(Res.string.share_contact_item),
                                        tint = Color(0xFF0EA5E9),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.share_contact_item), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                        // Share Location
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                showAttachmentPopup = false
                                locationPickerLauncher()
                            }
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFEF4444).copy(alpha = 0.14f),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.MapPin,
                                        contentDescription = stringResource(Res.string.share_location_item),
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(Res.string.share_location_item), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        // First-time Privacy Mode Onboarding Dialog with Custom EN/FR MP3 Voice Narration + Mute Toggle
        if (showPrivacyOnboarding) {
            val narrationScript = stringResource(Res.string.privacy_onboarding_body)
            val activeLang = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value
            val onboardingAudioPlayer = remember { com.nephclick.eyefield.utils.AudioPlayer() }
            val voiceAssetName = if (activeLang == "fr") "privacy_onboarding_fr.mp3" else "privacy_onboarding_en.mp3"

            DisposableEffect(Unit) {
                onDispose {
                    onboardingAudioPlayer.stop()
                    speechNarrator.stop()
                }
            }

            LaunchedEffect(showPrivacyOnboarding, isNarrationMuted, voiceAssetName) {
                if (showPrivacyOnboarding && !isNarrationMuted) {
                    speechNarrator.stop()
                    onboardingAudioPlayer.play(voiceAssetName, isRingtone = false)
                } else {
                    onboardingAudioPlayer.stop()
                    speechNarrator.stop()
                }
            }
            AlertDialog(
                onDismissRequest = {
                    onboardingAudioPlayer.stop()
                    speechNarrator.stop()
                    showPrivacyOnboarding = false
                    com.nephclick.eyefield.utils.PersistentCache.saveString("seen_privacy_onboarding", "true")
                },
                containerColor = MaterialTheme.colorScheme.surface,
                icon = {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF10B981).copy(alpha = 0.16f),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.ShieldLock,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = stringResource(Res.string.privacy_onboarding_title),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = narrationScript,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                isNarrationMuted = !isNarrationMuted
                                if (isNarrationMuted) {
                                    onboardingAudioPlayer.stop()
                                    speechNarrator.stop()
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isNarrationMuted) stringResource(Res.string.unmute_narration) else stringResource(Res.string.mute_narration),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onboardingAudioPlayer.stop()
                            speechNarrator.stop()
                            showPrivacyOnboarding = false
                            com.nephclick.eyefield.utils.PersistentCache.saveString("seen_privacy_onboarding", "true")
                        },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(stringResource(Res.string.got_it))
                    }
                }
            )
        }

        if (showMessageOptions != null) {
            val optMsg = showMessageOptions!!
            val canEdit = !isPrivacyMode && optMsg.senderId == currentUserId && optMsg.mediaUrl.isNullOrBlank()
            androidx.compose.ui.window.Dialog(onDismissRequest = { showMessageOptions = null }) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Compact message preview header
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = stringResource(Res.string.options),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = optMsg.text.ifBlank { "Media attachment" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Reply
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth().clickable {
                                replyReference = optMsg
                                showMessageOptions = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        androidx.compose.foundation.Image(
                                            org.jetbrains.compose.resources.painterResource(Res.drawable.reply),
                                            contentDescription = "Reply",
                                            modifier = Modifier.size(16.dp),
                                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(Res.string.reply),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        // Edit (only when allowed)
                        if (canEdit) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    editingMessage = optMsg
                                    editMessageText = optMsg.text
                                    showMessageOptions = null
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = AppIcons.Document,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(Res.string.edit_message),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        // Forward
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth().clickable { showMessageOptions = null }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = AppIcons.ArrowUpRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(Res.string.forward_message),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        // Delete
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth().clickable {
                                persistHiddenId(optMsg.id)
                                messages = messages.filter { it.id != optMsg.id }
                                try {
                                    com.nephclick.eyefield.utils.PersistentCache.saveString(
                                        "cached_chat_messages_$roomId",
                                        kotlinx.serialization.json.Json.encodeToString(messages)
                                    )
                                } catch (_: Exception) {}
                                scope.launch {
                                    try {
                                        com.nephclick.eyefield.Supabase.deleteChatMessage(optMsg.id)
                                    } catch (_: Exception) {}
                                }
                                showMessageOptions = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = AppIcons.Trash,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(Res.string.delete_message),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        OutlinedButton(
                            onClick = { showMessageOptions = null },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(stringResource(Res.string.cancel), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Edit Message Dialog (available when Privacy Mode is OFF)
        if (editingMessage != null) {
            val targetMsg = editingMessage!!
            AlertDialog(
                onDismissRequest = { editingMessage = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text(stringResource(Res.string.edit_message), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
                text = {
                    OutlinedTextField(
                        value = editMessageText,
                        onValueChange = { editMessageText = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        maxLines = 4
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val updatedText = editMessageText.trim()
                            if (updatedText.isNotEmpty()) {
                                val finalText = if (updatedText.endsWith(" (edited)")) updatedText else "$updatedText (edited)"
                                messages = messages.map { if (it.id == targetMsg.id) it.copy(text = finalText) else it }
                                try {
                                    com.nephclick.eyefield.utils.PersistentCache.saveString(
                                        "cached_chat_messages_$roomId",
                                        kotlinx.serialization.json.Json.encodeToString(messages)
                                    )
                                } catch (_: Exception) {}
                                scope.launch {
                                    Supabase.updateChatMessage(targetMsg.id, finalText)
                                }
                            }
                            editingMessage = null
                        },
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(stringResource(Res.string.save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingMessage = null }) {
                        Text(stringResource(Res.string.cancel))
                    }
                }
            )
        }

        if (showClearConfirmation) {
            AlertDialog(
                onDismissRequest = { showClearConfirmation = false; clearConfirmationText = "" },
                title = { Text(stringResource(Res.string.clear_messages)) },
                text = {
                    Column {
                        Text(stringResource(Res.string.type_clear_message_confirm))
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = clearConfirmationText,
                            onValueChange = { clearConfirmationText = it },
                            placeholder = { Text(stringResource(Res.string.clear_message_prompt)) }
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (clearConfirmationText == "Clear Message") {
                                // Execute clear messages logic here
                                messages = emptyList()
                                showClearConfirmation = false
                                clearConfirmationText = ""
                            }
                        },
                        enabled = clearConfirmationText == "Clear Message"
                    ) {
                        Text(stringResource(Res.string.confirm), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearConfirmation = false; clearConfirmationText = "" }) {
                        Text(stringResource(Res.string.cancel))
                    }
                }
            )
        }

        if (showImageSourceDialog) {
            AlertDialog(
                onDismissRequest = { showImageSourceDialog = false },
                title = { Text(stringResource(Res.string.select_image_source)) },
                text = {
                    Column {
                        TextButton(onClick = { showImageSourceDialog = false; cameraLauncher() }) { Text(stringResource(Res.string.camera)) }
                        TextButton(onClick = { showImageSourceDialog = false; galleryLauncher() }) { Text(stringResource(Res.string.gallery)) }
                    }
                },
                confirmButton = { TextButton(onClick = { showImageSourceDialog = false }) { Text(stringResource(Res.string.cancel)) } }
            )
        }

        if (showVideoSourceDialog) {
            AlertDialog(
                onDismissRequest = { showVideoSourceDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(24.dp),
                title = {
                    Text(
                        text = stringResource(Res.string.select_video_source),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showVideoSourceDialog = false; videoCameraLauncher() }
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = AppIcons.Camera,
                                            contentDescription = stringResource(Res.string.camera),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(Res.string.record_video),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF8B5CF6).copy(alpha = 0.10f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.25f)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showVideoSourceDialog = false; videoGalleryLauncher() }
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF8B5CF6).copy(alpha = 0.18f),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        androidx.compose.foundation.Image(
                                            painter = org.jetbrains.compose.resources.painterResource(Res.drawable.clapperboard),
                                            contentDescription = stringResource(Res.string.gallery),
                                            modifier = Modifier.size(24.dp),
                                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFF8B5CF6))
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(Res.string.choose_from_gallery),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showVideoSourceDialog = false }) {
                        Text(stringResource(Res.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            )
        }

        if (showContactPickerDialog) {
            ModalBottomSheet(
                onDismissRequest = { showContactPickerDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            ) {
                var contactQuery by remember { mutableStateOf("") }
                val filteredContacts = remember(shareContactsList, contactQuery) {
                    if (contactQuery.isBlank()) shareContactsList
                    else shareContactsList.filter {
                        it.displayName().contains(contactQuery, ignoreCase = true) ||
                                (it.username ?: "").contains(contactQuery, ignoreCase = true)
                    }
                }
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        text = stringResource(Res.string.select_contact_to_share),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = contactQuery,
                        onValueChange = { contactQuery = it },
                        placeholder = { Text("Search...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(filteredContacts, key = { it.id }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showContactPickerDialog = false
                                        scope.launch {
                                            val safeName = contact.displayName().replace("|", " ").replace("]", "")
                                            val safeAvatar = (contact.avatarUrl ?: "").replace("|", "").replace("]", "")
                                            val contactMsg = ChatMessage(
                                                id = generateUUID(),
                                                roomId = roomId,
                                                senderId = currentUserId,
                                                text = "[CONTACT:${contact.id}|$safeName|$safeAvatar]",
                                                createdAt = getIsoTimestamp()
                                            )
                                            pendingIds.add(contactMsg.id)
                                            val updated = messages + contactMsg
                                            messages = updated
                                            try {
                                                com.nephclick.eyefield.utils.PersistentCache.saveString(
                                                    "cached_chat_messages_$roomId",
                                                    kotlinx.serialization.json.Json.encodeToString(updated)
                                                )
                                            } catch (_: Exception) {}
                                            com.nephclick.eyefield.Supabase.sendMessage(contactMsg, isPrivate = isPrivacyMode)
                                            pendingIds.remove(contactMsg.id)
                                            handlePostSendDisappear(contactMsg)
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                com.nephclick.eyefield.ui.components.UserAvatar(
                                    avatarUrl = contact.avatarUrl,
                                    name = contact.displayName(),
                                    size = 42.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(contact.displayName(), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    if (!contact.username.isNullOrBlank()) {
                                        Text("@${contact.username}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }

        if (fullScreenVideoUrl != null) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { fullScreenVideoUrl = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                    com.nephclick.eyefield.utils.VideoPlayer(
                        url = fullScreenVideoUrl!!,
                        modifier = Modifier.fillMaxSize(),
                        autoPlay = true
                    )
                    IconButton(
                        onClick = { fullScreenVideoUrl = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(16.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    ) {
                        Icon(imageVector = AppIcons.Close, contentDescription = stringResource(Res.string.cancel), tint = Color.White)
                    }
                }
            }
        }

        if (fullScreenImageUrl != null) {
            com.nephclick.eyefield.ui.components.DynamicZoomableImageDialog(
                imageUrl = fullScreenImageUrl!!,
                contentDescription = stringResource(Res.string.full_screen_image),
                onDismiss = { fullScreenImageUrl = null }
            )
        }

        if (showReportDialog) {
            val reasons = listOf(
                stringResource(Res.string.reason_fraud),
                stringResource(Res.string.reason_offensive),
                stringResource(Res.string.reason_scammer),
                stringResource(Res.string.reason_illegal),
                stringResource(Res.string.custom)
            )
            AlertDialog(
                onDismissRequest = { showReportDialog = false },
                title = { Text(stringResource(Res.string.report_user_title)) },
                text = {
                    Column {
                        Text(stringResource(Res.string.why_report_user))
                        Spacer(modifier = Modifier.height(8.dp))
                        Box {
                            OutlinedTextField(
                                value = reportReason.ifBlank { stringResource(Res.string.reason_fraud) },
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = { Text("▼") }
                            )
                            // The text field swallows taps; this transparent layer opens the list
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null
                                    ) { showReasonDropdown = true }
                            )
                            DropdownMenu(expanded = showReasonDropdown, onDismissRequest = { showReasonDropdown = false }) {
                                reasons.forEach { r ->
                                    DropdownMenuItem(text = { Text(r) }, onClick = { reportReason = r; showReasonDropdown = false })
                                }
                            }
                        }
                        if (reportReason == stringResource(Res.string.custom)) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = customReportReason,
                                onValueChange = { customReportReason = it },
                                placeholder = { Text(stringResource(Res.string.enter_custom_reason)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val currentUserId = Supabase.currentUserId()
                        if (currentUserId != null) {
                            scope.launch {
                                Supabase.createUserReport(com.nephclick.eyefield.models.UserReport(
                                    reporterId = currentUserId,
                                    reportedUserId = otherUser.id,
                                    reason = reportReason.ifBlank { "Fraud, Impersonation, or Fake Account" },
                                    customReason = if (reportReason == "Custom") customReportReason else null
                                ))
                                showReportDialog = false
                                reportReason = ""
                                customReportReason = ""
                                showReportToast = true
                            }
                        }
                    }) {
                        Text(stringResource(Res.string.submit), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showReportDialog = false }) {
                        Text(stringResource(Res.string.cancel))
                    }
                }
            )
        }
        
        if (showReportToast) {
            LaunchedEffect(showReportToast) {
                kotlinx.coroutines.delay(3000)
                showReportToast = false
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    color = Color.Black.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.padding(bottom = 80.dp)
                ) {
                    Text(stringResource(Res.string.report_thanks), color = Color.White, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

/** A chat attachment that is neither on this phone nor on the server any more. */
@Composable
private fun MediaUnavailableNotice(isMine: Boolean, otherName: String, onAskResend: () -> Unit) {
    val contentColor = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface
    Column(modifier = Modifier.widthIn(min = 190.dp, max = 250.dp).padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = AppIcons.Document,
                contentDescription = null,
                tint = contentColor.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(Res.string.media_not_available),
                color = contentColor.copy(alpha = 0.85f),
                fontSize = 13.sp
            )
        }
        if (!isMine) {
            TextButton(onClick = onAskResend, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)) {
                Text(
                    text = stringResource(Res.string.media_ask_resend, otherName),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
