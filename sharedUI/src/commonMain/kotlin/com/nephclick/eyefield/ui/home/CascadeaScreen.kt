package com.nephclick.eyefield.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eyefield.sharedui.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Product
import coil3.compose.AsyncImage
import androidx.compose.foundation.BorderStroke
import com.nephclick.eyefield.ui.components.IosSlidingPicker
import com.nephclick.eyefield.ui.components.AppIcons
import com.nephclick.eyefield.theme.CascadeaMeshLightTop
import com.nephclick.eyefield.theme.CascadeaMeshLightMid
import com.nephclick.eyefield.theme.CascadeaMeshLightBottom
import com.nephclick.eyefield.theme.CascadeaMeshDarkTop
import com.nephclick.eyefield.theme.CascadeaMeshDarkMid
import com.nephclick.eyefield.theme.CascadeaMeshDarkBottom
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import com.nephclick.eyefield.ui.adaptive.rememberAdaptive
import io.github.jan.supabase.auth.auth

private fun countryToCurrency(country: String?): String {
    val c = country?.trim()?.lowercase() ?: return "USD"
    return when {
        c.contains("burundi") -> "BIF"
        c.contains("south africa") || c.contains("afrique du sud") -> "ZAR"
        c.contains("uganda") || c.contains("ouganda") -> "UGX"
        c.contains("kenya") -> "KES"
        c.contains("tanzania") || c.contains("tanzanie") -> "TZS"
        c.contains("rwanda") -> "RWF"
        c.contains("congo") && (c.contains("dr") || c.contains("rdc") || c.contains("dem")) -> "CDF"
        c.contains("cameroon") || c.contains("cameroun") || c.contains("gabon") || c.contains("chad") || c.contains("tchad") || c.contains("central african") || c.contains("congo") -> "XAF"
        c.contains("senegal") || c.contains("sénégal") || c.contains("ivory") || c.contains("ivoire") || c.contains("mali") || c.contains("burkina") || c.contains("benin") || c.contains("bénin") || c.contains("togo") || c.contains("niger") || c.contains("guinea-bissau") -> "XOF"
        c.contains("nigeria") -> "NGN"
        c.contains("ghana") -> "GHS"
        c.contains("egypt") || c.contains("égypte") -> "EGP"
        c.contains("morocco") || c.contains("maroc") -> "MAD"
        c.contains("ethiopia") || c.contains("éthiopie") -> "ETB"
        c.contains("zambia") || c.contains("zambie") -> "ZMW"
        c.contains("botswana") -> "BWP"
        c.contains("mozambique") -> "MZN"
        c.contains("tunisia") || c.contains("tunisie") -> "TND"
        c.contains("algeria") || c.contains("algérie") -> "DZD"
        c.contains("sweden") || c.contains("suède") -> "SEK"
        c.contains("norway") || c.contains("norvège") -> "NOK"
        c.contains("denmark") || c.contains("danemark") -> "DKK"
        c.contains("switzerland") || c.contains("suisse") -> "CHF"
        c.contains("poland") || c.contains("pologne") -> "PLN"
        c.contains("czech") || c.contains("tchéquie") -> "CZK"
        c.contains("hungary") || c.contains("hongrie") -> "HUF"
        c.contains("romania") || c.contains("roumanie") -> "RON"
        c.contains("turkey") || c.contains("turquie") -> "TRY"
        c.contains("united kingdom") || c.contains("uk") || c.contains("royaume-uni") -> "GBP"
        c.contains("france") || c.contains("germany") || c.contains("allemagne") || c.contains("belgium") || c.contains("belgique") || c.contains("italy") || c.contains("spain") || c.contains("netherlands") || c.contains("portugal") || c.contains("ireland") || c.contains("austria") || c.contains("finland") -> "EUR"
        c.contains("canada") -> "CAD"
        c.contains("australia") -> "AUD"
        c.contains("japan") -> "JPY"
        c.contains("china") -> "CNY"
        c.contains("india") -> "INR"
        c.contains("emirates") || c.contains("uae") -> "AED"
        c.contains("united states") || c.contains("usa") -> "USD"
        else -> "USD"
    }
}

