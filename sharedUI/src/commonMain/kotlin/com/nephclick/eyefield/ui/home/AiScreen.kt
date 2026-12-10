package com.nephclick.eyefield.ui.home

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Post
import com.nephclick.eyefield.models.Product
import com.nephclick.eyefield.models.PromotionalCard
import com.nephclick.eyefield.ui.components.AppIcons
import com.nephclick.eyefield.utils.CurrencyConverter
import com.nephclick.eyefield.utils.GlobalState
import com.nephclick.eyefield.utils.PersistentCache
import com.nephclick.eyefield.utils.SpeechNarrator
import com.nephclick.eyefield.utils.compressImage
import com.nephclick.eyefield.utils.rememberCameraLauncher
import com.nephclick.eyefield.utils.rememberGalleryLauncher
import com.nephclick.eyefield.utils.rememberVoiceInputLauncher
import eyefield.sharedui.generated.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Endocard Virtual Companion — Agentic AI Assistant powered by OpenRouter (Free + Paid model routing):
 * - Helps users shop live on Cascadea (renders clickable Product Cards with converted prices)
 * - Searches live Echoes posts & events
 * - Helps users search & apply EyeField settings with 1-tap action chips
 * - Speaks replies aloud by default with a Mute/Unmute toggle in the header
 */
