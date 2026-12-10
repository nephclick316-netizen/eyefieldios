package com.nephclick.eyefield.utils

import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.nephclick.eyefield.Supabase
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Downloads the app's content to the phone while it is online (like Facebook / Instagram / TikTok),
 * so it can be read offline, even on screens that weren't opened yet:
 * Echoes posts and pulses, products, promotions, the user's profile, notifications, calls,
 * followers, chats and the messages of normal (non-private) chats, plus their pictures.
 *
 * Privacy Mode chats are never saved: their messages are meant to disappear.
 * Each fetch goes through Supabase's offline layer, which saves the result on the phone.
 */
object OfflineSync {
    private val mutex = Mutex()
    private var lastSyncAt = 0L
    private const val MAX_IMAGES = 150
    private const val MAX_CHATS = 40

    /** Runs a sync unless one ran in the last [minIntervalMs] (or one is already running). */
    suspend fun sync(context: PlatformContext?, minIntervalMs: Long = 60_000L) {
        if (!NetworkMonitor.isOnline.value) return
        if (mutex.isLocked) return
        mutex.withLock {
            val now = getCurrentTimeMillis()
            if (now - lastSyncAt < minIntervalMs) return
            lastSyncAt = now
            try {
                runSync(context)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                println("OfflineSync failed: ${e.message}")
            }
        }
    }

    private suspend fun runSync(context: PlatformContext?) = coroutineScope {
        val uid = Supabase.currentUserId()
        val imageUrls = LinkedHashSet<String>()
        fun addImage(url: String?) {
            if (url.isNullOrBlank() || imageUrls.size >= MAX_IMAGES) return
            val lower = url.lowercase().substringBefore('?')
            if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".webm") || lower.endsWith(".m3u8")) return
            if (url.startsWith("http")) imageUrls += url
        }

        // Public content
        val posts = async { safe { Supabase.fetchPosts() } ?: emptyList() }
        val pulses = async { safe { Supabase.fetchPulses() } ?: emptyList() }
        val products = async { safe { Supabase.fetchProducts() } ?: emptyList() }
        val promoCards = async { safe { Supabase.fetchPromoCards() } ?: emptyList() }
        val side = listOf(
            async { safe { Supabase.fetchPromotionalCards() } },
            async { safe { Supabase.fetchAllProductRatingStats() } },
            async { safe { Supabase.fetchKopeCompanies() } },
            async { safe { Supabase.fetchKopeIndividuals() } }
        )

        // The user's own data
        var myProfileAvatar: String? = null
        val chatAvatars = mutableListOf<String?>()
        if (uid != null) {
            val mine = listOf(
                async { safe { Supabase.fetchNotifications(uid) } },
                async { safe { Supabase.fetchCallLogs(uid) } },
                async { safe { Supabase.fetchSavedPosts(uid) } },
                async { safe { Supabase.fetchFollowers(uid) } },
                async { safe { Supabase.fetchFollowing(uid) } },
                async { safe { Supabase.fetchUserPosts(uid) } },
                async { safe { Supabase.fetchProductsByUser(uid) } },
                async { safe { Supabase.fetchUserPulses(uid) } }
            )
            myProfileAvatar = safe { Supabase.fetchProfile(uid) }?.avatarUrl

            val rooms = safe { Supabase.fetchChatRooms(uid) } ?: emptyList()
            if (rooms.isNotEmpty()) {
                // Same copy the chat list shows first when it opens
                safe {
                    PersistentCache.saveString(
                        "cached_chat_rooms_$uid",
                        kotlinx.serialization.json.Json.encodeToString(rooms)
                    )
                }
                safe { Supabase.fetchLastMessageStatuses(rooms.map { it.id }) }
            }
            for (room in rooms.take(MAX_CHATS)) {
                val otherId = if (room.user1Id == uid) room.user2Id else room.user1Id
                chatAvatars += safe { Supabase.fetchProfile(otherId) }?.avatarUrl
                // Privacy Mode is on by default; only chats where it was switched off are saved
                val isNormalChat = PersistentCache.getString("privacy_mode_${room.id}") == "false"
                if (!isNormalChat) continue
                val messages = Supabase.fetchChatMessagesOrNull(room.id) ?: continue
                val hidden = PersistentCache.getString("privacy_hidden_${room.id}").orEmpty()
                    .split(",").filter { it.isNotBlank() }.toSet()
                val keep = messages.filter { it.id !in hidden }
                safe {
                    PersistentCache.saveString(
                        "cached_chat_messages_${room.id}",
                        kotlinx.serialization.json.Json.encodeToString(keep)
                    )
                }
                keep.takeLast(20).forEach { if (it.mediaUrl?.startsWith("http") == true) addImage(it.mediaUrl) }
            }
            mine.awaitAll()
        }
        side.awaitAll()

        // Pictures: newest content first, so the first screens are covered even when the limit is hit
        addImage(myProfileAvatar)
        chatAvatars.forEach { addImage(it) }
        promoCards.await().forEach { addImage(it.imageUrl) }
        pulses.await().filter { it.mediaType == "image" }.forEach { addImage(it.mediaUrl) }
        posts.await().take(60).forEach { post ->
            post.mediaUrls.filter { it.type == "image" }.forEach { addImage(it.url) }
        }
        products.await().take(60).forEach { product -> product.mediaUrls.take(2).forEach { addImage(it) } }

        if (context != null && imageUrls.isNotEmpty()) {
            val loader = SingletonImageLoader.get(context)
            imageUrls.forEach { url ->
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCachePolicy(CachePolicy.DISABLED) // straight to disk, don't crowd memory
                        .build()
                )
            }
        }
    }

    private inline fun <T> safe(block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}
