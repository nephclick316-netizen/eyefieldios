package com.nephclick.eyefield.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import coil3.compose.AsyncImage
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Product
import com.nephclick.eyefield.utils.GlobalState
import com.nephclick.eyefield.utils.LocalMediaManager
import com.nephclick.eyefield.utils.compressImage
import com.nephclick.eyefield.utils.rememberCameraLauncher
import com.nephclick.eyefield.utils.rememberGalleryLauncher
import eyefield.sharedui.generated.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.compose.resources.stringResource
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** "outfit" (clothes, shoes, bags, jewellery...), "room" (furniture, decor, art) or null. */
fun visualizeModeFor(product: Product): String? {
    if (product.mediaUrls.none { isProductPhoto(it) }) return null
    // The seller's own choice wins over the automatic guess
    when (product.tryOn) {
        "off" -> return null
        "outfit", "room" -> return product.tryOn
    }
    val text = "${product.name} ${product.mainCategory.orEmpty()} ${product.subCategory.orEmpty()}".lowercase()
    val outfitWords = listOf(
        "fashion", "clothing", "shoe", "jewel", "dress", "shirt", "t-shirt", "blouse", "top", "trouser", "pants", "jeans",
        "skirt", "jacket", "coat", "hoodie", "sweater", "suit", "sneaker", "heel", "sandal", "boot", "slipper", "bag",
        "handbag", "purse", "hat", "cap", "watch", "glasses", "sunglasses", "necklace", "earring", "bracelet", "ring",
        "kitenge", "gomesi", "kanzu", "ankara", "scarf", "belt", "robe", "chemise", "pantalon", "jupe", "veste",
        "chaussure", "basket", "sac", "montre", "lunettes", "collier", "bijou"
    )
    val roomWords = listOf(
        "furniture", "decor", "chair", "table", "desk", "sofa", "couch", "bed", "shelf", "cabinet", "wardrobe", "drawer",
        "lamp", "rug", "carpet", "curtain", "mirror", "painting", "sculpture", "artwork", "frame", "plant", "vase",
        "stool", "bench", "tv stand", "chaise", "bureau", "canapé", "canape", "lit", "étagère", "etagere", "armoire",
        "lampe", "tapis", "rideau", "miroir", "tableau", "fauteuil"
    )
    val isFashionCategory = product.mainCategory?.contains("Fashion", ignoreCase = true) == true
    val isHomeCategory = product.mainCategory?.contains("House", ignoreCase = true) == true ||
        product.mainCategory?.contains("Art", ignoreCase = true) == true
    return when {
        product.listingType == "service" -> null
        isFashionCategory || outfitWords.any { Regex("\\b${Regex.escape(it)}").containsMatchIn(text) } -> "outfit"
        isHomeCategory || roomWords.any { Regex("\\b${Regex.escape(it)}").containsMatchIn(text) } -> "room"
        else -> null
    }
}

private fun isProductPhoto(url: String): Boolean {
    val lower = url.lowercase().substringBefore('?')
    return url.startsWith("https://") && listOf(".mp4", ".mov", ".webm", ".m3u8").none { lower.endsWith(it) }
}

/** Endocard's stylist / interior advice next to the picture. */
@Serializable
data class TryOnAdvice(
    @SerialName("match_score") val matchScore: Int = 0,
    val verdict: String = "",
    val tips: List<String> = emptyList(),
    @SerialName("pairs_with") val pairsWith: List<String> = emptyList(),
    @SerialName("size_note") val sizeNote: String = ""
)

private val adviceJson = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

/** The photo used in this app session (memory only), so "Complete the look" can reuse it. */
private object TryOnSession {
    var photo: ByteArray? = null
    var mode: String? = null
}

/** Optional photo remembered for next time, kept in private storage on this phone only. */
private fun savedPhotoKey(mode: String) = "tryon_saved_photo_${mode}_${Supabase.currentUserId() ?: "anon"}"

