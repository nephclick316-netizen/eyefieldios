package com.nephclick.eyefield.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Product
import com.nephclick.eyefield.ui.components.AppIcons
import com.nephclick.eyefield.utils.CurrencyConverter
import com.nephclick.eyefield.utils.GlobalState
import com.nephclick.eyefield.utils.getCurrentTimeMillis
import com.nephclick.eyefield.utils.parseIsoToEpochMillis
import com.nephclick.eyefield.utils.shareText
import kotlinx.coroutines.delay

/**
 * "Cascadea Spotlight" — Dedicated Promotion Collection screen showing all products
 * promoted under a single admin campaign banner, with live expiration countdown,
 * quick sort/filter pills, synced currency conversion, and 1-tap Share.
 */
class PromotionCollectionScreen(
    private val title: String,
    private val bannerImageUrl: String,
    private val productIds: List<String>,
    private val expiresAt: String? = null
) : Screen {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val platformCtx = LocalPlatformContext()
        var products by remember { mutableStateOf<List<Product>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }
        var selectedFilter by remember { mutableStateOf(0) } // 0: All, 1: Lowest Price, 2: Top Rated, 3: Limited
        var nowMs by remember { mutableStateOf(getCurrentTimeMillis()) }

        val selectedCurrency = GlobalState.selectedCurrency.value
        val liveRates = GlobalState.liveUgxRates.value

        LaunchedEffect(Unit) {
            try {
                val all = Supabase.fetchProducts()
                products = if (productIds.isNotEmpty()) {
                    val idSet = productIds.toSet()
                    all.filter { it.id in idSet }
                } else {
                    all.filter { it.isLimitedEdition }.ifEmpty { all.take(12) }
                }
            } catch (_: Exception) {}
            isLoading = false
        }

        LaunchedEffect(expiresAt) {
            if (!expiresAt.isNullOrBlank()) {
                while (true) {
                    nowMs = getCurrentTimeMillis()
                    delay(1000)
                }
            }
        }

        val countdownLabel = remember(expiresAt, nowMs) {
            val expMs = parseIsoToEpochMillis(expiresAt)
            if (expMs <= 0L) null
            else {
                val rem = (expMs - nowMs).coerceAtLeast(0L)
                if (rem == 0L) "Offer Ended"
                else {
                    val totalSecs = rem / 1000L
                    val d = totalSecs / 86400L
                    val h = (totalSecs % 86400L) / 3600L
                    val m = (totalSecs % 3600L) / 60L
                    val s = totalSecs % 60L
                    when {
                        d > 0 -> "Ends in ${d}d ${h}h ${m}m"
                        h > 0 -> "Ends in ${h}h ${m}m ${s}s"
                        else -> "Ends in ${m}m ${s}s"
                    }
                }
            }
        }

        val displayedProducts = remember(products, selectedFilter) {
            when (selectedFilter) {
                1 -> products.sortedBy { it.currentPrice }
                2 -> products.sortedByDescending { it.ratingAvg }
                3 -> products.filter { it.isLimitedEdition }
                else -> products
            }
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = title.ifBlank { "Cascadea Spotlight" },
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(imageVector = AppIcons.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        TextButton(onClick = {
                            shareText(platformCtx, "Check out ${title.ifBlank { "Cascadea Spotlight" }} deals on EyeField!")
                        }) {
                            Text("Share", fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }
        ) { paddingValues ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Full-width Hero Banner
                item(span = { GridItemSpan(2) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(22.dp))
                    ) {
                        AsyncImage(
                            model = bannerImageUrl,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    color = Color(0xFFFF9800),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "CASCADEA SPOTLIGHT",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                if (countdownLabel != null) {
                                    Surface(
                                        color = Color(0xFFEF4444),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            text = "⏱ $countdownLabel",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = title.ifBlank { "Featured Deals" },
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                                color = Color.White
                            )
                            Text(
                                text = "${products.size} curated promotion${if (products.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }

                // Filter & Sort Pills
                item(span = { GridItemSpan(2) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("All Deals", "Lowest Price", "Top Rated", "Limited").forEachIndexed { idx, label ->
                            val sel = selectedFilter == idx
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (sel) Color(0xFFFF9800) else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { selectedFilter = idx }
                            ) {
                                Text(
                                    text = label,
                                    color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                if (isLoading) {
                    item(span = { GridItemSpan(2) }) {
                        Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color(0xFFFF9800))
                        }
                    }
                } else if (displayedProducts.isEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        Box(modifier = Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                            Text("No products in this promotion yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(displayedProducts, key = { it.id }) { prod ->
                        val priceStr = CurrencyConverter.formatConverted(
                            amount = prod.currentPrice,
                            fromCurrency = prod.currency,
                            toCurrency = selectedCurrency,
                            liveRates = liveRates
                        )
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.76f)
                                .clickable { navigator.push(ProductDetailsScreen(prod.id)) }
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = prod.mediaUrls.firstOrNull(),
                                    contentDescription = prod.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFFFF9800),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                                ) {
                                    Text(
                                        text = priceStr,
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.68f))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = prod.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "★ ${((prod.ratingAvg * 10).toInt() / 10.0)}",
                                        color = Color(0xFFFFC107),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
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
