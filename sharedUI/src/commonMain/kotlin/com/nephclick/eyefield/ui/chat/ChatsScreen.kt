package com.nephclick.eyefield.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import com.nephclick.eyefield.ui.components.UserAvatar
import androidx.compose.foundation.Image
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import eyefield.sharedui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.ui.home.AiScreen
import com.nephclick.eyefield.ui.home.BookScreen
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.nephclick.eyefield.utils.PersistentCache
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class ChatsScreenModel : ScreenModel {
    private val _chatRooms = MutableStateFlow<List<com.nephclick.eyefield.models.ChatRoom>>(emptyList())
    val chatRooms: StateFlow<List<com.nephclick.eyefield.models.ChatRoom>> = _chatRooms.asStateFlow()

    /** Last message status per room (sent / delivered / read) for the ticks. */
    private val _lastStatuses = MutableStateFlow<Map<String, com.nephclick.eyefield.models.LastMessageStatus>>(emptyMap())
    val lastStatuses: StateFlow<Map<String, com.nephclick.eyefield.models.LastMessageStatus>> = _lastStatuses.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private var hasLoaded = false

    fun loadChats(currentUserId: String, forceRefresh: Boolean = false) {
        if (currentUserId.isBlank()) {
            _isLoading.value = false
            return
        }
        if (hasLoaded && !forceRefresh) {
            return
        }
        
        screenModelScope.launch {
            if (!hasLoaded) {
                _isLoading.value = true
                val cachedJson = PersistentCache.getString("cached_chat_rooms_$currentUserId")
                if (!cachedJson.isNullOrEmpty()) {
                    try {
                        val cachedList = Json.decodeFromString<List<com.nephclick.eyefield.models.ChatRoom>>(cachedJson)
                        _chatRooms.value = cachedList
                        _isLoading.value = false
                    } catch (e: Exception) {}
                }
            }

            try {
                val freshRooms = com.nephclick.eyefield.Supabase.fetchChatRooms(currentUserId)
                // Never replace the list with an empty one just because the phone is offline
                if (freshRooms.isNotEmpty() || com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value) {
                    _chatRooms.value = freshRooms
                    PersistentCache.saveString("cached_chat_rooms_$currentUserId", Json.encodeToString(freshRooms))
                }
                _lastStatuses.value = com.nephclick.eyefield.Supabase.fetchLastMessageStatuses(_chatRooms.value.map { it.id })
            } catch (e: Exception) {
                // Ignore network errors when offline
            } finally {
                hasLoaded = true
                _isLoading.value = false
            }
        }
    }
}

class ChatsScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        var searchQuery by remember { mutableStateOf("") }
        val navigator = LocalNavigator.current
        val scope = rememberCoroutineScope()
        
        val screenModel = rememberScreenModel { ChatsScreenModel() }
        val rawChatRooms by screenModel.chatRooms.collectAsState()
        val isLoading by screenModel.isLoading.collectAsState()
        val lastStatuses by screenModel.lastStatuses.collectAsState()
        
        var showNewChatPopup by remember { mutableStateOf(false) }
        var longPressedRoom by remember { mutableStateOf<Pair<com.nephclick.eyefield.models.ChatRoom, Profile>?>(null) }
        var pinnedRoomIds by remember {
            val raw = PersistentCache.getString("pinned_chat_rooms") ?: ""
            mutableStateOf(raw.split(",").filter { it.isNotBlank() }.toSet())
        }
        var deletedRoomIds by remember { mutableStateOf<Set<String>>(emptySet()) }
        val chatRooms = remember(rawChatRooms, pinnedRoomIds, deletedRoomIds) {
            rawChatRooms
                .filter { it.id !in deletedRoomIds }
                .sortedByDescending { it.id in pinnedRoomIds }
        }
        val platformContext = com.nephclick.eyefield.ui.home.LocalPlatformContext()
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

        val currentUserId = Supabase.currentUserId() ?: "" // remembered while offline too

        LaunchedEffect(currentUserId) {
            if (currentUserId.isNotBlank()) {
                while (true) {
                    try {
                        screenModel.loadChats(currentUserId, forceRefresh = true)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e // Must rethrow to allow coroutine cancellation
                    } catch (e: Exception) {
                        println("Chat poll error: ${e.message}")
                    }
                    kotlinx.coroutines.delay(4000)
                }
            }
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
                        text = stringResource(Res.string.app_name),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Black, 
                            fontSize = 24.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // ENDOCARD — matches Light/Dark UI design language
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable { navigator?.push(AiScreen()) }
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
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 1.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable { navigator?.push(BookScreen()) }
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
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp)
            ) {
                // Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(Res.string.search_messages), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = {
                        Image(painterResource(Res.drawable.find_followers), contentDescription = "Search", modifier = Modifier.size(20.dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant))
                    },
                    trailingIcon = {
                        Image(
                            painterResource(Res.drawable.add_user), 
                            contentDescription = stringResource(Res.string.add_contact), 
                            modifier = Modifier.size(24.dp).clickable { showNewChatPopup = true }, 
                            colorFilter = ColorFilter.tint(Color(0xFFFF9800))
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground
                    ),
                    singleLine = true
                )

                if (isLoading && chatRooms.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    if (chatRooms.isEmpty()) {
                        Spacer(modifier = Modifier.weight(1f))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.chat),
                                contentDescription = stringResource(Res.string.no_messages_yet),
                                modifier = Modifier.size(80.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(Res.string.no_messages_yet),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { showNewChatPopup = true },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier.height(50.dp)
                            ) {
                                Text(
                                    text = stringResource(Res.string.start_a_chat),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        val filteredRooms = if (searchQuery.isBlank()) chatRooms
                        else chatRooms.filter { room ->
                            val otherUserId = if (room.user1Id == currentUserId) room.user2Id else room.user1Id
                            val cachedProfile = PersistentCache.getString("profile_$otherUserId")
                            if (cachedProfile != null) {
                                try {
                                    val p = Json.decodeFromString<Profile>(cachedProfile)
                                    (p.fullName?.contains(searchQuery, ignoreCase = true) == true) ||
                                    (p.username?.contains(searchQuery, ignoreCase = true) == true)
                                } catch (e: Exception) { false }
                            } else false
                        }
                        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            items(filteredRooms, key = { it.id }) { room ->
                                val otherUserId = if (room.user1Id == currentUserId) room.user2Id else room.user1Id
                                var otherUser by remember { mutableStateOf<Profile?>(null) }
                                
                                LaunchedEffect(otherUserId) {
                                    val cachedProfile = PersistentCache.getString("profile_$otherUserId")
                                    if (cachedProfile != null) {
                                        try {
                                            otherUser = Json.decodeFromString<Profile>(cachedProfile)
                                        } catch (e: Exception) {}
                                    }
                                    try {
                                        val fetched = Supabase.fetchProfile(otherUserId)
                                        if (fetched != null) {
                                            otherUser = fetched
                                            PersistentCache.saveString("profile_$otherUserId", Json.encodeToString(fetched))
                                        }
                                    } catch (e: Exception) {}
                                }
                                if (otherUser != null) {
                                    val isUserOnline = try {
                                        val lastSeen = com.nephclick.eyefield.utils.parseIsoToEpochMillis(otherUser!!.lastSeen)
                                        val now = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                                        lastSeen > 0L && (now - lastSeen) <= 5 * 60 * 1000
                                    } catch (_: Exception) { false }
                                    val isRoomPrivate = PersistentCache.getString("privacy_mode_${room.id}") != "false"

                                    val isPinned = room.id in pinnedRoomIds
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .pointerInput(room.id, otherUser?.id) {
                                                detectTapGestures(
                                                    onTap = { navigator?.push(ChatDetailScreen(room.id, otherUser!!)) },
                                                    onLongPress = {
                                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                        longPressedRoom = room to otherUser!!
                                                    }
                                                )
                                            },
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(14.dp),
                                        shadowElevation = 1.dp,
                                        border = BorderStroke(
                                            if (isPinned) 1.dp else 0.5.dp,
                                            if (isPinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box {
                                                UserAvatar(
                                                    avatarUrl = otherUser!!.avatarUrl,
                                                    name = otherUser!!.displayName(),
                                                    size = 52.dp
                                                )
                                                if (isUserOnline) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(14.dp)
                                                            .align(Alignment.BottomEnd)
                                                            .clip(CircleShape)
                                                            .background(Color(0xFF22C55E))
                                                            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(14.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        text = otherUser!!.displayName(),
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onBackground,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                                                    )
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            text = com.nephclick.eyefield.utils.formatIsoToLocalDisplay(room.lastMessageTime, relative = false),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        // Ticks only for a last message *I* sent, with its real state (same
                                                        // rules as inside the conversation): 1 grey = sent, 2 grey = delivered,
                                                        // 2 blue = read. No ticks on messages I received.
                                                        val last = lastStatuses[room.id]
                                                        if (!isRoomPrivate && !room.lastMessage.isNullOrBlank() && last != null && last.senderId == currentUserId) {
                                                            val receipt = com.nephclick.eyefield.models.messageReceipt(last.isRead, last.deliveredAt)
                                                            Spacer(modifier = Modifier.width(4.dp))
                                                            Icon(
                                                                imageVector = if (receipt == com.nephclick.eyefield.models.MessageReceipt.SENT)
                                                                    com.nephclick.eyefield.ui.components.AppIcons.SingleCheck
                                                                else com.nephclick.eyefield.ui.components.AppIcons.DoubleCheck,
                                                                contentDescription = null,
                                                                tint = if (receipt == com.nephclick.eyefield.models.MessageReceipt.READ) Color(0xFF34B7F1)
                                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(2.dp))
                                                if (isRoomPrivate) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(
                                                            imageVector = com.nephclick.eyefield.ui.components.AppIcons.ShieldLock,
                                                            contentDescription = null,
                                                            tint = Color(0xFF10B981),
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(5.dp))
                                                        Text(
                                                            text = stringResource(Res.string.private_chat_preview),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                } else {
                                                    Text(
                                                        text = room.lastMessage ?: stringResource(Res.string.start_a_conversation),
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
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

        // Long-Press Contact Action Bottom Sheet
        if (longPressedRoom != null) {
            val (targetRoom, targetUser) = longPressedRoom!!
            val isPinned = targetRoom.id in pinnedRoomIds
            val isPrivate = PersistentCache.getString("privacy_mode_${targetRoom.id}") != "false"
            val isMuted = PersistentCache.getString("muted_room_${targetRoom.id}") == "true"

            ModalBottomSheet(
                onDismissRequest = { longPressedRoom = null },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle() }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                        UserAvatar(avatarUrl = targetUser.avatarUrl, name = targetUser.displayName(), size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(targetUser.displayName(), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                            Text("@${targetUser.username ?: ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)

                    // 1. Pin / Unpin Conversation
                    TextButton(
                        onClick = {
                            val updated = if (isPinned) pinnedRoomIds - targetRoom.id else pinnedRoomIds + targetRoom.id
                            pinnedRoomIds = updated
                            PersistentCache.saveString("pinned_chat_rooms", updated.joinToString(","))
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isPinned) stringResource(Res.string.unpin_chat) else stringResource(Res.string.pin_chat),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 2. Toggle Privacy Mode
                    TextButton(
                        onClick = {
                            val next = !isPrivate
                            val flag = if (next) "true" else "false"
                            PersistentCache.saveString("privacy_mode_${targetRoom.id}", flag)
                            PersistentCache.saveString("privacy_mode_user_${targetUser.id}", flag)
                            if (next) {
                                PersistentCache.saveString("privacy_activated_at_${targetRoom.id}", com.nephclick.eyefield.utils.getCurrentTimeMillis().toString())
                            }
                            scope.launch { Supabase.setRoomPrivacyMode(targetRoom.id, currentUserId, next) }
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isPrivate) stringResource(Res.string.disable_privacy_mode) else stringResource(Res.string.enable_privacy_mode),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 3. Mute / Unmute Notifications
                    TextButton(
                        onClick = {
                            PersistentCache.saveString("muted_room_${targetRoom.id}", if (isMuted) "false" else "true")
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isMuted) stringResource(Res.string.unmute_notifications) else stringResource(Res.string.mute_notifications),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 4. View Profile
                    TextButton(
                        onClick = {
                            longPressedRoom = null
                            navigator?.push(com.nephclick.eyefield.ui.profile.ProfileScreen(targetUser.id))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(Res.string.view_profile),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 5. Share Contact
                    TextButton(
                        onClick = {
                            com.nephclick.eyefield.utils.shareText(
                                platformContext,
                                "Connect with ${targetUser.displayName()} (@${targetUser.username ?: ""}) on EyeField!"
                            )
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(Res.string.share_contact),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 6. Unfollow Contact
                    TextButton(
                        onClick = {
                            scope.launch {
                                try {
                                    if (currentUserId.isNotBlank()) {
                                        Supabase.toggleFollow(currentUserId, targetUser.id)
                                    }
                                } catch (_: Exception) {}
                            }
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(Res.string.unfollow_contact),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 7. Report Contact
                    TextButton(
                        onClick = {
                            scope.launch {
                                try {
                                    if (currentUserId.isNotBlank()) {
                                        Supabase.createUserReport(
                                            com.nephclick.eyefield.models.UserReport(
                                                reporterId = currentUserId,
                                                reportedUserId = targetUser.id,
                                                reason = "Reported from Chats list"
                                            )
                                        )
                                    }
                                } catch (_: Exception) {}
                            }
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(Res.string.report_user),
                            color = Color(0xFFF59E0B),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    // 8. Delete Conversation
                    TextButton(
                        onClick = {
                            val delRoomId = targetRoom.id
                            deletedRoomIds = deletedRoomIds + delRoomId
                            PersistentCache.saveString("cached_chat_messages_$delRoomId", "[]")
                            scope.launch {
                                try { Supabase.deleteChatRoom(delRoomId) } catch (_: Exception) {}
                            }
                            longPressedRoom = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(Res.string.delete_conversation),
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }

        // New Chat Popup
        if (showNewChatPopup) {
            Dialog(onDismissRequest = { showNewChatPopup = false }) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.8f)
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Text(
                            stringResource(Res.string.new_message),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        var popupSearchQuery by remember { mutableStateOf("") }
                        var usersList by remember { mutableStateOf<List<Profile>>(emptyList()) }

                        LaunchedEffect(popupSearchQuery) {
                            if (popupSearchQuery.isBlank()) {
                                if (currentUserId.isNotBlank()) {
                                    // Load following list as default contacts (most relevant), fallback to all profiles
                                    val following = Supabase.fetchFollowing(currentUserId)
                                    usersList = if (following.isNotEmpty()) following
                                    else Supabase.fetchAllProfiles(currentUserId).take(50)
                                }
                            } else {
                                usersList = Supabase.searchUsers(popupSearchQuery).filter { it.id != currentUserId }
                            }
                        }

                        OutlinedTextField(
                            value = popupSearchQuery,
                            onValueChange = { popupSearchQuery = it },
                            placeholder = { Text(stringResource(Res.string.search_users_app), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        if (usersList.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    if (popupSearchQuery.isBlank()) stringResource(Res.string.search_for_users_to_start_conversation) else stringResource(Res.string.no_users_found),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(usersList) { user ->
                                    val openConversation: () -> Unit = {
                                        scope.launch {
                                            val room = Supabase.createOrGetChatRoom(currentUserId, user.id)
                                            if (room != null) {
                                                screenModel.loadChats(currentUserId, forceRefresh = true)
                                                showNewChatPopup = false
                                                navigator?.push(ChatDetailScreen(room.id, user))
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable {
                                                    showNewChatPopup = false
                                                    navigator?.push(com.nephclick.eyefield.ui.profile.ProfileScreen(user.id))
                                                }
                                        ) {
                                            UserAvatar(
                                                avatarUrl = user.avatarUrl,
                                                name = user.displayName(),
                                                size = 48.dp
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { openConversation() }
                                                .padding(vertical = 4.dp)
                                        ) {
                                            Text(user.displayName(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("@${user.username ?: user.displayName()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(onClick = { openConversation() }) {
                                            Image(
                                                painterResource(Res.drawable.chat),
                                                contentDescription = stringResource(Res.string.message),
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
}