/**
 * "Try it on" (clothes, shoes, accessories) / "See it in your space" (furniture, decor): the user
 * takes or picks a photo of themselves or their room, and Endocard (image model set in the Admin
 * Dashboard, through the endocard-ai Edge Function) shows them with the product, plus advice.
 * The photo is not stored by EyeField; the result is only saved if the user taps Save.
 */
class VirtualTryOnScreen(val productId: String, val reuseSessionPhoto: Boolean = false) : Screen {
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalEncodingApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val scope = rememberCoroutineScope()
        val language = GlobalState.currentLanguage.value

        var product by remember { mutableStateOf<Product?>(null) }
        var userPhoto by remember { mutableStateOf<ByteArray?>(null) }
        var result by remember { mutableStateOf<ByteArray?>(null) }
        var resultExt by remember { mutableStateOf("png") }
        var advice by remember { mutableStateOf<TryOnAdvice?>(null) }
        var working by remember { mutableStateOf(false) }
        var errorText by remember { mutableStateOf<String?>(null) }
        var imageFailedNote by remember { mutableStateOf(false) }
        var showOriginal by remember { mutableStateOf(false) }
        var savedPath by remember { mutableStateOf<String?>(null) }
        var unsuitableReason by remember { mutableStateOf<String?>(null) }
        var rememberPhoto by remember { mutableStateOf(false) }
        var matches by remember { mutableStateOf<List<Product>>(emptyList()) }
        var showSendConfirm by remember { mutableStateOf(false) }
        var sendingToSeller by remember { mutableStateOf(false) }

        LaunchedEffect(productId) { product = Supabase.fetchProductDetails(productId) }
        val p = product
        val mode = p?.let { visualizeModeFor(it) } ?: "outfit"
        val isRoom = mode == "room"

        val errLimit = stringResource(Res.string.tryon_daily_limit)
        val errNet = stringResource(Res.string.endocard_no_internet)
        val errGeneric = stringResource(Res.string.endocard_error)
        val errNotConfigured = stringResource(Res.string.ai_unavailable_msg)

        val savedPhotoPath = remember(mode) { mutableStateOf(com.nephclick.eyefield.utils.PersistentCache.getString(savedPhotoKey(mode))?.takeIf { it.isNotBlank() && LocalMediaManager.readFile(it) != null }) }

