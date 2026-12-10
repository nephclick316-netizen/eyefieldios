package com.nephclick.eyefield.ui.calls

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.CallLog
import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.ui.components.UserAvatar
import com.nephclick.eyefield.utils.PersistentCache
import eyefield.sharedui.generated.resources.*
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

class CallsScreenModel : ScreenModel {
    private val json = Json { ignoreUnknownKeys = true }

    private val _callLogs = MutableStateFlow<List<CallLog>>(emptyList())
    val callLogs: StateFlow<List<CallLog>> = _callLogs.asStateFlow()

    private val _contacts = MutableStateFlow<List<Profile>>(emptyList())
    val contacts: StateFlow<List<Profile>> = _contacts.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private var hasLoadedOnce = false

    fun primeFromCache(currentUserId: String) {
        if (currentUserId.isBlank()) {
            _isLoading.value = false
            return
        }
        val cachedLogs = Supabase.getCachedCallLogs(currentUserId)
        val hasVisited = PersistentCache.getString("calls_visited_$currentUserId") == "true"
        if (cachedLogs.isNotEmpty()) {
            _callLogs.value = cachedLogs
            _isLoading.value = false
            hasLoadedOnce = true
        } else if (hasVisited) {
            _isLoading.value = false
            hasLoadedOnce = true
        }

        val cachedContactsJson = PersistentCache.getString("cached_call_contacts_$currentUserId")
        if (!cachedContactsJson.isNullOrEmpty() && _contacts.value.isEmpty()) {
            try {
                val decoded = json.decodeFromString<List<Profile>>(cachedContactsJson)
                _contacts.value = decoded
                decoded.forEach { Supabase.cacheProfile(it) }
            } catch (_: Exception) {}
        }
    }

    fun loadCalls(currentUserId: String, forceRefresh: Boolean = false) {
        if (currentUserId.isBlank()) {
            _isLoading.value = false
            return
        }
        primeFromCache(currentUserId)
        if (hasLoadedOnce && !forceRefresh) {
            return
        }

        screenModelScope.launch {
            try {
                val freshLogs = Supabase.fetchCallLogs(currentUserId)
                // Merge fresh logs on top of cached logs so new calls appear at the top seamlessly
                val merged = (freshLogs + _callLogs.value)
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt ?: "" }
                _callLogs.value = merged
                Supabase.saveCachedCallLogs(currentUserId, merged)
                PersistentCache.saveString("calls_visited_$currentUserId", "true")
            } catch (_: Exception) {
                // Keep cached logs when offline
            } finally {
                hasLoadedOnce = true
                _isLoading.value = false
            }

            try {
                val freshContacts = Supabase.fetchFollowers(currentUserId)
                if (freshContacts.isNotEmpty()) {
                    _contacts.value = freshContacts
                    freshContacts.forEach { Supabase.cacheProfile(it) }
                    PersistentCache.saveString(
                        "cached_call_contacts_$currentUserId",
                        json.encodeToString(freshContacts)
                    )
                }
            } catch (_: Exception) {}
        }
    }
}

class CallsScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val currentUserId = Supabase.currentUserId() ?: "" // remembered while offline too

        val screenModel = rememberScreenModel {
            CallsScreenModel().apply { primeFromCache(currentUserId) }
        }
        // Ensure cache is primed synchronously if currentUserId became available
        remember(currentUserId) {
            screenModel.primeFromCache(currentUserId)
            true
        }

        val callLogs by screenModel.callLogs.collectAsState()
        val contacts by screenModel.contacts.collectAsState()
        val isLoading by screenModel.isLoading.collectAsState()

        var searchQuery by remember { mutableStateOf("") }
        var selectedTabIndex by remember { mutableStateOf(0) }
        var showContactsSheet by remember { mutableStateOf(false) }
        var contactSearchQuery by remember { mutableStateOf("") }

        LaunchedEffect(currentUserId) {
            if (currentUserId.isNotBlank()) {
                while (true) {
                    try {
                        screenModel.loadCalls(currentUserId, forceRefresh = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {}
                    delay(4000)
                }
            }
        }

        var isCallPrivacyEnabled by remember {
            mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString("call_privacy_global") != "false")
        }
        var clearedAtMs by remember(currentUserId) {
            mutableStateOf(
                com.nephclick.eyefield.utils.PersistentCache.getString("call_logs_cleared_at_$currentUserId")?.toLongOrNull() ?: 0L
            )
        }
        var showClearLogsConfirm by remember { mutableStateOf(false) }
        var currentClockMs by remember { mutableStateOf(com.nephclick.eyefield.utils.getCurrentTimeMillis()) }
        val deletedPrivacyCallIds = remember(currentUserId) {
            val saved = com.nephclick.eyefield.utils.PersistentCache.getString("deleted_privacy_calls_$currentUserId")
            val initial = saved?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
            mutableStateListOf<String>().apply { addAll(initial) }
        }
        fun persistDeletedPrivacyCall(id: String) {
            if (id !in deletedPrivacyCallIds) {
                deletedPrivacyCallIds.add(id)
                com.nephclick.eyefield.utils.PersistentCache.saveString(
                    "deleted_privacy_calls_$currentUserId",
                    deletedPrivacyCallIds.takeLast(300).joinToString(",")
                )
            }
        }
        LaunchedEffect(isCallPrivacyEnabled) {
            while (true) {
                delay(1000)
                val now = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                currentClockMs = now
                if (isCallPrivacyEnabled && currentUserId.isNotEmpty()) {
                    val toDelete = callLogs.filter { log ->
                        if (log.id in deletedPrivacyCallIds) return@filter false
                        if (log.callStatus in listOf("initiated", "ringing") || log.callStatus == "accepted") return@filter false
                        val otherId = if (log.callerId == currentUserId) log.receiverId else log.callerId
                        val isPrivateCall = com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_user_$otherId") != "false"
                        if (!isPrivateCall) return@filter false
                        val endMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt)
                            .takeIf { it > 0L }
                            ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
                        endMs > 0L && (now - endMs) >= 5_000L
                    }
                    if (toDelete.isNotEmpty()) {
                        toDelete.forEach { log ->
                            persistDeletedPrivacyCall(log.id)
                            launch {
                                try {
                                    Supabase.deleteCallLog(log.id)
                                } catch (_: Exception) {}
                            }
                        }
                    }
                }
            }
        }

        val filteredLogs = callLogs.filter { log ->
            if (log.id in deletedPrivacyCallIds) return@filter false
            val createdMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
            if (clearedAtMs > 0L && (createdMs == 0L || createdMs <= clearedAtMs)) return@filter false
            if (selectedTabIndex == 1 && log.callStatus != "missed") return@filter false
            // Privacy Mode: completed call logs count down 5s after call ends and self-delete
            val otherId = if (log.callerId == currentUserId) log.receiverId else log.callerId
            val isPrivateCall = isCallPrivacyEnabled && (com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_user_$otherId") != "false")
            if (isPrivateCall && log.callStatus !in listOf("initiated", "ringing") && log.callStatus != "accepted") {
                val endMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt)
                    .takeIf { it > 0L }
                    ?: createdMs
                if (endMs > 0L && (currentClockMs - endMs) >= 5_000L) {
                    return@filter false
                }
            }
            true
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(Res.string.calls),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = 24.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // PRIVACY MODE Toggle — matches Light/Dark UI design language
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isCallPrivacyEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (isCallPrivacyEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable {
                                        isCallPrivacyEnabled = !isCallPrivacyEnabled
                                        com.nephclick.eyefield.utils.PersistentCache.saveString(
                                            "call_privacy_global",
                                            if (isCallPrivacyEnabled) "true" else "false"
                                        )
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.ShieldLock,
                                        contentDescription = stringResource(if (isCallPrivacyEnabled) Res.string.call_privacy_on else Res.string.call_privacy_off),
                                        tint = if (isCallPrivacyEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isCallPrivacyEnabled) "PRIVACY" else "NORMAL",
                                color = if (isCallPrivacyEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // ENDOCARD AI Assistant — matches Light/Dark UI design language
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable { navigator?.push(com.nephclick.eyefield.ui.home.AiScreen()) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Image(
                                        painterResource(Res.drawable.ai_robot),
                                        contentDescription = "Endocard",
                                        modifier = Modifier.size(22.dp),
                                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "ENDOCARD",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // BOOK — matches Light/Dark UI design language
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable { navigator?.push(com.nephclick.eyefield.ui.home.BookScreen()) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.BookOpen,
                                        contentDescription = "Book",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "BOOK",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = { showContactsSheet = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    shape = CircleShape
                ) {
                    Image(
                        painter = painterResource(Res.drawable.add_user_call),
                        contentDescription = stringResource(Res.string.new_call),
                        modifier = Modifier.size(24.dp),
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimary)
                    )
                }
            }
        ) { paddingValues ->
            Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                // Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(Res.string.search_calls), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground
                    )
                )

                // Tabs
                TabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.primary
                ) {
                    Tab(
                        selected = selectedTabIndex == 0,
                        onClick = { selectedTabIndex = 0 },
                        text = { Text(stringResource(Res.string.recent_calls)) }
                    )
                    Tab(
                        selected = selectedTabIndex == 1,
                        onClick = { selectedTabIndex = 1 },
                        text = { Text(stringResource(Res.string.missed_calls)) }
                    )
                }

                if (filteredLogs.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
                            modifier = Modifier.clickable { showClearLogsConfirm = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = com.nephclick.eyefield.ui.components.AppIcons.Trash,
                                    contentDescription = stringResource(Res.string.clear_call_logs),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(Res.string.clear_call_logs),
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                if (showClearLogsConfirm) {
                    AlertDialog(
                        onDismissRequest = { showClearLogsConfirm = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(22.dp),
                        icon = {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.Trash,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        },
                        title = {
                            Text(
                                text = stringResource(Res.string.clear_call_logs_title),
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                text = stringResource(Res.string.clear_call_logs_confirm),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                                    clearedAtMs = nowMs
                                    com.nephclick.eyefield.utils.PersistentCache.saveString(
                                        "call_logs_cleared_at_$currentUserId",
                                        nowMs.toString()
                                    )
                                    com.nephclick.eyefield.utils.PersistentCache.saveString(
                                        "cached_call_logs_$currentUserId",
                                        "[]"
                                    )
                                    showClearLogsConfirm = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(stringResource(Res.string.clear_all), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showClearLogsConfirm = false }) {
                                Text(stringResource(Res.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    )
                }

                if (isLoading && callLogs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (filteredLogs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painterResource(Res.drawable.telephone),
                                contentDescription = stringResource(Res.string.no_calls),
                                modifier = Modifier.size(64.dp),
                                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                if (selectedTabIndex == 1) stringResource(Res.string.no_missed_calls) else stringResource(Res.string.no_recent_calls),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 80.dp)
                    ) {
                        items(
                            items = filteredLogs,
                            key = { it.id.ifEmpty { "${it.callerId}_${it.receiverId}_${it.createdAt}" } }
                        ) { log ->
                            val isOutgoing = log.callerId == currentUserId
                            val otherUserId = if (isOutgoing) log.receiverId else log.callerId
                            // Initialize synchronously from profile cache so cached rows appear at 0ms
                            var otherUser by remember(otherUserId) {
                                mutableStateOf(Supabase.getCachedProfile(otherUserId))
                            }

                            LaunchedEffect(otherUserId) {
                                try {
                                    val freshProfile = Supabase.fetchProfile(otherUserId)
                                    if (freshProfile != null) {
                                        otherUser = freshProfile
                                    }
                                } catch (_: Exception) {}
                            }

                            val displayProfile = otherUser
                            if (displayProfile != null) {
                                val displayNameStr = displayProfile.displayName()
                                if (searchQuery.isBlank() ||
                                    displayNameStr.contains(searchQuery, ignoreCase = true) ||
                                    (displayProfile.fullName?.contains(searchQuery, ignoreCase = true) == true) ||
                                    (displayProfile.username?.contains(searchQuery, ignoreCase = true) == true)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                navigator?.push(CallScreen(displayProfile, log.callType == "video", isIncoming = false))
                                            }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        UserAvatar(
                                            avatarUrl = displayProfile.avatarUrl,
                                            name = displayNameStr,
                                            size = 48.dp
                                        )

                                        Spacer(modifier = Modifier.width(16.dp))

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = displayNameStr,
                                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                                color = if (log.callStatus == "missed" && !isOutgoing) Color.Red else MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Image(
                                                    painter = painterResource(if (log.callType == "video") Res.drawable.zoom_video else Res.drawable.phone_call_icon),
                                                    contentDescription = if (log.callType == "video") stringResource(Res.string.video_call) else stringResource(Res.string.voice_call),
                                                    modifier = Modifier.size(14.dp),
                                                    colorFilter = ColorFilter.tint(if (log.callStatus == "missed" && !isOutgoing) Color.Red else MaterialTheme.colorScheme.onSurfaceVariant)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                androidx.compose.material3.Icon(imageVector = if (isOutgoing) com.nephclick.eyefield.ui.components.AppIcons.ArrowUpRight else com.nephclick.eyefield.ui.components.AppIcons.ArrowDownLeft, contentDescription = null, tint = if (log.callStatus == "missed" && !isOutgoing) Color.Red else Color.Gray, modifier = Modifier.size(13.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                val otherIdForCountdown = if (log.callerId == currentUserId) log.receiverId else log.callerId
                                                val isPrivateLogRow = isCallPrivacyEnabled && (com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_user_$otherIdForCountdown") != "false")
                                                val logEndMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.endedAt)
                                                    .takeIf { it > 0L }
                                                    ?: com.nephclick.eyefield.utils.parseIsoToEpochMillis(log.createdAt)
                                                val logRemainingSecs = if (
                                                    isPrivateLogRow &&
                                                    log.callStatus !in listOf("initiated", "ringing") &&
                                                    log.callStatus != "accepted" &&
                                                    logEndMs > 0L
                                                ) {
                                                    val elapsed = (currentClockMs - logEndMs).coerceAtLeast(0L)
                                                    ((5_000L - elapsed + 999L) / 1000L).coerceIn(0L, 5L)
                                                } else null
                                                if (logRemainingSecs != null) {
                                                    androidx.compose.material3.Icon(
                                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.Timer,
                                                        contentDescription = null,
                                                        tint = Color(0xFFEF4444),
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text(
                                                        text = "${logRemainingSecs}s · ",
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                                        color = Color(0xFFEF4444)
                                                    )
                                                }
                                                Text(
                                                    text = log.createdAt?.take(16)?.replace("T", " ") ?: stringResource(Res.string.unknown_time),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = {
                                                    CallOverlayManager.launch(ActiveCallRequest(displayProfile, isVideoCall = false, isIncoming = false))
                                                },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Image(
                                                    painterResource(Res.drawable.phone_call_icon),
                                                    contentDescription = stringResource(Res.string.voice_call),
                                                    modifier = Modifier.size(20.dp),
                                                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    CallOverlayManager.launch(ActiveCallRequest(displayProfile, isVideoCall = true, isIncoming = false))
                                                },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Image(
                                                    painterResource(Res.drawable.zoom_video),
                                                    contentDescription = stringResource(Res.string.video_call),
                                                    modifier = Modifier.size(20.dp),
                                                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        thickness = 0.5.dp,
                                        modifier = Modifier.padding(start = 76.dp, end = 16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Contacts Bottom Sheet
        if (showContactsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showContactsSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
                    Text(
                        text = stringResource(Res.string.select_contact),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(16.dp),
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = contactSearchQuery,
                        onValueChange = { contactSearchQuery = it },
                        placeholder = { Text(stringResource(Res.string.search_followers), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        leadingIcon = {
                            Icon(
                                imageVector = com.nephclick.eyefield.ui.components.AppIcons.Search,
                                contentDescription = stringResource(Res.string.search_followers),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    if (contacts.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.no_followers_found_calls),
                            modifier = Modifier.padding(16.dp),
                            color = Color.Gray
                        )
                    } else {
                        val filteredContacts = contacts.filter {
                            contactSearchQuery.isBlank() ||
                                it.displayName().contains(contactSearchQuery, ignoreCase = true) ||
                                (it.fullName?.contains(contactSearchQuery, ignoreCase = true) == true) ||
                                (it.username?.contains(contactSearchQuery, ignoreCase = true) == true)
                        }

                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(filteredContacts, key = { it.id }) { contact ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    UserAvatar(
                                        avatarUrl = contact.avatarUrl,
                                        name = contact.displayName(),
                                        size = 40.dp
                                    )

                                    Spacer(modifier = Modifier.width(16.dp))
                                    Text(
                                        text = contact.displayName(),
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f)
                                    )

                                    IconButton(onClick = {
                                        showContactsSheet = false
                                        CallOverlayManager.launch(ActiveCallRequest(contact, isVideoCall = false, isIncoming = false))
                                    }) {
                                        Image(
                                            painterResource(Res.drawable.phone_call_icon),
                                            contentDescription = stringResource(Res.string.voice_call),
                                            modifier = Modifier.size(24.dp),
                                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                    IconButton(onClick = {
                                        showContactsSheet = false
                                        CallOverlayManager.launch(ActiveCallRequest(contact, isVideoCall = true, isIncoming = false))
                                    }) {
                                        Image(
                                            painterResource(Res.drawable.zoom_video),
                                            contentDescription = stringResource(Res.string.video_call),
                                            modifier = Modifier.size(24.dp),
                                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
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
