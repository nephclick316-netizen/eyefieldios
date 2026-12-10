package com.nephclick.eyefield.ui.main

import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import com.nephclick.eyefield.ui.adaptive.rememberAdaptive
import androidx.compose.ui.unit.Dp
import cafe.adriel.voyager.navigator.currentOrThrow
import com.nephclick.eyefield.ui.auth.LoginScreen
import com.nephclick.eyefield.ui.home.CascadeaScreen
import com.nephclick.eyefield.ui.profile.ProfileScreen
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.*
import org.jetbrains.compose.resources.painterResource
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.ui.chat.ChatsScreen
import io.github.jan.supabase.auth.auth
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.offset
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.launch
class MainScreen : Screen {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        var selectedTab by rememberSaveable { mutableStateOf(2) } // Default to Cascadea (index 2)
        val sessionStatus by Supabase.client.auth.sessionStatus.collectAsState(SessionStatus.Initializing)
        // Still signed in while offline (login token waiting to be renewed), not only when Authenticated
        val isLoggedIn = remember(sessionStatus) { Supabase.isSignedIn() }

        LaunchedEffect(isLoggedIn) {
            // Qualified App Visit Tracker: only logs a visit after >= 60 continuous seconds in the app
            launch {
                kotlinx.coroutines.delay(60_000L)
                val uid = Supabase.currentUserId()
                val visitKey = "eyefield_has_visited_${uid ?: "guest"}"
                val isReturning = com.nephclick.eyefield.utils.PersistentCache.getString(visitKey) == "true"
                com.nephclick.eyefield.utils.PersistentCache.saveString(visitKey, "true")
                try {
                    Supabase.recordAppVisit(userId = uid, isReturning = isReturning, durationSeconds = 60)
                } catch (_: Exception) {}
            }
            if (isLoggedIn) {
                val currentUserId = Supabase.currentUserId()
                if (currentUserId != null) {
                    launch {
                        while (true) {
                            try {
                                Supabase.updateLastSeen(currentUserId)
                            } catch (e: Exception) {
                                println("Heartbeat error: ${e.message}")
                            }
                            kotlinx.coroutines.delay(60000) // Update every 60 seconds
                        }
                    }
                }
            }
        }

        // Tapped a notification on the status bar: go to Echoes, which opens its notifications panel
        val openNotificationsRequest by com.nephclick.eyefield.utils.GlobalState.openNotificationsRequest
        LaunchedEffect(openNotificationsRequest) {
            if (openNotificationsRequest) selectedTab = 0
        }

        val adaptive = rememberAdaptive()
        val useRail = !adaptive.isCompact
        val orange = Color(0xFFFF9800)

        val onTabClick: (Int) -> Unit = { index ->
            val requiresLogin = index == 1 || index == 3 || index == 4
            if (requiresLogin && !isLoggedIn) navigator.push(LoginScreen()) else selectedTab = index
        }

        @Composable
        fun tabLabel(index: Int): String = when (index) {
            0 -> stringResource(Res.string.echoes)
            1 -> stringResource(Res.string.chats)
            2 -> stringResource(Res.string.cascadea)
            3 -> stringResource(Res.string.calls)
            else -> stringResource(Res.string.profile)
        }

        @Composable
        fun tabIcon(index: Int) {
            val selected = selectedTab == index
            val tint = when {
                selected && index == 2 -> orange
                selected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            if (index == 2) {
                val infiniteTransition = rememberInfiniteTransition()
                val dy by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = if (selected) -10f else 0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(400, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    )
                )
                Image(painterResource(Res.drawable.running), contentDescription = tabLabel(2), modifier = Modifier.size(24.dp).offset(y = dy.dp), colorFilter = ColorFilter.tint(tint))
            } else {
                val icon = when (index) {
                    0 -> Res.drawable.smile
                    1 -> Res.drawable.messenger
                    3 -> Res.drawable.telephone
                    else -> Res.drawable.person
                }
                Image(painterResource(icon), contentDescription = tabLabel(index), modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(tint))
            }
        }

        @Composable
        fun labelStyle(index: Int) =
            if (index == 2) MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.labelSmall

        @Composable
        fun TabContent(modifier: Modifier) {
            // List-style tabs get a readable width on tablets; Cascadea manages its own wide grid.
            val maxWidth = if (selectedTab == 2) Dp.Infinity else 840.dp
            Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
                Box(modifier = Modifier.widthIn(max = maxWidth).fillMaxSize()) {
                    when (selectedTab) {
                        0 -> com.nephclick.eyefield.ui.home.EchoesScreen().Content()
                        1 -> ChatsScreen().Content()
                        2 -> CascadeaScreen().Content()
                        3 -> com.nephclick.eyefield.ui.calls.CallsScreen().Content()
                        4 -> ProfileScreen().Content()
                    }
                }
            }
        }

        Scaffold(
            bottomBar = {
                if (!useRail) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ) {
                            for (index in 0..4) {
                                val accent = if (index == 2) orange else MaterialTheme.colorScheme.primary
                                NavigationBarItem(
                                    selected = selectedTab == index,
                                    onClick = { onTabClick(index) },
                                    icon = { tabIcon(index) },
                                    label = { Text(tabLabel(index), style = labelStyle(index), maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(selectedIconColor = accent, selectedTextColor = accent)
                                )
                            }
                        }
                    }
                }
            }
        ) { paddingValues ->
            // Consume the insets here so each tab's own Scaffold / statusBarsPadding doesn't add them again.
            Row(modifier = Modifier.fillMaxSize().padding(paddingValues).consumeWindowInsets(paddingValues)) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.weight(1f))
                        for (index in 0..4) {
                            val accent = if (index == 2) orange else MaterialTheme.colorScheme.primary
                            NavigationRailItem(
                                selected = selectedTab == index,
                                onClick = { onTabClick(index) },
                                icon = { tabIcon(index) },
                                label = { Text(tabLabel(index), style = labelStyle(index), maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(selectedIconColor = accent, selectedTextColor = accent)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                TabContent(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}