        fun generate(photo: ByteArray, skipCheck: Boolean = false) {
            val prod = p ?: return
            TryOnSession.photo = photo
            TryOnSession.mode = mode
            if (rememberPhoto) {
                LocalMediaManager.saveOutgoing(photo, com.nephclick.eyefield.utils.ChatMediaKind.IMAGE, "jpg", "tryon_$mode", isPrivate = true)?.let { path ->
                    com.nephclick.eyefield.utils.PersistentCache.saveString(savedPhotoKey(mode), path)
                    savedPhotoPath.value = path
                }
            }
            working = true
            unsuitableReason = null
            matches = emptyList()
            errorText = null
            imageFailedNote = false
            result = null
            advice = null
            savedPath = null
            showOriginal = false
            scope.launch {
                val compressed = withContext(Dispatchers.Default) { compressImage(photo) }
                val dataUrl = "data:image/jpeg;base64," + withContext(Dispatchers.Default) { Base64.encode(compressed) }
                val body = buildJsonObject {
                    put("task", JsonPrimitive("visualize"))
                    put("mode", JsonPrimitive(mode))
                    put("user_image", JsonPrimitive(dataUrl))
                    put("product_images", JsonArray(prod.mediaUrls.filter { isProductPhoto(it) }.take(2).map { JsonPrimitive(it) }))
                    put("product_name", JsonPrimitive(prod.name))
                    put("product_details", JsonPrimitive(
                        listOfNotNull(
                            prod.description?.take(300),
                            prod.availableColors.takeIf { it.isNotEmpty() }?.let { "Colours: ${it.joinToString()}" },
                            prod.subCategory,
                            prod.dimensions?.let { "Real size: $it" }
                        ).joinToString(". ")
                    ))
                    if (skipCheck) put("skip_photo_check", JsonPrimitive(true))
                    put("language", JsonPrimitive(language))
                }
                val (status, text) = Supabase.invokeFunction("endocard-ai", body)
                val obj = try { Json.parseToJsonElement(text).jsonObject } catch (_: Exception) { null }
                if (status == 422 && obj?.get("error")?.jsonPrimitive?.contentOrNull == "photo_unsuitable") {
                    // Not a good photo for this: explain why, nothing was spent
                    unsuitableReason = obj["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    working = false
                    return@launch
                }
                if (status !in 200..299 || obj == null) {
                    errorText = when (obj?.get("error")?.jsonPrimitive?.contentOrNull) {
                        "daily_image_limit" -> errLimit
                        "not_configured" -> errNotConfigured
                        null -> if (status == -1) errNet else errGeneric
                        else -> if (status == -1) errNet else errGeneric
                    }
                    working = false
                    return@launch
                }
                val imageUrl = (obj["image"] as? JsonPrimitive)?.contentOrNull
                if (imageUrl != null && imageUrl.startsWith("data:image/")) {
                    resultExt = imageUrl.substringAfter("data:image/").substringBefore(";").ifBlank { "png" }
                        .let { if (it == "jpeg") "jpg" else it }
                    result = try { Base64.decode(imageUrl.substringAfter("base64,")) } catch (_: Exception) { null }
                }
                if (result == null) imageFailedNote = true
                val adviceText = (obj["advice"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val start = adviceText.indexOf('{')
                val end = adviceText.lastIndexOf('}')
                advice = if (start >= 0 && end > start) {
                    try { adviceJson.decodeFromString<TryOnAdvice>(adviceText.substring(start, end + 1)) } catch (_: Exception) { null }
                } else null
                working = false
                // Complete the look: other Cascadea items Endocard says go well with it
                matches = try {
                    val words = advice?.pairsWith.orEmpty().flatMap { it.lowercase().split(" ", ",", "/") }.filter { it.length >= 3 }.toSet()
                    val pool = Supabase.fetchProducts().filter { it.id != prod.id && it.sellerId != Supabase.currentUserId() && visualizeModeFor(it) == mode }
                    val byAdvice = pool.filter { o ->
                        val text = "${o.name} ${o.description.orEmpty()} ${o.subCategory.orEmpty()}".lowercase()
                        words.any { text.contains(it) }
                    }
                    val sameFamily = pool.filter { it.mainCategory == prod.mainCategory && it.subCategory != prod.subCategory }
                    (byAdvice + sameFamily).distinctBy { it.id }.sortedByDescending { it.ratingAvg * 10 + it.likesCount }.take(6)
                } catch (_: Exception) { emptyList() }
            }
        }

        // Opened from "Complete the look": reuse the photo from the previous preview
        LaunchedEffect(p, reuseSessionPhoto) {
            val photo = TryOnSession.photo
            if (p != null && reuseSessionPhoto && photo != null && TryOnSession.mode == mode && result == null && !working) {
                userPhoto = photo
                generate(photo)
            }
        }

        val cameraLauncher = rememberCameraLauncher { bytes -> if (bytes != null) { userPhoto = bytes; generate(bytes) } }
        val galleryLauncher = rememberGalleryLauncher { bytes -> if (bytes != null) { userPhoto = bytes; generate(bytes) } }

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            stringResource(if (isRoom) Res.string.tryon_room_title else Res.string.tryon_outfit_title),
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = { TextButton(onClick = { navigator?.pop() }) { Text(stringResource(Res.string.back)) } }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // The product
                if (p != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = p.mediaUrls.firstOrNull { isProductPhoto(it) },
                            contentDescription = p.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(p.name, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(
                                com.nephclick.eyefield.utils.CurrencyConverter.formatConverted(p.currentPrice, p.currency, GlobalState.selectedCurrency.value),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // The picture: result (tap to compare with the original), the user's photo, or the intro
                Box(
                    modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .clickable(enabled = result != null) { showOriginal = !showOriginal },
                    contentAlignment = Alignment.Center
                ) {
                    val shown = if (showOriginal) userPhoto else result ?: userPhoto
                    if (shown != null) {
                        AsyncImage(model = shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(
                            stringResource(if (isRoom) Res.string.tryon_room_intro else Res.string.tryon_outfit_intro),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(28.dp)
                        )
                    }
                    if (working) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color.White)
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(Res.string.tryon_working), color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                            }
                        }
                    }
                    if (result != null && !working) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                        ) {
                            Text(
                                stringResource(if (showOriginal) Res.string.tryon_showing_original else Res.string.tryon_tap_compare),
                                color = Color.White,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Take / choose a photo
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { cameraLauncher() }, enabled = !working && p != null, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(stringResource(Res.string.tryon_take_photo))
                    }
                    OutlinedButton(onClick = { galleryLauncher() }, enabled = !working && p != null, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(stringResource(Res.string.tryon_choose_photo))
                    }
                }
                Text(
                    stringResource(if (isRoom) Res.string.tryon_room_photo_tip else Res.string.tryon_outfit_photo_tip),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Remembered photo (private, on this phone only)
                val savedPath0 = savedPhotoPath.value
                if (savedPath0 != null && !working) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            LocalMediaManager.readFile(savedPath0)?.let { bytes -> userPhoto = bytes; generate(bytes) }
                        }) { Text(stringResource(if (isRoom) Res.string.tryon_use_saved_room else Res.string.tryon_use_saved_photo)) }
                        TextButton(onClick = {
                            LocalMediaManager.deleteFile(savedPath0)
                            com.nephclick.eyefield.utils.PersistentCache.saveString(savedPhotoKey(mode), "")
                            savedPhotoPath.value = null
                        }) { Text(stringResource(Res.string.tryon_forget_photo), color = MaterialTheme.colorScheme.error) }
                    }
                } else if (savedPath0 == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rememberPhoto, onCheckedChange = { rememberPhoto = it })
                        Text(stringResource(Res.string.tryon_remember_photo), style = MaterialTheme.typography.bodySmall)
                    }
                }

                unsuitableReason?.let { reason ->
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(Res.string.tryon_photo_unsuitable), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            if (reason.isNotBlank()) Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            TextButton(onClick = { userPhoto?.let { generate(it, skipCheck = true) } }) {
                                Text(stringResource(Res.string.tryon_use_anyway))
                            }
                        }
                    }
                }

                errorText?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (imageFailedNote && !working) {
                    Text(stringResource(Res.string.tryon_image_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                // Save the picture
                result?.let { bytes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                savedPath = LocalMediaManager.saveTryOnImage(bytes, resultExt, com.nephclick.eyefield.models.generateUUID())
                            },
                            enabled = savedPath == null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(if (savedPath == null) Res.string.tryon_save else Res.string.tryon_saved))
                        }
                        Button(
                            onClick = { showSendConfirm = true },
                            enabled = !sendingToSeller && p != null && p.sellerId != Supabase.currentUserId(),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (sendingToSeller) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            else Text(stringResource(Res.string.tryon_ask_seller))
                        }
                    }
                }

                // Endocard's advice
                advice?.let { a ->
                    Surface(shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val score = a.matchScore.coerceIn(0, 100)
                                Box(
                                    Modifier.size(52.dp).clip(CircleShape).background(
                                        when {
                                            score >= 75 -> Color(0xFF16A34A)
                                            score >= 50 -> Color(0xFFD97706)
                                            else -> Color(0xFFDC2626)
                                        }
                                    ),
                                    contentAlignment = Alignment.Center
                                ) { Text("$score", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp) }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(stringResource(Res.string.tryon_match), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(a.verdict, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (a.tips.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(stringResource(Res.string.tryon_tips), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                a.tips.forEach { Text("•  $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 3.dp)) }
                            }
                            if (a.pairsWith.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(stringResource(if (isRoom) Res.string.tryon_goes_with_room else Res.string.tryon_goes_with_outfit), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                a.pairsWith.forEach { Text("•  $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 3.dp)) }
                            }
                            if (a.sizeNote.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(a.sizeNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (matches.isNotEmpty()) {
                    Text(stringResource(Res.string.tryon_complete_look), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        matches.forEach { m ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.width(150.dp)
                            ) {
                                Column {
                                    AsyncImage(
                                        model = m.mediaUrls.firstOrNull { isProductPhoto(it) },
                                        contentDescription = m.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().height(120.dp).clickable { navigator?.push(ProductDetailsScreen(m.id)) }
                                    )
                                    Column(Modifier.padding(8.dp)) {
                                        Text(m.name, maxLines = 1, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            com.nephclick.eyefield.utils.CurrencyConverter.formatConverted(m.currentPrice, m.currency, GlobalState.selectedCurrency.value),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        TextButton(
                                            onClick = { navigator?.push(VirtualTryOnScreen(m.id, reuseSessionPhoto = true)) },
                                            contentPadding = PaddingValues(0.dp)
                                        ) { Text(stringResource(if (isRoom) Res.string.tryon_room_title else Res.string.tryon_outfit_title), fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }

                // Sending a picture of the user to someone else: ask first
                if (showSendConfirm) {
                    val greeting = stringResource(Res.string.tryon_seller_message, p?.name.orEmpty())
                    AlertDialog(
                        onDismissRequest = { showSendConfirm = false },
                        title = { Text(stringResource(Res.string.tryon_ask_seller)) },
                        text = { Text(stringResource(Res.string.tryon_send_confirm)) },
                        confirmButton = {
                            Button(onClick = {
                                showSendConfirm = false
                                val bytes = result ?: return@Button
                                val prod = p ?: return@Button
                                val me = Supabase.currentUserId() ?: return@Button
                                sendingToSeller = true
                                scope.launch {
                                    try {
                                        val url = com.nephclick.eyefield.utils.R2Uploader.uploadMedia(
                                            bytes, "chat", if (resultExt == "png") "image/png" else "image/jpeg", resultExt
                                        )
                                        val seller = Supabase.fetchProfile(prod.sellerId)
                                        val room = Supabase.createOrGetChatRoom(me, prod.sellerId)
                                        if (seller != null && room != null) {
                                            // Seller conversations are normal chats (not Privacy Mode), like "Contact seller"
                                            com.nephclick.eyefield.utils.PersistentCache.saveString("privacy_mode_${room.id}", "false")
                                            Supabase.setRoomPrivacyMode(room.id, me, false)
                                            Supabase.recordProductEvent(prod.id, "contact")
                                            Supabase.sendMessage(com.nephclick.eyefield.models.ChatMessage(
                                                id = com.nephclick.eyefield.models.generateUUID(), roomId = room.id, senderId = me,
                                                text = "Image Attachment", mediaUrl = url, createdAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                            ))
                                            Supabase.sendMessage(com.nephclick.eyefield.models.ChatMessage(
                                                id = com.nephclick.eyefield.models.generateUUID(), roomId = room.id, senderId = me,
                                                text = greeting, createdAt = com.nephclick.eyefield.models.getIsoTimestamp()
                                            ))
                                            navigator?.push(com.nephclick.eyefield.ui.chat.ChatDetailScreen(room.id, seller, forceNormalMode = true))
                                        } else errorText = errGeneric
                                    } catch (e: Exception) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        errorText = errNet
                                    }
                                    sendingToSeller = false
                                }
                            }) { Text(stringResource(Res.string.tryon_send)) }
                        },
                        dismissButton = { TextButton(onClick = { showSendConfirm = false }) { Text(stringResource(Res.string.endocard_confirm_no)) } }
                    )
                }

                Text(
                    stringResource(Res.string.tryon_privacy),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 24.dp)
                )
            }
        }
    }
}