class AiScreen : Screen {
    private data class SettingAction(val label: String, val key: String)
    private data class AgentMessage(
        val text: String,
        val isUser: Boolean,
        val modelBadge: String? = null,
        val suggestedProducts: List<Product> = emptyList(),
        val suggestedPosts: List<Post> = emptyList(),
        val settingActions: List<SettingAction> = emptyList()
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val uriHandler = LocalUriHandler.current
        val coroutineScope = rememberCoroutineScope()
        val listState = rememberLazyListState()

        val chatLog = remember { mutableStateListOf<AgentMessage>() }
        var currentInput by remember { mutableStateOf("") }
        var isTyping by remember { mutableStateOf(false) }

        // Voice-First Soundwave Popup ON by default when entering Endocard
        var showVoicePopup by remember { mutableStateOf(true) }
        var isNarrationMuted by remember { mutableStateOf(false) }
        val activeLang = GlobalState.currentLanguage.value
        val narrator = com.nephclick.eyefield.utils.rememberSpeechNarrator()
        DisposableEffect(Unit) {
            onDispose { narrator.stop() }
        }

        val voiceGreeting = if (activeLang == "fr") {
            "Que souhaitez-vous qu'Endocard, votre compagnon virtuel, fasse pour vous aujourd'hui ?"
        } else {
            "What would you like Endocard, your virtual companion, to do for you today?"
        }

        LaunchedEffect(showVoicePopup, isNarrationMuted) {
            if (showVoicePopup && !isNarrationMuted && chatLog.isEmpty()) {
                narrator.speak(voiceGreeting, activeLang)
            }
        }

        // Endocard runs through the endocard-ai Edge Function, which holds the OpenRouter key and models
        // set in the Admin Dashboard (the key never reaches the phone, and every user can use Endocard).
        var agentHistory by remember { mutableStateOf<List<kotlinx.serialization.json.JsonObject>>(emptyList()) }
        // An action waiting for the user's OK (send a message, call, post, follow)
        var pendingConfirm by remember { mutableStateOf<Pair<String, kotlinx.coroutines.CompletableDeferred<Boolean>>?>(null) }

        var promoBanners by remember { mutableStateOf<List<PromotionalCard>>(emptyList()) }
        var cachedProducts by remember { mutableStateOf<List<Product>>(emptyList()) }
        var cachedPosts by remember { mutableStateOf<List<Post>>(emptyList()) }

        val selectedCurrency = GlobalState.selectedCurrency.value
        val liveRates = GlobalState.liveUgxRates.value

        LaunchedEffect(Unit) {
            launch {
                try {
                    val raw = Supabase.fetchPromotionalCards()
                    val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                    val active = mutableListOf<PromotionalCard>()
                    raw.forEach { c ->
                        val expMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(c.expiresAt)
                        if (expMs > 0L && nowMs > expMs) {
                            if (c.id.isNotBlank()) launch { Supabase.deletePromotionalCard(c.id) }
                        } else {
                            active.add(c)
                        }
                    }
                    promoBanners = active
                } catch (_: Exception) {}
            }
            launch {
                try { cachedProducts = Supabase.fetchProducts() } catch (_: Exception) {}
            }
            launch {
                try { cachedPosts = Supabase.fetchPosts() } catch (_: Exception) {}
            }
        }

        LaunchedEffect(chatLog.size) {
            if (chatLog.isNotEmpty()) {
                listState.animateScrollToItem(chatLog.lastIndex)
            }
        }

        val aiUnavailableMsg = stringResource(Res.string.ai_unavailable_msg)
        val draftedMsg = stringResource(Res.string.endocard_listing_drafted)
        val aiDailyLimitMsg = stringResource(Res.string.endocard_daily_limit)
        val aiNoInternetMsg = stringResource(Res.string.endocard_no_internet)
        val aiErrorMsg = stringResource(Res.string.endocard_error)
        fun agentErrorText(code: String?): String = when (code) {
            "daily_limit" -> aiDailyLimitMsg
            "not_configured" -> aiUnavailableMsg
            "network", "not_signed_in" -> aiNoInternetMsg
            else -> aiErrorMsg
        }
        val toolProducts = remember { mutableStateListOf<Product>() }
        val toolPosts = remember { mutableStateListOf<Post>() }
        fun toolContext() = EndocardToolContext(
            currentUserId = Supabase.currentUserId(),
            currency = selectedCurrency,
            products = { if (cachedProducts.isEmpty()) Supabase.fetchProducts().also { cachedProducts = it } else cachedProducts },
            posts = { if (cachedPosts.isEmpty()) Supabase.fetchPosts().also { cachedPosts = it } else cachedPosts },
            navigate = { screen -> narrator.stop(); navigator.push(screen) },
            showProducts = { toolProducts.clear(); toolProducts.addAll(it) },
            showPosts = { toolPosts.clear(); toolPosts.addAll(it) },
            startCall = { profile, video ->
                com.nephclick.eyefield.ui.calls.CallOverlayManager.launch(
                    com.nephclick.eyefield.ui.calls.ActiveCallRequest(otherUser = profile, isVideoCall = video)
                )
            },
            language = activeLang
        )

        fun executeSettingAction(action: SettingAction) {
            when (action.key) {
                "dark_mode_on" -> {
                    GlobalState.isDarkMode.value = true
                    PersistentCache.saveString("dark_mode", "true")
                }
                "dark_mode_off" -> {
                    GlobalState.isDarkMode.value = false
                    PersistentCache.saveString("dark_mode", "false")
                }
                "accent_navy" -> {
                    GlobalState.accentPaletteId.value = "navy"
                    PersistentCache.saveString("app_accent_palette", "navy")
                }
                "open_settings" -> {
                    val me = GlobalState.currentUser.value
                    navigator.push(com.nephclick.eyefield.ui.profile.SettingsScreen(me, null))
                }
                "open_cascadea" -> navigator.push(AllProductsScreen())
                "toggle_call_privacy" -> {
                    val cur = PersistentCache.getString("call_privacy_global") != "false"
                    PersistentCache.saveString("call_privacy_global", if (cur) "false" else "true")
                }
            }
        }

        fun sendMessage(text: String) {
            if (text.isBlank() || isTyping) return
            narrator.stop()
            chatLog.add(AgentMessage(text, isUser = true))
            currentInput = ""
            isTyping = true

            coroutineScope.launch {
                val q = text.trim()
                val lower = q.lowercase()
                val words = lower.split(" ", ",", "?", "!").filter { it.length >= 3 }

                // 1. Agentic Cascadea Product Search
                val isShoppingIntent = listOf("buy", "shop", "product", "price", "cheap", "deal", "phone", "laptop", "shoe", "dress", "car", "house", "cascadea", "sell", "find", "recommend", "budget").any { lower.contains(it) }
                val matchedProducts = if (isShoppingIntent || words.isNotEmpty()) {
                    val pool = if (cachedProducts.isEmpty()) try { Supabase.fetchProducts().also { cachedProducts = it } } catch (_: Exception) { emptyList() } else cachedProducts
                    val hits = pool.filter { p ->
                        words.any { w ->
                            p.name.contains(w, true) ||
                                (p.description?.contains(w, true) == true) ||
                                (p.mainCategory?.contains(w, true) == true)
                        }
                    }
                    if (hits.isNotEmpty()) hits.take(4) else if (isShoppingIntent) pool.sortedByDescending { it.likesCount }.take(4) else emptyList()
                } else emptyList()

                // 2. Agentic Echoes Events & Posts Search
                val isEchoesIntent = listOf("event", "echo", "post", "news", "happening", "concert", "party", "meetup", "community", "pulse", "trend").any { lower.contains(it) }
                val matchedPosts = if (isEchoesIntent) {
                    val pool = if (cachedPosts.isEmpty()) try { Supabase.fetchPosts().also { cachedPosts = it } } catch (_: Exception) { emptyList() } else cachedPosts
                    val hits = pool.filter { post ->
                        words.any { w ->
                            (post.content?.contains(w, true) == true) ||
                                (post.location?.contains(w, true) == true) ||
                                post.hashtags.any { it.contains(w, true) }
                        }
                    }
                    if (hits.isNotEmpty()) hits.take(3) else pool.take(3)
                } else emptyList()

                // 3. Agentic Settings Helper Actions
                val matchedSettings = buildList {
                    if (lower.contains("dark")) add(SettingAction("Enable Dark Mode", "dark_mode_on"))
                    if (lower.contains("light")) add(SettingAction("Enable Light Mode", "dark_mode_off"))
                    if (lower.contains("color") || lower.contains("accent") || lower.contains("theme")) add(SettingAction("Apply Navy Accent", "accent_navy"))
                    if (lower.contains("privacy")) add(SettingAction("Toggle Call Privacy", "toggle_call_privacy"))
                    if (lower.contains("setting") || lower.contains("language") || lower.contains("currency") || lower.contains("account") || lower.contains("password")) {
                        add(SettingAction("Open Settings", "open_settings"))
                    }
                }


                // Agent turn: the model picks tools (search, open screens, settings, messages...) and the
                // app runs them; actions for the user wait for their OK in a dialog.
                toolProducts.clear()
                toolPosts.clear()
                val result = com.nephclick.eyefield.utils.EndocardAgent.run(
                    systemPrompt = endocardSystemPrompt(
                        language = activeLang,
                        currency = selectedCurrency,
                        userName = GlobalState.currentUser.value?.let { it.fullName ?: it.username },
                        signedIn = Supabase.currentUserId() != null
                    ),
                    history = agentHistory,
                    userMessage = com.nephclick.eyefield.utils.EndocardAgent.textMessage("user", q),
                    tools = buildEndocardTools(toolContext()),
                    confirm = { question ->
                        val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
                        pendingConfirm = question to answer
                        answer.await()
                    }
                )
                val failed = result.error != null
                if (!failed) agentHistory = result.history
                val replyText = if (failed) agentErrorText(result.error) else result.text.ifBlank { "OK." }

                chatLog.add(
                    AgentMessage(
                        text = replyText,
                        isUser = false,
                        modelBadge = result.model.substringAfterLast('/').ifBlank { null },
                        // What the agent found; if the AI is unavailable, the quick local matches
                        suggestedProducts = if (toolProducts.isNotEmpty()) toolProducts.toList() else if (failed) matchedProducts else emptyList(),
                        suggestedPosts = if (toolPosts.isNotEmpty()) toolPosts.toList() else if (failed) matchedPosts else emptyList(),
                        settingActions = if (failed) matchedSettings else emptyList()
                    )
                )
                isTyping = false

                // Voice narration by default (unless user muted)
                if (!isNarrationMuted) {
                    val cleanSpeech = replyText.replace("*", "").replace("#", "")
                    narrator.speak(cleanSpeech, activeLang)
                }
            }
        }

        @OptIn(ExperimentalEncodingApi::class)
        fun sendImageToAgent(bytes: ByteArray?, sourceLabel: String) {
            if (bytes == null || bytes.isEmpty() || isTyping) return
            showVoicePopup = false
            narrator.stop()
            val userPrompt = currentInput.trim().ifBlank {
                if (activeLang == "fr") "Analyse cette image ($sourceLabel) et trouve les produits Cascadea ou publications Echoes correspondants."
                else "Identify what is in this $sourceLabel and find matching products in Cascadea or posts in Echoes."
            }
            chatLog.add(AgentMessage("📷 [$sourceLabel] $userPrompt", isUser = true))
            currentInput = ""
            isTyping = true

            // "Sell this" with a photo: Endocard drafts the listing (title, description, price, category)
            val wantsToSell = Regex("\\b(sell|selling|list it|listing|vendre|vends|annonce)\\b", RegexOption.IGNORE_CASE).containsMatchIn(userPrompt)
            val listingDraftedMsg = draftedMsg
            coroutineScope.launch {
                val compressed = withContext(Dispatchers.Default) { compressImage(bytes) }
                val b64 = withContext(Dispatchers.Default) { Base64.encode(compressed) }
                if (wantsToSell && Supabase.currentUserId() != null) {
                    val draftResult = com.nephclick.eyefield.utils.EndocardAgent.complete(
                        systemPrompt = buildString {
                            appendLine("You help people sell on Cascadea (EyeField marketplace, mostly East Africa).")
                            appendLine(if (activeLang == "fr") "Write the name and description in French." else "Write the name and description in English.")
                            appendLine("Look at the photo and return ONLY JSON: {\"name\": \"short title\", \"description\": \"honest 2-4 sentence description\", \"price\": number, \"currency\": \"$selectedCurrency\", \"category\": \"one of: ${CASCADEA_MAIN_CATEGORIES.joinToString()}\"}")
                            appendLine("Suggest a fair second-hand or retail price in $selectedCurrency for the region.")
                        },
                        userMessage = com.nephclick.eyefield.utils.EndocardAgent.imageMessage(userPrompt, b64),
                        task = "vision"
                    )
                    val raw = draftResult.text
                    val jsonText = raw.substringAfter('{', "").substringBeforeLast('}', "")
                    val obj = try {
                        kotlinx.serialization.json.Json.parseToJsonElement("{$jsonText}") as? kotlinx.serialization.json.JsonObject
                    } catch (_: Exception) { null }
                    if (draftResult.error == null && obj != null) {
                        fun field(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                        // The photo becomes the listing's first picture
                        val photoUrl = try {
                            com.nephclick.eyefield.utils.R2Uploader.uploadMedia(compressed, "product", "image/jpeg", "jpg")
                        } catch (_: Exception) { null }
                        val draft = ProductDraft(
                            name = field("name"),
                            description = field("description"),
                            price = field("price").toDoubleOrNull()?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty(),
                            currency = field("currency").ifBlank { selectedCurrency },
                            mainCategory = CASCADEA_MAIN_CATEGORIES.firstOrNull { it.equals(field("category"), ignoreCase = true) }.orEmpty(),
                            imageUrls = listOfNotNull(photoUrl)
                        )
                        chatLog.add(AgentMessage(listingDraftedMsg, isUser = false, modelBadge = draftResult.model.substringAfterLast('/').ifBlank { null }))
                        isTyping = false
                        narrator.stop() // leaving for the listing form
                        navigator.push(CreateProductScreen(draft = draft))
                        return@launch
                    }
                    // Couldn't draft: fall through to the normal photo answer
                }
                val poolProducts = if (cachedProducts.isEmpty()) try { Supabase.fetchProducts().also { cachedProducts = it } } catch (_: Exception) { emptyList() } else cachedProducts
                val poolPosts = if (cachedPosts.isEmpty()) try { Supabase.fetchPosts().also { cachedPosts = it } } catch (_: Exception) { emptyList() } else cachedPosts

                val catalogPreview = poolProducts.take(25).joinToString("\n") { p ->
                    val price = CurrencyConverter.formatConverted(p.currentPrice, p.currency, selectedCurrency, liveRates)
                    "- ${p.name} (${p.mainCategory ?: "Item"}, $price)"
                }
                val echoesPreview = poolPosts.take(15).joinToString("\n") { p ->
                    "- ${p.content?.take(80) ?: "Echo"} ${p.location?.let { "at $it" } ?: ""}"
                }

                val visionPrompt = endocardSystemPrompt(activeLang, selectedCurrency, null, Supabase.currentUserId() != null) + """
                    |Identify the item in the photo in 1-2 short sentences. End with 2-4 search keywords inside
                    |[KEYWORDS: word1, word2] so EyeField can match Cascadea products and Echoes posts.
                    |Some Cascadea products:
                    |$catalogPreview
                    |Some Echoes posts:
                    |$echoesPreview
                    """.trimMargin()
                val visionResult = com.nephclick.eyefield.utils.EndocardAgent.complete(
                    systemPrompt = visionPrompt,
                    userMessage = com.nephclick.eyefield.utils.EndocardAgent.imageMessage(userPrompt, b64),
                    task = "vision"
                )
                val rawReply = if (visionResult.error != null) agentErrorText(visionResult.error) else visionResult.text
                val badge = visionResult.model.substringAfterLast('/').ifBlank { null }

                // Extract [KEYWORDS: ...] from Vision reply to match live Cascadea products & Echoes posts
                val kwRegex = Regex("\\[KEYWORDS:\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE)
                val kwMatch = kwRegex.find(rawReply)
                val extractedKeywords = kwMatch?.groupValues?.getOrNull(1)
                    ?.split(",", ";", "/")
                    ?.map { it.trim().lowercase() }
                    ?.filter { it.length >= 3 }
                    ?: rawReply.lowercase().split(" ", ",", ".", "?", "!").filter { it.length >= 4 }.take(8)

                val cleanReply = rawReply.replace(kwRegex, "").trim().ifBlank { rawReply }

                val matchedProducts = poolProducts.filter { p ->
                    extractedKeywords.any { kw ->
                        p.name.contains(kw, true) ||
                            (p.description?.contains(kw, true) == true) ||
                            (p.mainCategory?.contains(kw, true) == true) ||
                            (p.subCategory?.contains(kw, true) == true)
                    }
                }.take(5)

                val matchedPosts = poolPosts.filter { post ->
                    extractedKeywords.any { kw ->
                        (post.content?.contains(kw, true) == true) ||
                            (post.location?.contains(kw, true) == true) ||
                            post.hashtags.any { it.contains(kw, true) }
                    }
                }.take(3)

                chatLog.add(
                    AgentMessage(
                        text = cleanReply,
                        isUser = false,
                        modelBadge = badge,
                        suggestedProducts = matchedProducts,
                        suggestedPosts = matchedPosts,
                        settingActions = if (matchedProducts.isEmpty()) listOf(SettingAction("Browse Cascadea", "open_cascadea")) else emptyList()
                    )
                )
                isTyping = false

                if (!isNarrationMuted) {
                    narrator.speak(cleanReply.replace("*", "").replace("#", ""), activeLang)
                }
            }
        }

        val voiceInputLauncher = rememberVoiceInputLauncher(language = activeLang) { spoken ->
            showVoicePopup = false
            sendMessage(spoken)
        }
        val aiGalleryLauncher = rememberGalleryLauncher { bytes ->
            sendImageToAgent(bytes, "Photo")
        }
        val aiLiveCameraLauncher = rememberCameraLauncher { bytes ->
            sendImageToAgent(bytes, "Live Camera")
        }

        // Endocard asks before acting for the user (message, call, post, follow)
        pendingConfirm?.let { (question, answer) ->
            AlertDialog(
                onDismissRequest = { pendingConfirm = null; answer.complete(false) },
                title = { Text(stringResource(Res.string.endocard_confirm_title), fontWeight = FontWeight.Bold) },
                text = { Text(question) },
                confirmButton = {
                    Button(onClick = { pendingConfirm = null; answer.complete(true) }) {
                        Text(stringResource(Res.string.endocard_confirm_yes))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingConfirm = null; answer.complete(false) }) {
                        Text(stringResource(Res.string.endocard_confirm_no))
                    }
                }
            )
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(Res.string.endocard_companion_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    navigationIcon = {
                        TextButton(onClick = { narrator.stop(); navigator.pop() }) {
                            Text(stringResource(Res.string.back))
                        }
                    },
                    actions = {
                        // Voice Narration Mute / Unmute Toggle (ON by default)
                        IconButton(onClick = {
                            isNarrationMuted = !isNarrationMuted
                            if (isNarrationMuted) narrator.stop()
                        }) {
                            Icon(
                                imageVector = if (isNarrationMuted) AppIcons.SpeakerOff else AppIcons.SpeakerOn,
                                contentDescription = if (isNarrationMuted) "Unmute Narrator" else "Mute Narrator",
                                tint = if (isNarrationMuted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        TextButton(onClick = { navigator.push(AllProductsScreen()) }) {
                            Text(stringResource(Res.string.products))
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Admin Best Product Banners Carousel
                if (promoBanners.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Text(
                            text = "Featured Promotions",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(promoBanners, key = { it.id.ifBlank { it.imageUrl } }) { card ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shadowElevation = 2.dp,
                                    modifier = Modifier
                                        .width(240.dp)
                                        .height(110.dp)
                                        .clickable {
                                            val link = card.link?.trim()
                                            when {
                                                card.productIds.size > 1 -> navigator.push(
                                                    PromotionCollectionScreen(
                                                        title = card.title,
                                                        bannerImageUrl = card.imageUrl,
                                                        productIds = card.productIds,
                                                        expiresAt = card.expiresAt
                                                    )
                                                )
                                                link != null && link.startsWith("profile:") -> {
                                                    val sellerId = link.removePrefix("profile:").trim()
                                                    if (sellerId.isNotBlank()) navigator.push(com.nephclick.eyefield.ui.profile.ProfileScreen(sellerId))
                                                }
                                                link != null && link.startsWith("product:") -> {
                                                    val prodId = link.removePrefix("product:").trim()
                                                    if (prodId.isNotBlank()) navigator.push(ProductDetailsScreen(prodId))
                                                }
                                                !link.isNullOrBlank() && link.startsWith("http") -> try { uriHandler.openUri(link) } catch (_: Exception) {}
                                                else -> navigator.push(AllProductsScreen())
                                            }
                                        }
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        AsyncImage(
                                            model = card.imageUrl,
                                            contentDescription = card.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .align(Alignment.BottomStart)
                                                .background(Color.Black.copy(alpha = 0.6f))
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = card.title,
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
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

                // Quick Agentic Starter Chips when chat is empty
                if (chatLog.isEmpty()) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Endocard Virtual Companion",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Ask me to shop Cascadea, find Echoes events, or adjust your EyeField settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "Find best deals on Cascadea",
                                "Search events in Echoes",
                                "Switch to Dark Mode",
                                "Help me check Privacy settings"
                            ).forEach { chip ->
                                SuggestionChip(
                                    onClick = { sendMessage(chip) },
                                    label = { Text(chip, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(chatLog) { msg ->
                            val isDarkTheme = GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()
                            val userBubbleBg = if (isDarkTheme) Color(0xFF1B4332) else MaterialTheme.colorScheme.primary
                            val aiBubbleBg = if (isDarkTheme) Color(0xFF1E293B) else MaterialTheme.colorScheme.surfaceVariant
                            val aiBubbleText = if (isDarkTheme) Color(0xFFF1F5F9) else MaterialTheme.colorScheme.onSurface
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (msg.isUser) userBubbleBg else aiBubbleBg,
                                    border = if (isDarkTheme) BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)) else null,
                                    modifier = Modifier.widthIn(max = 310.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = msg.text,
                                            color = if (msg.isUser) Color.White else aiBubbleText,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        if (!msg.isUser && !msg.modelBadge.isNullOrBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = msg.modelBadge,
                                                fontSize = 10.sp,
                                                color = if (isDarkTheme) Color(0xFF94A3B8) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                // Interactive Cascadea Product Cards inside AI Chat
                                if (msg.suggestedProducts.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(msg.suggestedProducts, key = { it.id }) { prod ->
                                            val price = CurrencyConverter.formatConverted(prod.currentPrice, prod.currency, selectedCurrency, liveRates)
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier.width(155.dp).clickable { navigator.push(ProductDetailsScreen(prod.id)) }
                                            ) {
                                                Column {
                                                    AsyncImage(
                                                        model = prod.mediaUrls.firstOrNull(),
                                                        contentDescription = prod.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxWidth().height(90.dp)
                                                    )
                                                    Column(modifier = Modifier.padding(8.dp)) {
                                                        Text(prod.name, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(price, color = Color(0xFFFF9800), fontWeight = FontWeight.Black, fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Interactive Echoes Event / Post Cards inside AI Chat
                                if (msg.suggestedPosts.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        msg.suggestedPosts.forEach { post ->
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier.fillMaxWidth(0.92f).clickable {
                                                    navigator.push(com.nephclick.eyefield.ui.profile.ProfileScreen(post.userId))
                                                }
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text(post.content ?: "Echoes Media Post", fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    if (!post.location.isNullOrBlank()) {
                                                        Text("📍 ${post.location}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // 1-Tap Settings Action Chips
                                if (msg.settingActions.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        msg.settingActions.forEach { act ->
                                            AssistChip(
                                                onClick = { executeSettingAction(act) },
                                                label = { Text(act.label, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (isTyping) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text("Endocard is thinking...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Live Camera (Gemini-Live style vision agent)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.size(42.dp).clickable { aiLiveCameraLauncher() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.Camera,
                                contentDescription = "Live Camera",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    // Gallery Photo to Agent
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(42.dp).clickable { aiGalleryLauncher() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.Document,
                                contentDescription = "Send Photo",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    // Voice Soundwave Agent Trigger
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(42.dp).clickable { showVoicePopup = true }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.Mic,
                                contentDescription = "Voice Agent",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = currentInput,
                        onValueChange = { currentInput = it },
                        placeholder = { Text("Ask, speak, or show Endocard...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp)
                    )
                    Button(
                        onClick = { sendMessage(currentInput) },
                        enabled = currentInput.isNotBlank() && !isTyping,
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(imageVector = AppIcons.ArrowForward, contentDescription = "Send", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // Voice-First Soundwave Agent Popup (shown by default when entering Endocard)
        if (showVoicePopup) {
            val waveTransition = rememberInfiniteTransition()
            val wave1 by waveTransition.animateFloat(0.3f, 1.0f, infiniteRepeatable(tween(420), RepeatMode.Reverse))
            val wave2 by waveTransition.animateFloat(0.5f, 1.0f, infiniteRepeatable(tween(560), RepeatMode.Reverse))
            val wave3 by waveTransition.animateFloat(0.25f, 0.95f, infiniteRepeatable(tween(360), RepeatMode.Reverse))
            val wave4 by waveTransition.animateFloat(0.45f, 1.0f, infiniteRepeatable(tween(490), RepeatMode.Reverse))
            val waveHeights = listOf(wave3, wave1, wave2, wave4, wave1, wave3, wave2)

            Dialog(
                onDismissRequest = { narrator.stop(); showVoicePopup = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 14.dp,
                    modifier = Modifier.fillMaxWidth(0.92f)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Glowing Soundwave Orb
                        Box(
                            modifier = Modifier
                                .size(104.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                                        )
                                    )
                                )
                                .clickable {
                                    narrator.stop()
                                    voiceInputLauncher()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.height(48.dp)
                            ) {
                                waveHeights.forEach { h ->
                                    Box(
                                        modifier = Modifier
                                            .width(5.dp)
                                            .fillMaxHeight(h)
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Text(
                            text = "Endocard AI Agent",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.primary
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = voiceGreeting,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(20.dp))

                        // Primary Voice Conversation Button (default)
                        Button(
                            onClick = {
                                narrator.stop()
                                voiceInputLauncher()
                            },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(imageVector = AppIcons.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (activeLang == "fr") "Parler à Endocard" else "Speak to Endocard",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        // Live Camera & Send Photo Vision Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    narrator.stop()
                                    showVoicePopup = false
                                    aiLiveCameraLauncher()
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Icon(imageVector = AppIcons.Camera, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (activeLang == "fr") "Caméra Live" else "Live Camera",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    narrator.stop()
                                    showVoicePopup = false
                                    aiGalleryLauncher()
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Icon(imageVector = AppIcons.Document, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (activeLang == "fr") "Envoyer Photo" else "Send Photo",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        TextButton(
                            onClick = {
                                narrator.stop()
                                showVoicePopup = false
                            }
                        ) {
                            Text(
                                text = if (activeLang == "fr") "Écrire à la place" else "Type instead",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
