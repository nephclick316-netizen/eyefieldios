package com.nephclick.eyefield.ui.admin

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.*
import com.nephclick.eyefield.ui.profile.ProfileScreen
import org.jetbrains.compose.resources.stringResource
import eyefield.sharedui.generated.resources.*
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import io.github.jan.supabase.auth.auth

class AdminDashboardScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val isAdmin = com.nephclick.eyefield.utils.rememberIsAdmin()
        if (!isAdmin) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(Res.string.admin_dashboard)) },
                        navigationIcon = { IconButton(onClick = { navigator.pop() }) { Icon(com.nephclick.eyefield.ui.components.AppIcons.ArrowBack, contentDescription = "Back") } }
                    )
                }
            ) { pv ->
                Box(modifier = Modifier.fillMaxSize().padding(pv), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.admin_access_denied), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }
            return
        }
        val coroutineScope = rememberCoroutineScope()
        var selectedTab by remember { mutableStateOf(0) }
        val tabs = listOf(
            stringResource(Res.string.admin_reports),
            stringResource(Res.string.admin_users),
            stringResource(Res.string.admin_statistics),
            stringResource(Res.string.admin_promo_card),
            "Content & Market",
            "Kope Leads",
            "App Controls",
            stringResource(Res.string.admin_api_keys)
        )

        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        title = { Text(stringResource(Res.string.admin_dashboard), fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            IconButton(onClick = { navigator.pop() }) {
                                androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.ArrowBack, contentDescription = "Back")
                            }
                        }
                    )
                    ScrollableTabRow(
                        selectedTabIndex = selectedTab,
                        edgePadding = 16.dp,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        tabs.forEachIndexed { index, title ->
                            Tab(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                text = { Text(title) }
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                when (selectedTab) {
                    0 -> ReportsTab()
                    1 -> UsersTab()
                    2 -> StatisticsTab()
                    3 -> PromoCardTab()
                    4 -> ContentManagerTab()
                    5 -> KopeLeadsTab()
                    6 -> AppControlsTab()
                    7 -> ApiKeysTab()
                }
            }
        }
    }

    @Composable
    private fun ReportsTab() {
        var postReports by remember { mutableStateOf<List<PostReport>>(emptyList()) }
        var userReports by remember { mutableStateOf<List<UserReport>>(emptyList()) }
        var productReports by remember { mutableStateOf<List<ProductReport>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }
        var adminUploadProgress by remember { mutableStateOf(0f) }

        LaunchedEffect(Unit) {
            postReports = Supabase.fetchPostReports()
            userReports = Supabase.fetchUserReports()
            productReports = Supabase.fetchProductReports()
            isLoading = false
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                Text(stringResource(Res.string.admin_post_reports), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (postReports.isEmpty()) {
                item { Text(stringResource(Res.string.admin_no_post_reports), color = Color.Gray); Spacer(modifier = Modifier.height(16.dp)) }
            } else {
                items(postReports) { report ->
                    PostReportItem(report)
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                Text(stringResource(Res.string.admin_product_reports), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (productReports.isEmpty()) {
                item { Text(stringResource(Res.string.admin_no_product_reports), color = Color.Gray); Spacer(modifier = Modifier.height(16.dp)) }
            } else {
                items(productReports) { report ->
                    ProductReportItem(report)
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                Text(stringResource(Res.string.admin_user_reports), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (userReports.isEmpty()) {
                item { Text(stringResource(Res.string.admin_no_user_reports), color = Color.Gray); Spacer(modifier = Modifier.height(16.dp)) }
            } else {
                items(userReports) { report ->
                    UserReportItem(report)
                }
            }
        }
    }

    @Composable
    private fun PostReportItem(report: PostReport) {
        val navigator = LocalNavigator.currentOrThrow
        var post by remember { mutableStateOf<Post?>(null) }
        var reporter by remember { mutableStateOf<Profile?>(null) }

        LaunchedEffect(report) {
            // Assume we have a way to fetch a single post or we filter from all posts
            val allPosts = Supabase.fetchPosts()
            post = allPosts.find { it.id == report.postId }
            reporter = Supabase.fetchProfile(report.userId)
        }

        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Reason: ${report.reason}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                if (!report.customReason.isNullOrBlank()) {
                    Text("Custom: ${report.customReason}", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Reported by: ${reporter?.fullName ?: "Loading..."}", modifier = Modifier.clickable {
                    if (reporter != null) navigator.push(ProfileScreen(reporter!!.id))
                }, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(8.dp))
                if (post != null) {
                    Text("${stringResource(Res.string.admin_post_caption)}${post?.content ?: stringResource(Res.string.admin_no_caption)}", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(stringResource(Res.string.admin_loading_post_details), color = Color.Gray)
                }
            }
        }
    }

    @Composable
    private fun ProductReportItem(report: ProductReport) {
        val navigator = LocalNavigator.currentOrThrow
        var product by remember { mutableStateOf<Product?>(null) }
        var reporter by remember { mutableStateOf<Profile?>(null) }

        LaunchedEffect(report) {
            product = Supabase.fetchProductDetails(report.productId)
            reporter = Supabase.fetchProfile(report.reporterId)
        }

        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("${stringResource(Res.string.admin_reason)}${report.reason}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                if (!report.customReason.isNullOrBlank()) {
                    Text("${stringResource(Res.string.admin_custom)}${report.customReason}", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("${stringResource(Res.string.admin_reported_by)}${reporter?.fullName ?: stringResource(Res.string.admin_loading)}", modifier = Modifier.clickable {
                    if (reporter != null) navigator.push(ProfileScreen(reporter!!.id))
                }, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(8.dp))
                if (product != null) {
                    Text("${stringResource(Res.string.admin_product_name)}${product?.name}", fontWeight = FontWeight.Bold)
                    Text("${stringResource(Res.string.admin_product_caption)}${product?.description ?: stringResource(Res.string.admin_no_description)}", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(stringResource(Res.string.admin_loading_product_details), color = Color.Gray)
                }
            }
        }
    }

    @Composable
    private fun UserReportItem(report: UserReport) {
        val navigator = LocalNavigator.currentOrThrow
        var reportedUser by remember { mutableStateOf<Profile?>(null) }
        var reporter by remember { mutableStateOf<Profile?>(null) }

        LaunchedEffect(report) {
            reportedUser = Supabase.fetchProfile(report.reportedUserId)
            reporter = Supabase.fetchProfile(report.reporterId)
        }

        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("${stringResource(Res.string.admin_reason)}${report.reason}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                if (!report.customReason.isNullOrBlank()) {
                    Text("${stringResource(Res.string.admin_custom)}${report.customReason}", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("${stringResource(Res.string.admin_reported_by)}${reporter?.fullName ?: stringResource(Res.string.admin_loading)}", modifier = Modifier.clickable {
                    if (reporter != null) navigator.push(ProfileScreen(reporter!!.id))
                }, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(8.dp))
                Text("${stringResource(Res.string.admin_reported_user)}${reportedUser?.fullName ?: stringResource(Res.string.admin_loading)}", modifier = Modifier.clickable {
                    if (reportedUser != null) navigator.push(ProfileScreen(reportedUser!!.id))
                }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    @Composable
    private fun UsersTab() {
        var users by remember { mutableStateOf<List<Profile>>(emptyList()) }
        var appeals by remember { mutableStateOf<List<com.nephclick.eyefield.models.SuspensionAppeal>>(emptyList()) }
        var searchQuery by remember { mutableStateOf("") }
        var badgeTargetUser by remember { mutableStateOf<Profile?>(null) }
        var suspendTargetUser by remember { mutableStateOf<Profile?>(null) }
        var isLoading by remember { mutableStateOf(true) }
        val coroutineScope = rememberCoroutineScope()
        val navigator = LocalNavigator.currentOrThrow

        LaunchedEffect(Unit) {
            users = Supabase.fetchAllProfiles()
            appeals = Supabase.fetchSuspensionAppeals()
            isLoading = false
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        // Suspend User with Reason Dropdown Dialog
        suspendTargetUser?.let { target ->
            val isFrAdmin = com.nephclick.eyefield.utils.GlobalState.currentLanguage.value == "fr"
            val customOpt = if (isFrAdmin) "Raison personnalisée" else "Custom Reason"
            val suspensionReasons = if (isFrAdmin) {
                listOf(
                    "Harcèlement, intimidation ou discours haineux",
                    "Fraude, arnaque ou fausses annonces",
                    "Spam, activité automatisée ou usurpation d'identité",
                    "Contenu inapproprié, explicite ou violent",
                    "Violation de la vie privée (doxxing)",
                    "Compte mineur (moins de 18 ans)",
                    "Violations répétées des conditions d'utilisation",
                    "Activité suspecte ou compte compromis",
                    customOpt
                )
            } else {
                listOf(
                    "Harassment, Bullying, or Hate Speech",
                    "Fraud, Scam, or Fake Marketplace Listings",
                    "Spam, Bot Activity, or Impersonation",
                    "Inappropriate, Explicit, or Violent Content",
                    "Privacy Violation or Sharing Personal Info",
                    "Underage Account (Under 18 Policy Violation)",
                    "Repeated Terms of Service Violations",
                    "Suspicious or Compromised Account Activity",
                    customOpt
                )
            }
            var selectedReason by remember(target.id) { mutableStateOf(suspensionReasons.first()) }
            var showReasonMenu by remember(target.id) { mutableStateOf(false) }
            var customDetails by remember(target.id) { mutableStateOf("") }
            var isWorking by remember(target.id) { mutableStateOf(false) }

            AlertDialog(
                onDismissRequest = { if (!isWorking) suspendTargetUser = null },
                title = {
                    Text(
                        text = if (isFrAdmin) "Suspendre ${target.fullName ?: target.email}" else "Suspend ${target.fullName ?: target.email}",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = if (isFrAdmin) {
                                "Sélectionnez la raison de la suspension. L'utilisateur recevra une notification avec cette raison et pourra demander une révision."
                            } else {
                                "Select why this account is being suspended. The user will receive a notification with this reason and can request a review."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box {
                            OutlinedTextField(
                                value = selectedReason,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(if (isFrAdmin) "Raison de la suspension" else "Suspension Reason") },
                                trailingIcon = {
                                    Icon(
                                        imageVector = com.nephclick.eyefield.ui.components.AppIcons.ChevronDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showReasonMenu = true }
                            )
                            DropdownMenu(
                                expanded = showReasonMenu,
                                onDismissRequest = { showReasonMenu = false }
                            ) {
                                suspensionReasons.forEach { reason ->
                                    DropdownMenuItem(
                                        text = { Text(reason) },
                                        onClick = {
                                            selectedReason = reason
                                            showReasonMenu = false
                                        }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = customDetails,
                            onValueChange = { customDetails = it },
                            label = {
                                Text(
                                    if (selectedReason == customOpt) {
                                        if (isFrAdmin) "Décrivez la raison" else "Describe the reason"
                                    } else {
                                        if (isFrAdmin) "Note supplémentaire (optionnel)" else "Additional note (optional)"
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !isWorking && (selectedReason != customOpt || customDetails.isNotBlank()),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        onClick = {
                            isWorking = true
                            coroutineScope.launch {
                                val finalReason = if (selectedReason == customOpt) customDetails.trim() else selectedReason
                                val extraNote = if (selectedReason == customOpt) null else customDetails.trim().takeIf { it.isNotBlank() }
                                Supabase.suspendUserWithReason(target.id, finalReason, extraNote)
                                users = Supabase.fetchAllProfiles()
                                isWorking = false
                                suspendTargetUser = null
                            }
                        }
                    ) {
                        Text(if (isFrAdmin) "Suspendre" else "Suspend", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { if (!isWorking) suspendTargetUser = null }) {
                        Text(stringResource(Res.string.cancel))
                    }
                }
            )
        }

        val filteredUsers = remember(users, searchQuery) {
            val q = searchQuery.trim()
            if (q.isBlank()) users
            else users.filter {
                (it.fullName ?: "").contains(q, true) ||
                    (it.username ?: "").contains(q, true) ||
                    it.email.contains(q, true)
            }
        }

        if (badgeTargetUser != null) {
            val target = badgeTargetUser!!
            AlertDialog(
                onDismissRequest = { badgeTargetUser = null },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                title = { Text("Assign Badge — ${target.displayName()}", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.nephclick.eyefield.ui.components.EyeFieldBadges.forEach { spec ->
                            val isCurrent = target.badge.equals(spec.id, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isCurrent) spec.color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                                border = androidx.compose.foundation.BorderStroke(
                                    if (isCurrent) 1.5.dp else 0.5.dp,
                                    if (isCurrent) spec.color else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    badgeTargetUser = null
                                    coroutineScope.launch {
                                        Supabase.updateUserBadge(target.id, spec.id)
                                        users = Supabase.fetchAllProfiles()
                                    }
                                }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("${spec.symbol}  ${spec.label}", fontWeight = FontWeight.Bold, color = spec.color)
                                    Text(spec.privilegeSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (!target.badge.isNullOrBlank()) {
                            TextButton(
                                onClick = {
                                    badgeTargetUser = null
                                    coroutineScope.launch {
                                        Supabase.updateUserBadge(target.id, null)
                                        users = Supabase.fetchAllProfiles()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Remove Badge", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { badgeTargetUser = null }) { Text(stringResource(Res.string.cancel)) }
                }
            )
        }

        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search users by name, @username, or email...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val pendingAppeals = appeals.filter { it.status == "pending" }
                if (pendingAppeals.isNotEmpty()) {
                    item(key = "pending_appeals_header") {
                        Text(
                            text = "Pending Suspension Appeals (${pendingAppeals.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                        )
                    }
                    items(pendingAppeals, key = { "appeal_${it.id}" }) { appeal ->
                        val appealUser = users.firstOrNull { it.id == appeal.userId }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = appealUser?.fullName ?: appealUser?.email ?: appeal.userId.take(8),
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = appeal.appealCategory,
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                if (!appeal.suspensionReason.isNullOrBlank()) {
                                    Text(
                                        text = "Original reason: ${appeal.suspensionReason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "\"${appeal.message}\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                Supabase.resolveSuspensionAppeal(appeal.id, appeal.userId, approve = false)
                                                appeals = Supabase.fetchSuspensionAppeals()
                                            }
                                        }
                                    ) {
                                        Text("Reject", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Button(
                                        onClick = {
                                            coroutineScope.launch {
                                                Supabase.resolveSuspensionAppeal(appeal.id, appeal.userId, approve = true)
                                                users = Supabase.fetchAllProfiles()
                                                appeals = Supabase.fetchSuspensionAppeals()
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Approve & Unsuspend", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                                    }
                                }
                            }
                        }
                    }
                    item(key = "appeals_divider") {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    }
                }
                items(filteredUsers, key = { it.id }) { user ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Row(modifier = Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).clickable { navigator.push(ProfileScreen(user.id)) }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(user.fullName ?: stringResource(Res.string.admin_unknown_user), fontWeight = FontWeight.Bold)
                                    com.nephclick.eyefield.ui.components.UserBadgeChip(badge = user.badge, showLabel = true)
                                }
                                Text(user.email, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                Text(
                                    "${stringResource(Res.string.admin_status)}${user.status.replaceFirstChar { it.uppercase() }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (user.status == "suspended") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                                if (user.status == "suspended" && !user.suspensionReason.isNullOrBlank()) {
                                    Text(
                                        text = "Reason: ${user.suspensionReason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(
                                    onClick = { badgeTargetUser = user },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(if (user.badge.isNullOrBlank()) "Give Badge" else "Edit Badge", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(
                                        onClick = {
                                            if (user.status == "suspended") {
                                                coroutineScope.launch {
                                                    Supabase.updateUserStatus(user.id, "active")
                                                    users = Supabase.fetchAllProfiles()
                                                }
                                            } else {
                                                suspendTargetUser = user
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            if (user.status == "suspended") stringResource(Res.string.admin_unsuspend) else stringResource(Res.string.admin_suspend),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                Supabase.deleteProfile(user.id)
                                                users = Supabase.fetchAllProfiles()
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(stringResource(Res.string.admin_delete), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StatisticsTab() {
        var allUsers by remember { mutableStateOf<List<Profile>>(emptyList()) }
        var postsCount by remember { mutableStateOf(0) }
        var productsCount by remember { mutableStateOf(0) }
        var visits by remember { mutableStateOf<List<AppVisit>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
            allUsers = Supabase.fetchAllProfiles()
            postsCount = Supabase.fetchPosts().size
            productsCount = Supabase.fetchProducts().size
            visits = Supabase.fetchAppVisits()
            isLoading = false
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
        val oneDayMs = 86_400_000L
        val sevenDaysMs = 7L * oneDayMs

        val usersCount = allUsers.size
        val badgedUsersCount = allUsers.count { !it.badge.isNullOrBlank() }
        val newUsers7d = allUsers.count {
            val ms = com.nephclick.eyefield.utils.parseIsoToEpochMillis(it.createdAt)
            ms > 0L && (nowMs - ms) <= sevenDaysMs
        }
        val qualifiedVisits = visits.filter { it.durationSeconds >= 60 }
        val visitsToday = qualifiedVisits.count {
            val ms = com.nephclick.eyefield.utils.parseIsoToEpochMillis(it.createdAt)
            ms > 0L && (nowMs - ms) <= oneDayMs
        }
        val returningVisits = qualifiedVisits.count { it.isReturning }
        val returningUniqueUsers = qualifiedVisits.filter { it.isReturning }.mapNotNull { it.userId }.distinct().size
        val firstTimeVisits = qualifiedVisits.count { !it.isReturning }
        val maxCount = maxOf(usersCount, postsCount, productsCount, qualifiedVisits.size, 1)

        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text(stringResource(Res.string.admin_app_statistics), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Only sessions ≥ 1 minute in the app are counted as qualified visits.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Visit & Retention KPI Grid
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatKpiCard("Qualified Visits", "${qualifiedVisits.size}", "≥ 1 min total", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatKpiCard("Visits Today", "$visitsToday", "Last 24 hours", Color(0xFF10B981), Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatKpiCard("Returning Users", "$returningUniqueUsers", "$returningVisits return visits", Color(0xFF8B5CF6), Modifier.weight(1f))
                    StatKpiCard("New Users (7d)", "$newUsers7d", "$firstTimeVisits 1st-time visits", Color(0xFFFF9800), Modifier.weight(1f))
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatBar("Total Users", usersCount, maxCount, MaterialTheme.colorScheme.primary)
                    StatBar("Qualified Visits (≥1m)", qualifiedVisits.size, maxCount, Color(0xFF10B981))
                    StatBar("Returning Visits (≥1m)", returningVisits, maxCount, Color(0xFF8B5CF6))
                    StatBar("Echoes Posts", postsCount, maxCount, MaterialTheme.colorScheme.secondary)
                    StatBar("Cascadea Products", productsCount, maxCount, Color(0xFFFF9800))
                }
            }

            item {
                Text(stringResource(Res.string.admin_detailed_metrics), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${stringResource(Res.string.admin_total_users)}$usersCount", fontWeight = FontWeight.Bold)
                        Text("Badged / Verified Users: $badgedUsersCount", fontWeight = FontWeight.SemiBold)
                        Text("New Users (Last 7 Days): $newUsers7d", fontWeight = FontWeight.SemiBold)
                        Text("Returning Users (≥1 min): $returningUniqueUsers ($returningVisits sessions)", fontWeight = FontWeight.SemiBold)
                        Text("${stringResource(Res.string.admin_total_echoes)}$postsCount", fontWeight = FontWeight.Bold)
                        Text("${stringResource(Res.string.admin_total_products)}$productsCount", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    @Composable
    private fun StatKpiCard(title: String, value: String, subtitle: String, accent: Color, modifier: Modifier = Modifier) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = accent.copy(alpha = 0.10f),
            border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
            modifier = modifier
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black), color = accent)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun StatBar(label: String, count: Int, maxCount: Int, color: Color) {
        val fraction = count.toFloat() / maxCount.toFloat()
        Column(modifier = Modifier.fillMaxWidth()) {
            Text("$label: $count", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Box(modifier = Modifier.fillMaxWidth().height(24.dp).background(Color.LightGray, RoundedCornerShape(12.dp))) {
                Box(modifier = Modifier.fillMaxWidth(fraction).height(24.dp).background(color, RoundedCornerShape(12.dp)))
            }
        }
    }

    @Composable
    private fun PromoCardTab() {
        var productSearchQuery by remember { mutableStateOf("") }
        var allProducts by remember { mutableStateOf<List<Product>>(emptyList()) }
        var sellerNamesById by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        val selectedProducts = remember { mutableStateListOf<Product>() }
        var campaignTitle by remember { mutableStateOf("") }
        // Duration in hours (0 = Permanent / No auto-delete)
        var selectedDurationHours by remember { mutableStateOf(24) }
        val durationOptions = listOf(6 to "6h", 12 to "12h", 24 to "24h", 72 to "3 Days", 168 to "7 Days", 720 to "30 Days", 0 to "No Limit")

        var promoteToEndocard by remember { mutableStateOf(true) }
        var promoteToCascadeaBanner by remember { mutableStateOf(true) }
        var promoteToLimitedOffer by remember { mutableStateOf(true) }
        var tapDestination by remember { mutableStateOf("product") } // "product" or "profile"

        var imageUrl by remember { mutableStateOf("") }
        var country by remember { mutableStateOf("Global") }
        var showToast by remember { mutableStateOf(false) }
        val coroutineScope = rememberCoroutineScope()
        var selectedImageBytes by remember { mutableStateOf<ByteArray?>(null) }
        var isLoading by remember { mutableStateOf(false) }
        var adminUploadProgress by remember { mutableStateOf(0f) }
        val imagePickerLauncher = com.nephclick.eyefield.utils.rememberGalleryLauncher { bytes ->
            selectedImageBytes = bytes
        }

        LaunchedEffect(Unit) {
            try {
                val prods = Supabase.fetchProducts()
                allProducts = prods
                val profilesMap = mutableMapOf<String, String>()
                prods.map { it.sellerId }.distinct().forEach { sid ->
                    val p = Supabase.getCachedProfile(sid) ?: Supabase.fetchProfile(sid)
                    if (p != null) {
                        profilesMap[sid] = "${p.displayName()} @${p.username ?: ""}"
                    }
                }
                sellerNamesById = profilesMap
            } catch (_: Exception) {}
        }

        val matchingProducts = remember(allProducts, sellerNamesById, productSearchQuery) {
            val q = productSearchQuery.trim()
            if (q.isBlank()) allProducts.take(15)
            else allProducts.filter { p ->
                p.name.contains(q, ignoreCase = true) ||
                    (sellerNamesById[p.sellerId]?.contains(q, ignoreCase = true) == true)
            }.take(20)
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(Res.string.admin_create_promo_card), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))

                // Campaign Title
                OutlinedTextField(
                    value = campaignTitle,
                    onValueChange = { campaignTitle = it },
                    label = { Text("Promotion Campaign Title (e.g. Weekend Tech Deals)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))

                // Search Product by Name or Seller Name (multi-select!)
                OutlinedTextField(
                    value = productSearchQuery,
                    onValueChange = { productSearchQuery = it },
                    label = { Text("${stringResource(Res.string.admin_search_product_or_seller)} (${selectedProducts.size} selected)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    singleLine = true
                )
            }

            // Matching products list (tap to toggle multiple products under this banner!)
            items(matchingProducts, key = { it.id }) { prod ->
                val isSel = selectedProducts.any { it.id == prod.id }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSel) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
                    border = androidx.compose.foundation.BorderStroke(
                        if (isSel) 1.5.dp else 0.5.dp,
                        if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (isSel) selectedProducts.removeAll { it.id == prod.id }
                        else selectedProducts.add(prod)
                    }
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = isSel,
                            onCheckedChange = { checked ->
                                if (checked && selectedProducts.none { it.id == prod.id }) selectedProducts.add(prod)
                                else if (!checked) selectedProducts.removeAll { it.id == prod.id }
                            }
                        )
                        val thumb = prod.mediaUrls.firstOrNull()
                        if (!thumb.isNullOrBlank()) {
                            AsyncImage(
                                model = thumb,
                                contentDescription = prod.name,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(prod.name, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(
                                text = sellerNamesById[prod.sellerId] ?: prod.sellerId.take(8),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (prod.isLimitedEdition) {
                            Text("Limited", color = Color(0xFFEF4444), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                // Placement Checkboxes (Endocard / Cascadea Banner / Cascadea Limited Offer)
                Text(stringResource(Res.string.admin_placement), fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = promoteToEndocard, onCheckedChange = { promoteToEndocard = it })
                    Text("Endocard Virtual Companion")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = promoteToCascadeaBanner, onCheckedChange = { promoteToCascadeaBanner = it })
                    Text("Cascadea Banner Cards")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = promoteToLimitedOffer, onCheckedChange = { promoteToLimitedOffer = it })
                    Text("Cascadea Limited Offer")
                }

                Spacer(modifier = Modifier.height(8.dp))
                // Tap Destination (Product Details vs Seller Profile)
                Text(stringResource(Res.string.admin_tap_destination), fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = tapDestination == "product", onClick = { tapDestination = "product" })
                    Text(stringResource(Res.string.view_product_details))
                    Spacer(modifier = Modifier.width(12.dp))
                    RadioButton(selected = tapDestination == "profile", onClick = { tapDestination = "profile" })
                    Text(stringResource(Res.string.view_profile))
                }

                Spacer(modifier = Modifier.height(8.dp))
                // Optional Custom Banner Upload (falls back to selected product's own image automatically!)
                if (selectedImageBytes != null) {
                    Text("${stringResource(Res.string.admin_image_selected)}${selectedImageBytes!!.size / 1024}${stringResource(Res.string.admin_kb)}", color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { selectedImageBytes = null }) { Text(stringResource(Res.string.admin_remove_image)) }
                } else {
                    OutlinedButton(onClick = { imagePickerLauncher() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(Res.string.admin_upload_promo_image))
                    }
                    Text(
                        text = stringResource(Res.string.admin_auto_reuse_product_image),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                // Display Duration / Auto Self-Delete Timer
                Text("Banner Display Duration (auto-deletes after expiry)", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(durationOptions) { (hrs, label) ->
                        val sel = selectedDurationHours == hrs
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { selectedDurationHours = hrs }
                        ) {
                            Text(
                                text = label,
                                color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = country,
                    onValueChange = { country = it },
                    label = { Text(stringResource(Res.string.admin_country_placeholder)) },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))
                if (isLoading) {
                    val pct = (adminUploadProgress * 100).toInt()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(progress = { adminUploadProgress }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Publishing $pct%", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Button(
                    onClick = {
                        val chosenList = selectedProducts.toList()
                        val primaryProd = chosenList.firstOrNull() ?: return@Button
                        val finalTitle = campaignTitle.trim().ifBlank {
                            if (chosenList.size > 1) "${primaryProd.name} + ${chosenList.size - 1} More Deals" else primaryProd.name
                        }
                        val expiresIso = if (selectedDurationHours > 0) {
                            com.nephclick.eyefield.utils.formatEpochToIsoTimestamp(
                                com.nephclick.eyefield.utils.getCurrentTimeMillis() + selectedDurationHours * 3_600_000L
                            )
                        } else null
                        coroutineScope.launch {
                            try {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isLoading = true; adminUploadProgress = 0f }
                                val finalImageUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                    if (selectedImageBytes != null) {
                                        val croppedBanner = com.nephclick.eyefield.utils.applyImageAdjustments(
                                            bytes = selectedImageBytes!!,
                                            cropAspect = 16f / 9f
                                        )
                                        com.nephclick.eyefield.utils.R2Uploader.uploadMedia(croppedBanner, "promo", "image/jpeg", "jpg") { sent, total ->
                                            val pct = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                                            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { adminUploadProgress = pct } }
                                        }
                                    } else {
                                        primaryProd.mediaUrls.firstOrNull() ?: imageUrl.ifBlank { "https://via.placeholder.com/400x200" }
                                    }
                                }
                                val allSelectedIds = chosenList.map { it.id }
                                val targetLink = if (tapDestination == "profile") "profile:${primaryProd.sellerId}" else "product:${primaryProd.id}"
                                if (promoteToLimitedOffer) {
                                    allSelectedIds.forEach { pid -> Supabase.setProductLimitedOffer(pid, true) }
                                }
                                if (promoteToEndocard) {
                                    Supabase.createPromotionalCard(
                                        PromotionalCard(
                                            title = finalTitle,
                                            imageUrl = finalImageUrl,
                                            link = targetLink,
                                            active = true,
                                            productIds = allSelectedIds,
                                            expiresAt = expiresIso
                                        )
                                    )
                                }
                                if (promoteToCascadeaBanner) {
                                    Supabase.createPromoCard(
                                        PromoCard(
                                            title = finalTitle,
                                            imageUrl = finalImageUrl,
                                            productId = if (tapDestination == "product") primaryProd.id else null,
                                            productIds = allSelectedIds,
                                            externalUrl = if (tapDestination == "profile") targetLink else null,
                                            country = country,
                                            expiresAt = expiresIso
                                        )
                                    )
                                }
                                showToast = true
                                selectedImageBytes = null
                                campaignTitle = ""
                                selectedProducts.clear()
                                allProducts = Supabase.fetchProducts()
                            } catch (e: Exception) {
                                println("Promo publish failed: ${e.message}")
                            } finally {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { isLoading = false }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(24.dp),
                    enabled = selectedProducts.isNotEmpty() && !isLoading
                ) {
                    Text(stringResource(Res.string.admin_submit_promo_card), fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(16.dp))
                var showSqlDialog by remember { mutableStateOf(false) }
                val clipboard = LocalClipboardManager.current
                TextButton(onClick = { showSqlDialog = true }) {
                    Text("Telemetry SQL / Setup")
                }
                if (showSqlDialog) {
                    AlertDialog(onDismissRequest = { showSqlDialog = false }, title = { Text("Create telemetry table") }, text = {
                        Column {
                            Text("Run the following SQL in your Supabase SQL editor to create the client_telemetry table:")
                            Spacer(modifier = Modifier.height(8.dp))
                            val sql = """
                                CREATE TABLE IF NOT EXISTS public.client_telemetry (
                                  id bigserial PRIMARY KEY,
                                  user_id text,
                                  permission_denied_count integer,
                                  wake_failures integer,
                                  ts bigint
                                );
                            """.trimIndent()
                            Text(sql, style = MaterialTheme.typography.bodySmall)
                        }
                    }, confirmButton = {
                        TextButton(onClick = {
                            // Copy SQL to clipboard
                            try {
                                clipboard.setText(AnnotatedString("CREATE TABLE IF NOT EXISTS public.client_telemetry (id bigserial PRIMARY KEY, user_id text, permission_denied_count integer, wake_failures integer, ts bigint);"))
                            } catch (_: Throwable) {}
                            showSqlDialog = false
                        }) { Text("Copy SQL") }
                    }, dismissButton = {
                        TextButton(onClick = { showSqlDialog = false }) { Text("Close") }
                    })
                }

                if (showToast) {
                    LaunchedEffect(showToast) {
                        kotlinx.coroutines.delay(3000)
                        showToast = false
                    }
                    Text(stringResource(Res.string.admin_promo_card_success), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp))
                }
            }
        }
    }

    @Composable
    private fun ApiKeysTab() {
        var openRouterKey by remember { mutableStateOf("") }
        var freeModel by remember { mutableStateOf("openrouter/free") }
        var paidModel by remember { mutableStateOf("") }
        var imageModel by remember { mutableStateOf("google/gemini-2.5-flash-image") }
        var googleApiKey by remember { mutableStateOf("") }
        var showToast by remember { mutableStateOf(false) }
        var isTesting by remember { mutableStateOf(false) }
        var testSuccess by remember { mutableStateOf<Boolean?>(null) }
        var testResultMsg by remember { mutableStateOf<String?>(null) }
        var isLoading by remember { mutableStateOf(true) }
        var saveFailed by remember { mutableStateOf(false) }
        var aiUsage by remember { mutableStateOf<List<Supabase.AiUsageRow>>(emptyList()) }
        val coroutineScope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            launch { aiUsage = Supabase.fetchAdminAiUsage(30) }
            val keys = Supabase.fetchApiKeys()
            openRouterKey = keys.openrouterKey ?: ""
            freeModel = keys.freeModel?.ifBlank { "openrouter/free" } ?: "openrouter/free"
            paidModel = keys.paidModel ?: ""
            imageModel = keys.imageModel?.ifBlank { null } ?: "google/gemini-2.5-flash-image"
            googleApiKey = keys.googleApiKey ?: ""
            isLoading = false
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(Res.string.admin_api_keys_config), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))

                Text(stringResource(Res.string.admin_openrouter_key), fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = openRouterKey,
                    onValueChange = { openRouterKey = it; testResultMsg = null },
                    placeholder = { Text("sk-or-v1-...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text("Free OpenRouter Model (everyday chat & fast Q&A)", fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = freeModel,
                    onValueChange = { freeModel = it },
                    placeholder = { Text("openrouter/free") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text("Paid / Pro OpenRouter Model (deep shopping, comparisons & agentic tasks)", fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = paidModel,
                    onValueChange = { paidModel = it },
                    placeholder = { Text("e.g. google/gemini-2.5-flash or openai/gpt-4o-mini") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                // Endocard's actions use tool calling; many free models can only chat
                Text(
                    stringResource(Res.string.admin_paid_model_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )

                // "Try it on" / "See it in your space" pictures
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = imageModel,
                    onValueChange = { imageModel = it },
                    label = { Text(stringResource(Res.string.admin_image_model)) },
                    placeholder = { Text("google/gemini-2.5-flash-image") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(Res.string.admin_image_model_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))
                // Live API Test Buttons
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            isTesting = true
                            testResultMsg = null
                            coroutineScope.launch {
                                val (ok, msg) = com.nephclick.eyefield.utils.OpenRouterService.testApiKey(openRouterKey, freeModel)
                                testSuccess = ok
                                testResultMsg = msg
                                isTesting = false
                            }
                        },
                        enabled = !isTesting && openRouterKey.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isTesting) "Testing..." else "Test Free API", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            isTesting = true
                            testResultMsg = null
                            coroutineScope.launch {
                                val target = paidModel.ifBlank { freeModel }
                                val (ok, msg) = com.nephclick.eyefield.utils.OpenRouterService.testApiKey(openRouterKey, target)
                                testSuccess = ok
                                testResultMsg = msg
                                isTesting = false
                            }
                        },
                        enabled = !isTesting && openRouterKey.isNotBlank() && paidModel.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Test Paid API", fontWeight = FontWeight.Bold)
                    }
                }

                if (testResultMsg != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (testSuccess == true) Color(0xFF10B981).copy(alpha = 0.14f) else MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = testResultMsg!!,
                            color = if (testSuccess == true) Color(0xFF059669) else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(stringResource(Res.string.admin_google_api_key), fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = googleApiKey,
                    onValueChange = { googleApiKey = it },
                    placeholder = { Text("AIzaSy...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = {
                        coroutineScope.launch {
                            val ok = Supabase.updateApiKeys(ApiKeys(
                                id = 1,
                                openrouterKey = openRouterKey.trim().ifBlank { null },
                                googleApiKey = googleApiKey.trim().ifBlank { null },
                                freeModel = freeModel.trim().ifBlank { "openrouter/free" },
                                paidModel = paidModel.trim().ifBlank { null },
                                imageModel = imageModel.trim().ifBlank { "google/gemini-2.5-flash-image" }
                            ))
                            // Before, a refused save still said "saved", which hid a broken table for months
                            saveFailed = !ok
                            showToast = ok
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text(stringResource(Res.string.admin_save_api_keys), fontWeight = FontWeight.Bold)
                }

                if (showToast) {
                    LaunchedEffect(showToast) {
                        kotlinx.coroutines.delay(3000)
                        showToast = false
                    }
                    Text(stringResource(Res.string.admin_api_keys_success), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
                }
                if (saveFailed) {
                    Text(stringResource(Res.string.delete_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                }

                // Who uses Endocard and how much (each agent step is one request; limit 150 per user per day)
                Spacer(modifier = Modifier.height(28.dp))
                Text(stringResource(Res.string.admin_ai_usage), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                if (aiUsage.isEmpty()) {
                    Text(stringResource(Res.string.admin_ai_usage_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val total = aiUsage.sumOf { it.requests }
                    Text("Total: $total", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(6.dp))
                    aiUsage.take(50).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(row.name ?: row.username?.let { "@$it" } ?: row.userId.take(8), fontWeight = FontWeight.SemiBold)
                                Text(
                                    stringResource(Res.string.admin_ai_usage_requests, row.requests.toString(), row.activeDays.toString()) +
                                        if (row.images > 0) " · ${row.images} img" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(row.lastDay ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                    }
                }
            }
        }
    }

    @Composable
    private fun ContentManagerTab() {
        val scope = rememberCoroutineScope()
        var subTab by remember { mutableStateOf(0) } // 0: Products, 1: Echoes Posts, 2: Pulses, 3: Active Promos
        var searchQuery by remember { mutableStateOf("") }
        var products by remember { mutableStateOf<List<Product>>(emptyList()) }
        var posts by remember { mutableStateOf<List<Post>>(emptyList()) }
        var pulses by remember { mutableStateOf<List<Pulse>>(emptyList()) }
        // Moderation deletes go through a confirmation; kind = "product" | "post" | "pulse"
        var pendingDelete by remember { mutableStateOf<Pair<String, String>?>(null) }
        var adminDeleting by remember { mutableStateOf(false) }
        var adminDeleteError by remember { mutableStateOf<String?>(null) }
        val adminDeleteFailedStr = stringResource(Res.string.delete_failed)
        pendingDelete?.let { (kind, id) ->
            com.nephclick.eyefield.ui.components.ConfirmDeleteDialog(
                title = stringResource(when (kind) { "post" -> Res.string.delete_post; "pulse" -> Res.string.delete_pulse; else -> Res.string.delete_product }),
                message = stringResource(when (kind) { "post" -> Res.string.delete_post_confirm; "pulse" -> Res.string.delete_pulse_confirm; else -> Res.string.delete_product_confirm }),
                isWorking = adminDeleting,
                errorMessage = adminDeleteError,
                onConfirm = {
                    adminDeleting = true
                    adminDeleteError = null
                    scope.launch {
                        val ok = when (kind) {
                            "post" -> Supabase.deletePost(id)
                            "pulse" -> Supabase.deletePulse(id)
                            else -> Supabase.deleteProduct(id)
                        }
                        adminDeleting = false
                        if (ok) {
                            when (kind) {
                                "post" -> posts = posts.filter { it.id != id }
                                "pulse" -> pulses = pulses.filter { it.id != id }
                                else -> products = products.filter { it.id != id }
                            }
                            pendingDelete = null
                        } else adminDeleteError = adminDeleteFailedStr
                    }
                },
                onDismiss = { pendingDelete = null; adminDeleteError = null }
            )
        }
        var endocardPromos by remember { mutableStateOf<List<PromotionalCard>>(emptyList()) }
        var cascadeaPromos by remember { mutableStateOf<List<PromoCard>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
            try {
                products = Supabase.fetchProducts()
                posts = Supabase.fetchPosts()
                pulses = Supabase.fetchPulses()
                endocardPromos = Supabase.fetchPromotionalCards()
                cascadeaPromos = Supabase.fetchPromoCards()
            } catch (_: Exception) {}
            isLoading = false
        }

        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Products", "Echoes", "Pulses", "Banners").forEachIndexed { idx, label ->
                    val sel = subTab == idx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f).clickable { subTab = idx }
                    ) {
                        Text(
                            text = label,
                            color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(vertical = 8.dp).wrapContentWidth(Alignment.CenterHorizontally)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter by title or content...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (subTab) {
                        0 -> {
                            val filtered = products.filter { searchQuery.isBlank() || it.name.contains(searchQuery, true) }
                            items(filtered, key = { it.id }) { prod ->
                                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(prod.name, fontWeight = FontWeight.Bold)
                                            Text("${prod.currency} ${prod.currentPrice} • ${if (prod.isLimitedEdition) "Limited Offer" else "Standard"}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        TextButton(onClick = {
                                            val next = !prod.isLimitedEdition
                                            scope.launch {
                                                Supabase.setProductLimitedOffer(prod.id, next)
                                                products = Supabase.fetchProducts()
                                            }
                                        }) { Text(if (prod.isLimitedEdition) "Unset Ltd" else "Set Ltd") }
                                        TextButton(onClick = {
                                            pendingDelete = "product" to prod.id
                                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                        1 -> {
                            val filtered = posts.filter { searchQuery.isBlank() || (it.content ?: "").contains(searchQuery, true) }
                            items(filtered, key = { it.id }) { post ->
                                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(post.content?.take(80) ?: "(Media Post)", fontWeight = FontWeight.SemiBold)
                                            Text("Post ID: ${post.id.take(8)} • ${post.mediaUrls.size} media", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        TextButton(onClick = {
                                            pendingDelete = "post" to post.id
                                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                        2 -> {
                            items(pulses, key = { it.id }) { pulse ->
                                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Pulse (${pulse.mediaType})", fontWeight = FontWeight.Bold)
                                            Text("Expires: ${pulse.expiresAt ?: "-"}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        TextButton(onClick = {
                                            pendingDelete = "pulse" to pulse.id
                                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                        3 -> {
                            item { Text("Endocard Companion Banners (${endocardPromos.size})", fontWeight = FontWeight.Bold) }
                            items(endocardPromos) { card ->
                                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(card.title, fontWeight = FontWeight.Bold)
                                            Text(card.link ?: "", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        TextButton(onClick = {
                                            val cid = card.id ?: return@TextButton
                                            endocardPromos = endocardPromos.filter { it.id != cid }
                                            scope.launch { Supabase.deletePromotionalCard(cid) }
                                        }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                            item { Spacer(Modifier.height(8.dp)); Text("Cascadea Carousel Banners (${cascadeaPromos.size})", fontWeight = FontWeight.Bold) }
                            items(cascadeaPromos) { card ->
                                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Country: ${card.country ?: "Global"}", fontWeight = FontWeight.Bold)
                                            Text(card.externalUrl ?: "product:${card.productId ?: ""}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        TextButton(onClick = {
                                            val cid = card.id ?: return@TextButton
                                            cascadeaPromos = cascadeaPromos.filter { it.id != cid }
                                            scope.launch { Supabase.deletePromoCard(cid) }
                                        }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun KopeLeadsTab() {
        var companies by remember { mutableStateOf<List<KopeCompany>>(emptyList()) }
        var individuals by remember { mutableStateOf<List<KopeIndividual>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }
        val clipboard = LocalClipboardManager.current

        LaunchedEffect(Unit) {
            companies = Supabase.fetchKopeCompanies()
            individuals = Supabase.fetchKopeIndividuals()
            isLoading = false
        }

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Text("Kope Companies (${companies.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(companies) { c ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(c.companyName, fontWeight = FontWeight.Bold)
                            Text("Country: ${c.country}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            Text(c.description ?: "", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { clipboard.setText(AnnotatedString("${c.companyName} | ${c.country} | ${c.description ?: ""}")) }) {
                                Text("Copy Details")
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)); Text("Kope Individuals (${individuals.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(individuals) { ind ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(ind.fullName, fontWeight = FontWeight.Bold)
                            Text("Country: ${ind.country}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            Text(ind.description ?: "", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { clipboard.setText(AnnotatedString("${ind.fullName} | ${ind.country} | ${ind.description ?: ""}")) }) {
                                Text("Copy Details")
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun AppControlsTab() {
        var maintenanceMode by remember { mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString("admin_maintenance_mode") == "true") }
        var announcementText by remember { mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString("admin_global_announcement") ?: "") }
        var minVersion by remember { mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString("admin_min_version") ?: "1.0.30") }
        var aiEnabled by remember { mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString("admin_ai_enabled") != "false") }
        var savedMsg by remember { mutableStateOf(false) }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("Platform Controls & Feature Flags", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Maintenance Mode", fontWeight = FontWeight.Bold)
                            Text("Temporarily pause non-admin writes during upgrades", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        Switch(
                            checked = maintenanceMode,
                            onCheckedChange = { maintenanceMode = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = Color(0xFF94A3B8),
                                uncheckedBorderColor = Color(0xFF64748B)
                            )
                        )
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Endocard Virtual Companion", fontWeight = FontWeight.Bold)
                            Text("Enable or pause AI companion access globally", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        Switch(
                            checked = aiEnabled,
                            onCheckedChange = { aiEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = Color(0xFF94A3B8),
                                uncheckedBorderColor = Color(0xFF64748B)
                            )
                        )
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = announcementText,
                    onValueChange = { announcementText = it },
                    label = { Text("Global Announcement Banner") },
                    placeholder = { Text("e.g. Welcome to EyeField v30!") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }
            item {
                OutlinedTextField(
                    value = minVersion,
                    onValueChange = { minVersion = it },
                    label = { Text("Minimum Supported App Version") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }
            item {
                Button(
                    onClick = {
                        com.nephclick.eyefield.utils.PersistentCache.saveString("admin_maintenance_mode", if (maintenanceMode) "true" else "false")
                        com.nephclick.eyefield.utils.PersistentCache.saveString("admin_ai_enabled", if (aiEnabled) "true" else "false")
                        com.nephclick.eyefield.utils.PersistentCache.saveString("admin_global_announcement", announcementText)
                        com.nephclick.eyefield.utils.PersistentCache.saveString("admin_min_version", minVersion)
                        savedMsg = true
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text("Save App Controls", fontWeight = FontWeight.Bold)
                }
                if (savedMsg) {
                    Spacer(Modifier.height(8.dp))
                    Text("Controls saved successfully!", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