class CascadeaScreen : Screen {
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        var selectedCurrency by remember {
            val saved = com.nephclick.eyefield.utils.PersistentCache.getString("selected_currency")
            val initialCountry = com.nephclick.eyefield.utils.GlobalState.currentUser.value?.country
                ?: Supabase.currentUserId()?.let { Supabase.getCachedProfile(it)?.country }
            val resolved = saved ?: countryToCurrency(initialCountry)
            com.nephclick.eyefield.utils.GlobalState.selectedCurrency.value = resolved
            mutableStateOf(resolved)
        }
        var userManuallySelectedCurrency by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            try {
                val uid = Supabase.currentUserId()
                if (uid != null && !userManuallySelectedCurrency && com.nephclick.eyefield.utils.PersistentCache.getString("selected_currency").isNullOrBlank()) {
                    val profile = Supabase.getCachedProfile(uid) ?: Supabase.fetchProfile(uid)
                    if (!profile?.country.isNullOrBlank()) {
                        val mapped = countryToCurrency(profile?.country)
                        selectedCurrency = mapped
                        com.nephclick.eyefield.utils.GlobalState.selectedCurrency.value = mapped
                    }
                }
            } catch (_: Exception) {}
        }

        val currencies = listOf(
            // Africa
            "BIF", "XOF", "XAF", "ZAR", "UGX", "KES", "TZS", "RWF", "CDF",
            "NGN", "GHS", "EGP", "MAD", "ETB", "ZMW", "BWP", "MZN", "TND", "DZD",
            // Europe
            "EUR", "GBP", "SEK", "NOK", "DKK", "CHF", "PLN", "CZK", "HUF", "RON", "TRY",
            // Global
            "USD", "CAD", "AUD", "JPY", "CNY", "INR", "AED"
        )
        val currencyFlags = mapOf(
            "BIF" to "🇧🇮", "XOF" to "🇸🇳", "XAF" to "🇨🇲", "ZAR" to "🇿🇦",
            "UGX" to "🇺🇬", "KES" to "🇰🇪", "TZS" to "🇹🇿", "RWF" to "🇷🇼",
            "CDF" to "🇨🇩", "NGN" to "🇳🇬", "GHS" to "🇬🇭", "EGP" to "🇪🇬",
            "MAD" to "🇲🇦", "ETB" to "🇪🇹", "ZMW" to "🇿🇲", "BWP" to "🇧🇼",
            "MZN" to "🇲🇿", "TND" to "🇹🇳", "DZD" to "🇩🇿",
            "EUR" to "🇪🇺", "GBP" to "🇬🇧", "SEK" to "🇸🇪", "NOK" to "🇳🇴",
            "DKK" to "🇩🇰", "CHF" to "🇨🇭", "PLN" to "🇵🇱", "CZK" to "🇨🇿",
            "HUF" to "🇭🇺", "RON" to "🇷🇴", "TRY" to "🇹🇷",
            "USD" to "🇺🇸", "CAD" to "🇨🇦", "AUD" to "🇦🇺", "JPY" to "🇯🇵",
            "CNY" to "🇨🇳", "INR" to "🇮🇳", "AED" to "🇦🇪"
        )
        val currencyNames = mapOf(
            "BIF" to "🇧🇮 Burundi (BIF)", "XOF" to "🇸🇳 CFA West (XOF)", "XAF" to "🇨🇲 CFA Central (XAF)",
            "ZAR" to "🇿🇦 South Africa (ZAR)", "UGX" to "🇺🇬 Uganda (UGX)", "KES" to "🇰🇪 Kenya (KES)",
            "TZS" to "🇹🇿 Tanzania (TZS)", "RWF" to "🇷🇼 Rwanda (RWF)", "CDF" to "🇨🇩 DR Congo (CDF)",
            "NGN" to "🇳🇬 Nigeria (NGN)", "GHS" to "🇬🇭 Ghana (GHS)", "EGP" to "🇪🇬 Egypt (EGP)",
            "MAD" to "🇲🇦 Morocco (MAD)", "ETB" to "🇪🇹 Ethiopia (ETB)", "ZMW" to "🇿🇲 Zambia (ZMW)",
            "BWP" to "🇧🇼 Botswana (BWP)", "MZN" to "🇲🇿 Mozambique (MZN)", "TND" to "🇹🇳 Tunisia (TND)",
            "DZD" to "🇩🇿 Algeria (DZD)",
            "EUR" to "🇪🇺 Euro (EUR)", "GBP" to "🇬🇧 UK Pound (GBP)", "SEK" to "🇸🇪 Sweden (SEK)",
            "NOK" to "🇳🇴 Norway (NOK)", "DKK" to "🇩🇰 Denmark (DKK)", "CHF" to "🇨🇭 Switzerland (CHF)",
            "PLN" to "🇵🇱 Poland (PLN)", "CZK" to "🇨🇿 Czechia (CZK)", "HUF" to "🇭🇺 Hungary (HUF)",
            "RON" to "🇷🇴 Romania (RON)", "TRY" to "🇹🇷 Turkey (TRY)",
            "USD" to "🇺🇸 US Dollar (USD)", "CAD" to "🇨🇦 Canada (CAD)", "AUD" to "🇦🇺 Australia (AUD)",
            "JPY" to "🇯🇵 Japan (JPY)", "CNY" to "🇨🇳 China (CNY)", "INR" to "🇮🇳 India (INR)", "AED" to "🇦🇪 UAE (AED)"
        )
        var showCurrencyDropdown by remember { mutableStateOf(false) }

        var searchQuery by remember { mutableStateOf("") }
        var showCameraPopup by remember { mutableStateOf(false) }
        var showFilterPopup by remember { mutableStateOf(false) }
        
        var selectedFilterCategory by remember { mutableStateOf("") }
        var showFilterCategoryDropdown by remember { mutableStateOf(false) }
        val filterCategories = listOf("House and equipment", "Electronique & Tech", "Fashion & Women Accessories", "Vehicle", "Art & Craft", "Real Estate", "Hardware", "Accomondation", "Others")

        
        var selectedFilterPrice by remember { mutableStateOf("") }
        var showFilterPriceDropdown by remember { mutableStateOf(false) }
        val mockPrices = listOf("Under 50,000", "50,000 - 100,000", "100,000 - 500,000", "Above 500,000")
        
        var selectedFilterType by remember { mutableStateOf("") }
        val filterTypes = listOf("Latest", "Featured", "Limited Edition")
        
        var isSimulatingSearch by remember { mutableStateOf(false) }
        val coroutineScope = rememberCoroutineScope()
        
        val noMatchFoundMsg = stringResource(Res.string.no_match_found)
        val visualMatchFailedMsg = stringResource(Res.string.visual_match_failed)
        val handleImagePicked: (ByteArray?) -> Unit = { bytes ->
            if (bytes != null) {
                isSimulatingSearch = true
                coroutineScope.launch {
                    try {
                        val base64Image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            val compressed = com.nephclick.eyefield.utils.compressImage(bytes, maxWidth = 1024, maxHeight = 1024, quality = 80)
                            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
                            kotlin.io.encoding.Base64.Default.encode(compressed)
                        }
                        // Photo search through Endocard (server-side OpenRouter key; works for every user)
                        val vision = com.nephclick.eyefield.utils.EndocardAgent.complete(
                            systemPrompt = "You help people search a marketplace from a photo. Reply with ONLY a 1-4 word search phrase naming the main product in the photo (for example: red sneakers). No sentences.",
                            userMessage = com.nephclick.eyefield.utils.EndocardAgent.imageMessage("What product is this?", base64Image),
                            task = "vision"
                        )
                        val phrase = vision.text.lines().firstOrNull().orEmpty().trim().trim('.', '"', '\'')
                        searchQuery = if (vision.error == null && phrase.isNotBlank() && phrase.length <= 60) phrase else noMatchFoundMsg
                    } catch (e: Throwable) {
                        searchQuery = visualMatchFailedMsg
                    }
                    isSimulatingSearch = false
                    showCameraPopup = false
                }
            } else {
                isSimulatingSearch = false
                showCameraPopup = false
            }
        }
        
        val cameraLauncher = com.nephclick.eyefield.utils.rememberCameraLauncher(onImagePicked = handleImagePicked)
        val galleryLauncher = com.nephclick.eyefield.utils.rememberGalleryLauncher(onImagePicked = handleImagePicked)

        
        var showMoreNew by remember { mutableStateOf(false) }
        var showMoreLimited by remember { mutableStateOf(false) }
        var showMoreFeatured by remember { mutableStateOf(false) }
        var showMoreBestValue by remember { mutableStateOf(false) }
        
        var allProducts by remember { mutableStateOf<List<Product>>(emptyList()) }
        var isLoadingProducts by remember { mutableStateOf(true) }
        var productRatingStats by remember { mutableStateOf<Map<String, Pair<Double, Int>>>(emptyMap()) }
        var cascadeaPromoCards by remember { mutableStateOf<List<com.nephclick.eyefield.models.PromoCard>>(emptyList()) }
        LaunchedEffect(Unit) {
            try {
                val raw = Supabase.fetchPromoCards()
                val nowMs = com.nephclick.eyefield.utils.getCurrentTimeMillis()
                val active = mutableListOf<com.nephclick.eyefield.models.PromoCard>()
                raw.forEach { card ->
                    val expMs = com.nephclick.eyefield.utils.parseIsoToEpochMillis(card.expiresAt)
                    if (expMs > 0L && nowMs > expMs) {
                        if (card.id.isNotBlank()) {
                            launch { Supabase.deletePromoCard(card.id) }
                        }
                    } else {
                        active.add(card)
                    }
                }
                cascadeaPromoCards = active
            } catch (_: Exception) {
                cascadeaPromoCards = emptyList()
            }
        }
        var liveUgxRates by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }

        LaunchedEffect(Unit) {
            launch {
                try {
                    productRatingStats = Supabase.fetchAllProductRatingStats()
                } catch (_: Exception) {}
            }
            launch {
                try {
                    val live = Supabase.fetchLiveUgxExchangeRates()
                    if (!live.isNullOrEmpty()) {
                        liveUgxRates = live
                        com.nephclick.eyefield.utils.GlobalState.liveUgxRates.value = live
                    }
                } catch (_: Exception) {}
            }
            try {
                val cached = com.nephclick.eyefield.utils.PersistentCache.getString("cached_products")
                if (!cached.isNullOrEmpty()) {
                    try { allProducts = kotlinx.serialization.json.Json.decodeFromString(cached) } catch(e: Exception) {}
                }
                val fresh = Supabase.fetchProducts()
                allProducts = fresh
                com.nephclick.eyefield.utils.PersistentCache.saveString("cached_products", kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.nephclick.eyefield.models.Product.serializer()), fresh.take(8)))
            } catch (e: Exception) {} finally {
                isLoadingProducts = false
            }
        }

        val adaptive = rememberAdaptive()
        // Grid scales with screen width: 2 columns on phones, up to 6 on large tablets/desktop.
        val gridColumns = adaptive.columns(minItemWidth = 160.dp, min = 2, max = 6)
        val collapsedCount = gridColumns * 2
        val expandedCount = gridColumns * 4

        val isDark = com.nephclick.eyefield.utils.GlobalState.isDarkMode.value ?: androidx.compose.foundation.isSystemInDarkTheme()
        val cascadeaBrush = Brush.verticalGradient(
            colors = if (isDark) {
                listOf(CascadeaMeshDarkTop, CascadeaMeshDarkMid, CascadeaMeshDarkBottom)
            } else {
                listOf(CascadeaMeshLightTop, CascadeaMeshLightMid, CascadeaMeshLightBottom)
            }
        )
        // Cascadea always keeps its signature vibrant Orange accent
        val cascadeaOrangeScheme = MaterialTheme.colorScheme.copy(
            primary = Color(0xFFFF9800),
            onPrimary = Color.White,
            secondary = Color(0xFFFF9800),
            onSecondary = Color.White
        )

        MaterialTheme(colorScheme = cascadeaOrangeScheme) {
        Scaffold(
            containerColor = Color.Transparent
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cascadeaBrush)
                    .padding(paddingValues)
                    .statusBarsPadding(),
                contentAlignment = Alignment.TopCenter
            ) {
            Column(
                modifier = Modifier
                    .widthIn(max = adaptive.contentMaxWidth)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = adaptive.horizontalPadding, vertical = 16.dp)
            ) {
                // Top App Bar Area
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EyeField",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(if (adaptive.isNarrow) 6.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Endocard Button
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clickable { navigator.push(AiScreen()) }
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Image(
                                    painter = painterResource(Res.drawable.ai_robot),
                                    contentDescription = "AI Robot",
                                    modifier = Modifier.size(16.dp),
                                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.secondary)
                                )
                                if (!adaptive.isNarrow) {
                                Spacer(Modifier.width(4.dp))
                                Text("ENDOCARD", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.secondary, maxLines = 1)
                                }
                            }
                        }

                        // Currency Selector (iOS-style Sliding Picker — Auto-set from Profile Country)
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clickable { showCurrencyDropdown = true }
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                currencyFlags[selectedCurrency]?.let { Text(it, style = MaterialTheme.typography.labelSmall) } ?: androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.Globe, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(selectedCurrency, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.width(3.dp))
                                Icon(
                                    imageVector = AppIcons.ChevronDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        // Add Button
                        FloatingActionButton(
                            onClick = { navigator.push(CreateProductScreen()) },
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(36.dp),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("+", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }

                // Divider between header and page content
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 0.5.dp
                )

                // Title Area — wraps the buttons under the title on narrow screens
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cascadea",
                        style = when {
                            adaptive.isNarrow -> MaterialTheme.typography.headlineLarge
                            adaptive.isCompact -> MaterialTheme.typography.displaySmall
                            else -> MaterialTheme.typography.displayMedium
                        }.copy(fontWeight = FontWeight.Black),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                    
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { navigator.push(BookScreen()) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                contentColor = MaterialTheme.colorScheme.secondary
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(stringResource(Res.string.book), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        }
                        OutlinedButton(
                            onClick = { navigator.push(KopeScreen()) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                contentColor = MaterialTheme.colorScheme.secondary
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(stringResource(Res.string.kope), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(Res.string.cascadea_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Search Bar
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(Res.string.search_placeholder), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        cursorColor = MaterialTheme.colorScheme.primary,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    trailingIcon = {
                        Row(modifier = Modifier.padding(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(Res.drawable.photo_camera),
                                contentDescription = "Camera",
                                modifier = Modifier.size(24.dp).clickable { showCameraPopup = true },
                                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                            Image(
                                painter = painterResource(Res.drawable.filter),
                                contentDescription = "Filter",
                                modifier = Modifier.size(24.dp).clickable { showFilterPopup = true },
                                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                    }
                )
                
                // Active Search State (Simulated list drop down -> Real list)
                if (searchQuery.isNotBlank()) {
                    var searchResults by remember { mutableStateOf<List<Product>>(emptyList()) }
                    var isSearching by remember { mutableStateOf(false) }

                    LaunchedEffect(searchQuery) {
                        isSearching = true
                        delay(500) // Debounce
                        searchResults = Supabase.searchProducts(searchQuery)
                        isSearching = false
                    }
                    
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 4.dp
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(org.jetbrains.compose.resources.stringResource(Res.string.results_for).replace("%s", searchQuery), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            
                            if (isSearching) {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                            } else if (searchResults.isEmpty()) {
                                Text(stringResource(Res.string.no_products_found), style = MaterialTheme.typography.bodySmall)
                            } else {
                                searchResults.forEach { product ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { navigator.push(ProductDetailsScreen(product.id)) },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val mediaUrl = product.mediaUrls.firstOrNull()
                                        if (mediaUrl != null) {
                                            AsyncImage(
                                                model = mediaUrl,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(4.dp))
                                            )
                                        } else {
                                            Box(modifier = Modifier.size(32.dp).background(Color.Gray, RoundedCornerShape(4.dp)))
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(product.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Full-width Admin-curated Cascadea Promotional Banner Carousel (auto-slides every 3s in a continuous loop)
                if (cascadeaPromoCards.isNotEmpty()) {
                    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { cascadeaPromoCards.size })
                    LaunchedEffect(cascadeaPromoCards.size) {
                        if (cascadeaPromoCards.size > 1) {
                            while (true) {
                                delay(3000)
                                val next = (pagerState.currentPage + 1) % cascadeaPromoCards.size
                                pagerState.animateScrollToPage(next)
                            }
                        }
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        androidx.compose.foundation.pager.HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxWidth().height(175.dp)
                        ) { page ->
                            val promo = cascadeaPromoCards[page]
                            val linkedIds = buildList {
                                addAll(promo.productIds)
                                promo.productId?.trim()?.takeIf { it.isNotBlank() && it !in this }?.let { add(it) }
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable {
                                        val ext = promo.externalUrl?.trim()
                                        when {
                                            ext != null && ext.startsWith("profile:") -> {
                                                val sellerId = ext.removePrefix("profile:").trim()
                                                if (sellerId.isNotBlank()) {
                                                    navigator.push(com.nephclick.eyefield.ui.profile.ProfileScreen(sellerId))
                                                }
                                            }
                                            linkedIds.isNotEmpty() -> {
                                                navigator.push(
                                                    PromotionCollectionScreen(
                                                        title = promo.title ?: "Cascadea Spotlight",
                                                        bannerImageUrl = promo.imageUrl,
                                                        productIds = linkedIds,
                                                        expiresAt = promo.expiresAt
                                                    )
                                                )
                                            }
                                            ext != null && ext.startsWith("product:") -> {
                                                val prodId = ext.removePrefix("product:").trim()
                                                if (prodId.isNotBlank()) {
                                                    navigator.push(ProductDetailsScreen(prodId))
                                                }
                                            }
                                        }
                                    },
                                shape = RoundedCornerShape(20.dp),
                                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    AsyncImage(
                                        model = promo.imageUrl,
                                        contentDescription = promo.title ?: "Promotional Banner",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                                )
                                            )
                                    )
                                    Surface(
                                        color = Color(0xFFFF9800),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                                    ) {
                                        Text(
                                            text = if (linkedIds.size > 1) "${linkedIds.size} DEALS" else "SPOTLIGHT",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.align(Alignment.BottomStart).padding(14.dp)
                                    ) {
                                        Text(
                                            text = promo.title?.ifBlank { "Cascadea Spotlight" } ?: "Cascadea Spotlight",
                                            color = Color.White,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Tap to view promotions",
                                            color = Color.White.copy(alpha = 0.85f),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                        if (cascadeaPromoCards.size > 1) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                repeat(cascadeaPromoCards.size) { idx ->
                                    val active = pagerState.currentPage == idx
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 3.dp)
                                            .height(6.dp)
                                            .width(if (active) 18.dp else 6.dp)
                                            .clip(CircleShape)
                                            .background(if (active) Color(0xFFFF9800) else MaterialTheme.colorScheme.outlineVariant)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Helper for generating dynamic product list
                @Composable
                fun LiveProductGrid(items: List<Product>, maxItems: Int) {
                    val displayItems = items.take(maxItems)
                    val columns = gridColumns
                    val rows = (displayItems.size + columns - 1) / columns
                    
                    if (displayItems.isEmpty() && !isLoadingProducts) {
                        Text(stringResource(Res.string.no_products_available), modifier = Modifier.padding(16.dp))
                    } else {
                        val gap = if (adaptive.isNarrow) 10.dp else 16.dp
                        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                            for (r in 0 until rows) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                    for (c in 0 until columns) {
                                        val index = r * columns + c
                                        if (index < displayItems.size) {
                                            val product = displayItems[index]
                                            val stats = productRatingStats[product.id]
                                            val realAvg = stats?.first ?: product.ratingAvg
                                            val realReviewCount = stats?.second ?: 0
                                            val canDeleteProduct = com.nephclick.eyefield.utils.rememberCanModerate(product.sellerId)
                                            Box(modifier = Modifier.weight(1f)) {
                                                ProductCard(
                                                    title = product.name,
                                                    price = product.currentPrice.toString(),
                                                    productCurrency = product.currency,
                                                    targetCurrency = selectedCurrency,
                                                    ratingAvg = realAvg,
                                                    reviewCount = realReviewCount,
                                                    liveRates = liveUgxRates,
                                                    mediaUrl = product.mediaUrls.firstOrNull(),
                                                    isLimitedEdition = product.isLimitedEdition,
                                                    canDelete = canDeleteProduct,
                                                    onDelete = {
                                                        com.nephclick.eyefield.utils.GlobalState.hiddenProductIds.value =
                                                            com.nephclick.eyefield.utils.GlobalState.hiddenProductIds.value + product.id
                                                        allProducts = allProducts.filter { it.id != product.id }
                                                        coroutineScope.launch {
                                                            val ok = Supabase.deleteProduct(product.id)
                                                            if (!ok) {
                                                                // Server refused (RLS) — un-hide and reload so the UI doesn't lie
                                                                com.nephclick.eyefield.utils.GlobalState.hiddenProductIds.value =
                                                                    com.nephclick.eyefield.utils.GlobalState.hiddenProductIds.value - product.id
                                                                try { allProducts = Supabase.fetchProducts() } catch (_: Exception) {}
                                                            }
                                                        }
                                                    },
                                                    onClick = { navigator.push(ProductDetailsScreen(product.id)) }
                                                )
                                            }
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // New Cascadea Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(Res.string.new_cascadea), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp))
                    Text(
                        text = stringResource(Res.string.all_products),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.clickable { navigator.push(AllProductsScreen()) }
                    )
                }
                val visibleProducts = allProducts.filter { it.id !in com.nephclick.eyefield.utils.GlobalState.hiddenProductIds.value }
                
                Spacer(modifier = Modifier.height(16.dp))
                LiveProductGrid(items = visibleProducts, maxItems = if (showMoreNew) expandedCount else collapsedCount)
                TextButton(onClick = { showMoreNew = !showMoreNew }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (showMoreNew) stringResource(Res.string.show_less) else stringResource(Res.string.more_new_cascadea))
                }

                Spacer(modifier = Modifier.height(24.dp))
                // Limited Offer Section
                Text(stringResource(Res.string.limited_offer), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = Color.Red)
                Spacer(modifier = Modifier.height(16.dp))
                LiveProductGrid(items = visibleProducts.filter { it.isLimitedEdition }, maxItems = if (showMoreLimited) expandedCount else collapsedCount)
                TextButton(onClick = { showMoreLimited = !showMoreLimited }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (showMoreLimited) stringResource(Res.string.show_less) else stringResource(Res.string.more_limited_offers))
                }

                Spacer(modifier = Modifier.height(24.dp))
                // Featured Product Section (Sorted by Likes)
                Text(stringResource(Res.string.featured_product), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                Spacer(modifier = Modifier.height(16.dp))
                LiveProductGrid(items = visibleProducts.sortedByDescending { it.likesCount }, maxItems = if (showMoreFeatured) expandedCount else collapsedCount)
                TextButton(onClick = { showMoreFeatured = !showMoreFeatured }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (showMoreFeatured) stringResource(Res.string.show_less) else stringResource(Res.string.more_featured))
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                // Best for Value Products Section (Sorted by Price)
                Text(stringResource(Res.string.best_for_value), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                Spacer(modifier = Modifier.height(16.dp))
                LiveProductGrid(items = visibleProducts.sortedBy { it.currentPrice }, maxItems = if (showMoreBestValue) expandedCount else collapsedCount)
                TextButton(onClick = { showMoreBestValue = !showMoreBestValue }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (showMoreBestValue) stringResource(Res.string.show_less) else stringResource(Res.string.more_value_products))
                }
                
                Spacer(modifier = Modifier.height(80.dp)) // padding for bottom nav
            }
            }
        }

        if (showCameraPopup) {
            ModalBottomSheet(
                onDismissRequest = { showCameraPopup = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                    Text(stringResource(Res.string.search_with_image), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    if (isSimulatingSearch) {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(stringResource(Res.string.analyzing_image), modifier = Modifier.align(Alignment.CenterHorizontally))
                    } else {
                        Button(
                            onClick = { cameraLauncher() },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Text(stringResource(Res.string.take_image_camera))
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { galleryLauncher() },

                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Text(stringResource(Res.string.choose_from_gallery))
                        }
                    }
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }

        if (showFilterPopup) {
            ModalBottomSheet(
                onDismissRequest = { showFilterPopup = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(stringResource(Res.string.filters), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    
                    // Filter Category
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { showFilterCategoryDropdown = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(stringResource(Res.string.main_category), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (selectedFilterCategory.isNotBlank()) selectedFilterCategory else "All categories",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.ChevronDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }

                    // Filter Price
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { showFilterPriceDropdown = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(stringResource(Res.string.price_range), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (selectedFilterPrice.isNotBlank()) selectedFilterPrice else "Any price",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.ChevronDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }

                    // Filter Types
                    Text(stringResource(Res.string.type), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        filterTypes.forEach { fType ->
                            FilterChip(
                                selected = selectedFilterType == fType,
                                onClick = { selectedFilterType = fType },
                                label = { Text(fType) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { showFilterPopup = false },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Text(stringResource(Res.string.apply_filters))
                    }
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }

        if (showCurrencyDropdown) {
            val currencyLabels = currencies.map { currencyNames[it] ?: it }
            IosSlidingPicker(
                title = stringResource(Res.string.select_currency),
                items = currencyLabels,
                selectedItem = currencyNames[selectedCurrency] ?: selectedCurrency,
                searchable = true,
                searchPlaceholder = stringResource(Res.string.search_currency_placeholder),
                onItemSelected = { label ->
                    val code = label.substringAfterLast("(").substringBefore(")").ifBlank { label }
                    selectedCurrency = code
                    com.nephclick.eyefield.utils.GlobalState.selectedCurrency.value = code
                    com.nephclick.eyefield.utils.PersistentCache.saveString("selected_currency", code)
                    userManuallySelectedCurrency = true
                    showCurrencyDropdown = false
                },
                onDismissRequest = { showCurrencyDropdown = false }
            )
        }

        if (showFilterCategoryDropdown) {
            IosSlidingPicker(
                title = stringResource(Res.string.main_category),
                items = listOf("All categories") + filterCategories,
                selectedItem = if (selectedFilterCategory.isNotBlank()) selectedFilterCategory else "All categories",
                onItemSelected = { cat ->
                    selectedFilterCategory = if (cat == "All categories") "" else cat
                    showFilterCategoryDropdown = false
                },
                onDismissRequest = { showFilterCategoryDropdown = false }
            )
        }

        if (showFilterPriceDropdown) {
            IosSlidingPicker(
                title = stringResource(Res.string.price_range),
                items = listOf("Any price") + mockPrices,
                selectedItem = if (selectedFilterPrice.isNotBlank()) selectedFilterPrice else "Any price",
                onItemSelected = { priceRange ->
                    selectedFilterPrice = if (priceRange == "Any price") "" else priceRange
                    showFilterPriceDropdown = false
                },
                onDismissRequest = { showFilterPriceDropdown = false }
            )
        }
        }
    }

    private fun normalizeCurrencyCode(raw: String): String {
        val c = raw.trim().uppercase()
        return when (c) {
            "$", "US$", "DOLLAR", "DOLLARS" -> "USD"
            "€", "EURO" -> "EUR"
            "£", "POUND" -> "GBP"
            "FCFA", "CFA" -> "XOF"
            "USH", "UGSH" -> "UGX"
            "KSH" -> "KES"
            "TSH" -> "TZS"
            "FBU" -> "BIF"
            "FRW" -> "RWF"
            "FC" -> "CDF"
            else -> c.take(3).ifBlank { "USD" }
        }
    }

    @Composable
    private fun ProductCard(
        title: String,
        price: String,
        productCurrency: String,
        targetCurrency: String,
        ratingAvg: Double,
        reviewCount: Int,
        liveRates: Map<String, Double>,
        mediaUrl: String?,
        isLimitedEdition: Boolean,
        canDelete: Boolean = false,
        onDelete: (() -> Unit)? = null,
        onClick: () -> Unit
    ) {
        // Fallback rates relative to 1 UGX, overridden dynamically by live daily rates when fetched
        val fallbackUgxRates = mapOf(
            "UGX" to 1.0,
            "BIF" to 0.78,
            "XOF" to 0.165,
            "XAF" to 0.165,
            "ZAR" to 0.0049,
            "KES" to 0.035,
            "TZS" to 0.69,
            "RWF" to 0.36,
            "CDF" to 0.76,
            "NGN" to 0.42,
            "GHS" to 0.0041,
            "EGP" to 0.013,
            "MAD" to 0.0027,
            "ETB" to 0.032,
            "ZMW" to 0.0072,
            "BWP" to 0.0036,
            "MZN" to 0.017,
            "TND" to 0.00084,
            "DZD" to 0.036,
            "EUR" to 0.00025,
            "GBP" to 0.00021,
            "SEK" to 0.00285,
            "NOK" to 0.00295,
            "DKK" to 0.00185,
            "CHF" to 0.00024,
            "PLN" to 0.00107,
            "CZK" to 0.0063,
            "HUF" to 0.098,
            "RON" to 0.00123,
            "TRY" to 0.0092,
            "USD" to 0.00027,
            "CAD" to 0.00037,
            "AUD" to 0.00041,
            "JPY" to 0.041,
            "CNY" to 0.00195,
            "INR" to 0.0228,
            "AED" to 0.00099
        )
        val basePrice = price.toDoubleOrNull() ?: 0.0
        val priceString = com.nephclick.eyefield.utils.CurrencyConverter.formatConverted(
            amount = basePrice,
            fromCurrency = productCurrency,
            toCurrency = targetCurrency,
            liveRates = liveRates
        )
        val formattedRating = if (reviewCount > 0 || ratingAvg > 0.0) {
            val rounded = ((ratingAvg * 10.0).toInt() / 10.0)
            "$rounded ($reviewCount)"
        } else {
            "0.0 (0)"
        }
        val adaptive = rememberAdaptive()

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).clickable { onClick() }
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Full background image
                if (mediaUrl != null) {
                    AsyncImage(
                        model = mediaUrl,
                        contentDescription = "Product Image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(Color.DarkGray.copy(alpha = 0.2f)))
                }

                // Price Pill on TOP of product card (Reference Image 3 style with Orange accent)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFFF9800),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        text = priceString,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (isLimitedEdition) {
                    Surface(
                        color = Color(0xFFEF4444),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    ) {
                        Text(
                            text = "Limited",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                if (canDelete && onDelete != null) {
                    var showCardMenu by remember { mutableStateOf(false) }
                    var showCardDeleteConfirm by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 8.dp, top = if (isLimitedEdition) 34.dp else 8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier
                                .size(30.dp)
                                .clickable { showCardMenu = true }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = AppIcons.MoreVertical,
                                    contentDescription = stringResource(Res.string.more_options),
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showCardMenu,
                            onDismissRequest = { showCardMenu = false }
                        ) {
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = AppIcons.Trash,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                text = {
                                    Text(
                                        text = stringResource(Res.string.delete_product),
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                onClick = {
                                    showCardMenu = false
                                    showCardDeleteConfirm = true
                                }
                            )
                        }
                        if (showCardDeleteConfirm) {
                            com.nephclick.eyefield.ui.components.ConfirmDeleteDialog(
                                title = stringResource(Res.string.delete_product),
                                message = stringResource(Res.string.delete_product_confirm),
                                onConfirm = {
                                    showCardDeleteConfirm = false
                                    onDelete()
                                },
                                onDismiss = { showCardDeleteConfirm = false }
                            )
                        }
                    }
                }

                // Bottom Overlay: Title + Real Rating & Review Count
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(if (adaptive.isNarrow) 8.dp else 10.dp)
                ) {
                    Text(
                        text = title,
                        style = (if (adaptive.isNarrow) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(imageVector = com.nephclick.eyefield.ui.components.AppIcons.StarFilled, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = formattedRating,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFFFFC107)
                        )
                    }
                }
            }
        }
    }
}

