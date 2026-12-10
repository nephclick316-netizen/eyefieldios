package com.nephclick.eyefield.ui.home

import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import androidx.compose.ui.window.Dialog
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.MediaItem
import com.nephclick.eyefield.models.Post
import com.nephclick.eyefield.models.Pulse
import com.nephclick.eyefield.models.PostComment
import com.nephclick.eyefield.models.PostReport
import com.nephclick.eyefield.utils.R2Uploader
import com.nephclick.eyefield.utils.compressImage
import com.nephclick.eyefield.utils.rememberCameraLauncher
import com.nephclick.eyefield.utils.rememberGalleryLauncher
import com.nephclick.eyefield.utils.rememberMediaGalleryLauncher
import com.nephclick.eyefield.utils.shareText
import io.github.jan.supabase.auth.auth
import androidx.compose.foundation.Image
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import org.jetbrains.compose.resources.painterResource
import com.nephclick.eyefield.ui.auth.LoginScreen
import com.nephclick.eyefield.ui.profile.ProfileScreen
import androidx.compose.foundation.BorderStroke
import com.nephclick.eyefield.ui.components.UserAvatar
import com.nephclick.eyefield.ui.components.IosSlidingPicker
import com.nephclick.eyefield.utils.GlobalState
import eyefield.sharedui.generated.resources.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.focus.onFocusChanged

class EchoesScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val isDark = GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()
        // Inherit the active EyeFieldTheme (Light/Dark + user-selected Accent Color Palette)
        val themeColors = MaterialTheme.colorScheme

        var currentUserProfile by remember { mutableStateOf<Profile?>(null) }
        val navigator = LocalNavigator.current
        var showNotifications by remember { mutableStateOf(false) }
        var showAddPulseDialog by remember { mutableStateOf(false) }
        var showPulseViewer by remember { mutableStateOf(false) }
        var showFilterDropdown by remember { mutableStateOf(false) }
        var showAddPostDialog by remember { mutableStateOf(false) }

        // Functional state
        var posts by remember { mutableStateOf<List<Post>>(Supabase.cachedPosts ?: emptyList()) }
        var pulses by remember { mutableStateOf<List<Pulse>>(Supabase.cachedPulses ?: emptyList()) }
        var notifications by remember { mutableStateOf<List<com.nephclick.eyefield.models.Notification>>(emptyList()) }
        /** Notifications from the server plus recent chat messages, newest first. */
        suspend fun loadNotifications(uid: String): List<com.nephclick.eyefield.models.Notification> {
            val dbNotifs = Supabase.fetchNotifications(uid)
            val msgNotifs = Supabase.fetchChatRooms(uid).filter { !it.lastMessage.isNullOrBlank() }.take(8).map { room ->
                com.nephclick.eyefield.models.Notification(
                    id = "msg_${room.id}",
                    userId = uid,
                    title = "New Message",
                    message = if (com.nephclick.eyefield.utils.PersistentCache.getString("privacy_mode_${room.id}") != "false") "New private message" else (room.lastMessage ?: ""),
                    createdAt = room.lastMessageTime
                )
            }
            return (dbNotifs + msgNotifs).distinctBy { it.id }.sortedByDescending { it.createdAt ?: "" }
        }
        var showReportToast by remember { mutableStateOf(false) }
        var searchQuery by remember { mutableStateOf("") }
        var selectedFilter by remember { mutableStateOf("All") }
        var isLoading by remember { mutableStateOf(true) }
        val scope = rememberCoroutineScope()
        val authSessionStatus by Supabase.client.auth.sessionStatus.collectAsState()
        val liveSessionUser = remember(authSessionStatus) { Supabase.client.auth.currentSessionOrNull()?.user }
        var currentUserId by remember {
            mutableStateOf(
                liveSessionUser?.id
                    ?: com.nephclick.eyefield.utils.GlobalState.currentUser.value?.id
                    ?: com.nephclick.eyefield.utils.PersistentCache.getString("last_logged_in_user_id")
                    ?: ""
            )
        }
        LaunchedEffect(liveSessionUser?.id) {
            val uid = liveSessionUser?.id ?: com.nephclick.eyefield.utils.GlobalState.currentUser.value?.id
            if (!uid.isNullOrBlank()) {
                currentUserId = uid
                com.nephclick.eyefield.utils.PersistentCache.saveString("last_logged_in_user_id", uid)
            }
        }
        val currentEmail = remember(authSessionStatus) {
            (liveSessionUser?.email ?: com.nephclick.eyefield.utils.GlobalState.currentUser.value?.email ?: "").lowercase()
        }
        val isAdminUser = com.nephclick.eyefield.utils.AdminAccess.isAdminEmail(currentEmail)

        // Pulse viewer state
        var selectedPulseIndex by remember { mutableStateOf(0) }
        var selectedPulses by remember { mutableStateOf<List<Pulse>>(emptyList()) }
        var gridColumns by remember { mutableStateOf(2) }
        // Pulse pending deletion — shown in a confirmation dialog so a stray tap can't delete it
        var pulseToDelete by remember { mutableStateOf<Pulse?>(null) }
        var isDeletingPulse by remember { mutableStateOf(false) }
        var pulseDeleteError by remember { mutableStateOf<String?>(null) }

        // Add Post form state
        val postMediaUrls = remember { mutableStateListOf<String>() }
        var postCaption by remember { mutableStateOf("") }
        var postLocation by remember { mutableStateOf("") }
        var postLinkUrl by remember { mutableStateOf("") }
        var postHashtags by remember { mutableStateOf("") }

        // Add Pulse form state
        var pulseMediaUrl by remember { mutableStateOf<String?>(null) }
        var pulseLinkUrl by remember { mutableStateOf("") }
        var showPostImageSourceDialog by remember { mutableStateOf(false) }
        var showPulseImageSourceDialog by remember { mutableStateOf(false) }
        var isUploadingPost by remember { mutableStateOf(false) }
        var isUploadingPulse by remember { mutableStateOf(false) }
        // per-slot upload progress for post media (supports up to 3 concurrent slots)
        val postUploadProgresses = remember { mutableStateListOf<Float>() }
        var pulseUploadProgress by remember { mutableStateOf(0f) }

        var showTrimmerDialog by remember { mutableStateOf(false) }
        var videoToTrim by remember { mutableStateOf<ByteArray?>(null) }
        var videoToTrimIsPulse by remember { mutableStateOf(false) }
        var pulseErrorMsg by remember { mutableStateOf<String?>(null) }

        val handlePostMediaPicked: (ByteArray?, String?) -> Unit = { bytes, ext ->
            if (bytes != null) {
                if (ext == "mp4") {
                    videoToTrim = bytes
                    showTrimmerDialog = true
                } else {
                    // Offload compression and upload to IO so the UI thread is not blocked
                    scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                        // register a new progress slot
                        val slotIndex = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            postUploadProgresses.add(0f); postUploadProgresses.lastIndex
                        } }
                        try {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingPost = true }
                            val compressed = compressImage(bytes)
                            val url = R2Uploader.uploadMedia(compressed, "post", "image/jpeg", "jpg") { sent, total ->
                                val pct = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                                kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { postUploadProgresses[slotIndex] = pct } }
                            }
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                if (postMediaUrls.size < 3) postMediaUrls.add(url)
                                postUploadProgresses[slotIndex] = 1f
                            }
                        } catch (e: Exception) {
                            println("Post upload failed: ${e.message}")
                            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { postUploadProgresses[slotIndex] = 0f } }
                        } finally {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingPost = postUploadProgresses.any { it in 0f..0.999f } }
                        }
                    }
                }
            }
        }

        val handlePulseImagePicked: (ByteArray?) -> Unit = { bytes ->
            if (bytes != null) {
                // Offload compression and upload to IO
                scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingPulse = true; pulseUploadProgress = 0f }
                        val compressed = compressImage(bytes)
                        val url = R2Uploader.uploadMedia(compressed, "pulse", "image/jpeg", "jpg") { sent, total ->
                            val pct = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { pulseUploadProgress = pct } }
                        }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { pulseMediaUrl = url; pulseUploadProgress = 1f }
                    } catch (e: Exception) {
                        println("Pulse upload failed: ${e.message}")
                    } finally {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingPulse = false }
                    }
                }
            }
        }

        var pendingEditPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
        var pendingEditIsPulse by remember { mutableStateOf(false) }

        val postCameraLauncher = rememberCameraLauncher(onImagePicked = { bytes ->
            if (bytes != null) {
                pendingEditIsPulse = false
                pendingEditPhotoBytes = bytes
            }
        })
        val postVideoCameraLauncher = com.nephclick.eyefield.utils.rememberVideoCameraLauncher(onVideoPicked = handlePostMediaPicked)
        val postImageGalleryLauncher = rememberGalleryLauncher(onImagePicked = { bytes ->
            if (bytes != null) {
                pendingEditIsPulse = false
                pendingEditPhotoBytes = bytes
            }
        })
        val postVideoGalleryLauncher = com.nephclick.eyefield.utils.rememberVideoGalleryLauncher(onVideoPicked = handlePostMediaPicked)
        val pulseCameraLauncher = rememberCameraLauncher(onImagePicked = { bytes ->
            if (bytes != null) {
                pendingEditIsPulse = true
                pendingEditPhotoBytes = bytes
            }
        })
        val pulseGalleryLauncher = rememberGalleryLauncher(onImagePicked = { bytes ->
            if (bytes != null) {
                pendingEditIsPulse = true
                pendingEditPhotoBytes = bytes
            }
        })
        val pulseVideoGalleryLauncher = com.nephclick.eyefield.utils.rememberVideoGalleryLauncher(onVideoPicked = { bytes, _ ->
            if (bytes != null) {
                videoToTrimIsPulse = true
                videoToTrim = bytes
                showTrimmerDialog = true
            }
        })

        if (pendingEditPhotoBytes != null) {
            com.nephclick.eyefield.ui.components.ProPhotoEditorDialog(
                imageBytes = pendingEditPhotoBytes!!,
                basicMode = false,
                onDismiss = { pendingEditPhotoBytes = null },
                onApply = { editedBytes ->
                    val isPulse = pendingEditIsPulse
                    pendingEditPhotoBytes = null
                    if (isPulse) {
                        handlePulseImagePicked(editedBytes)
                    } else {
                        handlePostMediaPicked(editedBytes, "jpg")
                    }
                }
            )
        }

        // Fetch data on load
        LaunchedEffect(Unit) {
            try {
                val cachedPosts = com.nephclick.eyefield.utils.PersistentCache.getString("cached_echoes_posts")
                if (!cachedPosts.isNullOrEmpty()) {
                    try { posts = kotlinx.serialization.json.Json.decodeFromString(cachedPosts) } catch(e: Exception) {}
                }
                val cachedPulses = com.nephclick.eyefield.utils.PersistentCache.getString("cached_echoes_pulses")
                if (!cachedPulses.isNullOrEmpty()) {
                    try { pulses = kotlinx.serialization.json.Json.decodeFromString(cachedPulses) } catch(e: Exception) {}
                }

                val userId = Supabase.currentUserId()
                if (userId != null) {
                    currentUserId = userId
                    currentUserProfile = Supabase.fetchProfile(userId)
                    notifications = Supabase.fetchNotifications(userId)
                }
                
                try {
                        val freshPosts = Supabase.fetchPosts()
                        posts = freshPosts
                        com.nephclick.eyefield.utils.PersistentCache.saveString("cached_posts", kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.nephclick.eyefield.models.Post.serializer()), freshPosts.take(3)))
                    } catch (e: Exception) {}

                try {
                    val freshPulses = Supabase.fetchPulses()
                    pulses = freshPulses
                    com.nephclick.eyefield.utils.PersistentCache.saveString("cached_echoes_pulses", kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.nephclick.eyefield.models.Pulse.serializer()), freshPulses.take(3)))
                } catch(e: Exception) {}

            } catch(e: Exception) {
                // Ignore or handle offline error
            } finally {
                isLoading = false
            }
        }

        // Re-fetch when search or filter changes
        LaunchedEffect(searchQuery, selectedFilter) {
            delay(300) // debounce
            try {
                val allPosts = Supabase.fetchPosts(searchQuery.ifBlank { null })
                posts = when (selectedFilter) {
                    "Most liked" -> allPosts.sortedByDescending { it.emojisCount + it.applauseCount }
                    "Trending" -> allPosts.sortedByDescending { it.commentsCount + it.emojisCount + it.applauseCount }
                    "Places" -> allPosts.filter { !it.location.isNullOrBlank() }
                    "Video" -> allPosts.filter { it.mediaUrls.any { m -> m.type == "video" } }
                    "Image only" -> allPosts.filter { it.mediaUrls.all { m -> m.type == "image" } && it.mediaUrls.isNotEmpty() }
                    else -> allPosts
                }
            } catch(e: Exception) {
                // Offline or error
            }
        }

        MaterialTheme(colorScheme = themeColors) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "EyeField",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, fontSize = 24.sp),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shadowElevation = 1.dp,
                                    modifier = Modifier.clickable { navigator?.push(AiScreen()) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Image(
                                            painterResource(Res.drawable.ai_robot),
                                            contentDescription = "Endocard",
                                            modifier = Modifier.size(16.dp),
                                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "ENDOCARD",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shadowElevation = 1.dp,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().clickable {
                                        showNotifications = true
                                    }) {
                                        Image(
                                            painterResource(Res.drawable.bell),
                                            contentDescription = "Bell",
                                            modifier = Modifier.size(20.dp),
                                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface)
                                        )
                                        // Red dot only for unread notifications (badges, reactions, comments...)
                                        if (notifications.any { !it.isRead && !it.id.startsWith("msg_") }) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 5.dp, end = 5.dp)
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFEF4444))
                                            )
                                        }
                                    }
                                }
                                if (isUploadingPost || isUploadingPulse) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val pct = when {
                                            isUploadingPost -> ((postUploadProgresses.maxOrNull() ?: 0f) * 100).toInt()
                                            isUploadingPulse -> (pulseUploadProgress * 100).toInt()
                                            else -> 0
                                        }
                                        CircularProgressIndicator(progress = when {
                                            isUploadingPost -> (postUploadProgresses.maxOrNull() ?: 0f)
                                            isUploadingPulse -> pulseUploadProgress
                                            else -> 0f
                                        }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Uploading $pct%", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                    }
                }
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        // Title
                        item {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                Text(stringResource(Res.string.echoes), style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 36.sp), color = MaterialTheme.colorScheme.onBackground)
                                Text(stringResource(Res.string.share_your_pulse), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                            }
                        }

                        // Pulse Row
                        item {
                            LazyRow(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Add Pulse Button
                                item {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(90.dp)) {
                                        Box(modifier = Modifier.width(90.dp).height(120.dp).clip(RoundedCornerShape(12.dp))) {
                                            if (currentUserProfile?.avatarUrl != null) {
                                                AsyncImage(
                                                    model = currentUserProfile!!.avatarUrl,
                                                    contentDescription = "Your Pulse",
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            } else {
                                                UserAvatar(avatarUrl = null, name = currentUserProfile?.displayName() ?: "User", shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxSize())
                                            }
                                            Box(
                                                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)).clickable { 
                                                    if (currentUserId.isNotBlank()) showAddPulseDialog = true else navigator?.push(LoginScreen())
                                                },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Image(painterResource(Res.drawable.image_gallery), contentDescription = "Add", modifier = Modifier.size(24.dp).alpha(0.9f))
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(stringResource(Res.string.your_pulse), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onBackground)
                                    }
                                }

                                // Real pulses grouped by user
                                val pulsesByUser = pulses.groupBy { it.userId }
                                items(pulsesByUser.entries.toList()) { (userId, userPulses) ->
                                    var profile by remember { mutableStateOf<Profile?>(null) }
                                    LaunchedEffect(userId) {
                                        profile = Supabase.fetchProfile(userId)
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(90.dp).clickable {
                                        selectedPulses = userPulses
                                        selectedPulseIndex = 0
                                        showPulseViewer = true
                                    }) {
                                        Box(
                                            modifier = Modifier.width(90.dp).height(120.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, Color(0xFF1A1FCD), RoundedCornerShape(12.dp))
                                        ) {
                                            val lastPulse = userPulses.firstOrNull()
                                            if (lastPulse?.mediaUrl != null) {
                                                AsyncImage(
                                                    model = lastPulse.mediaUrl,
                                                    contentDescription = "Pulse preview",
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            } else if (profile?.avatarUrl != null) {
                                                AsyncImage(
                                                    model = profile!!.avatarUrl,
                                                    contentDescription = profile?.username,
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            } else {
                                                UserAvatar(avatarUrl = null, name = profile?.displayName() ?: profile?.username ?: "User", shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxSize())
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("@${profile?.username ?: profile?.fullName?.replace(" ", "")?.lowercase() ?: "user"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                                    }
                                }
                            }
                        }

                        // Search Bar + FAB — Reference Image clean floating card style
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text(stringResource(Res.string.search_echoes), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    modifier = Modifier.weight(1f).height(52.dp),
                                    shape = RoundedCornerShape(22.dp),
                                    singleLine = true,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = com.nephclick.eyefield.ui.components.AppIcons.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    trailingIcon = {
                                        IconButton(onClick = { showFilterDropdown = true }) {
                                            Image(painterResource(Res.drawable.setting), contentDescription = "Filter", modifier = Modifier.size(18.dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant))
                                        }
                                    }
                                )

                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    shadowElevation = 2.dp,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().clickable { 
                                        if (currentUserId.isNotBlank()) showAddPostDialog = true else navigator?.push(LoginScreen())
                                    }) {
                                        Text("+", color = MaterialTheme.colorScheme.onPrimary, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }

                        // Loading indicator
                        if (isLoading) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                        }

                        // Feed List
                        item { Spacer(modifier = Modifier.height(16.dp)) }

                        if (posts.isEmpty() && !isLoading) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(Res.string.no_echoes_yet), color = Color.Gray)
                                }
                            }
                        }

                        val visiblePosts = posts.filter { it.id !in com.nephclick.eyefield.utils.GlobalState.hiddenPostIds.value }
                        items(visiblePosts, key = { it.id }) { post ->
                            EchoPost(
                                post = post,
                                currentUserId = currentUserId,
                                allPosts = posts,
                                onReported = { showReportToast = true },
                                onRefresh = {
                                    scope.launch {
                                        try {
                                            posts = Supabase.fetchPosts(searchQuery.ifBlank { null })
                                        } catch(e: Exception) {}
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // ======= DIALOGS =======

            // Add Pulse Dialog (Redesigned to match EyeField UI language + fixed ISO expiresAt)
            if (showAddPulseDialog) {
                Dialog(onDismissRequest = {
                    showAddPulseDialog = false
                    pulseMediaUrl = null
                    pulseLinkUrl = ""
                    pulseErrorMsg = null
                }) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = 6.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(Res.string.add_pulse),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                IconButton(
                                    onClick = {
                                        showAddPulseDialog = false
                                        pulseMediaUrl = null
                                        pulseLinkUrl = ""
                                        pulseErrorMsg = null
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close,
                                        contentDescription = stringResource(Res.string.cancel),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(175.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                                    .clickable {
                                        if (!isUploadingPulse) {
                                            showPulseImageSourceDialog = true
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (pulseMediaUrl != null) {
                                    if (isVideoUrl(pulseMediaUrl!!)) {
                                        com.nephclick.eyefield.utils.VideoClipPreview(
                                            path = pulseMediaUrl!!,
                                            clipStartMs = 0L,
                                            clipEndMs = 0L,
                                            muted = false,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        AsyncImage(
                                            model = pulseMediaUrl,
                                            contentDescription = "Pulse media",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                } else if (isUploadingPulse) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                        if (pulseUploadProgress > 0f) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text("${(pulseUploadProgress * 100).toInt()}%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                            modifier = Modifier.size(52.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Image(
                                                    painterResource(Res.drawable.image_custom),
                                                    contentDescription = "Upload",
                                                    modifier = Modifier.size(26.dp),
                                                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = stringResource(Res.string.upload_pulse_media),
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Photo or Video • Filters & Trim included",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            // Quick Video button for Pulse
                            OutlinedButton(
                                onClick = { if (!isUploadingPulse) pulseVideoGalleryLauncher() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Add Video to Pulse (with Video Studio)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = pulseLinkUrl,
                                onValueChange = { pulseLinkUrl = it },
                                placeholder = { Text(stringResource(Res.string.share_url_link)) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                singleLine = true
                            )
                            if (pulseErrorMsg != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(pulseErrorMsg!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            pulseErrorMsg = null
                                            val uid = currentUserId.ifBlank {
                                                Supabase.currentUserId()
                                                    ?: com.nephclick.eyefield.utils.GlobalState.currentUser.value?.id ?: ""
                                            }
                                            val mediaUrl = pulseMediaUrl
                                            if (uid.isBlank() || mediaUrl.isNullOrBlank()) {
                                                pulseErrorMsg = "Please sign in and select a photo or video first."
                                                return@launch
                                            }

                                            val expiresIso = com.nephclick.eyefield.utils.formatEpochToIsoTimestamp(
                                                com.nephclick.eyefield.utils.getCurrentTimeMillis() + 86_400_000L
                                            )
                                            val mediaType = if (mediaUrl.endsWith(".mp4", ignoreCase = true)) "video" else "image"

                                            Supabase.createPulse(
                                                Pulse(
                                                    userId = uid,
                                                    mediaUrl = mediaUrl,
                                                    mediaType = mediaType,
                                                    linkUrl = pulseLinkUrl.ifBlank { null },
                                                    caption = null,
                                                    expiresAt = expiresIso
                                                )
                                            )

                                            pulseMediaUrl = null
                                            pulseLinkUrl = ""
                                            showAddPulseDialog = false
                                            try {
                                                pulses = Supabase.fetchPulses()
                                                if (uid.isNotBlank()) {
                                                    notifications = Supabase.fetchNotifications(uid)
                                                }
                                            } catch (e: Exception) {
                                                println("Error refreshing pulses: ${e.message}")
                                            }
                                        } catch (e: Exception) {
                                            pulseErrorMsg = "Failed to share pulse: ${e.message}"
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(24.dp),
                                enabled = !isUploadingPulse && pulseMediaUrl != null,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text(stringResource(Res.string.share_pulse), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (showTrimmerDialog && videoToTrim != null) {
                com.nephclick.eyefield.ui.components.ProVideoEditorDialog(
                    videoBytes = videoToTrim!!,
                    onDismiss = {
                        showTrimmerDialog = false
                        videoToTrim = null
                        videoToTrimIsPulse = false
                    },
                    onApply = { editedBytes ->
                        val forPulse = videoToTrimIsPulse
                        showTrimmerDialog = false
                        videoToTrim = null
                        videoToTrimIsPulse = false
                        scope.launch {
                            try {
                                if (forPulse) {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingPulse = true; pulseUploadProgress = 0f }
                                    val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                        R2Uploader.uploadMedia(editedBytes, "pulse", "video/mp4", "mp4") { sent, total ->
                                            val pct = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                                            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { pulseUploadProgress = pct } }
                                        }
                                    }
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { pulseMediaUrl = url; pulseUploadProgress = 1f }
                                } else {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isUploadingPost = true }
                                    val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                        R2Uploader.uploadMedia(editedBytes, "post", "video/mp4", "mp4")
                                    }
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                        if (postMediaUrls.size < 3) postMediaUrls.add(url)
                                    }
                                }
                            } catch (e: Exception) {
                                println("Video upload failed: ${e.message}")
                            } finally {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    if (forPulse) isUploadingPulse = false else isUploadingPost = false
                                }
                            }
                        }
                    }
                )
            }

            // Opening the panel: refresh it and mark everything read
            LaunchedEffect(showNotifications) {
                if (showNotifications && currentUserId.isNotBlank()) {
                    try {
                        notifications = loadNotifications(currentUserId)
                        Supabase.markNotificationsRead(currentUserId)
                        notifications = notifications.map { it.copy(isRead = true) }
                    } catch (_: Exception) {}
                }
            }
            // New notifications (e.g. a badge just awarded) appear on the bell without a tap
            LaunchedEffect(currentUserId) {
                if (currentUserId.isBlank()) return@LaunchedEffect
                while (true) {
                    kotlinx.coroutines.delay(30_000)
                    if (!showNotifications) {
                        try { notifications = loadNotifications(currentUserId) } catch (_: Exception) {}
                    }
                }
            }
            // Tapped a notification on the status bar
            val openNotificationsRequest by com.nephclick.eyefield.utils.GlobalState.openNotificationsRequest
            LaunchedEffect(openNotificationsRequest) {
                if (openNotificationsRequest) {
                    com.nephclick.eyefield.utils.GlobalState.openNotificationsRequest.value = false
                    showNotifications = true
                }
            }
            if (showNotifications) {
                ModalBottomSheet(
                    onDismissRequest = { showNotifications = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(Res.string.notifications),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (notifications.isNotEmpty()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "${notifications.size}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            if (notifications.isNotEmpty()) {
                                TextButton(onClick = { notifications = emptyList() }) {
                                    Text("Clear all", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)

                        if (notifications.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Image(
                                        painter = painterResource(Res.drawable.bell),
                                        contentDescription = null,
                                        modifier = Modifier.size(44.dp).alpha(0.35f),
                                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface)
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = stringResource(Res.string.no_new_notifications),
                                        color = Color.Gray,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        } else {
                            var appealTargetNotification by remember { mutableStateOf<com.nephclick.eyefield.models.Notification?>(null) }
                            val isFrNotif = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 420.dp)
                            ) {
                                items(notifications) { notification ->
                                    val isSuspensionNotif = notification.title.contains("Suspended", ignoreCase = true) ||
                                        notification.title.contains("Suspendu", ignoreCase = true)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (isSuspensionNotif) {
                                                    appealTargetNotification = notification
                                                } else {
                                                    showNotifications = false
                                                }
                                            }
                                            .padding(horizontal = 20.dp, vertical = 14.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSuspensionNotif) MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                                        else MaterialTheme.colorScheme.surfaceVariant
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSuspensionNotif) {
                                                    Icon(
                                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.ShieldLock,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                } else {
                                                    Image(
                                                        painter = painterResource(Res.drawable.bell),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(20.dp),
                                                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.secondary)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(14.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = notification.title,
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (isSuspensionNotif) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = notification.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (isSuspensionNotif) {
                                            Spacer(Modifier.height(10.dp))
                                            OutlinedButton(
                                                onClick = { appealTargetNotification = notification },
                                                shape = RoundedCornerShape(12.dp),
                                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                                                modifier = Modifier.align(Alignment.End)
                                            ) {
                                                Text(
                                                    text = if (isFrNotif) "Demander une révision" else "Request Review",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        thickness = 0.5.dp,
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }

                            // User Appeal / Request Review Dialog triggered from Suspension Notification
                            appealTargetNotification?.let { suspNotif ->
                                val appealCategories = if (isFrNotif) {
                                    listOf("Erreur d'identité", "Suspendu par erreur", "Compte compromis", "Autre")
                                } else {
                                    listOf("Mistaken Identity", "Wrongly Suspended", "Account Compromised", "Other")
                                }
                                var selectedAppealCat by remember(suspNotif.id) { mutableStateOf(appealCategories.first()) }
                                var appealMessage by remember(suspNotif.id) { mutableStateOf("") }
                                var isSendingAppeal by remember(suspNotif.id) { mutableStateOf(false) }

                                AlertDialog(
                                    onDismissRequest = { if (!isSendingAppeal) appealTargetNotification = null },
                                    title = {
                                        Text(
                                            text = if (isFrNotif) "Demander une révision du compte" else "Request Account Review",
                                            fontWeight = FontWeight.Bold
                                        )
                                    },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text(
                                                text = if (isFrNotif) {
                                                    "Expliquez pourquoi votre compte ne devrait pas être suspendu (erreur d'identité, suspension injustifiée, etc.)."
                                                } else {
                                                    "Explain why your account should be reviewed (e.g. mistaken identity or wrongly suspended). Our admin team will review your message."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                appealCategories.forEach { cat ->
                                                    FilterChip(
                                                        selected = selectedAppealCat == cat,
                                                        onClick = { selectedAppealCat = cat },
                                                        label = { Text(cat, fontSize = 11.sp) }
                                                    )
                                                }
                                            }
                                            OutlinedTextField(
                                                value = appealMessage,
                                                onValueChange = { if (it.length <= 500) appealMessage = it },
                                                label = { Text(if (isFrNotif) "Votre message à l'administrateur" else "Your message to Admin") },
                                                placeholder = { Text(if (isFrNotif) "Expliquez votre situation..." else "Explain your situation...") },
                                                modifier = Modifier.fillMaxWidth().height(110.dp),
                                                maxLines = 5,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                        }
                                    },
                                    confirmButton = {
                                        Button(
                                            enabled = !isSendingAppeal && appealMessage.trim().length >= 5,
                                            onClick = {
                                                val uid = currentUserId
                                                if (uid.isNotBlank()) {
                                                    isSendingAppeal = true
                                                    scope.launch {
                                                        val ok = Supabase.submitSuspensionAppeal(
                                                            userId = uid,
                                                            suspensionReason = suspNotif.message,
                                                            appealCategory = selectedAppealCat,
                                                            message = appealMessage
                                                        )
                                                        isSendingAppeal = false
                                                        appealTargetNotification = null
                                                        com.nephclick.eyefield.ui.components.AppSnackbar.show(
                                                            if (ok) {
                                                                if (isFrNotif) "Demande de révision envoyée à l'administrateur" else "Review request sent to Admin"
                                                            } else {
                                                                if (isFrNotif) "Erreur lors de l'envoi. Réessayez." else "Failed to send request. Please try again."
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        ) {
                                            Text(if (isFrNotif) "Envoyer" else "Send Request", color = Color.White, fontWeight = FontWeight.Bold)
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { if (!isSendingAppeal) appealTargetNotification = null }) {
                                            Text(stringResource(Res.string.cancel))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (showFilterDropdown) {
                IosSlidingPicker(
                    title = "Filter Echoes",
                    items = listOf("All", "Most liked", "Trending", "Places", "Video", "Image only"),
                    selectedItem = selectedFilter,
                    onItemSelected = {
                        selectedFilter = it
                        showFilterDropdown = false
                    },
                    onDismissRequest = { showFilterDropdown = false }
                )
            }

            if (showPulseImageSourceDialog) {
                ModalBottomSheet(
                    onDismissRequest = { showPulseImageSourceDialog = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    dragHandle = { BottomSheetDefaults.DragHandle() }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(Res.string.select_pulse_media_source),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(Res.string.where_to_pick_pulse_media),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable {
                                    showPulseImageSourceDialog = false
                                    pulseCameraLauncher()
                                }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = com.nephclick.eyefield.ui.components.AppIcons.Camera,
                                            contentDescription = stringResource(Res.string.camera),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    stringResource(Res.string.camera),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable {
                                    showPulseImageSourceDialog = false
                                    pulseGalleryLauncher()
                                }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(60.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Image(
                                            painterResource(Res.drawable.image_icon),
                                            contentDescription = stringResource(Res.string.gallery),
                                            modifier = Modifier.size(28.dp),
                                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.secondary)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    stringResource(Res.string.gallery),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }

            // Pulse Viewer
            if (showPulseViewer && selectedPulses.isNotEmpty()) {
                Dialog(
                    onDismissRequest = { showPulseViewer = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    var pulseMessage by remember { mutableStateOf("") }
                    var isPaused by remember { mutableStateOf(false) }
                    val currentPulse = selectedPulses[selectedPulseIndex]
                    val uriHandler = LocalUriHandler.current
                    val progressAnim = remember(selectedPulseIndex) { Animatable(0f) }

                    // Pause the story timer while the delete confirmation is open
                    LaunchedEffect(pulseToDelete) { isPaused = pulseToDelete != null }
                    val pulseDeleteFailedStr = stringResource(Res.string.delete_failed)
                    pulseToDelete?.let { target ->
                        com.nephclick.eyefield.ui.components.ConfirmDeleteDialog(
                            title = stringResource(Res.string.delete_pulse),
                            message = stringResource(Res.string.delete_pulse_confirm),
                            isWorking = isDeletingPulse,
                            errorMessage = pulseDeleteError,
                            onConfirm = {
                                isDeletingPulse = true
                                pulseDeleteError = null
                                scope.launch {
                                    val ok = Supabase.deletePulse(target.id)
                                    isDeletingPulse = false
                                    if (ok) {
                                        pulseToDelete = null
                                        showPulseViewer = false
                                        pulses = pulses.filter { it.id != target.id }
                                        try { pulses = Supabase.fetchPulses() } catch (_: Exception) {}
                                    } else {
                                        pulseDeleteError = pulseDeleteFailedStr
                                    }
                                }
                            },
                            onDismiss = { pulseToDelete = null; pulseDeleteError = null }
                        )
                    }

                    LaunchedEffect(selectedPulseIndex, isPaused) {
                        if (!isPaused) {
                            val remainingDuration = (5000 * (1f - progressAnim.value)).toInt()
                            if (remainingDuration > 0) {
                                progressAnim.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(remainingDuration, easing = LinearEasing)
                                )
                            }
                        } else {
                            progressAnim.stop()
                        }
                    }

                    LaunchedEffect(progressAnim.value) {
                        if (progressAnim.value >= 1f) {
                            if (selectedPulseIndex < selectedPulses.size - 1) {
                                selectedPulseIndex++
                            } else {
                                showPulseViewer = false
                            }
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                isPaused = true
                                tryAwaitRelease()
                                isPaused = false
                            }
                        )
                    }) {
                        if (currentPulse.mediaUrl != null) {
                            AsyncImage(
                                model = currentPulse.mediaUrl,
                                contentDescription = "Pulse image",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        // Progress bars
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp, start = 8.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            selectedPulses.forEachIndexed { index, _ ->
                                Box(modifier = Modifier.weight(1f).height(2.dp).background(Color.Gray.copy(alpha = 0.5f))) {
                                    if (index < selectedPulseIndex) {
                                        Box(modifier = Modifier.fillMaxSize().background(Color.White))
                                    } else if (index == selectedPulseIndex) {
                                        Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(progressAnim.value).background(Color.White))
                                    }
                                }
                            }
                        }

                        // Header (User info + close)
                        var pulseProfile by remember(currentPulse.userId) { mutableStateOf<Profile?>(null) }
                        LaunchedEffect(currentPulse.userId) { pulseProfile = Supabase.fetchProfile(currentPulse.userId) }
                        
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(top = 24.dp, start = 16.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(modifier = Modifier.weight(1f).clickable {
                                showPulseViewer = false
                                navigator?.push(ProfileScreen(currentPulse.userId))
                            }, verticalAlignment = Alignment.CenterVertically) {
                                UserAvatar(avatarUrl = pulseProfile?.avatarUrl, name = pulseProfile?.displayName() ?: pulseProfile?.username, size = 32.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("@${pulseProfile?.username ?: pulseProfile?.fullName?.replace(" ", "")?.lowercase() ?: "user"}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                            }
                            val canDeletePulse = com.nephclick.eyefield.utils.rememberCanModerate(currentPulse.userId)
                            if (canDeletePulse) {
                                Surface(
                                    color = Color(0xFFEF4444).copy(alpha = 0.9f),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .clickable {
                                            pulseDeleteError = null
                                            pulseToDelete = currentPulse
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = com.nephclick.eyefield.ui.components.AppIcons.Trash,
                                            contentDescription = stringResource(Res.string.delete_pulse),
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(Res.string.delete), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            IconButton(onClick = { showPulseViewer = false }) {
                                androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                        }

                        // Link URL display
                        if (!currentPulse.linkUrl.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp, start = 16.dp, end = 16.dp).clickable {
                                    uriHandler.openUri(currentPulse.linkUrl!!)
                                },
                                color = Color.Black.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(painterResource(Res.drawable.location), contentDescription = "Link", modifier = Modifier.size(16.dp), tint = Color.White)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(currentPulse.linkUrl!!, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }

                        // Bottom Action Bar
                        var isLiked by remember(currentPulse.id) { mutableStateOf(false) }
                        var likeCount by remember(currentPulse.id) { mutableStateOf(0L) }
                        LaunchedEffect(currentPulse.id) {
                            val userId = Supabase.currentUserId()
                            if (userId != null) isLiked = Supabase.hasLikedPulse(currentPulse.id, userId)
                            likeCount = Supabase.getPulseLikeCount(currentPulse.id)
                        }

                        Row(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (currentPulse.userId != (Supabase.currentUserId() ?: "")) {
                                OutlinedTextField(
                                    value = pulseMessage,
                                    onValueChange = { pulseMessage = it },
                                    placeholder = { Text(stringResource(Res.string.message_dots), color = if (isDark) Color.Gray else Color.White.copy(alpha = 0.8f)) },
                                    modifier = Modifier.weight(1f).height(50.dp).onFocusChanged { focusState ->
                                        isPaused = focusState.isFocused
                                    },
                                    shape = RoundedCornerShape(24.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = if (isDark) Color.White else Color.Black.copy(alpha = 0.7f),
                                        unfocusedContainerColor = if (isDark) Color.White else Color.Black.copy(alpha = 0.7f),
                                        unfocusedBorderColor = Color.Transparent,
                                        focusedBorderColor = Color.Transparent,
                                        unfocusedTextColor = if (isDark) Color.Black else Color.White,
                                        focusedTextColor = if (isDark) Color.Black else Color.White
                                    ),
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            if (pulseMessage.isNotBlank()) {
                                                scope.launch {
                                                    val userId = Supabase.currentUserId()
                                                    if (userId != null) {
                                                        val room = Supabase.createOrGetChatRoom(userId, currentPulse.userId)
                                                        val message = com.nephclick.eyefield.models.ChatMessage(
                                                            roomId = room?.id ?: "",
                                                            senderId = userId,
                                                            text = pulseMessage.ifBlank { "Pulse image" },
                                                            mediaUrl = currentPulse.mediaUrl
                                                        )
                                                        Supabase.sendMessage(message)
                                                        pulseMessage = ""
                                                    }
                                                }
                                            }
                                        }) {
                                            Image(painterResource(Res.drawable.send), contentDescription = "Send", modifier = Modifier.size(20.dp), colorFilter = ColorFilter.tint(if (isDark) Color.Black else Color.White))
                                        }
                                    }
                                )
                            }
                            
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.DarkGray).clickable {
                                        val userId = Supabase.currentUserId()
                                        if (userId != null) {
                                            scope.launch {
                                                Supabase.togglePulseLike(currentPulse.id, userId)
                                                isLiked = !isLiked
                                                likeCount = Supabase.getPulseLikeCount(currentPulse.id)
                                            }
                                        }
                                    },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painterResource(Res.drawable.heart), 
                                        contentDescription = "Like Pulse", 
                                        modifier = Modifier.size(24.dp), 
                                        colorFilter = ColorFilter.tint(if (isLiked) Color.Red else Color.White)
                                    )
                                }
                                Text("$likeCount", color = Color.White, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }

            // Add Post Dialog
            if (showAddPostDialog) {
                Dialog(
                    onDismissRequest = {
                        showAddPostDialog = false
                        postMediaUrls.clear()
                        postCaption = ""
                        postLocation = ""
                        postLinkUrl = ""
                        postHashtags = ""
                    },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(Res.string.new_post), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                                IconButton(onClick = {
                                    showAddPostDialog = false
                                    postMediaUrls.clear()
                                    postCaption = ""
                                    postLocation = ""
                                    postLinkUrl = ""
                                    postHashtags = ""
                                }) {
                                    androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(22.dp))
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (i in 0 until 3) {
                                    Box(
                                        modifier = Modifier
                                            .size(80.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .border(1.dp, Color.Gray, RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (i == postMediaUrls.size && postMediaUrls.size < 3 && !isUploadingPost) {
                                                    showPostImageSourceDialog = true
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (i < postMediaUrls.size) {
                                            val slotUrl = postMediaUrls[i]
                                            if (isVideoUrl(slotUrl)) {
                                                // Videos can't be drawn by the image loader — play a muted looping preview
                                                com.nephclick.eyefield.utils.VideoClipPreview(
                                                    path = slotUrl,
                                                    clipStartMs = 0L,
                                                    clipEndMs = 0L,
                                                    muted = true,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                AsyncImage(
                                                    model = slotUrl,
                                                    contentDescription = "Uploaded post media",
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                            // Remove this media from the draft
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.6f))
                                                    .clickable { if (!isUploadingPost) postMediaUrls.removeAt(i) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close,
                                                    contentDescription = stringResource(Res.string.cancel),
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        } else if (i == postMediaUrls.size && isUploadingPost) {
                                            // show slot progress if registered
                                            val pct = postUploadProgresses.getOrNull(i) ?: 0f
                                            if (pct > 0f) {
                                                CircularProgressIndicator(progress = pct, modifier = Modifier.size(24.dp))
                                            } else {
                                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                            }
                                        } else if (i == postMediaUrls.size) {
                                            Text("+", style = MaterialTheme.typography.headlineMedium)
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))

                            OutlinedTextField(
                                value = postCaption,
                                onValueChange = { postCaption = it },
                                placeholder = { Text(stringResource(Res.string.whats_on_your_mind)) },
                                modifier = Modifier.fillMaxWidth().height(100.dp),
                                shape = RoundedCornerShape(16.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedTextField(
                                value = postLocation,
                                onValueChange = { postLocation = it },
                                placeholder = { Text(stringResource(Res.string.location_place)) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedTextField(
                                value = postLinkUrl,
                                onValueChange = { postLinkUrl = it },
                                placeholder = { Text(stringResource(Res.string.url_link)) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            OutlinedTextField(
                                value = postHashtags,
                                onValueChange = { postHashtags = it },
                                placeholder = { Text(stringResource(Res.string.hashtags_comma_separated)) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true
                            )

                            Spacer(modifier = Modifier.weight(1f))

                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            if (currentUserId.isBlank()) {
                                                println("You must be signed in to create a post")
                                                return@launch
                                            }
                                            val newPost = Post(
                                                userId = currentUserId,
                                                content = postCaption.ifBlank { null },
                                                mediaUrls = postMediaUrls.map { url -> MediaItem(url = url, type = if (isVideoUrl(url)) "video" else "image", aspectRatio = 1f) },
                                                location = postLocation.ifBlank { null },
                                                linkUrl = postLinkUrl.ifBlank { null },
                                                hashtags = postHashtags.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                            )
                                            Supabase.createPost(newPost)
                                            postMediaUrls.clear()
                                            postCaption = ""
                                            postLocation = ""
                                            postLinkUrl = ""
                                            postHashtags = ""
                                            showAddPostDialog = false
                                            posts = Supabase.fetchPosts()
                                        } catch(e: Exception) {}
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                            ) {
                                Text(stringResource(Res.string.post_to_echo), color = Color.White)
                            }
                        }
                    }
                }
            }

            if (showPostImageSourceDialog) {
                ModalBottomSheet(
                    onDismissRequest = { showPostImageSourceDialog = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    dragHandle = { BottomSheetDefaults.DragHandle() }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            stringResource(Res.string.select_media_source),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            stringResource(Res.string.upload_video_or_image),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(22.dp))
                        Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { showPostImageSourceDialog = false; postImageGalleryLauncher() }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Image(painterResource(Res.drawable.image_icon), contentDescription = "Image Gallery", modifier = Modifier.size(26.dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(Res.string.image_gallery), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { showPostImageSourceDialog = false; postVideoGalleryLauncher() }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Image(painterResource(Res.drawable.video_lesson), contentDescription = "Video Gallery", modifier = Modifier.size(26.dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.secondary))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(Res.string.video_gallery), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { showPostImageSourceDialog = false; postCameraLauncher() }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF10B981).copy(alpha = 0.14f),
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.Camera, contentDescription = "Camera", tint = Color(0xFF10B981), modifier = Modifier.size(26.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(Res.string.camera), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { showPostImageSourceDialog = false; postVideoCameraLauncher() }
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Image(painterResource(Res.drawable.video_lesson), contentDescription = "Video Camera", modifier = Modifier.size(26.dp), colorFilter = ColorFilter.tint(Color(0xFFF59E0B)))
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(stringResource(Res.string.video_camera), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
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
                        modifier = Modifier.padding(bottom = 64.dp)
                    ) {
                        Text(stringResource(Res.string.report_thank_you), color = Color.White, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun EchoPost(post: Post, currentUserId: String, allPosts: List<Post>, onReported: () -> Unit, onRefresh: () -> Unit) {
        val navigator = LocalNavigator.current
        val context = LocalPlatformContext()
        var showMenu by remember { mutableStateOf(false) }
        var showReportDialog by remember { mutableStateOf(false) }
        var showFullscreenViewer by remember { mutableStateOf(false) }
        var showComments by remember { mutableStateOf(false) }
        var showEmojiPicker by remember { mutableStateOf(false) }
        var reportReason by remember { mutableStateOf("") }
        var showReasonDropdown by remember { mutableStateOf(false) }
        var customReportReason by remember { mutableStateOf("") }
        var postProfile by remember { mutableStateOf<Profile?>(null) }
        var commentsList by remember { mutableStateOf<List<PostComment>>(emptyList()) }
        var emojisList by remember { mutableStateOf<List<com.nephclick.eyefield.models.PostEmoji>>(emptyList()) }
        var isSaved by remember { mutableStateOf(false) }
        // Live counts — initialized from post data, updated optimistically after user actions
        var localApplauseCount by remember { mutableStateOf(post.applauseCount) }
        var localCommentsCount by remember { mutableStateOf(post.commentsCount) }
        var localEmojisCount by remember { mutableStateOf(post.emojisCount) }
        var hasApplauded by remember { mutableStateOf(false) }
        val checkOutEchoStr = stringResource(Res.string.check_out_echo)
        val scope = rememberCoroutineScope()
        // Owner OR admin can delete. Uses the shared AdminAccess check, which falls back to the
        // cached profile when the auth session hasn't been restored yet.
        val echoSavedStr = stringResource(Res.string.echo_saved)
        val echoUnsavedStr = stringResource(Res.string.echo_unsaved)
        val undoStr = stringResource(Res.string.undo)
        val reportSentStr = stringResource(Res.string.report_sent_hidden)
        val canDeleteThisPost = com.nephclick.eyefield.utils.rememberCanModerate(post.userId)
        var showDeleteConfirm by remember { mutableStateOf(false) }
        var isDeletingPost by remember { mutableStateOf(false) }
        var deleteError by remember { mutableStateOf<String?>(null) }
        val deleteFailedStr = stringResource(Res.string.delete_failed)
        if (showDeleteConfirm) {
            com.nephclick.eyefield.ui.components.ConfirmDeleteDialog(
                title = stringResource(Res.string.delete_post),
                message = stringResource(Res.string.delete_post_confirm),
                isWorking = isDeletingPost,
                errorMessage = deleteError,
                onConfirm = {
                    isDeletingPost = true
                    deleteError = null
                    scope.launch {
                        val ok = Supabase.deletePost(post.id)
                        isDeletingPost = false
                        if (ok) {
                            showDeleteConfirm = false
                            GlobalState.hiddenPostIds.value = GlobalState.hiddenPostIds.value + post.id
                            onRefresh()
                        } else {
                            deleteError = deleteFailedStr
                        }
                    }
                },
                onDismiss = { showDeleteConfirm = false; deleteError = null }
            )
        }

        LaunchedEffect(post.userId) {
            try {
                postProfile = Supabase.fetchProfile(post.userId)
                emojisList = Supabase.fetchEmojis(post.id)
                localEmojisCount = emojisList.size
                val savedPosts = Supabase.fetchSavedPosts(currentUserId)
                isSaved = savedPosts.any { it.postId == post.id }
                // Sync live counts from backend
                localApplauseCount = Supabase.getApplauseCount(post.id).toInt()
                localCommentsCount = Supabase.getCommentsCount(post.id).toInt()
                hasApplauded = Supabase.hasApplauded(post.id, currentUserId)
            } catch (e: Exception) {}
        }
        
        LaunchedEffect(showComments) {
            if (showComments) {
                try {
                    commentsList = Supabase.fetchComments(post.id)
                    localCommentsCount = commentsList.size
                } catch(e: Exception) {}
            }
        }

        val isDark = GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            shadowElevation = if (isDark) 0.dp else 1.5.dp,
            border = BorderStroke(if (isDark) 1.dp else 0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable { showFullscreenViewer = true }
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.weight(1f).clickable { navigator?.push(ProfileScreen(post.userId)) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(avatarUrl = postProfile?.avatarUrl, name = postProfile?.displayName(), size = 40.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val loadedName = postProfile?.displayName()
                            if (loadedName != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(loadedName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                                    com.nephclick.eyefield.ui.components.UserBadgeChip(badge = postProfile?.badge)
                                }
                            } else {
                                com.nephclick.eyefield.ui.components.SkeletonLine(width = 120.dp, height = 16.dp, modifier = Modifier.padding(vertical = 3.dp))
                            }
                            Text("@${postProfile?.username ?: postProfile?.displayName()?.replace(" ", "")?.lowercase() ?: "..."} · ${com.nephclick.eyefield.utils.formatIsoToLocalDisplay(post.createdAt, relative = true)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = com.nephclick.eyefield.ui.components.AppIcons.MoreVertical,
                                contentDescription = stringResource(Res.string.more_options),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        val isAdminPost = com.nephclick.eyefield.utils.rememberIsAdmin()
                        var isPostSuspended by remember(post.id, post.isSuspended) { mutableStateOf(post.isSuspended) }
                        val isFrPostMenu = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
                        if (isPostSuspended && isAdminPost) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFF59E0B).copy(alpha = 0.18f),
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Text(
                                    text = if (isFrPostMenu) "SUSPENDU" else "SUSPENDED",
                                    color = Color(0xFFD97706),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 4.dp,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.StarFilled,
                                        contentDescription = null,
                                        tint = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                text = {
                                    Text(
                                        text = if (isSaved) stringResource(Res.string.saved) else stringResource(Res.string.save),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    if (currentUserId.isNotBlank()) {
                                        scope.launch {
                                            Supabase.toggleSave(post.id, currentUserId)
                                            isSaved = !isSaved
                                            com.nephclick.eyefield.ui.components.AppSnackbar.show(
                                                text = if (isSaved) echoSavedStr else echoUnsavedStr,
                                                actionLabel = undoStr
                                            ) {
                                                scope.launch {
                                                    Supabase.toggleSave(post.id, currentUserId)
                                                    isSaved = !isSaved
                                                }
                                            }
                                        }
                                    } else navigator?.push(LoginScreen())
                                }
                            )
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.ShieldLock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                text = {
                                    Text(
                                        text = stringResource(Res.string.report),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    if (currentUserId.isNotBlank()) showReportDialog = true else navigator?.push(LoginScreen())
                                }
                            )
                            if (isAdminPost) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = com.nephclick.eyefield.ui.components.AppIcons.ShieldLock,
                                            contentDescription = null,
                                            tint = Color(0xFFD97706),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = if (isPostSuspended) {
                                                if (isFrPostMenu) "Réactiver la publication" else "Unsuspend Post"
                                            } else {
                                                if (isFrPostMenu) "Suspendre la publication" else "Suspend Post"
                                            },
                                            color = Color(0xFFD97706),
                                            fontWeight = FontWeight.Bold
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        val nextState = !isPostSuspended
                                        scope.launch {
                                            val ok = Supabase.setPostSuspended(post.id, nextState)
                                            if (ok) {
                                                isPostSuspended = nextState
                                                com.nephclick.eyefield.ui.components.AppSnackbar.show(
                                                    if (nextState) {
                                                        if (isFrPostMenu) "Publication suspendue (masquée aux utilisateurs)" else "Post suspended — hidden from users"
                                                    } else {
                                                        if (isFrPostMenu) "Publication réactivée" else "Post unsuspended"
                                                    }
                                                )
                                                onRefresh()
                                            }
                                        }
                                    }
                                )
                            }
                            if (canDeleteThisPost) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = com.nephclick.eyefield.ui.components.AppIcons.Trash,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    text = { Text(stringResource(Res.string.delete_post), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) },
                                    onClick = {
                                        showMenu = false
                                        deleteError = null
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Content
                if (!post.content.isNullOrBlank()) {
                    Text(post.content!!, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Media Box — dynamic height based on actual intrinsic image aspect ratio (no square cropping)
                if (post.mediaUrls.isNotEmpty()) {
                    val firstMedia = post.mediaUrls.first()
                    val isVideo = firstMedia.url.endsWith(".mp4", ignoreCase = true) || firstMedia.type == "video"
                    var resolvedAspectRatio by remember(firstMedia.url) {
                        mutableStateOf(firstMedia.aspectRatio.coerceIn(0.6f, 2.0f))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(resolvedAspectRatio)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF1A1D24))
                    ) {
                        if (isVideo) {
                            com.nephclick.eyefield.utils.VideoPlayer(
                                url = firstMedia.url,
                                modifier = Modifier.fillMaxSize(),
                                onClick = { showFullscreenViewer = true },
                                autoPlay = !showFullscreenViewer
                            )
                        } else {
                            AsyncImage(
                                model = firstMedia.url,
                                contentDescription = "Post media",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                onSuccess = { state ->
                                    val size = state.painter.intrinsicSize
                                    if (size.width > 0f && size.height > 0f) {
                                        resolvedAspectRatio = (size.width / size.height).coerceIn(0.6f, 2.0f)
                                    }
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Location
                if (!post.location.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.MapPin, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(post.location!!, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Interactions
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        InteractionIcon(Res.drawable.chat, "$localCommentsCount", onClick = { 
                            if (currentUserId.isNotBlank()) showComments = true else navigator?.push(LoginScreen())
                        })
                        InteractionIcon(Res.drawable.applaud, "$localApplauseCount", active = hasApplauded, onClick = {
                            if (currentUserId.isNotBlank()) {
                                // Instant feedback; the server (or the offline outbox) catches up behind it
                                hasApplauded = !hasApplauded
                                localApplauseCount = (localApplauseCount + if (hasApplauded) 1 else -1).coerceAtLeast(0)
                                scope.launch { Supabase.toggleApplause(post.id, currentUserId) }
                            } else navigator?.push(LoginScreen())
                        })
                        
                        if (emojisList.isNotEmpty()) {
                            val topEmojis = emojisList.groupBy { it.emoji }.toList().sortedByDescending { it.second.size }.take(5).map { it.first }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                topEmojis.forEach { e -> Text(e, fontSize = 14.sp) }
                            }
                        }
                        
                        Box {
                            InteractionIcon(Res.drawable.happy, "$localEmojisCount", active = emojisList.any { it.userId == currentUserId }, onClick = { 
                                if (currentUserId.isNotBlank()) showEmojiPicker = true else navigator?.push(LoginScreen())
                            })
                            DropdownMenu(expanded = showEmojiPicker, onDismissRequest = { showEmojiPicker = false }) {
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    listOf("❤️", "🔥", "👏", "😂", "😍", "😮", "🙌", "💯", "🎉", "👍", "✨", "🚀", "🤔", "😢", "🙏", "💎").forEach { emoji ->
                                        Text(
                                            text = emoji,
                                            fontSize = 20.sp,
                                            modifier = Modifier.clickable {
                                                showEmojiPicker = false
                                                // Instant feedback: add / remove this reaction locally, then sync
                                                val mine = emojisList.firstOrNull { it.userId == currentUserId && it.emoji == emoji }
                                                emojisList = if (mine != null) emojisList - mine
                                                    else emojisList + com.nephclick.eyefield.models.PostEmoji(postId = post.id, userId = currentUserId, emoji = emoji)
                                                localEmojisCount = emojisList.size
                                                scope.launch { Supabase.toggleEmoji(post.id, currentUserId, emoji) }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Image(painterResource(Res.drawable.share), contentDescription = stringResource(Res.string.share), modifier = Modifier.size(20.dp).clickable {
                        val shareUrl = "https://eyefield.com/post/${post.id}"
                        shareText(context, "$checkOutEchoStr $shareUrl")
                    }, colorFilter = ColorFilter.tint(Color.Gray))
                }
            }
        }
        
        if (showComments) {
            ModalBottomSheet(
                onDismissRequest = { showComments = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            ) {
                var newCommentText by remember { mutableStateOf("") }
                var isSendingComment by remember { mutableStateOf(false) }
                var commentStatusMsg by remember { mutableStateOf<String?>(null) }
                var commentIsError by remember { mutableStateOf(false) }
                var replyingToComment by remember { mutableStateOf<Pair<PostComment, String>?>(null) }
                val commentLikeCounts = remember { mutableStateMapOf<String, Int>() }
                val likedCommentIds = remember { mutableStateMapOf<String, Boolean>() }

                val activeCommentUid = Supabase.currentUserId()
                    ?: currentUserId.ifBlank { GlobalState.currentUser.value?.id ?: "" }

                LaunchedEffect(commentsList) {
                    val ids = commentsList.mapNotNull { it.id.takeIf { id -> id.isNotBlank() && !id.startsWith("local_") } }
                    if (ids.isNotEmpty()) {
                        val likes = Supabase.fetchCommentLikes(ids)
                        val grouped = likes.groupBy { it.commentId }
                        ids.forEach { cid ->
                            val list = grouped[cid].orEmpty()
                            commentLikeCounts[cid] = list.size
                            likedCommentIds[cid] = activeCommentUid.isNotBlank() && list.any { it.userId == activeCommentUid }
                        }
                    }
                }

                val topLevelComments = remember(commentsList) {
                    val validIds = commentsList.map { it.id }.toSet()
                    commentsList.filter { it.parentId.isNullOrBlank() || it.parentId !in validIds }
                }
                val repliesByParent = remember(commentsList) {
                    commentsList.filter { !it.parentId.isNullOrBlank() }.groupBy { it.parentId!! }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(Res.string.comments),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "${commentsList.size}",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        IconButton(onClick = { showComments = false }) {
                            Icon(
                                imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        if (commentsList.isEmpty()) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(Res.string.no_comments_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(topLevelComments, key = { it.id.ifBlank { "${it.userId}_${it.text}_${it.createdAt}" } }) { comment ->
                            val replies = repliesByParent[comment.id].orEmpty()
                            CommentRowWithActions(
                                comment = comment,
                                isReply = false,
                                likeCount = commentLikeCounts[comment.id] ?: 0,
                                isLiked = likedCommentIds[comment.id] == true,
                                onToggleLike = {
                                    if (activeCommentUid.isNotBlank() && comment.id.isNotBlank() && !comment.id.startsWith("local_")) {
                                        val wasLiked = likedCommentIds[comment.id] == true
                                        likedCommentIds[comment.id] = !wasLiked
                                        commentLikeCounts[comment.id] = ((commentLikeCounts[comment.id] ?: 0) + if (wasLiked) -1 else 1).coerceAtLeast(0)
                                        scope.launch { Supabase.toggleCommentLike(comment.id, activeCommentUid) }
                                    }
                                },
                                onReply = { authorName ->
                                    replyingToComment = comment to authorName
                                }
                            )
                            if (replies.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 26.dp, top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    replies.forEach { reply ->
                                        CommentRowWithActions(
                                            comment = reply,
                                            isReply = true,
                                            likeCount = commentLikeCounts[reply.id] ?: 0,
                                            isLiked = likedCommentIds[reply.id] == true,
                                            onToggleLike = {
                                                if (activeCommentUid.isNotBlank() && reply.id.isNotBlank() && !reply.id.startsWith("local_")) {
                                                    val wasLiked = likedCommentIds[reply.id] == true
                                                    likedCommentIds[reply.id] = !wasLiked
                                                    commentLikeCounts[reply.id] = ((commentLikeCounts[reply.id] ?: 0) + if (wasLiked) -1 else 1).coerceAtLeast(0)
                                                    scope.launch { Supabase.toggleCommentLike(reply.id, activeCommentUid) }
                                                }
                                            },
                                            onReply = { authorName ->
                                                replyingToComment = comment to authorName
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (replyingToComment != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Replying to ${replyingToComment!!.second}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close,
                                    contentDescription = "Cancel reply",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp).clickable { replyingToComment = null }
                                )
                            }
                        }
                    }

                    if (commentStatusMsg != null) {
                        Text(
                            text = commentStatusMsg!!,
                            color = if (commentIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newCommentText,
                            onValueChange = { newCommentText = it; commentStatusMsg = null },
                            placeholder = {
                                Text(
                                    if (replyingToComment != null) "Reply to ${replyingToComment!!.second}..."
                                    else stringResource(Res.string.write_comment)
                                )
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                            )
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (newCommentText.isNotBlank() && !isSendingComment) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(46.dp).clickable(enabled = newCommentText.isNotBlank() && !isSendingComment) {
                                // The database only accepts comments whose user_id matches the signed-in session.
                                val uid = Supabase.currentUserId()
                                    ?: currentUserId.ifBlank { GlobalState.currentUser.value?.id ?: "" }
                                if (uid.isBlank()) {
                                    commentIsError = true
                                    commentStatusMsg = "Please sign in to post a comment."
                                    return@clickable
                                }
                                val txt = newCommentText.trim()
                                val targetParentId = replyingToComment?.first?.id?.takeIf { it.isNotBlank() && !it.startsWith("local_") }
                                newCommentText = ""
                                replyingToComment = null
                                isSendingComment = true
                                commentStatusMsg = null
                                scope.launch {
                                    val res = Supabase.createComment(PostComment(postId = post.id, userId = uid, text = txt, parentId = targetParentId))
                                    if (res.isSuccess) {
                                        val refreshed = Supabase.fetchComments(post.id)
                                        commentsList = if (refreshed.isNotEmpty()) refreshed else commentsList + PostComment(
                                            id = "local_${com.nephclick.eyefield.utils.getCurrentTimeMillis()}",
                                            postId = post.id,
                                            userId = uid,
                                            text = txt,
                                            parentId = targetParentId
                                        )
                                        localCommentsCount = commentsList.size
                                        commentIsError = false
                                        commentStatusMsg = if (targetParentId != null) "Reply posted!" else "Comment posted!"
                                        onRefresh()
                                    } else {
                                        newCommentText = txt
                                        commentIsError = true
                                        val errDetail = res.exceptionOrNull()?.message?.take(90)
                                        commentStatusMsg = if (!errDetail.isNullOrBlank()) "Failed: $errDetail" else "Could not post comment. Please try again."
                                    }
                                    isSendingComment = false
                                }
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSendingComment) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                } else {
                                    Image(
                                        painterResource(Res.drawable.send),
                                        contentDescription = "Send",
                                        modifier = Modifier.size(20.dp),
                                        colorFilter = ColorFilter.tint(if (newCommentText.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Report Dialog
        if (showReportDialog) {
            val isFrRep = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
            val customLabel = if (isFrRep) "Autre" else "Custom"
            val reasons = if (isFrRep) {
                listOf(
                    "Harcèlement, intimidation ou discours haineux",
                    "Contenu sexuel ou nudité",
                    "Violence ou contenu choquant",
                    "Violation de la vie privée",
                    "Arnaque, phishing ou fraude financière",
                    "Spam ou désinformation",
                    customLabel
                )
            } else {
                listOf(
                    "Harassment, Bullying, or Hate Speech",
                    "Sexual Content or Nudity",
                    "Violence or Gore",
                    "Privacy Violation or Doxxing",
                    "Scam, Phishing, or Financial Fraud",
                    "Spam or Misinformation",
                    customLabel
                )
            }
            Dialog(onDismissRequest = { showReportDialog = false }) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(22.dp)) {
                        Text(
                            text = stringResource(Res.string.report_post),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Box {
                            OutlinedTextField(
                                value = reportReason.ifBlank { reasons.first() },
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                trailingIcon = {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.ChevronDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = { Text(stringResource(Res.string.reason)) }
                            )
                            // Transparent tap layer so tapping anywhere on the field opens the dropdown
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null
                                    ) { showReasonDropdown = true }
                            )
                            DropdownMenu(
                                expanded = showReasonDropdown,
                                onDismissRequest = { showReasonDropdown = false },
                                shape = RoundedCornerShape(14.dp),
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                reasons.forEach { r ->
                                    DropdownMenuItem(
                                        text = { Text(r, color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = { reportReason = r; showReasonDropdown = false }
                                    )
                                }
                            }
                        }
                        if (reportReason == customLabel) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = customReportReason,
                                onValueChange = { customReportReason = it },
                                placeholder = { Text(stringResource(Res.string.enter_custom_reason)) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { showReportDialog = false }) {
                                Text(
                                    text = stringResource(Res.string.cancel),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        Supabase.createReport(PostReport(
                                            postId = post.id,
                                            userId = currentUserId,
                                            reason = reportReason.ifBlank { reasons.first() },
                                            customReason = if (reportReason == customLabel) customReportReason else null
                                        ))
                                        showReportDialog = false
                                        reportReason = ""
                                        customReportReason = ""
                                        com.nephclick.eyefield.utils.GlobalState.hiddenPostIds.value = com.nephclick.eyefield.utils.GlobalState.hiddenPostIds.value + post.id
                                        onReported()
                                        com.nephclick.eyefield.ui.components.AppSnackbar.show(reportSentStr)
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f))
                            ) {
                                Text(
                                    text = stringResource(Res.string.report),
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen Reels/TikTok-style Vertical Pager (mixes both photos and videos seamlessly)
        if (showFullscreenViewer) {
            Dialog(
                onDismissRequest = { showFullscreenViewer = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                val startIndex = allPosts.indexOfFirst { it.id == post.id }.coerceAtLeast(0)
                val pagerState = androidx.compose.foundation.pager.rememberPagerState(
                    initialPage = startIndex,
                    pageCount = { allPosts.size }
                )
                androidx.compose.foundation.pager.VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                    beyondViewportPageCount = 1
                ) { page ->
                    val p = allPosts[page]
                    Box(modifier = Modifier.fillMaxSize()) {
                        FullscreenPostContent(
                            post = p,
                            currentUserId = currentUserId,
                            onRefresh = onRefresh,
                            onClose = { showFullscreenViewer = false }
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun FullscreenPostContent(post: Post, currentUserId: String, onRefresh: () -> Unit, onClose: () -> Unit) {
        val context = LocalPlatformContext()
        val navigator = LocalNavigator.current
        val scope = rememberCoroutineScope()
        var showComments by remember { mutableStateOf(false) }
        var showEmojiPicker by remember { mutableStateOf(false) }
        var commentsList by remember { mutableStateOf<List<PostComment>>(emptyList()) }
        var postProfile by remember { mutableStateOf<com.nephclick.eyefield.models.Profile?>(null) }
        // Live state for instant feedback (the post's own counts only refresh on reload)
        var fsApplauseCount by remember(post.id) { mutableStateOf(post.applauseCount) }
        var fsApplauded by remember(post.id) { mutableStateOf(false) }
        var fsEmojis by remember(post.id) { mutableStateOf<List<com.nephclick.eyefield.models.PostEmoji>>(emptyList()) }
        var fsEmojisCount by remember(post.id) { mutableStateOf(post.emojisCount) }
        LaunchedEffect(post.id, currentUserId) {
            try {
                fsApplauseCount = Supabase.getApplauseCount(post.id).toInt()
                fsApplauded = Supabase.hasApplauded(post.id, currentUserId)
                fsEmojis = Supabase.fetchEmojis(post.id)
                fsEmojisCount = fsEmojis.size
            } catch (_: Exception) {}
        }
        val toggleFsApplause: () -> Unit = {
            fsApplauded = !fsApplauded
            fsApplauseCount = (fsApplauseCount + if (fsApplauded) 1 else -1).coerceAtLeast(0)
            scope.launch { Supabase.toggleApplause(post.id, currentUserId) }
        }
        
        LaunchedEffect(post.userId) {
            try {
                postProfile = Supabase.fetchProfile(post.userId)
            } catch(e: Exception) {}
        }
        
        LaunchedEffect(showComments) {
            if (showComments) {
                try {
                    commentsList = Supabase.fetchComments(post.id)
                } catch(e: Exception) {}
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // Main content — clean fullscreen without description overlay, with HorizontalPager & Double-Tap Like
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            var showDoubleTapBurst by remember { mutableStateOf(false) }
            LaunchedEffect(showDoubleTapBurst) {
                if (showDoubleTapBurst) {
                    kotlinx.coroutines.delay(750)
                    showDoubleTapBurst = false
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 110.dp)
                    .pointerInput(post.id) {
                        detectTapGestures(
                            onDoubleTap = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                showDoubleTapBurst = true
                                // Double-tap only adds applause (never removes it), like a double-tap like
                                if (currentUserId.isNotBlank() && !fsApplauded) toggleFsApplause()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (post.mediaUrls.isNotEmpty()) {
                    val mediaPagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { post.mediaUrls.size })
                    androidx.compose.foundation.pager.HorizontalPager(
                        state = mediaPagerState,
                        modifier = Modifier.fillMaxSize()
                    ) { mIndex ->
                        val media = post.mediaUrls[mIndex]
                        val isVideo = media.url.endsWith(".mp4", ignoreCase = true) || media.type == "video"
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (isVideo) {
                                com.nephclick.eyefield.utils.VideoPlayer(
                                    url = media.url,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                var zoomScale by remember(media.url) { mutableStateOf(1f) }
                                var zoomOffset by remember(media.url) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                                var imgAspect by remember(media.url) { mutableStateOf(media.aspectRatio.coerceIn(0.45f, 2.2f)) }
                                var boxSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp)
                                        .aspectRatio(imgAspect, matchHeightConstraintsFirst = false)
                                        .clip(RoundedCornerShape(18.dp))
                                        .onSizeChanged { boxSize = it }
                                        .pointerInput(media.url) {
                                            // Only consume 2-finger pinch OR 1-finger pan while zoomed (>1x).
                                            // At 1x zoom, single-finger drags pass straight through so VerticalPager
                                            // scrolls effortlessly even from the dead center of the image!
                                            awaitEachGesture {
                                                awaitFirstDown(requireUnconsumed = false)
                                                do {
                                                    val event = awaitPointerEvent()
                                                    val pressedCount = event.changes.count { it.pressed }
                                                    if (pressedCount >= 2) {
                                                        val zoom = event.calculateZoom()
                                                        val pan = event.calculatePan()
                                                        val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                                        zoomScale = newScale
                                                        if (newScale > 1.02f) {
                                                            val maxX = (boxSize.width * (newScale - 1f)) / 2f
                                                            val maxY = (boxSize.height * (newScale - 1f)) / 2f
                                                            zoomOffset = androidx.compose.ui.geometry.Offset(
                                                                x = (zoomOffset.x + pan.x).coerceIn(-maxX, maxX),
                                                                y = (zoomOffset.y + pan.y).coerceIn(-maxY, maxY)
                                                            )
                                                        } else {
                                                            zoomOffset = androidx.compose.ui.geometry.Offset.Zero
                                                        }
                                                        event.changes.forEach { it.consume() }
                                                    } else if (pressedCount == 1 && zoomScale > 1.05f) {
                                                        val pan = event.calculatePan()
                                                        val maxX = (boxSize.width * (zoomScale - 1f)) / 2f
                                                        val maxY = (boxSize.height * (zoomScale - 1f)) / 2f
                                                        zoomOffset = androidx.compose.ui.geometry.Offset(
                                                            x = (zoomOffset.x + pan.x).coerceIn(-maxX, maxX),
                                                            y = (zoomOffset.y + pan.y).coerceIn(-maxY, maxY)
                                                        )
                                                        event.changes.forEach { it.consume() }
                                                    }
                                                } while (event.changes.any { it.pressed })
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = media.url,
                                        contentDescription = "Fullscreen media",
                                        contentScale = ContentScale.Fit,
                                        onSuccess = { state ->
                                            val s = state.painter.intrinsicSize
                                            if (s.width > 0f && s.height > 0f) {
                                                imgAspect = (s.width / s.height).coerceIn(0.45f, 2.2f)
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                scaleX = zoomScale
                                                scaleY = zoomScale
                                                translationX = zoomOffset.x
                                                translationY = zoomOffset.y
                                            }
                                    )
                                }
                            }
                        }
                    }
                    if (post.mediaUrls.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 52.dp, end = 64.dp)
                        ) {
                            Text(
                                text = "${mediaPagerState.currentPage + 1}/${post.mediaUrls.size}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                } else {
                    Text(post.content ?: "", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(24.dp))
                }

                if (showDoubleTapBurst) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.size(92.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = com.nephclick.eyefield.ui.components.AppIcons.Sparkles,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = Color(0xFFF4EE8A)
                            )
                        }
                    }
                }

                // Overlay user profile and name
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 48.dp, start = 16.dp)
                        .clickable {
                            onClose()
                            navigator?.push(ProfileScreen(post.userId))
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatar(avatarUrl = postProfile?.avatarUrl, name = postProfile?.displayName(), size = 40.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    val fsName = postProfile?.fullName
                    if (fsName != null) {
                        Text(fsName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    } else {
                        com.nephclick.eyefield.ui.components.SkeletonLine(width = 120.dp, height = 16.dp, onDark = true)
                    }
                }
            }

            // Horizontal action buttons
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.DarkGray).clickable {
                        if (currentUserId.isNotBlank()) showEmojiPicker = true else navigator?.push(LoginScreen())
                    }, contentAlignment = Alignment.Center) {
                        Image(painterResource(Res.drawable.happy), contentDescription = "Emoji", modifier = Modifier.size(24.dp))
                    }
                    DropdownMenu(expanded = showEmojiPicker, onDismissRequest = { showEmojiPicker = false }) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("❤️", "🔥", "👏", "😂", "😍", "😮", "🙌", "💯", "🎉", "👍", "✨", "🚀", "🤔", "😢", "🙏", "💎").forEach { emoji ->
                                Text(
                                    text = emoji,
                                    fontSize = 20.sp,
                                    modifier = Modifier.clickable {
                                        showEmojiPicker = false
                                        val mine = fsEmojis.firstOrNull { it.userId == currentUserId && it.emoji == emoji }
                                        fsEmojis = if (mine != null) fsEmojis - mine
                                            else fsEmojis + com.nephclick.eyefield.models.PostEmoji(postId = post.id, userId = currentUserId, emoji = emoji)
                                        fsEmojisCount = fsEmojis.size
                                        scope.launch { Supabase.toggleEmoji(post.id, currentUserId, emoji) }
                                    }
                                )
                            }
                        }
                    }
                    Text("$fsEmojisCount", color = Color.White, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.DarkGray).clickable {
                        if (currentUserId.isNotBlank()) showComments = true else navigator?.push(LoginScreen())
                    }, contentAlignment = Alignment.Center) {
                        Image(painterResource(Res.drawable.chat), contentDescription = "Comment", modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(Color.White))
                    }
                    Text("${post.commentsCount}", color = Color.White, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.DarkGray).clickable {
                        if (currentUserId.isNotBlank()) toggleFsApplause() else navigator?.push(LoginScreen())
                    }, contentAlignment = Alignment.Center) {
                        Image(painterResource(Res.drawable.applaud), contentDescription = "Applaud", modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(if (fsApplauded) Color(0xFFFFB74D) else Color.White))
                    }
                    Text("$fsApplauseCount", color = Color.White, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.DarkGray).clickable {
                        val shareUrl = "https://eyefield.com/post/${post.id}"
                        shareText(context, "Check out this echo: ${post.content ?: shareUrl}")
                    }, contentAlignment = Alignment.Center) {
                        Image(painterResource(Res.drawable.share), contentDescription = "Share", modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(Color.White))
                    }
                    Text("Share", color = Color.White, fontSize = 12.sp)
                }
                val canDeleteFs = com.nephclick.eyefield.utils.rememberCanModerate(post.userId)
                var showFsDeleteConfirm by remember { mutableStateOf(false) }
                var isFsDeleting by remember { mutableStateOf(false) }
                var fsDeleteError by remember { mutableStateOf<String?>(null) }
                val fsDeleteFailedStr = stringResource(Res.string.delete_failed)
                if (showFsDeleteConfirm) {
                    com.nephclick.eyefield.ui.components.ConfirmDeleteDialog(
                        title = stringResource(Res.string.delete_post),
                        message = stringResource(Res.string.delete_post_confirm),
                        isWorking = isFsDeleting,
                        errorMessage = fsDeleteError,
                        onConfirm = {
                            isFsDeleting = true
                            fsDeleteError = null
                            scope.launch {
                                val ok = Supabase.deletePost(post.id)
                                isFsDeleting = false
                                if (ok) {
                                    showFsDeleteConfirm = false
                                    GlobalState.hiddenPostIds.value = GlobalState.hiddenPostIds.value + post.id
                                    onClose()
                                    onRefresh()
                                } else fsDeleteError = fsDeleteFailedStr
                            }
                        },
                        onDismiss = { showFsDeleteConfirm = false; fsDeleteError = null }
                    )
                }
                if (canDeleteFs) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFEF4444)).clickable {
                            fsDeleteError = null
                            showFsDeleteConfirm = true
                        }, contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = com.nephclick.eyefield.ui.components.AppIcons.Trash,
                                contentDescription = stringResource(Res.string.delete_post),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(stringResource(Res.string.delete), color = Color(0xFFFF8A80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Close button
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 8.dp)) {
                androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
        
        // Comments Sheet inside Fullscreen (matching EyeField design language)
        if (showComments) {
            ModalBottomSheet(
                onDismissRequest = { showComments = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            ) {
                var newCommentText by remember { mutableStateOf("") }
                var isSendingComment by remember { mutableStateOf(false) }
                var commentStatusMsg by remember { mutableStateOf<String?>(null) }
                var commentIsError by remember { mutableStateOf(false) }
                var replyingToComment by remember { mutableStateOf<Pair<PostComment, String>?>(null) }
                val commentLikeCounts = remember { mutableStateMapOf<String, Int>() }
                val likedCommentIds = remember { mutableStateMapOf<String, Boolean>() }

                val activeCommentUid = Supabase.currentUserId()
                    ?: currentUserId.ifBlank { GlobalState.currentUser.value?.id ?: "" }

                LaunchedEffect(commentsList) {
                    val ids = commentsList.mapNotNull { it.id.takeIf { id -> id.isNotBlank() && !id.startsWith("local_") } }
                    if (ids.isNotEmpty()) {
                        val likes = Supabase.fetchCommentLikes(ids)
                        val grouped = likes.groupBy { it.commentId }
                        ids.forEach { cid ->
                            val list = grouped[cid].orEmpty()
                            commentLikeCounts[cid] = list.size
                            likedCommentIds[cid] = activeCommentUid.isNotBlank() && list.any { it.userId == activeCommentUid }
                        }
                    }
                }

                val topLevelComments = remember(commentsList) {
                    val validIds = commentsList.map { it.id }.toSet()
                    commentsList.filter { it.parentId.isNullOrBlank() || it.parentId !in validIds }
                }
                val repliesByParent = remember(commentsList) {
                    commentsList.filter { !it.parentId.isNullOrBlank() }.groupBy { it.parentId!! }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(Res.string.comments),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) {
                                Text(
                                    text = "${commentsList.size}",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        IconButton(onClick = { showComments = false }) {
                            Icon(
                                imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        if (commentsList.isEmpty()) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(Res.string.no_comments_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(topLevelComments, key = { it.id.ifBlank { "${it.userId}_${it.text}_${it.createdAt}" } }) { comment ->
                            val replies = repliesByParent[comment.id].orEmpty()
                            CommentRowWithActions(
                                comment = comment,
                                isReply = false,
                                likeCount = commentLikeCounts[comment.id] ?: 0,
                                isLiked = likedCommentIds[comment.id] == true,
                                onToggleLike = {
                                    if (activeCommentUid.isNotBlank() && comment.id.isNotBlank() && !comment.id.startsWith("local_")) {
                                        val wasLiked = likedCommentIds[comment.id] == true
                                        likedCommentIds[comment.id] = !wasLiked
                                        commentLikeCounts[comment.id] = ((commentLikeCounts[comment.id] ?: 0) + if (wasLiked) -1 else 1).coerceAtLeast(0)
                                        scope.launch { Supabase.toggleCommentLike(comment.id, activeCommentUid) }
                                    }
                                },
                                onReply = { authorName ->
                                    replyingToComment = comment to authorName
                                }
                            )
                            if (replies.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 26.dp, top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    replies.forEach { reply ->
                                        CommentRowWithActions(
                                            comment = reply,
                                            isReply = true,
                                            likeCount = commentLikeCounts[reply.id] ?: 0,
                                            isLiked = likedCommentIds[reply.id] == true,
                                            onToggleLike = {
                                                if (activeCommentUid.isNotBlank() && reply.id.isNotBlank() && !reply.id.startsWith("local_")) {
                                                    val wasLiked = likedCommentIds[reply.id] == true
                                                    likedCommentIds[reply.id] = !wasLiked
                                                    commentLikeCounts[reply.id] = ((commentLikeCounts[reply.id] ?: 0) + if (wasLiked) -1 else 1).coerceAtLeast(0)
                                                    scope.launch { Supabase.toggleCommentLike(reply.id, activeCommentUid) }
                                                }
                                            },
                                            onReply = { authorName ->
                                                replyingToComment = comment to authorName
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (replyingToComment != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Replying to ${replyingToComment!!.second}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = com.nephclick.eyefield.ui.components.AppIcons.Close,
                                    contentDescription = "Cancel reply",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp).clickable { replyingToComment = null }
                                )
                            }
                        }
                    }

                    if (commentStatusMsg != null) {
                        Text(
                            text = commentStatusMsg!!,
                            color = if (commentIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newCommentText,
                            onValueChange = { newCommentText = it; commentStatusMsg = null },
                            placeholder = {
                                Text(
                                    if (replyingToComment != null) "Reply to ${replyingToComment!!.second}..."
                                    else stringResource(Res.string.write_comment)
                                )
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp)
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (newCommentText.isNotBlank() && !isSendingComment) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(46.dp).clickable(enabled = newCommentText.isNotBlank() && !isSendingComment) {
                                // The database only accepts comments whose user_id matches the signed-in session.
                                val uid = Supabase.currentUserId()
                                    ?: currentUserId.ifBlank { GlobalState.currentUser.value?.id ?: "" }
                                if (uid.isBlank()) {
                                    commentIsError = true
                                    commentStatusMsg = "Please sign in to post a comment."
                                    return@clickable
                                }
                                val txt = newCommentText.trim()
                                val targetParentId = replyingToComment?.first?.id?.takeIf { it.isNotBlank() && !it.startsWith("local_") }
                                newCommentText = ""
                                replyingToComment = null
                                isSendingComment = true
                                commentStatusMsg = null
                                scope.launch {
                                    val res = Supabase.createComment(PostComment(postId = post.id, userId = uid, text = txt, parentId = targetParentId))
                                    if (res.isSuccess) {
                                        val refreshed = Supabase.fetchComments(post.id)
                                        commentsList = if (refreshed.isNotEmpty()) refreshed else commentsList + PostComment(
                                            id = "local_${com.nephclick.eyefield.utils.getCurrentTimeMillis()}",
                                            postId = post.id,
                                            userId = uid,
                                            text = txt,
                                            parentId = targetParentId
                                        )
                                        commentIsError = false
                                        commentStatusMsg = if (targetParentId != null) "Reply posted!" else "Comment posted!"
                                        onRefresh()
                                    } else {
                                        newCommentText = txt
                                        commentIsError = true
                                        val errDetail = res.exceptionOrNull()?.message?.take(90)
                                        commentStatusMsg = if (!errDetail.isNullOrBlank()) "Failed: $errDetail" else "Could not post comment. Please try again."
                                    }
                                    isSendingComment = false
                                }
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSendingComment) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                } else {
                                    Image(
                                        painterResource(Res.drawable.send),
                                        contentDescription = "Send",
                                        modifier = Modifier.size(20.dp),
                                        colorFilter = ColorFilter.tint(if (newCommentText.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun InteractionIcon(
        iconRes: org.jetbrains.compose.resources.DrawableResource,
        count: String,
        active: Boolean = false,
        onClick: () -> Unit = {}
    ) {
        // Highlighted when the user has applauded / reacted, so the tap visibly does something
        val tint = if (active) MaterialTheme.colorScheme.primary else Color.Gray
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.clickable { onClick() }.padding(4.dp)) {
            Image(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
            Text(count, style = MaterialTheme.typography.labelMedium, color = tint, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
        }
    }

    @Composable
    private fun CommentRowWithActions(
        comment: PostComment,
        isReply: Boolean,
        likeCount: Int,
        isLiked: Boolean,
        onToggleLike: () -> Unit,
        onReply: (String) -> Unit
    ) {
        var userProfile by remember(comment.userId) { mutableStateOf(Supabase.getCachedProfile(comment.userId)) }
        LaunchedEffect(comment.userId) {
            try {
                val fresh = Supabase.fetchProfile(comment.userId)
                if (fresh != null) userProfile = fresh
            } catch (_: Exception) {}
        }
        val authorName = userProfile?.displayName() ?: "@${userProfile?.username ?: "user"}"
        Surface(
            shape = RoundedCornerShape(if (isReply) 14.dp else 16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isReply) 0.42f else 0.58f),
            border = if (isReply) androidx.compose.foundation.BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant) else null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(if (isReply) 8.dp else 10.dp), verticalAlignment = Alignment.Top) {
                UserAvatar(
                    avatarUrl = userProfile?.avatarUrl,
                    name = userProfile?.displayName() ?: userProfile?.username,
                    size = if (isReply) 26.dp else 34.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = authorName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!comment.createdAt.isNullOrBlank()) {
                            Text(
                                text = com.nephclick.eyefield.utils.formatIsoToLocalDisplay(comment.createdAt, relative = true),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = comment.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleLike() }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isLiked) "♥" else "♡",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isLiked) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (likeCount > 0) "$likeCount" else "Like",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isLiked) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isLiked) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = stringResource(Res.string.reply),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onReply(authorName) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
expect fun LocalPlatformContext(): Any?

/** R2 public URLs keep the upload extension; also tolerate query strings. */
internal fun isVideoUrl(url: String): Boolean {
    val clean = url.substringBefore('?').lowercase()
    return clean.endsWith(".mp4") || clean.endsWith(".mov") || clean.endsWith(".webm") || clean.endsWith(".m4v")
}
