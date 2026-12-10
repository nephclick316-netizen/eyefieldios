package com.nephclick.eyefield

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import io.github.jan.supabase.postgrest.Postgrest

import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.Business
import com.nephclick.eyefield.models.PromotionalCard
import com.nephclick.eyefield.models.Product
import com.nephclick.eyefield.models.ProductLike
import com.nephclick.eyefield.models.ProductReview
import com.nephclick.eyefield.models.KopeCompany
import com.nephclick.eyefield.models.KopeIndividual
import com.nephclick.eyefield.models.Pulse
import com.nephclick.eyefield.models.Post
import com.nephclick.eyefield.models.PostComment
import com.nephclick.eyefield.models.PostCommentLike
import com.nephclick.eyefield.models.PostEmoji
import com.nephclick.eyefield.models.PostApplause
import com.nephclick.eyefield.models.PostReport
import com.nephclick.eyefield.models.PostSave
import com.nephclick.eyefield.models.PulseLike
import com.nephclick.eyefield.models.AgoraTokenResponse
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.auth.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.encodeToString
import com.nephclick.eyefield.utils.PersistentCache
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType

object Supabase {
    val json = Json { ignoreUnknownKeys = true }

    var cachedPosts: List<Post>? = null
        get() {
            if (field == null) {
                val str = PersistentCache.getString("cachedPosts")
                if (str != null) {
                    try { field = json.decodeFromString<List<Post>>(str) } catch (e: Exception) { }
                }
            }
            return field
        }
        set(value) {
            field = value
            if (value != null) {
                try { PersistentCache.saveString("cachedPosts", json.encodeToString(value)) } catch (e: Exception) { }
            }
        }

    var cachedPulses: List<Pulse>? = null
        get() {
            if (field == null) {
                val str = PersistentCache.getString("cachedPulses")
                if (str != null) {
                    try { field = json.decodeFromString<List<Pulse>>(str) } catch (e: Exception) { }
                }
            }
            return field
        }
        set(value) {
            field = value
            if (value != null) {
                try { PersistentCache.saveString("cachedPulses", json.encodeToString(value)) } catch (e: Exception) { }
            }
        }

    var cachedProducts: List<Product>? = null
        get() {
            if (field == null) {
                val str = PersistentCache.getString("cachedProducts")
                if (str != null) {
                    try { field = json.decodeFromString<List<Product>>(str) } catch (e: Exception) { }
                }
            }
            return field
        }
        set(value) {
            field = value
            if (value != null) {
                try { PersistentCache.saveString("cachedProducts", json.encodeToString(value)) } catch (e: Exception) { }
            }
        }
    @kotlin.concurrent.Volatile
    private var cachedProfilesMap: Map<String, Profile> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedBusinessesMap: Map<String, Business> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedUserPostsMap: Map<String, List<Post>> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedUserProductsMap: Map<String, List<Product>> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedUserSavedPostsMap: Map<String, List<Post>> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedFollowersMap: Map<String, List<Profile>> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedFollowingMap: Map<String, List<Profile>> = emptyMap()
    @kotlin.concurrent.Volatile
    private var cachedCallLogsMap: Map<String, List<com.nephclick.eyefield.models.CallLog>> = emptyMap()

    fun getCachedProfile(userId: String): Profile? {
        if (userId.isBlank()) return null
        cachedProfilesMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_profile_$userId")
            ?: PersistentCache.getString("profile_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<Profile>(str)
                cachedProfilesMap = cachedProfilesMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        return null
    }

    fun cacheProfile(profile: Profile) {
        if (profile.id.isBlank()) return
        cachedProfilesMap = cachedProfilesMap + (profile.id to profile)
        try {
            val encoded = json.encodeToString(profile)
            PersistentCache.saveString("cached_profile_${profile.id}", encoded)
            PersistentCache.saveString("profile_${profile.id}", encoded)
        } catch (_: Exception) {}
    }

    fun getCachedBusiness(userId: String): Business? {
        if (userId.isBlank()) return null
        cachedBusinessesMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_business_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<Business>(str)
                cachedBusinessesMap = cachedBusinessesMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        return null
    }

    fun cacheBusiness(business: Business) {
        if (business.userId.isBlank()) return
        cachedBusinessesMap = cachedBusinessesMap + (business.userId to business)
        try {
            PersistentCache.saveString("cached_business_${business.userId}", json.encodeToString(business))
        } catch (_: Exception) {}
    }

    fun getCachedUserPosts(userId: String): List<Post> {
        if (userId.isBlank()) return emptyList()
        cachedUserPostsMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_user_posts_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<List<Post>>(str)
                cachedUserPostsMap = cachedUserPostsMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        val fromGlobal = cachedPosts?.filter { it.userId == userId } ?: emptyList()
        if (fromGlobal.isNotEmpty()) {
            cachedUserPostsMap = cachedUserPostsMap + (userId to fromGlobal)
        }
        return fromGlobal
    }

    fun saveCachedUserPosts(userId: String, posts: List<Post>) {
        if (userId.isBlank()) return
        val sorted = posts.distinctBy { it.id }.sortedByDescending { it.createdAt ?: "" }
        cachedUserPostsMap = cachedUserPostsMap + (userId to sorted)
        try {
            PersistentCache.saveString("cached_user_posts_$userId", json.encodeToString(sorted))
        } catch (_: Exception) {}
    }

    fun getCachedUserProducts(userId: String): List<Product> {
        if (userId.isBlank()) return emptyList()
        cachedUserProductsMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_user_products_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<List<Product>>(str)
                cachedUserProductsMap = cachedUserProductsMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        val fromGlobal = cachedProducts?.filter { it.sellerId == userId } ?: emptyList()
        if (fromGlobal.isNotEmpty()) {
            cachedUserProductsMap = cachedUserProductsMap + (userId to fromGlobal)
        }
        return fromGlobal
    }

    fun saveCachedUserProducts(userId: String, products: List<Product>) {
        if (userId.isBlank()) return
        val sorted = products.distinctBy { it.id }.sortedByDescending { it.createdAt ?: "" }
        cachedUserProductsMap = cachedUserProductsMap + (userId to sorted)
        try {
            PersistentCache.saveString("cached_user_products_$userId", json.encodeToString(sorted))
        } catch (_: Exception) {}
    }

    fun getCachedUserSavedPosts(userId: String): List<Post> {
        if (userId.isBlank()) return emptyList()
        cachedUserSavedPostsMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_user_saved_posts_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<List<Post>>(str)
                cachedUserSavedPostsMap = cachedUserSavedPostsMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        return emptyList()
    }

    fun saveCachedUserSavedPosts(userId: String, posts: List<Post>) {
        if (userId.isBlank()) return
        val sorted = posts.distinctBy { it.id }.sortedByDescending { it.createdAt ?: "" }
        cachedUserSavedPostsMap = cachedUserSavedPostsMap + (userId to sorted)
        try {
            PersistentCache.saveString("cached_user_saved_posts_$userId", json.encodeToString(sorted))
        } catch (_: Exception) {}
    }

    fun getCachedFollowers(userId: String): List<Profile> {
        if (userId.isBlank()) return emptyList()
        cachedFollowersMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_followers_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<List<Profile>>(str)
                cachedFollowersMap = cachedFollowersMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        return emptyList()
    }

    fun saveCachedFollowers(userId: String, list: List<Profile>) {
        if (userId.isBlank()) return
        val unique = list.distinctBy { it.id }
        cachedFollowersMap = cachedFollowersMap + (userId to unique)
        unique.forEach { cacheProfile(it) }
        try {
            PersistentCache.saveString("cached_followers_$userId", json.encodeToString(unique))
        } catch (_: Exception) {}
    }

    fun getCachedFollowing(userId: String): List<Profile> {
        if (userId.isBlank()) return emptyList()
        cachedFollowingMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_following_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<List<Profile>>(str)
                cachedFollowingMap = cachedFollowingMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        return emptyList()
    }

    fun saveCachedFollowing(userId: String, list: List<Profile>) {
        if (userId.isBlank()) return
        val unique = list.distinctBy { it.id }
        cachedFollowingMap = cachedFollowingMap + (userId to unique)
        unique.forEach { cacheProfile(it) }
        try {
            PersistentCache.saveString("cached_following_$userId", json.encodeToString(unique))
        } catch (_: Exception) {}
    }

    fun getCachedCallLogs(userId: String): List<com.nephclick.eyefield.models.CallLog> {
        if (userId.isBlank()) return emptyList()
        cachedCallLogsMap[userId]?.let { return it }
        val str = PersistentCache.getString("cached_calls_$userId")
        if (!str.isNullOrEmpty()) {
            try {
                val decoded = json.decodeFromString<List<com.nephclick.eyefield.models.CallLog>>(str)
                cachedCallLogsMap = cachedCallLogsMap + (userId to decoded)
                return decoded
            } catch (_: Exception) {}
        }
        return emptyList()
    }

    fun saveCachedCallLogs(userId: String, logs: List<com.nephclick.eyefield.models.CallLog>) {
        if (userId.isBlank()) return
        val sorted = logs.distinctBy { it.id }.sortedByDescending { it.createdAt ?: "" }
        cachedCallLogsMap = cachedCallLogsMap + (userId to sorted)
        try {
            PersistentCache.saveString("cached_calls_$userId", json.encodeToString(sorted))
        } catch (_: Exception) {}
    }

    const val SUPABASE_URL = "https://fzcoljqdtmkgrswwxkyi.supabase.co"
    /** Public anon key (ships in the app by design; Row Level Security protects the data). */
    const val SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZ6Y29sanFkdG1rZ3Jzd3d4a3lpIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODE1MzU4NzIsImV4cCI6MjA5NzExMTg3Mn0.bMO4poe2Zs_c_zTor5gFf2BFvRIWSKF6j9OtCdFnOdo"

    val client: SupabaseClient = createSupabaseClient(
        supabaseUrl = SUPABASE_URL,
        supabaseKey = SUPABASE_ANON_KEY
    ) {
        install(Auth) {
            host = "login-callback"
            scheme = "eyefield"
        }
        install(Storage)
        install(Postgrest)
        // Live call status (ringing / accepted / declined / ended) instead of polling every second
        install(io.github.jan.supabase.realtime.Realtime)
    }

    // ===== SIGNED-IN USER (also offline) =====
    // The Supabase library only reports a session while its 1-hour login token is fresh. Opened with
    // no internet after that, it can't renew the token and reports "no session", so the whole app
    // acted as signed out: no chats, and the offline data saved for the user wasn't found. The last
    // signed-in user is therefore remembered here until a real sign-out.

    private const val LAST_USER_KEY = "last_logged_in_user_id"

    init {
        @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
        kotlinx.coroutines.GlobalScope.launch {
            client.auth.sessionStatus.collect { status ->
                when (status) {
                    is io.github.jan.supabase.auth.status.SessionStatus.Authenticated ->
                        status.session.user?.id?.let { PersistentCache.saveString(LAST_USER_KEY, it) }
                    // Signed out, or the server rejected the login: forget the user
                    is io.github.jan.supabase.auth.status.SessionStatus.NotAuthenticated ->
                        PersistentCache.saveString(LAST_USER_KEY, "")
                    // Initializing / RefreshFailure (offline): keep the remembered user
                    else -> {}
                }
            }
        }
        // Send what was done offline as soon as the internet (and a renewed login) is back
        @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
        kotlinx.coroutines.GlobalScope.launch {
            kotlinx.coroutines.flow.combine(
                com.nephclick.eyefield.utils.NetworkMonitor.isOnline,
                client.auth.sessionStatus
            ) { online, status -> online && status is io.github.jan.supabase.auth.status.SessionStatus.Authenticated }
                .collectLatest { ready ->
                    if (!ready) return@collectLatest
                    _outboxCount.value = loadOutbox().size
                    while (true) {
                        if (_outboxCount.value > 0) {
                            try { flushOutbox() } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                            }
                        }
                        kotlinx.coroutines.delay(30_000)
                        _outboxCount.value = loadOutbox().size
                    }
                }
        }
    }

    /** The signed-in user's id, including while offline with an expired login token. */
    fun currentUserId(): String? {
        client.auth.currentSessionOrNull()?.user?.id?.let { return it }
        if (client.auth.sessionStatus.value is io.github.jan.supabase.auth.status.SessionStatus.NotAuthenticated) return null
        return PersistentCache.getString(LAST_USER_KEY)?.takeIf { it.isNotBlank() }
    }

    /** Signed in (possibly offline, waiting to renew the login when the internet is back). */
    fun isSignedIn(): Boolean = currentUserId() != null

    // ===== OUTBOX (actions made offline) =====
    // Messages, likes, reactions, comments, saves, follows, reports... made without internet (or that
    // fail because of the network) are saved on the phone and sent in order as soon as the internet
    // is back. Toggles replay correctly: each one checks the server state when it runs.

    @kotlinx.serialization.Serializable
    data class OutboxItem(
        val id: String,
        val type: String,
        val args: kotlinx.serialization.json.JsonObject,
        val createdAt: String,
        val attempts: Int = 0
    )

    private class OutboxReplay : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        var networkFailed = false
        companion object Key : kotlin.coroutines.CoroutineContext.Key<OutboxReplay>
    }

    private val outboxMutex = kotlinx.coroutines.sync.Mutex()
    private val _outboxCount = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Number of actions waiting for the internet. */
    val outboxCount: kotlinx.coroutines.flow.StateFlow<Int> = _outboxCount

    private fun outboxKey() = "outbox_v1_${currentUserId() ?: "anon"}"

    private fun loadOutbox(): List<OutboxItem> = try {
        PersistentCache.getString(outboxKey())?.let { json.decodeFromString<List<OutboxItem>>(it) } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun saveOutbox(items: List<OutboxItem>) {
        PersistentCache.saveString(outboxKey(), json.encodeToString(items))
        _outboxCount.value = items.size
    }

    private fun outboxArgs(vararg pairs: Pair<String, Any?>): kotlinx.serialization.json.JsonObject =
        kotlinx.serialization.json.buildJsonObject {
            pairs.forEach { (k, v) ->
                when (v) {
                    null -> put(k, kotlinx.serialization.json.JsonNull)
                    is String -> put(k, kotlinx.serialization.json.JsonPrimitive(v))
                    is Boolean -> put(k, kotlinx.serialization.json.JsonPrimitive(v))
                    is Number -> put(k, kotlinx.serialization.json.JsonPrimitive(v))
                    is kotlinx.serialization.json.JsonElement -> put(k, v)
                    else -> error("Unsupported outbox arg $k")
                }
            }
        }

    private suspend fun enqueueOutbox(type: String, args: kotlinx.serialization.json.JsonObject) {
        outboxMutex.withLock {
            saveOutbox(
                loadOutbox() + OutboxItem(
                    id = com.nephclick.eyefield.models.generateUUID(),
                    type = type,
                    args = args,
                    createdAt = com.nephclick.eyefield.models.getIsoTimestamp()
                )
            )
        }
        println("Outbox: queued $type until the internet is back")
    }

    /**
     * Actions are always tried first, never skipped on a guess that the phone is offline (a wrong
     * guess made taps look broken). With no connection the request fails at once and
     * [deferOnNetworkError] queues it. Kept as the single hook in case that ever needs to change.
     */
    @Suppress("UNUSED_PARAMETER")
    private suspend fun deferIfOffline(type: String, args: () -> kotlinx.serialization.json.JsonObject): Boolean = false

    /** The action failed: queue it when the cause is the network (or an expired login). True when queued. */
    private suspend fun deferOnNetworkError(e: Throwable, type: String, args: () -> kotlinx.serialization.json.JsonObject): Boolean {
        if (!isRetryableError(e)) return false
        val replay = kotlinx.coroutines.currentCoroutineContext()[OutboxReplay]
        if (replay != null) {
            replay.networkFailed = true // keep it in the outbox for the next try
            return true
        }
        enqueueOutbox(type, args())
        return true
    }

    private fun isRetryableError(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            val name = t::class.simpleName.orEmpty()
            val msg = t.message.orEmpty()
            if (name.contains("HttpRequestException") || name.contains("IOException") || name.contains("Timeout") ||
                name.contains("UnknownHost") || name.contains("Connect") || name.contains("Socket") ||
                name.contains("UnresolvedAddress") || msg.contains("JWT", ignoreCase = true) ||
                msg.contains("Unable to resolve host", ignoreCase = true)
            ) return true
            t = t.cause
        }
        return false
    }

    /**
     * Uploads a file kept on the phone and returns its URL (null = network problem, try later).
     * Installed by the UI layer, which owns the uploader.
     */
    var outboxMediaUploader: (suspend (localPath: String, mime: String, ext: String) -> String?)? = null

    /**
     * A photo / video / document / voice note sent offline: the file stays on the phone and is
     * uploaded and sent when the internet is back. [message].mediaUrl points at the local file meanwhile.
     */
    suspend fun queueMediaMessage(
        message: com.nephclick.eyefield.models.ChatMessage,
        localPath: String,
        mime: String,
        ext: String,
        isPrivate: Boolean
    ) {
        enqueueOutbox(
            "sendMediaMessage",
            outboxArgs(
                "message" to json.encodeToJsonElement(message),
                "localPath" to localPath,
                "mime" to mime,
                "ext" to ext,
                "isPrivate" to isPrivate
            )
        )
    }

    /** Messages written offline in [roomId] that are still waiting to be sent (shown with a clock). */
    fun pendingOutboxMessages(roomId: String): List<com.nephclick.eyefield.models.ChatMessage> =
        loadOutbox().filter { it.type == "sendMessage" || it.type == "sendMediaMessage" }.mapNotNull { item ->
            try {
                json.decodeFromJsonElement<com.nephclick.eyefield.models.ChatMessage>(item.args["message"]!!)
            } catch (_: Exception) {
                null
            }
        }.filter { it.roomId == roomId }

    /** Sends everything waiting in the outbox, oldest first. Stops at the first network failure. */
    suspend fun flushOutbox() {
        if (!com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value) return
        // Wait for the login to be renewed first, or every request would be refused
        if (client.auth.currentSessionOrNull() == null) return
        if (outboxMutex.isLocked) return
        outboxMutex.withLock {
            var items = loadOutbox()
            _outboxCount.value = items.size
            while (items.isNotEmpty()) {
                val item = items.first()
                val replay = OutboxReplay()
                try {
                    kotlinx.coroutines.withContext(replay) { replayOutboxItem(item) }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (isRetryableError(e)) replay.networkFailed = true
                    else println("Outbox: dropping ${item.type}: ${e.message}")
                }
                if (replay.networkFailed) {
                    val bumped = item.copy(attempts = item.attempts + 1)
                    // Give up on an action that keeps failing for days
                    items = if (bumped.attempts > 500) items.drop(1) else listOf(bumped) + items.drop(1)
                    saveOutbox(items)
                    return@withLock
                }
                items = items.drop(1)
                saveOutbox(items)
            }
        }
    }

    private suspend fun replayOutboxItem(item: OutboxItem) {
        val a = item.args
        fun s(k: String): String = (a[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        fun sn(k: String): String? = (a[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        fun b(k: String): Boolean = (a[k] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        when (item.type) {
            "sendMessage" -> sendMessage(json.decodeFromJsonElement(a["message"]!!), b("isPrivate"))
            "sendMediaMessage" -> {
                val uploader = outboxMediaUploader
                val url = if (uploader != null) uploader(s("localPath"), s("mime"), s("ext")) else null
                if (url == null) {
                    // Not uploaded yet (no network, or the app isn't fully started): keep it for later
                    kotlinx.coroutines.currentCoroutineContext()[OutboxReplay]?.networkFailed = true
                } else {
                    val msg: com.nephclick.eyefield.models.ChatMessage = json.decodeFromJsonElement(a["message"]!!)
                    sendMessage(msg.copy(mediaUrl = url), b("isPrivate"))
                }
            }
            "updateChatMessage" -> updateChatMessage(s("messageId"), s("newText"), sn("roomId"), sn("senderId"))
            "deleteChatMessage" -> deleteChatMessage(s("messageId"))
            "toggleLike" -> toggleLike(s("productId"), s("userId"))
            "togglePulseLike" -> togglePulseLike(s("pulseId"), s("userId"))
            "submitReview" -> submitReview(json.decodeFromJsonElement(a["review"]!!))
            "createComment" -> createComment(json.decodeFromJsonElement(a["comment"]!!))
            "toggleCommentLike" -> toggleCommentLike(s("commentId"), s("userId"))
            "deleteComment" -> deleteComment(s("commentId"))
            "toggleEmoji" -> toggleEmoji(s("postId"), s("userId"), s("emoji"))
            "toggleApplause" -> toggleApplause(s("postId"), s("userId"))
            "toggleSave" -> toggleSave(s("postId"), s("userId"))
            "createReport" -> createReport(json.decodeFromJsonElement(a["report"]!!))
            "toggleFollow" -> toggleFollow(s("followerId"), s("followingId"))
            "createUserReport" -> createUserReport(json.decodeFromJsonElement(a["report"]!!))
            "createProductReport" -> createProductReport(json.decodeFromJsonElement(a["report"]!!))
            "blockUser" -> blockUser(s("blockerId"), s("blockedId"))
            else -> println("Outbox: unknown action ${item.type}")
        }
    }

    // ===== EDGE FUNCTIONS =====

    private val functionsHttp by lazy {
        io.ktor.client.HttpClient {
            install(io.ktor.client.plugins.HttpTimeout) {
                requestTimeoutMillis = 120_000 // AI answers can take a while
                connectTimeoutMillis = 15_000
            }
        }
    }

    /**
     * Calls a Supabase Edge Function as the signed-in user. Returns the HTTP status and body
     * (status -1 = network problem / not signed in).
     */
    suspend fun invokeFunction(name: String, body: kotlinx.serialization.json.JsonObject): Pair<Int, String> {
        val token = client.auth.currentSessionOrNull()?.accessToken ?: return -1 to "not_signed_in"
        return try {
            val res = functionsHttp.post("$SUPABASE_URL/functions/v1/$name") {
                header(io.ktor.http.HttpHeaders.Authorization, "Bearer $token")
                header("apikey", SUPABASE_ANON_KEY)
                contentType(io.ktor.http.ContentType.Application.Json)
                setBody(body.toString())
            }
            res.status.value to res.bodyAsText()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            -1 to (e.message ?: "network_error")
        }
    }

    // ===== PRODUCT ANALYTICS / LANGUAGE / ADMIN =====

    /** Records a view / contact / share / save of a product for its seller's Business Insights. */
    suspend fun recordProductEvent(productId: String, event: String) {
        if (productId.isBlank() || client.auth.currentSessionOrNull() == null) return
        try {
            client.postgrest.rpc(
                "record_product_event",
                kotlinx.serialization.json.buildJsonObject {
                    put("p_product", kotlinx.serialization.json.JsonPrimitive(productId))
                    put("p_event", kotlinx.serialization.json.JsonPrimitive(event))
                }
            )
        } catch (e: Exception) {
            println("Error recording product event: ${e.message}")
        }
    }

    @kotlinx.serialization.Serializable
    data class ProductEventStats(
        @kotlinx.serialization.SerialName("product_id") val productId: String,
        val views: Long = 0,
        @kotlinx.serialization.SerialName("unique_viewers") val uniqueViewers: Long = 0,
        val contacts: Long = 0,
        val shares: Long = 0,
        val saves: Long = 0
    )

    /** The signed-in seller's views / contacts per product over the last [days] days. */
    suspend fun fetchProductEventStats(days: Int = 30): Map<String, ProductEventStats> {
        val list = offlineFirst<List<ProductEventStats>>("productEventStats|$days", emptyList()) {
            client.postgrest.rpc(
                "product_event_stats",
                kotlinx.serialization.json.buildJsonObject { put("p_days", kotlinx.serialization.json.JsonPrimitive(days)) }
            ).decodeList<ProductEventStats>()
        }
        return list.associateBy { it.productId }
    }

    /** Keeps the server's copy of the app language, so notifications are written in it. */
    suspend fun setPreferredLanguage(userId: String, language: String) {
        val lang = if (language.lowercase().startsWith("fr")) "fr" else "en"
        val key = "synced_preferred_language_$userId"
        if (PersistentCache.getString(key) == lang) return
        try {
            client.postgrest["profiles"].update({ set("preferred_language", lang) }) { filter { eq("id", userId) } }
            PersistentCache.saveString(key, lang)
        } catch (e: Exception) {
            println("Error saving preferred language: ${e.message}")
        }
    }

    @kotlinx.serialization.Serializable
    data class AiUsageRow(
        @kotlinx.serialization.SerialName("user_id") val userId: String,
        val name: String? = null,
        val username: String? = null,
        val requests: Long = 0,
        val images: Long = 0,
        @kotlinx.serialization.SerialName("active_days") val activeDays: Long = 0,
        @kotlinx.serialization.SerialName("last_day") val lastDay: String? = null
    )

    /** Admins only: Endocard requests per user over the last [days] days. */
    suspend fun fetchAdminAiUsage(days: Int = 30): List<AiUsageRow> = try {
        client.postgrest.rpc(
            "admin_ai_usage",
            kotlinx.serialization.json.buildJsonObject { put("p_days", kotlinx.serialization.json.JsonPrimitive(days)) }
        ).decodeList<AiUsageRow>()
    } catch (e: Exception) {
        println("Error fetching AI usage: ${e.message}")
        emptyList()
    }

    // ===== BUSINESS INSIGHTS =====

    @kotlinx.serialization.Serializable
    data class BusinessAiContext(
        @kotlinx.serialization.SerialName("user_id") val userId: String,
        val info: String = "",
        @kotlinx.serialization.SerialName("last_report") val lastReport: String? = null,
        @kotlinx.serialization.SerialName("last_report_at") val lastReportAt: String? = null
    )

    /** What the seller told Endocard about their business, and their latest report. */
    suspend fun fetchBusinessAiContext(userId: String): BusinessAiContext? =
        offlineFirst<BusinessAiContext?>("businessAiContext|$userId", null) {
            client.postgrest["business_ai_context"].select {
                filter { eq("user_id", userId) }
            }.decodeSingleOrNull<BusinessAiContext>()
        }

    suspend fun saveBusinessAiContext(context: BusinessAiContext): Boolean = try {
        client.postgrest["business_ai_context"].upsert(
            kotlinx.serialization.json.buildJsonObject {
                put("user_id", kotlinx.serialization.json.JsonPrimitive(context.userId))
                put("info", kotlinx.serialization.json.JsonPrimitive(context.info))
                context.lastReport?.let { put("last_report", kotlinx.serialization.json.JsonPrimitive(it)) }
                context.lastReportAt?.let { put("last_report_at", kotlinx.serialization.json.JsonPrimitive(it)) }
                put("updated_at", kotlinx.serialization.json.JsonPrimitive(com.nephclick.eyefield.models.getIsoTimestamp()))
            }
        )
        true
    } catch (e: Exception) {
        println("Error saving business context: ${e.message}")
        false
    }

    // ===== OFFLINE DATA =====
    // Every successful server read is saved on the phone. When the phone is offline (or a request
    // fails), the saved copy is returned instead of an empty result, so screens keep showing the
    // last data they had and refresh by themselves once the internet is back.

    private fun offlineKey(key: String): String {
        val uid = currentUserId() ?: "anon"
        return "v1_${uid}_$key"
    }

    private inline fun <reified T> readOffline(storeKey: String): T? = try {
        com.nephclick.eyefield.utils.OfflineStore.read(storeKey)?.let { json.decodeFromString<T>(it) }
    } catch (_: Exception) {
        null
    }

    /**
     * Runs [fetch]; saves the result for offline use. Offline or on failure: the saved copy, or
     * [fallback] if this was never loaded before. A null result (nothing found) is not saved.
     */
    private suspend inline fun <reified T> offlineFirst(key: String, fallback: T, crossinline fetch: suspend () -> T): T {
        val storeKey = offlineKey(key)
        if (!com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value) {
            readOffline<T>(storeKey)?.let { return it }
        }
        return try {
            val fresh = fetch()
            if (fresh != null) {
                try { com.nephclick.eyefield.utils.OfflineStore.write(storeKey, json.encodeToString(fresh)) } catch (_: Exception) {}
            }
            fresh
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            println("Offline: using saved data for $key (${e.message})")
            readOffline<T>(storeKey) ?: fallback
        }
    }

    suspend fun fetchProfile(userId: String): Profile? {
        return offlineFirst<Profile?>("fetchProfile|${userId}", getCachedProfile(userId)) {
            client.postgrest["profiles"].select(columns = Columns.ALL) {
                filter { eq("id", userId) }
            }.decodeSingleOrNull<Profile>()?.also { cacheProfile(it) } ?: getCachedProfile(userId)
        }
    }

    suspend fun fetchBusiness(userId: String): Business? {
        return offlineFirst<Business?>("fetchBusiness|${userId}", getCachedBusiness(userId)) {
            client.postgrest["businesses"].select(columns = Columns.ALL) {
                filter { eq("user_id", userId) }
            }.decodeSingleOrNull<Business>()?.also { cacheBusiness(it) } ?: getCachedBusiness(userId)
        }
    }

    suspend fun saveProfile(profile: Profile) {
        cacheProfile(profile)
        try { client.postgrest["profiles"].upsert(profile) } catch (e: Exception) { println("Error saving profile: ${e.message}") }
    }

    suspend fun sendTelemetryRecord(userId: String, permissionDeniedCount: Int, wakeFailures: Int) {
        // Best-effort insert with simple retry/backoff
        val payload = mapOf(
            "user_id" to userId,
            "permission_denied_count" to permissionDeniedCount,
            "wake_failures" to wakeFailures
        )
        var attempt = 0
        val maxAttempts = 4
        var backoff = 1000L
        while (attempt < maxAttempts) {
            try {
                client.postgrest["client_telemetry"].insert(payload)
                return
            } catch (e: Exception) {
                attempt++
                try { kotlinx.coroutines.delay(backoff) } catch (_: Throwable) {}
                backoff *= 2
            }
        }
    }

    suspend fun saveBusiness(business: Business) {
        cacheBusiness(business)
        try { client.postgrest["businesses"].upsert(business) } catch (e: Exception) { println("Error saving business: ${e.message}") }
    }

    suspend fun insertPromotionalCard(card: PromotionalCard) {
        try { client.postgrest["promotional_cards"].insert(card) } catch (e: Exception) { println("Error inserting promo card: ${e.message}") }
    }

    suspend fun fetchPromotionalCards(): List<PromotionalCard> {
        return offlineFirst<List<PromotionalCard>>("fetchPromotionalCards", emptyList()) {
            client.postgrest["promotional_cards"].select(columns = Columns.ALL) {
                filter { eq("active", true) }
            }.decodeList<PromotionalCard>()
        }
    }

    suspend fun fetchAllProfiles(excludeUserId: String): List<Profile> {
        return offlineFirst<List<Profile>>("fetchAllProfiles|${excludeUserId}", emptyList()) {
            client.postgrest["profiles"].select(columns = Columns.ALL) {
                filter {
                    neq("id", excludeUserId)
                }
            }.decodeList<Profile>()
        }
    }

    suspend fun searchUsers(query: String): List<Profile> {
        if (query.isBlank()) return emptyList()

        return offlineFirst<List<Profile>>("searchUsers|${query}", emptyList()) {
            client.postgrest["profiles"].select(columns = Columns.ALL) {
                filter {
                    or {
                        ilike("username", "%$query%")
                        ilike("full_name", "%$query%")
                    }
                }
            }.decodeList<Profile>()
        }
    }

    suspend fun createProduct(product: Product): Result<Unit> {
        return try {
            val toInsert = if (product.id.isBlank()) {
                product.copy(id = com.nephclick.eyefield.models.generateUUID())
            } else product
            client.postgrest["products"].insert(toInsert)
            Result.success(Unit)
        } catch (e: Exception) {
            println("Error creating product: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun updateProduct(product: Product): Result<Unit> {
        return try {
            client.postgrest["products"].update(product) {
                filter { eq("id", product.id) }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            println("Error updating product: ${e.message}")
            Result.failure(e)
        }
    }

    private fun isCurrentUserAdmin(): Boolean {
        val email = client.auth.currentSessionOrNull()?.user?.email?.trim()?.lowercase() ?: ""
        return email == "nephclick@gmail.com" || email == "eyefieldholybusiness@gmail.com"
    }

    suspend fun setProductSuspended(productId: String, suspended: Boolean): Boolean {
        return try {
            client.postgrest["products"].update({
                set("is_suspended", suspended)
            }) {
                filter { eq("id", productId) }
            }
            true
        } catch (e: Exception) {
            println("Error updating product suspended state: ${e.message}")
            false
        }
    }

    suspend fun setPostSuspended(postId: String, suspended: Boolean): Boolean {
        return try {
            client.postgrest["posts"].update({
                set("is_suspended", suspended)
            }) {
                filter { eq("id", postId) }
            }
            true
        } catch (e: Exception) {
            println("Error updating post suspended state: ${e.message}")
            false
        }
    }

    suspend fun searchProducts(query: String): List<Product> {
        if (query.isBlank()) return emptyList()
        val admin = isCurrentUserAdmin()
        return offlineFirst<List<Product>>("searchProducts|${query}", emptyList()) {
            client.postgrest["products"].select(columns = Columns.ALL) {
                filter {
                    or {
                        ilike("name", "%$query%")
                        ilike("description", "%$query%")
                    }
                }
            }.decodeList<Product>().also { cachedProducts = it }
        }.let { list -> if (admin) list else list.filter { !it.isSuspended } }
    }

    suspend fun fetchProducts(category: String? = null, isLimited: Boolean? = null): List<Product> {
        val admin = isCurrentUserAdmin()
        return offlineFirst<List<Product>>("fetchProducts|${category}|${isLimited}", emptyList()) {
            client.postgrest["products"].select(columns = Columns.ALL) {
                filter {
                    if (category != null) {
                        eq("main_category", category)
                    }
                    if (isLimited != null) {
                        eq("is_limited_edition", isLimited)
                    }
                }
            }.decodeList<Product>().also { cachedProducts = it }
        }.let { list -> if (admin) list else list.filter { !it.isSuspended } }
    }

    suspend fun fetchProductsByUser(userId: String): List<Product> {
        val admin = isCurrentUserAdmin()
        val existingCached = getCachedUserProducts(userId)
        val result = try {
            val fresh = client.postgrest["products"].select(columns = Columns.ALL) {
                filter { eq("seller_id", userId) }
            }.decodeList<Product>()
            val merged = (fresh + existingCached)
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt ?: "" }
            saveCachedUserProducts(userId, merged)
            merged
        } catch (e: Exception) {
            existingCached
        }
        return if (admin) result else result.filter { !it.isSuspended }
    }

    suspend fun deleteProduct(productId: String): Boolean = deleteRowById("products", productId)

    suspend fun setProductLimitedOffer(productId: String, isLimited: Boolean) {
        try {
            client.postgrest["products"].update({
                set("is_limited_edition", isLimited)
            }) {
                filter { eq("id", productId) }
            }
        } catch (e: Exception) {
            println("Error updating product limited offer: ${e.message}")
        }
    }

    suspend fun createPromotionalCard(card: PromotionalCard) {
        insertPromotionalCard(card)
    }

    suspend fun fetchProductDetails(productId: String): Product? {
        val admin = isCurrentUserAdmin()
        val p = offlineFirst<Product?>("fetchProductDetails|${productId}", null) {
            client.postgrest["products"].select(columns = Columns.ALL) {
                filter { eq("id", productId) }
            }.decodeSingleOrNull<Product>()
        }
        return if (p != null && p.isSuspended && !admin) null else p
    }

    suspend fun toggleLike(productId: String, userId: String) {
        if (deferIfOffline("toggleLike") { outboxArgs("productId" to productId, "userId" to userId) }) return
        try {
            val existing = client.postgrest["product_likes"].select {
                filter {
                    eq("product_id", productId)
                    eq("user_id", userId)
                }
            }.decodeSingleOrNull<ProductLike>()

            if (existing != null) {
                client.postgrest["product_likes"].delete {
                    filter {
                        eq("product_id", productId)
                        eq("user_id", userId)
                    }
                }
            } else {
                client.postgrest["product_likes"].insert(ProductLike(productId = productId, userId = userId))
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "toggleLike") { outboxArgs("productId" to productId, "userId" to userId) }) return;
            println("Error toggling like: ${e.message}")
        }
    }

    suspend fun submitReview(review: ProductReview) {
        if (deferIfOffline("submitReview") { outboxArgs("review" to json.encodeToJsonElement(review)) }) return
        try {
            client.postgrest["product_reviews"].insert(review)
            // Recalculate product rating_avg immediately
            val reviews = fetchReviews(review.productId)
            if (reviews.isNotEmpty()) {
                val avg = reviews.map { it.rating.toDouble() }.average()
                try {
                    client.postgrest["products"].update({ set("rating_avg", avg) }) {
                        filter { eq("id", review.productId) }
                    }
                } catch (_: Exception) {}
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "submitReview") { outboxArgs("review" to json.encodeToJsonElement(review)) }) return; println("Error submitting review: ${e.message}") }
    }

    suspend fun deleteReview(reviewId: String) {
        try {
            client.postgrest["product_reviews"].delete {
                filter { eq("id", reviewId) }
            }
        } catch (e: Exception) {
            println("Error deleting review: ${e.message}")
        }
    }

    suspend fun fetchReviews(productId: String): List<ProductReview> {
        return offlineFirst<List<ProductReview>>("fetchReviews|${productId}", emptyList()) {
            client.postgrest["product_reviews"].select(columns = Columns.ALL) {
                filter { eq("product_id", productId) }
            }.decodeList<ProductReview>()
        }
    }

    /** Returns a map of productId -> Pair(averageRating, reviewCount) computed from product_reviews. */
    suspend fun fetchAllProductRatingStats(): Map<String, Pair<Double, Int>> {
        return offlineFirst<Map<String, Pair<Double, Int>>>("fetchAllProductRatingStats", emptyMap()) {
            val allReviews = client.postgrest["product_reviews"].select(columns = Columns.ALL)
                .decodeList<ProductReview>()
            allReviews.groupBy { it.productId }.mapValues { (_, list) ->
                val avg = if (list.isNotEmpty()) list.map { it.rating.toDouble() }.average() else 0.0
                avg to list.size
            }
        }
    }

    /** Fetches daily live USD-based exchange rates and converts them to UGX-relative rates, cached 24h. */
    suspend fun fetchLiveUgxExchangeRates(): Map<String, Double>? {
        return try {
            val cached = PersistentCache.getString("cached_live_ugx_rates")
            val cachedAt = PersistentCache.getString("cached_live_ugx_rates_ts")?.toLongOrNull() ?: 0L
            val nowSec = io.ktor.util.date.GMTDate().timestamp / 1000L
            if (!cached.isNullOrEmpty() && (nowSec - cachedAt) < 86400L) {
                return json.decodeFromString<Map<String, Double>>(cached)
            }
            val httpClient = io.ktor.client.HttpClient()
            val response = httpClient.get("https://open.er-api.com/v6/latest/USD")
            if (response.status.value in 200..299) {
                val root = json.parseToJsonElement(response.bodyAsText()).jsonObject
                val ratesObj = root["rates"]?.jsonObject ?: return null
                val ugxPerUsd = ratesObj["UGX"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 3700.0
                val result = mutableMapOf<String, Double>()
                for ((code, elem) in ratesObj) {
                    val perUsd = elem.jsonPrimitive.content.toDoubleOrNull() ?: continue
                    if (ugxPerUsd > 0.0) {
                        result[code.uppercase()] = perUsd / ugxPerUsd
                    }
                }
                if (result.isNotEmpty()) {
                    PersistentCache.saveString("cached_live_ugx_rates", json.encodeToString(result))
                    PersistentCache.saveString("cached_live_ugx_rates_ts", nowSec.toString())
                    return result
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveKopeCompany(company: KopeCompany) {
        try { client.postgrest["kope_companies"].upsert(company) } catch (e: Exception) { println("Error saving kope company: ${e.message}") }
    }

    suspend fun saveKopeIndividual(individual: KopeIndividual) {
        try { client.postgrest["kope_individuals"].upsert(individual) } catch (e: Exception) { println("Error saving kope individual: ${e.message}") }
    }

    suspend fun fetchKopeCompanies(): List<KopeCompany> {
        return offlineFirst<List<KopeCompany>>("fetchKopeCompanies", emptyList()) {
            client.postgrest["kope_companies"].select(columns = Columns.ALL).decodeList<KopeCompany>().reversed()
        }
    }

    suspend fun fetchKopeIndividuals(): List<KopeIndividual> {
        return offlineFirst<List<KopeIndividual>>("fetchKopeIndividuals", emptyList()) {
            client.postgrest["kope_individuals"].select(columns = Columns.ALL).decodeList<KopeIndividual>().reversed()
        }
    }

    suspend fun deletePromotionalCard(id: String) {
        try {
            client.postgrest["promotional_cards"].delete { filter { eq("id", id) } }
        } catch (e: Exception) { println("Error deleting promotional card: ${e.message}") }
    }

    suspend fun deletePromoCard(id: String) {
        try {
            client.postgrest["promo_cards"].delete { filter { eq("id", id) } }
        } catch (e: Exception) { println("Error deleting promo card: ${e.message}") }
    }

    // ===== PULSES =====
    suspend fun createPulse(pulse: Pulse) {
        try { client.postgrest["pulses"].insert(pulse) } catch (e: Exception) { println("Error creating pulse: ${e.message}") }
    }

    suspend fun togglePulseLike(pulseId: String, userId: String) {
        if (deferIfOffline("togglePulseLike") { outboxArgs("pulseId" to pulseId, "userId" to userId) }) return
        try {
            val existing = client.postgrest["pulse_likes"].select {
                filter {
                    eq("pulse_id", pulseId)
                    eq("user_id", userId)
                }
            }.decodeSingleOrNull<com.nephclick.eyefield.models.PulseLike>()
            
            if (existing != null) {
                client.postgrest["pulse_likes"].delete {
                    filter {
                        eq("pulse_id", pulseId)
                        eq("user_id", userId)
                    }
                }
            } else {
                client.postgrest["pulse_likes"].insert(com.nephclick.eyefield.models.PulseLike(pulseId = pulseId, userId = userId))
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "togglePulseLike") { outboxArgs("pulseId" to pulseId, "userId" to userId) }) return; println("Error toggling pulse like: ${e.message}") }
    }

    suspend fun getUserPostCount(userId: String): Long {
        return offlineFirst<Long>("getUserPostCount|${userId}", 0L) {
            val response = client.postgrest["posts"].select {
                filter { eq("user_id", userId) }
                count(io.github.jan.supabase.postgrest.query.Count.EXACT)
            }
            response.countOrNull() ?: 0L
        }
    }

    suspend fun getPulseLikeCount(pulseId: String): Long {
        return offlineFirst<Long>("getPulseLikeCount|${pulseId}", 0L) {
            val response = client.postgrest["pulse_likes"].select {
                filter { eq("pulse_id", pulseId) }
                count(io.github.jan.supabase.postgrest.query.Count.EXACT)
            }
            response.countOrNull() ?: 0
        }
    }

    suspend fun hasLikedPulse(pulseId: String, userId: String): Boolean {
        return try {
            val existing = client.postgrest["pulse_likes"].select {
                filter {
                    eq("pulse_id", pulseId)
                    eq("user_id", userId)
                }
            }.decodeSingleOrNull<com.nephclick.eyefield.models.PulseLike>()
            existing != null
        } catch (e: Exception) { false }
    }

    suspend fun fetchPulses(): List<Pulse> {
        return offlineFirst<List<Pulse>>("fetchPulses", emptyList()) {
            client.postgrest["pulses"].select(columns = Columns.ALL) {
                filter { gt("expires_at", "now()") }
            }.decodeList<Pulse>().also { cachedPulses = it }
        }
    }

    suspend fun fetchUserPulses(userId: String): List<Pulse> {
        return offlineFirst<List<Pulse>>("fetchUserPulses|${userId}", emptyList()) {
            client.postgrest["pulses"].select(columns = Columns.ALL) {
                filter {
                    eq("user_id", userId)
                    gt("expires_at", "now()")
                }
            }.decodeList<Pulse>().also { cachedPulses = it }
        }
    }

    /**
     * Deletes a row and reports whether it was really removed.
     * Row Level Security does NOT raise an error when it blocks a DELETE — it just
     * deletes 0 rows. Asking for the deleted rows back (`select()`) lets us detect that.
     */
    private suspend fun deleteRowById(table: String, id: String): Boolean {
        return try {
            val deleted = client.postgrest[table].delete {
                select(Columns.list("id"))
                filter { eq("id", id) }
            }.decodeList<kotlinx.serialization.json.JsonObject>()
            if (deleted.isEmpty()) println("Delete on $table($id) removed 0 rows — blocked by RLS or already gone")
            deleted.isNotEmpty()
        } catch (e: Exception) {
            println("Error deleting from $table: ${e.message}")
            false
        }
    }

    suspend fun deletePulse(pulseId: String): Boolean = deleteRowById("pulses", pulseId)

    // ===== POSTS =====
    suspend fun createPost(post: Post) {
        try { client.postgrest["posts"].insert(post) } catch (e: Exception) { println("Error creating post: ${e.message}") }
    }

    suspend fun fetchPosts(searchQuery: String? = null): List<Post> {
        val admin = isCurrentUserAdmin()
        return offlineFirst<List<Post>>("fetchPosts|${searchQuery}", emptyList()) {
            if (!searchQuery.isNullOrBlank()) {
                client.postgrest["posts"].select(columns = Columns.ALL) {
                    filter {
                        or {
                            ilike("content", "%$searchQuery%")
                            ilike("location", "%$searchQuery%")
                        }
                    }
                    order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                }.decodeList<Post>().also { cachedPosts = it }
            } else {
                client.postgrest["posts"].select(columns = Columns.ALL) {
                    order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                }.decodeList<Post>().also { cachedPosts = it }
            }
        }.let { list -> if (admin) list else list.filter { !it.isSuspended } }
    }

    suspend fun fetchPostById(postId: String): Post? {
        val admin = isCurrentUserAdmin()
        val post = offlineFirst<Post?>("fetchPostById|${postId}", null) {
            client.postgrest["posts"].select(columns = Columns.ALL) {
                filter { eq("id", postId) }
            }.decodeSingleOrNull<Post>()
        }
        return if (post != null && post.isSuspended && !admin) null else post
    }

    suspend fun deletePost(postId: String): Boolean = deleteRowById("posts", postId)

    // ===== COMMENTS =====
    suspend fun createComment(comment: PostComment): Result<Unit> {
        if (deferIfOffline("createComment") { outboxArgs("comment" to json.encodeToJsonElement(comment)) }) return Result.success(Unit)
        return try {
            val payload = kotlinx.serialization.json.buildJsonObject {
                put("post_id", kotlinx.serialization.json.JsonPrimitive(comment.postId))
                put("user_id", kotlinx.serialization.json.JsonPrimitive(comment.userId))
                put("text", kotlinx.serialization.json.JsonPrimitive(comment.text))
                if (!comment.parentId.isNullOrBlank()) {
                    put("parent_id", kotlinx.serialization.json.JsonPrimitive(comment.parentId))
                }
            }
            client.postgrest["post_comments"].insert(payload)
            Result.success(Unit)
        } catch (e: Exception) { if (deferOnNetworkError(e, "createComment") { outboxArgs("comment" to json.encodeToJsonElement(comment)) }) return Result.success(Unit);
            val msg = e.message ?: ""
            println("Error creating comment: $msg")
            if (msg.contains("PGRST204") || (msg.contains("'text' column", ignoreCase = true) && msg.contains("schema cache", ignoreCase = true))) {
                return try {
                    val altPayload = kotlinx.serialization.json.buildJsonObject {
                        put("post_id", kotlinx.serialization.json.JsonPrimitive(comment.postId))
                        put("user_id", kotlinx.serialization.json.JsonPrimitive(comment.userId))
                        put("content", kotlinx.serialization.json.JsonPrimitive(comment.text))
                        if (!comment.parentId.isNullOrBlank()) {
                            put("parent_id", kotlinx.serialization.json.JsonPrimitive(comment.parentId))
                        }
                    }
                    client.postgrest["post_comments"].insert(altPayload)
                    Result.success(Unit)
                } catch (e2: Exception) {
                    println("Error creating comment (alt): ${e2.message}")
                    Result.failure(e2)
                }
            }
            Result.failure(e)
        }
    }

    suspend fun fetchCommentLikes(commentIds: List<String>): List<PostCommentLike> {
        if (commentIds.isEmpty()) return emptyList()

        return offlineFirst<List<PostCommentLike>>("fetchCommentLikes|${commentIds}", emptyList()) {
            client.postgrest["post_comment_likes"].select(columns = Columns.ALL) {
                filter { isIn("comment_id", commentIds) }
            }.decodeList<PostCommentLike>()
        }
    }

    suspend fun toggleCommentLike(commentId: String, userId: String): Boolean {
        if (deferIfOffline("toggleCommentLike") { outboxArgs("commentId" to commentId, "userId" to userId) }) return true
        return try {
            val existing = client.postgrest["post_comment_likes"].select {
                filter {
                    eq("comment_id", commentId)
                    eq("user_id", userId)
                }
            }.decodeList<PostCommentLike>()
            if (existing.isNotEmpty()) {
                client.postgrest["post_comment_likes"].delete {
                    filter {
                        eq("comment_id", commentId)
                        eq("user_id", userId)
                    }
                }
                false
            } else {
                val payload = kotlinx.serialization.json.buildJsonObject {
                    put("comment_id", kotlinx.serialization.json.JsonPrimitive(commentId))
                    put("user_id", kotlinx.serialization.json.JsonPrimitive(userId))
                }
                client.postgrest["post_comment_likes"].insert(payload)
                true
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "toggleCommentLike") { outboxArgs("commentId" to commentId, "userId" to userId) }) return true;
            println("Error toggling comment like: ${e.message}")
            false
        }
    }

    suspend fun fetchComments(postId: String): List<PostComment> {
        return offlineFirst<List<PostComment>>("fetchComments|${postId}", emptyList()) {
            client.postgrest["post_comments"].select(columns = Columns.ALL) {
                filter { eq("post_id", postId) }
            }.decodeList<PostComment>()
        }
    }

    suspend fun deleteComment(commentId: String) {
        if (deferIfOffline("deleteComment") { outboxArgs("commentId" to commentId) }) return
        try {
            client.postgrest["post_comments"].delete { filter { eq("id", commentId) } }
        } catch (e: Exception) { if (deferOnNetworkError(e, "deleteComment") { outboxArgs("commentId" to commentId) }) return; println("Error deleting comment: ${e.message}") }
    }

    // ===== EMOJIS =====
    suspend fun toggleEmoji(postId: String, userId: String, emoji: String) {
        if (deferIfOffline("toggleEmoji") { outboxArgs("postId" to postId, "userId" to userId, "emoji" to emoji) }) return
        try {
            val existing = client.postgrest["post_emojis"].select {
                filter {
                    eq("post_id", postId)
                    eq("user_id", userId)
                    eq("emoji", emoji)
                }
            }.decodeSingleOrNull<PostEmoji>()
            if (existing != null) {
                client.postgrest["post_emojis"].delete {
                    filter {
                        eq("post_id", postId)
                        eq("user_id", userId)
                        eq("emoji", emoji)
                    }
                }
            } else {
                client.postgrest["post_emojis"].insert(PostEmoji(postId = postId, userId = userId, emoji = emoji))
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "toggleEmoji") { outboxArgs("postId" to postId, "userId" to userId, "emoji" to emoji) }) return; println("Error toggling emoji: ${e.message}") }
    }

    suspend fun fetchEmojis(postId: String): List<PostEmoji> {
        return offlineFirst<List<PostEmoji>>("fetchEmojis|${postId}", emptyList()) {
            client.postgrest["post_emojis"].select(columns = Columns.ALL) {
                filter { eq("post_id", postId) }
            }.decodeList<PostEmoji>()
        }
    }

    // ===== APPLAUSE =====
    suspend fun toggleApplause(postId: String, userId: String) {
        if (deferIfOffline("toggleApplause") { outboxArgs("postId" to postId, "userId" to userId) }) return
        try {
            val existing = client.postgrest["post_applause"].select {
                filter {
                    eq("post_id", postId)
                    eq("user_id", userId)
                }
            }.decodeSingleOrNull<PostApplause>()
            if (existing != null) {
                client.postgrest["post_applause"].delete {
                    filter {
                        eq("post_id", postId)
                        eq("user_id", userId)
                    }
                }
            } else {
                client.postgrest["post_applause"].insert(PostApplause(postId = postId, userId = userId))
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "toggleApplause") { outboxArgs("postId" to postId, "userId" to userId) }) return; println("Error toggling applause: ${e.message}") }
    }

    /** Whether [userId] has applauded [postId] (highlights the applause button). */
    suspend fun hasApplauded(postId: String, userId: String): Boolean {
        if (userId.isBlank()) return false
        return offlineFirst<Boolean>("hasApplauded|$postId|$userId", false) {
            client.postgrest["post_applause"].select(columns = Columns.list("id")) {
                filter {
                    eq("post_id", postId)
                    eq("user_id", userId)
                }
            }.decodeList<kotlinx.serialization.json.JsonObject>().isNotEmpty()
        }
    }

    /** Marks all of [userId]'s notifications as read (they opened the notifications panel). */
    suspend fun markNotificationsRead(userId: String) {
        if (userId.isBlank()) return
        try {
            client.postgrest["notifications"].update({ set("is_read", true) }) {
                filter {
                    eq("user_id", userId)
                    eq("is_read", false)
                }
            }
        } catch (e: Exception) {
            println("Error marking notifications read: ${e.message}")
        }
    }

    suspend fun getApplauseCount(postId: String): Long {
        return offlineFirst<Long>("getApplauseCount|${postId}", 0L) {
            val response = client.postgrest["post_applause"].select {
                filter { eq("post_id", postId) }
                count(io.github.jan.supabase.postgrest.query.Count.EXACT)
            }
            response.countOrNull() ?: 0L
        }
    }

    suspend fun getCommentsCount(postId: String): Long {
        return offlineFirst<Long>("getCommentsCount|${postId}", 0L) {
            val response = client.postgrest["post_comments"].select {
                filter { eq("post_id", postId) }
                count(io.github.jan.supabase.postgrest.query.Count.EXACT)
            }
            response.countOrNull() ?: 0L
        }
    }

    // ===== REPORTS =====
    suspend fun createReport(report: PostReport) {
        if (deferIfOffline("createReport") { outboxArgs("report" to json.encodeToJsonElement(report)) }) return
        try { client.postgrest["post_reports"].insert(report) } catch (e: Exception) { if (deferOnNetworkError(e, "createReport") { outboxArgs("report" to json.encodeToJsonElement(report)) }) return; println("Error creating report: ${e.message}") }
    }

    // ===== SAVES =====
    suspend fun toggleSave(postId: String, userId: String) {
        if (deferIfOffline("toggleSave") { outboxArgs("postId" to postId, "userId" to userId) }) return
        try {
            val existing = client.postgrest["post_saves"].select {
                filter {
                    eq("post_id", postId)
                    eq("user_id", userId)
                }
            }.decodeSingleOrNull<PostSave>()
            if (existing != null) {
                client.postgrest["post_saves"].delete {
                    filter {
                        eq("post_id", postId)
                        eq("user_id", userId)
                    }
                }
            } else {
                client.postgrest["post_saves"].insert(PostSave(postId = postId, userId = userId))
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "toggleSave") { outboxArgs("postId" to postId, "userId" to userId) }) return; println("Error toggling save: ${e.message}") }
    }

    suspend fun fetchSavedPosts(userId: String): List<PostSave> {
        return offlineFirst<List<PostSave>>("fetchSavedPosts|${userId}", emptyList()) {
            client.postgrest["post_saves"].select(columns = Columns.ALL) {
                filter { eq("user_id", userId) }
            }.decodeList<PostSave>()
        }
    }

    // ===== CHAT =====
    suspend fun createOrGetChatRoom(user1: String, user2: String): com.nephclick.eyefield.models.ChatRoom? {
        return try {
            val existing = client.postgrest["chat_rooms"].select(columns = Columns.ALL) {
                filter {
                    or {
                        and { eq("user1_id", user1); eq("user2_id", user2) }
                        and { eq("user1_id", user2); eq("user2_id", user1) }
                    }
                }
            }.decodeList<com.nephclick.eyefield.models.ChatRoom>().firstOrNull()

            if (existing != null) return existing

            fun generateUUID(): String {
                val chars = "0123456789abcdef"
                var uuid = ""
                for (i in 0..35) {
                    if (i == 8 || i == 13 || i == 18 || i == 23) {
                        uuid += "-"
                    } else if (i == 14) {
                        uuid += "4"
                    } else if (i == 19) {
                        uuid += chars[kotlin.random.Random.nextInt(8, 12)]
                    } else {
                        uuid += chars[kotlin.random.Random.nextInt(16)]
                    }
                }
                return uuid
            }
            
            val newRoom = com.nephclick.eyefield.models.ChatRoom(
                id = generateUUID(),
                user1Id = user1,
                user2Id = user2
            )
            client.postgrest["chat_rooms"].insert(newRoom).decodeSingle<com.nephclick.eyefield.models.ChatRoom>()
        } catch (e: Exception) {
            println("Error creating chat room: ${e.message}")
            null
        }
    }

    // ===== END-TO-END ENCRYPTION (mobile chat; see crypto/E2EE.kt and sql/e2e_encryption.sql) =====

    /** Associated-data "sender" used for the encrypted chat-list preview in chat_rooms.last_message. */
    const val E2E_PREVIEW_SENDER = "room-preview"
    const val E2E_UNREADABLE_TEXT = "Encrypted message. It can't be read on this device."

    private val roomParticipants = mutableMapOf<String, Pair<String, String>>()
    private val e2eKeyCache = mutableMapOf<String, Pair<String?, Long>>()
    private val e2ePublishedFor = mutableSetOf<String>()

    private fun rememberRoomParticipants(room: com.nephclick.eyefield.models.ChatRoom) {
        roomParticipants[room.id] = room.user1Id to room.user2Id
    }

    private suspend fun otherParticipant(roomId: String, me: String): String? {
        val pair = roomParticipants[roomId] ?: try {
            client.postgrest["chat_rooms"].select(columns = Columns.ALL) {
                filter { eq("id", roomId) }
            }.decodeList<com.nephclick.eyefield.models.ChatRoom>().firstOrNull()?.also { rememberRoomParticipants(it) }
                ?.let { it.user1Id to it.user2Id }
        } catch (_: Exception) { null } ?: return null
        return if (pair.first == me) pair.second else pair.first
    }

    /** The other user's published public key (cached for one minute), or null if they have none yet. */
    suspend fun fetchE2EPublicKey(userId: String): String? {
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        e2eKeyCache[userId]?.let { (key, at) -> if (now - at < 60_000) return key }
        val key = try {
            client.postgrest["profiles"].select(columns = Columns.list("e2e_public_key")) {
                filter { eq("id", userId) }
            }.decodeList<kotlinx.serialization.json.JsonObject>().firstOrNull()
                ?.get("e2e_public_key")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }
        e2eKeyCache[userId] = key to now
        return key
    }

    /**
     * Publishes this device's public key so others can encrypt to it. A key that was just created on
     * this phone (first launch / reinstall) replaces the old one; otherwise it's only filled in if missing.
     */
    suspend fun ensureE2EKeyPublished(userId: String) {
        if (userId.isBlank() || userId in e2ePublishedFor) return
        try {
            val (myKey, isNew) = com.nephclick.eyefield.crypto.E2EE.myPublicKey(userId)
            e2eKeyCache.remove(userId)
            val serverKey = fetchE2EPublicKey(userId)
            if (serverKey != myKey && (isNew || serverKey == null)) {
                client.postgrest["profiles"].update({ set("e2e_public_key", myKey) }) {
                    filter { eq("id", userId) }
                }
                e2eKeyCache[userId] = myKey to kotlin.time.Clock.System.now().toEpochMilliseconds()
            }
            e2ePublishedFor += userId
        } catch (e: Exception) { println("E2E key publish failed: ${e.message}") }
    }

    /** Public key to encrypt to in [roomId], or null when the other person has no key (older app). */
    private suspend fun recipientE2EKey(roomId: String, senderId: String): String? {
        if (senderId.isBlank()) return null
        ensureE2EKeyPublished(senderId)
        if (senderId !in e2ePublishedFor) return null
        val other = otherParticipant(roomId, senderId) ?: return null
        return fetchE2EPublicKey(other)
    }

    /** True when messages in [roomId] are end-to-end encrypted for both people. */
    suspend fun isRoomE2EEncrypted(roomId: String, myUserId: String): Boolean =
        recipientE2EKey(roomId, myUserId) != null

    private suspend fun decryptChatMessage(
        msg: com.nephclick.eyefield.models.ChatMessage,
        me: String
    ): com.nephclick.eyefield.models.ChatMessage {
        if (me.isBlank()) return msg
        val encryptedText = com.nephclick.eyefield.crypto.E2EE.isEncrypted(msg.text)
        val encryptedMedia = com.nephclick.eyefield.crypto.E2EE.isEncrypted(msg.mediaUrl)
        if (!encryptedText && !encryptedMedia) return msg
        val text = if (encryptedText) {
            com.nephclick.eyefield.crypto.E2EE.decrypt(msg.text, msg.roomId, msg.senderId, me) ?: E2E_UNREADABLE_TEXT
        } else msg.text
        val media = if (encryptedMedia) {
            com.nephclick.eyefield.crypto.E2EE.decrypt(msg.mediaUrl!!, msg.roomId, msg.senderId, me)
        } else msg.mediaUrl
        return msg.copy(text = text, mediaUrl = media)
    }

    suspend fun fetchChatRooms(userId: String): List<com.nephclick.eyefield.models.ChatRoom> {
        // Make sure this phone's public key is published so others can send it encrypted messages
        ensureE2EKeyPublished(userId)

        return offlineFirst<List<com.nephclick.eyefield.models.ChatRoom>>("fetchChatRooms|${userId}", emptyList()) {
            client.postgrest["chat_rooms"].select(columns = Columns.ALL) {
                filter {
                    or {
                        eq("user1_id", userId)
                        eq("user2_id", userId)
                    }
                }
            }.decodeList<com.nephclick.eyefield.models.ChatRoom>()
                .onEach { room -> rememberRoomParticipants(room) }
                .map { room ->
                    // End-to-end encrypted preview: decrypt on this device only
                    if (com.nephclick.eyefield.crypto.E2EE.isEncrypted(room.lastMessage)) {
                        room.copy(
                            lastMessage = com.nephclick.eyefield.crypto.E2EE.decrypt(room.lastMessage!!, room.id, E2E_PREVIEW_SENDER, userId)
                                ?: E2E_UNREADABLE_TEXT
                        )
                    } else room
                }
                .sortedByDescending { it.lastMessageTime ?: it.createdAt }
                .also { markMessagesDelivered() } // this phone just downloaded its chats
        }
    }

    /**
     * This phone has downloaded its messages: marks every message sent to this user as delivered
     * (the sender then sees two grey ticks). Called on each chat sync and when a message push arrives.
     */
    suspend fun markMessagesDelivered() {
        if (currentUserId() == null) return
        if (!com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value) return
        try {
            client.postgrest.rpc("mark_messages_delivered")
        } catch (e: Exception) {
            println("Error marking messages delivered: ${e.message}")
        }
    }

    /** Last message status per room (who sent it, delivered, read), for the chat list ticks. */
    suspend fun fetchLastMessageStatuses(roomIds: List<String>): Map<String, com.nephclick.eyefield.models.LastMessageStatus> {
        if (roomIds.isEmpty()) return emptyMap()
        val list = offlineFirst<List<com.nephclick.eyefield.models.LastMessageStatus>>("lastMessageStatuses", emptyList()) {
            client.postgrest.rpc(
                "chat_last_message_status",
                kotlinx.serialization.json.buildJsonObject {
                    put("p_room_ids", kotlinx.serialization.json.JsonArray(roomIds.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                }
            ).decodeList<com.nephclick.eyefield.models.LastMessageStatus>()
        }
        return list.associateBy { it.roomId }
    }

    suspend fun fetchChatMessages(roomId: String): List<com.nephclick.eyefield.models.ChatMessage> =
        fetchChatMessagesOrNull(roomId) ?: emptyList()

    /**
     * Messages of a room, or null when they could not be loaded (offline / server error), so the
     * chat keeps showing the messages saved on the phone instead of going blank.
     * (Not kept in the shared offline store: private messages must not linger on disk.)
     */
    suspend fun fetchChatMessagesOrNull(roomId: String): List<com.nephclick.eyefield.models.ChatMessage>? {
        if (!com.nephclick.eyefield.utils.NetworkMonitor.isOnline.value) return null
        return try {
            val me = currentUserId().orEmpty()
            client.postgrest["chat_messages"].select(columns = Columns.ALL) {
                filter { eq("room_id", roomId) }
            }.decodeList<com.nephclick.eyefield.models.ChatMessage>()
                .map { decryptChatMessage(it, me) }
                .sortedBy { it.createdAt }
        } catch (e: Exception) {
            println("Error fetching messages: ${e.message}")
            null
        }
    }

    /**
     * @param isPrivate when true (Privacy Mode) the room preview stores a placeholder instead of the
     * message text, so private content never outlives the message in `chat_rooms.last_message`.
     */
    suspend fun sendMessage(message: com.nephclick.eyefield.models.ChatMessage, isPrivate: Boolean = false) {
        // A fixed id up front, so a message replayed from the outbox is never stored twice
        val message = if (message.id.isBlank()) message.copy(id = com.nephclick.eyefield.models.generateUUID()) else message
        if (deferIfOffline("sendMessage") { outboxArgs("message" to json.encodeToJsonElement(message), "isPrivate" to isPrivate) }) return
        try {
            val safeMessage = if (message.id.isBlank()) {
                message.copy(id = com.nephclick.eyefield.models.generateUUID())
            } else {
                message
            }
            // End-to-end encryption: only ciphertext is stored when the recipient has a key
            val recipientKey = recipientE2EKey(safeMessage.roomId, safeMessage.senderId)
            val stored = if (recipientKey != null) {
                safeMessage.copy(
                    text = com.nephclick.eyefield.crypto.E2EE.encrypt(safeMessage.text, safeMessage.senderId, safeMessage.roomId, recipientKey),
                    mediaUrl = safeMessage.mediaUrl?.let {
                        com.nephclick.eyefield.crypto.E2EE.encrypt(it, safeMessage.senderId, safeMessage.roomId, recipientKey)
                    }
                )
            } else safeMessage
            client.postgrest["chat_messages"].insert(stored)
            val timestamp = if (safeMessage.createdAt?.contains("T") == true) {
                safeMessage.createdAt
            } else {
                com.nephclick.eyefield.models.getIsoTimestamp()
            }
            val update = com.nephclick.eyefield.models.ChatRoomUpdate(
                lastMessage = when {
                    isPrivate -> PRIVATE_MESSAGE_PREVIEW
                    // Encrypted chat-list preview (bound to the room, readable by both participants)
                    recipientKey != null -> com.nephclick.eyefield.crypto.E2EE.encrypt(
                        safeMessage.text, safeMessage.senderId, safeMessage.roomId, recipientKey,
                        aadSender = E2E_PREVIEW_SENDER
                    )
                    else -> safeMessage.text
                },
                lastMessageTime = timestamp
            )
            client.postgrest["chat_rooms"].update(update) {
                filter { eq("id", safeMessage.roomId) }
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "sendMessage") { outboxArgs("message" to json.encodeToJsonElement(message), "isPrivate" to isPrivate) }) return;
            println("Error sending message: ${e.message}")
        }
    }

    /** Marks every message in [roomId] that was NOT sent by [readerId] as received/read. */
    suspend fun markRoomMessagesReceived(roomId: String, readerId: String) {
        try {
            client.postgrest["chat_messages"].update({ set("is_read", true) }) {
                filter {
                    eq("room_id", roomId)
                    neq("sender_id", readerId)
                    eq("is_read", false)
                }
            }
        } catch (e: Exception) { println("Error marking messages received: ${e.message}") }
    }

    suspend fun updateChatMessage(messageId: String, newText: String, roomId: String? = null, senderId: String? = null) {
        if (deferIfOffline("updateChatMessage") { outboxArgs("messageId" to messageId, "newText" to newText, "roomId" to roomId, "senderId" to senderId) }) return
        try {
            val recipientKey = if (roomId != null && senderId != null) recipientE2EKey(roomId, senderId) else null
            val stored = if (recipientKey != null) {
                com.nephclick.eyefield.crypto.E2EE.encrypt(newText, senderId!!, roomId!!, recipientKey)
            } else newText
            client.postgrest["chat_messages"].update({ set("text", stored) }) {
                filter { eq("id", messageId) }
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "updateChatMessage") { outboxArgs("messageId" to messageId, "newText" to newText, "roomId" to roomId, "senderId" to senderId) }) return; println("Error updating message: ${e.message}") }
    }

    suspend fun deleteChatMessage(messageId: String) {
        if (deferIfOffline("deleteChatMessage") { outboxArgs("messageId" to messageId) }) return
        try {
            client.postgrest["chat_messages"].delete { filter { eq("id", messageId) } }
        } catch (e: Exception) { if (deferOnNetworkError(e, "deleteChatMessage") { outboxArgs("messageId" to messageId) }) return; println("Error deleting message: ${e.message}") }
    }

    /**
     * Privacy Mode expiry: deletes the message row on the server and, best effort, its media file
     * in Storage, so an expired message can never be fetched again.
     */
    suspend fun deletePrivateMessageEverywhere(message: com.nephclick.eyefield.models.ChatMessage) {
        deleteChatMessage(message.id)
        val url = message.mediaUrl ?: return
        val marker = "/storage/v1/object/public/"
        if (!url.contains(marker)) return
        try {
            val bucketAndPath = url.substringAfter(marker).substringBefore("?")
            val bucket = bucketAndPath.substringBefore("/")
            val path = bucketAndPath.substringAfter("/")
            if (bucket.isNotBlank() && path.isNotBlank()) client.storage.from(bucket).delete(path)
        } catch (e: Exception) { println("Could not delete private media: ${e.message}") }
    }

    suspend fun deleteChatRoom(roomId: String) {
        try {
            client.postgrest["chat_messages"].delete { filter { eq("room_id", roomId) } }
            client.postgrest["chat_rooms"].delete { filter { eq("id", roomId) } }
        } catch (e: Exception) { println("Error deleting chat room: ${e.message}") }
    }

    suspend fun deleteCallLog(callLogId: String) {
        // Drop it from the device cache too, so a deleted (e.g. Privacy Mode) call log never
        // reappears from the cache when a chat or the Calls tab opens, or when offline.
        cachedCallLogsMap.keys.toList().forEach { uid ->
            val current = cachedCallLogsMap[uid] ?: return@forEach
            if (current.any { it.id == callLogId }) saveCachedCallLogs(uid, current.filter { it.id != callLogId })
        }
        try {
            client.postgrest["call_logs"].delete { filter { eq("id", callLogId) } }
        } catch (e: Exception) { println("Error deleting call log: ${e.message}") }
    }

    /** Syncs this user's per-room Privacy Mode flag to chat_rooms (user1_privacy / user2_privacy). */
    suspend fun setRoomPrivacyMode(roomId: String, currentUserId: String, enabled: Boolean) {
        // Preferred: server function that also records when Privacy Mode was switched on
        // (sql/privacy_server_delete.sql). Falls back to the plain column update below.
        try {
            client.postgrest.rpc(
                "set_room_privacy",
                kotlinx.serialization.json.buildJsonObject {
                    put("p_room_id", kotlinx.serialization.json.JsonPrimitive(roomId))
                    put("p_enabled", kotlinx.serialization.json.JsonPrimitive(enabled))
                }
            )
            return
        } catch (e: Exception) { println("set_room_privacy unavailable, falling back: ${e.message}") }
        try {
            val rooms = client.postgrest["chat_rooms"].select(columns = Columns.ALL) {
                filter { eq("id", roomId) }
            }.decodeList<com.nephclick.eyefield.models.ChatRoom>()
            val room = rooms.firstOrNull() ?: return
            val col = if (room.user1Id == currentUserId) "user1_privacy" else "user2_privacy"
            client.postgrest["chat_rooms"].update({ set(col, enabled) }) {
                filter { eq("id", roomId) }
            }
        } catch (_: Exception) {}
    }

    // ===== PRIVACY MODE: SERVER-SIDE EXPIRY (see sql/privacy_server_expiry.sql) =====

    /**
     * Sender side: give a private message a server-side expiry (safety net if it's never opened).
     * Safe no-op if the SQL migration hasn't been applied.
     */
    const val PRIVATE_MESSAGE_PREVIEW = "Private message"

    suspend fun markMessagePrivate(messageId: String, ttlSeconds: Int = 86_400) {
        try {
            client.postgrest.rpc(
                "mark_message_private",
                kotlinx.serialization.json.buildJsonObject {
                    put("p_message_id", kotlinx.serialization.json.JsonPrimitive(messageId))
                    put("p_ttl_seconds", kotlinx.serialization.json.JsonPrimitive(ttlSeconds))
                }
            )
        } catch (e: Exception) { println("markMessagePrivate: ${e.message}") }
    }

    /**
     * Recipient side: the private messages in [roomId] were seen — the server deletes them 60s later,
     * even if this app is closed before its local timer fires.
     */
    suspend fun markPrivateMessagesSeen(roomId: String) {
        try {
            client.postgrest.rpc(
                "mark_private_messages_seen",
                kotlinx.serialization.json.buildJsonObject {
                    put("p_room_id", kotlinx.serialization.json.JsonPrimitive(roomId))
                }
            )
        } catch (e: Exception) { println("markPrivateMessagesSeen: ${e.message}") }
    }

    /** Returns true ONLY if BOTH participants have Privacy Mode enabled on this room. */
    suspend fun isBothUsersPrivacyActive(roomId: String): Boolean {
        return try {
            val anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZ6Y29sanFkdG1rZ3Jzd3d4a3lpIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODE1MzU4NzIsImV4cCI6MjA5NzExMTg3Mn0.bMO4poe2Zs_c_zTor5gFf2BFvRIWSKF6j9OtCdFnOdo"
            val tokenStr = client.auth.currentAccessTokenOrNull() ?: anonKey
            val httpClient = io.ktor.client.HttpClient()
            val response = httpClient.get("https://fzcoljqdtmkgrswwxkyi.supabase.co/rest/v1/chat_rooms?id=eq.$roomId&select=user1_privacy,user2_privacy") {
                header("Authorization", "Bearer $tokenStr")
                header("apikey", anonKey)
            }
            if (response.status.value in 200..299) {
                val arr = json.parseToJsonElement(response.bodyAsText())
                val obj = (arr as? kotlinx.serialization.json.JsonArray)?.firstOrNull()?.jsonObject ?: return false
                val p1 = obj["user1_privacy"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                val p2 = obj["user2_privacy"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                p1 && p2
            } else false
        } catch (_: Exception) { false }
    }

    /** Sends an incoming chat message notification (inserts into notifications & triggers push if available). */
    suspend fun notifyNewMessage(receiverId: String, senderName: String, preview: String, roomId: String) {
        try {
            client.postgrest["notifications"].insert(
                com.nephclick.eyefield.models.Notification(
                    userId = receiverId,
                    title = senderName.ifBlank { "New Message" },
                    message = preview.take(120)
                )
            )
        } catch (_: Exception) {}
    }

    /** Saved Cart Products stored in PersistentCache so Profile -> Saved tab shows them immediately. */
    fun getSavedCartProductIds(userId: String): Set<String> {
        val raw = PersistentCache.getString("saved_cart_products_$userId") ?: return emptySet()
        return raw.split(",").filter { it.isNotBlank() }.toSet()
    }

    fun toggleSavedCartProduct(userId: String, productId: String): Boolean {
        val current = getSavedCartProductIds(userId).toMutableSet()
        val added = if (current.contains(productId)) {
            current.remove(productId); false
        } else {
            current.add(productId); true
        }
        PersistentCache.saveString("saved_cart_products_$userId", current.joinToString(","))
        return added
    }

    // ===== USER POSTS =====
    suspend fun fetchUserPosts(userId: String): List<Post> {
        val admin = isCurrentUserAdmin()
        val existingCached = getCachedUserPosts(userId)

        return offlineFirst<List<Post>>("fetchUserPosts|${userId}", emptyList()) {
            val fresh = client.postgrest["posts"].select(columns = Columns.ALL) {
                filter { eq("user_id", userId) }
            }.decodeList<Post>()
            val merged = (fresh + existingCached)
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt ?: "" }
            saveCachedUserPosts(userId, merged)
            merged
        }.let { list -> if (admin) list else list.filter { !it.isSuspended } }
    }

    // ===== FOLLOWS =====
    suspend fun toggleFollow(followerId: String, followingId: String) {
        if (deferIfOffline("toggleFollow") { outboxArgs("followerId" to followerId, "followingId" to followingId) }) return
        try {
            val existing = client.postgrest["user_follows"].select {
                filter {
                    eq("follower_id", followerId)
                    eq("following_id", followingId)
                }
            }.decodeSingleOrNull<com.nephclick.eyefield.models.UserFollow>()
            
            if (existing != null) {
                client.postgrest["user_follows"].delete {
                    filter {
                        eq("follower_id", followerId)
                        eq("following_id", followingId)
                    }
                }
                // Decrement follower count
            } else {
                client.postgrest["user_follows"].insert(com.nephclick.eyefield.models.UserFollow(followerId = followerId, followingId = followingId))
                // Increment follower count
            }
        } catch (e: Exception) { if (deferOnNetworkError(e, "toggleFollow") { outboxArgs("followerId" to followerId, "followingId" to followingId) }) return;
            println("Error toggling follow: ${e.message}")
        }
    }

    suspend fun checkIsFollowing(followerId: String, followingId: String): Boolean {
        return try {
            val existing = client.postgrest["user_follows"].select {
                filter {
                    eq("follower_id", followerId)
                    eq("following_id", followingId)
                }
            }.decodeSingleOrNull<com.nephclick.eyefield.models.UserFollow>()
            existing != null
        } catch (e: Exception) {
            false
        }
    }

    suspend fun fetchFollowers(userId: String): List<Profile> {
        val existingCached = getCachedFollowers(userId)
        return try {
            val follows = client.postgrest["user_follows"].select(columns = Columns.ALL) {
                filter { eq("following_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.UserFollow>()

            if (follows.isEmpty()) {
                saveCachedFollowers(userId, emptyList())
                return emptyList()
            }

            val fresh = client.postgrest["profiles"].select(columns = Columns.ALL) {
                filter {
                    isIn("id", follows.map { it.followerId })
                }
            }.decodeList<Profile>()
            saveCachedFollowers(userId, fresh)
            fresh
        } catch (e: Exception) {
            println("Error fetching followers: ${e.message}")
            existingCached
        }
    }

    suspend fun fetchFollowing(userId: String): List<Profile> {
        val existingCached = getCachedFollowing(userId)
        return try {
            val follows = client.postgrest["user_follows"].select(columns = Columns.ALL) {
                filter { eq("follower_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.UserFollow>()

            if (follows.isEmpty()) {
                saveCachedFollowing(userId, emptyList())
                return emptyList()
            }

            val fresh = client.postgrest["profiles"].select(columns = Columns.ALL) {
                filter {
                    isIn("id", follows.map { it.followingId })
                }
            }.decodeList<Profile>()
            saveCachedFollowing(userId, fresh)
            fresh
        } catch (e: Exception) {
            println("Error fetching following: ${e.message}")
            existingCached
        }
    }

    suspend fun fetchSuggestedUsers(userId: String): List<Profile> {
        return offlineFirst<List<Profile>>("fetchSuggestedUsers|${userId}", emptyList()) {
            // Fetch all follows to compute graph locally (efficient enough for small scale)
            val allFollows = client.postgrest["user_follows"].select(columns = Columns.ALL)
                .decodeList<com.nephclick.eyefield.models.UserFollow>()
                
            val myFollowers = allFollows.filter { it.followingId == userId }.map { it.followerId }.toSet()
            val myFollowing = allFollows.filter { it.followerId == userId }.map { it.followingId }.toSet()
            
            // "people that follows the people who follows the user"
            val relatedContactIds = allFollows
                .filter { myFollowers.contains(it.followingId) }
                .map { it.followerId }
                .toSet()
                
            val allProfiles = client.postgrest["profiles"].select(columns = Columns.ALL)
                .decodeList<Profile>()
                
            allProfiles.filter { it.id != userId && !myFollowing.contains(it.id) }
                .sortedByDescending { if (relatedContactIds.contains(it.id)) 1 else 0 }
        }
    }


    // ===== CALLS =====
    fun generateChannelName(callerId: String, receiverId: String): String {
        val timestamp = io.ktor.util.date.getTimeMillis()
        return "call_${callerId.take(8)}_${receiverId.take(8)}_$timestamp"
    }

    suspend fun createCallLog(log: com.nephclick.eyefield.models.CallLogInsert): com.nephclick.eyefield.models.CallLog? {
        return try {
            client.postgrest["call_logs"].insert(log) {
                select()
            }.decodeSingle<com.nephclick.eyefield.models.CallLog>().also { created ->
                // Prepend to caller and receiver cached call logs immediately
                if (created.callerId.isNotBlank()) {
                    val existing = getCachedCallLogs(created.callerId)
                    saveCachedCallLogs(created.callerId, listOf(created) + existing)
                }
                if (created.receiverId.isNotBlank()) {
                    val existing = getCachedCallLogs(created.receiverId)
                    saveCachedCallLogs(created.receiverId, listOf(created) + existing)
                }
            }
        } catch (e: Exception) {
            println("Error creating call log: ${e.message}")
            null
        }
    }

    suspend fun updateCallLog(callLogId: String, update: com.nephclick.eyefield.models.CallLogUpdate) {
        // Optimistically update any cached call logs immediately
        cachedCallLogsMap.keys.toList().forEach { uid ->
            val current = cachedCallLogsMap[uid] ?: return@forEach
            if (current.any { it.id == callLogId }) {
                val updatedList = current.map { existing ->
                    if (existing.id == callLogId) {
                        existing.copy(
                            callStatus = update.callStatus,
                            durationSeconds = update.durationSeconds ?: existing.durationSeconds,
                            startedAt = update.startedAt ?: existing.startedAt,
                            endedAt = update.endedAt ?: existing.endedAt
                        )
                    } else existing
                }
                saveCachedCallLogs(uid, updatedList)
            }
        }
        try {
            client.postgrest["call_logs"].update(update) {
                filter { eq("id", callLogId) }
            }
        } catch (e: Exception) {
            println("Error updating call log: ${e.message}")
        }
    }

    /**
     * Live updates for one call (status changes from the other phone), delivered the moment they
     * happen. Callers keep a slow poll as a fallback in case the live connection drops.
     */
    fun observeCallLog(callLogId: String): kotlinx.coroutines.flow.Flow<com.nephclick.eyefield.models.CallLog> =
        kotlinx.coroutines.flow.flow {
            val channel = client.channel("call_log_$callLogId")
            try {
                val changes = channel.postgresChangeFlow<io.github.jan.supabase.realtime.PostgresAction.Update>(schema = "public") {
                    table = "call_logs"
                    filter("id", io.github.jan.supabase.postgrest.query.filter.FilterOperator.EQ, callLogId)
                }
                channel.subscribe()
                changes.collect { action ->
                    try {
                        emit(action.decodeRecord<com.nephclick.eyefield.models.CallLog>())
                    } catch (e: Exception) {
                        println("observeCallLog decode error: ${e.message}")
                    }
                }
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    try { client.realtime.removeChannel(channel) } catch (_: Exception) {}
                }
            }
        }

    /** Live stream of new calls to this user (so incoming calls show instantly, not on the next poll). */
    fun observeIncomingCalls(userId: String): kotlinx.coroutines.flow.Flow<com.nephclick.eyefield.models.CallLog> =
        kotlinx.coroutines.flow.flow {
            val channel = client.channel("incoming_calls_$userId")
            try {
                val inserts = channel.postgresChangeFlow<io.github.jan.supabase.realtime.PostgresAction.Insert>(schema = "public") {
                    table = "call_logs"
                    filter("receiver_id", io.github.jan.supabase.postgrest.query.filter.FilterOperator.EQ, userId)
                }
                channel.subscribe()
                inserts.collect { action ->
                    try {
                        emit(action.decodeRecord<com.nephclick.eyefield.models.CallLog>())
                    } catch (e: Exception) {
                        println("observeIncomingCalls decode error: ${e.message}")
                    }
                }
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    try { client.realtime.removeChannel(channel) } catch (_: Exception) {}
                }
            }
        }

    /**
     * The receiver's phone got the call (it is online): "initiated" becomes "ringing", and the caller's
     * screen switches from "Calling..." to "Ringing...". Never overwrites accepted/ended calls.
     */
    suspend fun markCallRinging(callLogId: String) {
        if (callLogId.isBlank()) return
        try {
            client.postgrest["call_logs"].update(
                kotlinx.serialization.json.buildJsonObject {
                    put("call_status", kotlinx.serialization.json.JsonPrimitive("ringing"))
                }
            ) {
                filter {
                    eq("id", callLogId)
                    eq("call_status", "initiated")
                }
            }
        } catch (e: Exception) {
            println("Error marking call ringing: ${e.message}")
        }
    }

    suspend fun fetchCallLogById(callLogId: String): com.nephclick.eyefield.models.CallLog? {
        if (callLogId.isBlank()) return null
        return try {
            client.postgrest["call_logs"].select(columns = Columns.ALL) {
                filter { eq("id", callLogId) }
            }.decodeSingleOrNull<com.nephclick.eyefield.models.CallLog>()
        } catch (e: Exception) {
            println("Error fetching call log by id: ${e.message}")
            null
        }
    }

    suspend fun fetchLatestCallLogByChannel(channelName: String): com.nephclick.eyefield.models.CallLog? {
        if (channelName.isBlank()) return null
        return try {
            client.postgrest["call_logs"].select(columns = Columns.ALL) {
                filter { eq("channel_name", channelName) }
                order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                limit(1)
            }.decodeList<com.nephclick.eyefield.models.CallLog>().firstOrNull()
        } catch (e: Exception) {
            println("Error fetching call log by channel: ${e.message}")
            null
        }
    }

    suspend fun cancelCallByIdOrChannel(
        callLogId: String?,
        channelName: String?,
        finalStatus: String = "missed"
    ) {
        val endedAt = com.nephclick.eyefield.models.getIsoTimestamp()
        if (!callLogId.isNullOrBlank()) {
            updateCallLog(
                callLogId,
                com.nephclick.eyefield.models.CallLogUpdate(callStatus = finalStatus, endedAt = endedAt)
            )
        }
        if (!channelName.isNullOrBlank()) {
            try {
                client.postgrest["call_logs"].update(
                    kotlinx.serialization.json.buildJsonObject {
                        put("call_status", kotlinx.serialization.json.JsonPrimitive(finalStatus))
                        put("ended_at", kotlinx.serialization.json.JsonPrimitive(endedAt))
                    }
                ) {
                    filter {
                        eq("channel_name", channelName)
                        or {
                            eq("call_status", "initiated")
                            eq("call_status", "ringing")
                        }
                    }
                }
            } catch (e: Exception) {
                println("Error cancelling call by channel: ${e.message}")
            }
        }
    }

    suspend fun fetchCallLogs(userId: String): List<com.nephclick.eyefield.models.CallLog> {
        val existingCached = getCachedCallLogs(userId)
        return try {
            val freshLogs = client.postgrest["call_logs"].select(columns = Columns.ALL) {
                filter {
                    or {
                        eq("caller_id", userId)
                        eq("receiver_id", userId)
                    }
                }
            }.decodeList<com.nephclick.eyefield.models.CallLog>()
            // Merge fresh logs on top of cached logs so new ones appear at the top immediately
            val merged = (freshLogs + existingCached)
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt ?: "" }
            saveCachedCallLogs(userId, merged)
            merged
        } catch (e: Exception) {
            println("Error fetching call logs: ${e.message}")
            existingCached
        }
    }

    suspend fun fetchCallLogsBetween(user1Id: String, user2Id: String): List<com.nephclick.eyefield.models.CallLog> {
        return try {
            fetchCallLogs(user1Id).filter {
                (it.callerId == user1Id && it.receiverId == user2Id) ||
                (it.callerId == user2Id && it.receiverId == user1Id)
            }.sortedBy { it.createdAt }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun fetchPendingCallsForUser(userId: String): List<com.nephclick.eyefield.models.CallLog> {
        return try {
            client.postgrest["call_logs"].select(columns = Columns.ALL) {
                filter {
                    eq("receiver_id", userId)
                    or {
                        eq("call_status", "initiated")
                        eq("call_status", "ringing")
                    }
                }
            }.decodeList<com.nephclick.eyefield.models.CallLog>().sortedByDescending { it.createdAt }
        } catch (e: Exception) {
            println("Error fetching pending calls: ${e.message}")
            emptyList()
        }
    }
    suspend fun getLiveKitToken(roomName: String, participantId: String): String? {
        return try {
            val httpClient = io.ktor.client.HttpClient()
            val tokenStr = client.auth.currentAccessTokenOrNull() ?: ""
            val response = httpClient.post("https://fzcoljqdtmkgrswwxkyi.functions.supabase.co/get-livekit-token") {
                header("Authorization", "Bearer $tokenStr")
                contentType(ContentType.Application.Json)
                setBody("""{"roomName":"$roomName","participantName":"$participantId"}""")
            }
            if (response.status.value in 200..299) {
                val jsonStr = response.bodyAsText()
                val parsed = Json.parseToJsonElement(jsonStr).jsonObject
                val token = parsed["token"]?.jsonPrimitive?.content
                token
            } else {
                println("Failed to get LiveKit token: ${response.status}")
                null
            }
        } catch (e: Exception) {
            println("Error getting LiveKit token: ${e.message}")
            null
        }
    }

    suspend fun getAgoraToken(channelName: String, userAccount: String): AgoraTokenResponse? {
        return try {
            val httpClient = io.ktor.client.HttpClient()
            val anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZ6Y29sanFkdG1rZ3Jzd3d4a3lpIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODE1MzU4NzIsImV4cCI6MjA5NzExMTg3Mn0.bMO4poe2Zs_c_zTor5gFf2BFvRIWSKF6j9OtCdFnOdo"
            val tokenStr = client.auth.currentAccessTokenOrNull() ?: anonKey
            val response = httpClient.post("https://fzcoljqdtmkgrswwxkyi.functions.supabase.co/get-agora-token") {
                header("Authorization", "Bearer $tokenStr")
                contentType(ContentType.Application.Json)
                setBody("""{"channelName":"$channelName","userAccount":"$userAccount"}""")
            }
            if (response.status.value in 200..299) {
                val jsonStr = response.bodyAsText()
                val parsed = Json.parseToJsonElement(jsonStr).jsonObject
                val token = parsed["token"]?.jsonPrimitive?.content ?: ""
                val appId = parsed["appId"]?.jsonPrimitive?.content ?: ""
                AgoraTokenResponse(token, appId)
            } else {
                println("Failed to get Agora token: ${response.status}")
                null
            }
        } catch (e: Exception) {
            println("Error getting Agora token: ${e.message}")
            null
        }
    }

    suspend fun saveFcmToken(userId: String, fcmToken: String): Boolean {
        return try {
            val httpClient = io.ktor.client.HttpClient()
            val anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZ6Y29sanFkdG1rZ3Jzd3d4a3lpIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODE1MzU4NzIsImV4cCI6MjA5NzExMTg3Mn0.bMO4poe2Zs_c_zTor5gFf2BFvRIWSKF6j9OtCdFnOdo"
            val tokenStr = client.auth.currentAccessTokenOrNull() ?: anonKey
            // Upsert via REST — simpler than using the postgrest plugin with raw JSON objects
            val response = httpClient.post("https://fzcoljqdtmkgrswwxkyi.supabase.co/rest/v1/device_tokens?on_conflict=user_id") {
                header("Authorization", "Bearer $tokenStr")
                header("apikey", anonKey)
                header("Prefer", "resolution=merge-duplicates")
                contentType(ContentType.Application.Json)
                val nowIso = io.ktor.util.date.GMTDate().let { "${it.year}-${(it.month.ordinal + 1).toString().padStart(2, '0')}-${it.dayOfMonth.toString().padStart(2, '0')}T${it.hours.toString().padStart(2, '0')}:${it.minutes.toString().padStart(2, '0')}:${it.seconds.toString().padStart(2, '0')}Z" }
                setBody("""{"user_id":"$userId","fcm_token":"$fcmToken","updated_at":"$nowIso"}""")
            }
            val ok = response.status.value in 200..299
            if (!ok) println("saveFcmToken failed: ${response.status} ${response.bodyAsText()}")
            ok
        } catch (e: Exception) {
            println("Error saving FCM token: ${e.message}")
            false
        }
    }

    suspend fun sendCallNotification(
        receiverId: String,
        callerId: String,
        callerName: String,
        roomName: String,
        isVideoCall: Boolean,
        callLogId: String
    ) {
        try {
            val httpClient = io.ktor.client.HttpClient()
            val anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZ6Y29sanFkdG1rZ3Jzd3d4a3lpIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODE1MzU4NzIsImV4cCI6MjA5NzExMTg3Mn0.bMO4poe2Zs_c_zTor5gFf2BFvRIWSKF6j9OtCdFnOdo"
            val tokenStr = client.auth.currentAccessTokenOrNull() ?: anonKey
            val videoStr = isVideoCall.toString()
            val response = httpClient.post("https://fzcoljqdtmkgrswwxkyi.functions.supabase.co/send-call-notification") {
                header("Authorization", "Bearer $tokenStr")
                contentType(ContentType.Application.Json)
                setBody("""{
                    "receiverId":"$receiverId",
                    "callerId":"$callerId",
                    "callerName":"${callerName.replace("\"","")}",
                    "roomName":"$roomName",
                    "isVideoCall":$videoStr,
                    "callLogId":"$callLogId"
                }""")
            }
            println("sendCallNotification status: ${response.status}, body: ${response.bodyAsText()}")
        } catch (e: Exception) {
            println("Error sending call notification: ${e.message}")
        }
    }


    suspend fun fetchNotifications(userId: String): List<com.nephclick.eyefield.models.Notification> {
        return offlineFirst<List<com.nephclick.eyefield.models.Notification>>("fetchNotifications|${userId}", emptyList()) {
            client.postgrest["notifications"].select {
                filter { eq("user_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.Notification>()
        }
    }

    suspend fun createUserReport(report: com.nephclick.eyefield.models.UserReport) {
        if (deferIfOffline("createUserReport") { outboxArgs("report" to json.encodeToJsonElement(report)) }) return
        try {
            client.postgrest["user_reports"].insert(report)
        } catch(e: Exception) { if (deferOnNetworkError(e, "createUserReport") { outboxArgs("report" to json.encodeToJsonElement(report)) }) return;
            println("Error creating user report: ${e.message}")
        }
    }


    suspend fun fetchUserReports(): List<com.nephclick.eyefield.models.UserReport> {
        return offlineFirst<List<com.nephclick.eyefield.models.UserReport>>("fetchUserReports", emptyList()) {
            client.postgrest["user_reports"].select().decodeList<com.nephclick.eyefield.models.UserReport>()
        }
    }

    suspend fun fetchProductReports(): List<com.nephclick.eyefield.models.ProductReport> {
        return offlineFirst<List<com.nephclick.eyefield.models.ProductReport>>("fetchProductReports", emptyList()) {
            client.postgrest["product_reports"].select().decodeList<com.nephclick.eyefield.models.ProductReport>()
        }
    }

    suspend fun fetchPostReports(): List<com.nephclick.eyefield.models.PostReport> {
        return offlineFirst<List<com.nephclick.eyefield.models.PostReport>>("fetchPostReports", emptyList()) {
            client.postgrest["post_reports"].select().decodeList<com.nephclick.eyefield.models.PostReport>()
        }
    }

    suspend fun createProductReport(report: com.nephclick.eyefield.models.ProductReport) {
        if (deferIfOffline("createProductReport") { outboxArgs("report" to json.encodeToJsonElement(report)) }) return
        try {
            client.postgrest["product_reports"].insert(report)
        } catch(e: Exception) { if (deferOnNetworkError(e, "createProductReport") { outboxArgs("report" to json.encodeToJsonElement(report)) }) return;}
    }

    suspend fun fetchAllProfiles(): List<com.nephclick.eyefield.models.Profile> {
        return offlineFirst<List<com.nephclick.eyefield.models.Profile>>("fetchAllProfiles", emptyList()) {
            client.postgrest["profiles"].select().decodeList<com.nephclick.eyefield.models.Profile>()
        }
    }

    suspend fun sendContactMessage(msg: com.nephclick.eyefield.models.ContactMessage) {
        try { client.postgrest["contact_messages"].insert(msg) } catch (e: Exception) { println("Error sending contact msg: ${e.message}") }
    }

    suspend fun updateLastSeen(userId: String) {
        try {
            val nowIso = io.ktor.util.date.GMTDate().let { "${it.year}-${(it.month.ordinal + 1).toString().padStart(2, '0')}-${it.dayOfMonth.toString().padStart(2, '0')}T${it.hours.toString().padStart(2, '0')}:${it.minutes.toString().padStart(2, '0')}:${it.seconds.toString().padStart(2, '0')}Z" }
            client.postgrest["profiles"].update({ set("last_seen", nowIso) }) { filter { eq("id", userId) } }
        } catch(e: Exception) {}
    }

    suspend fun updateUserStatus(userId: String, status: String) {
        try {
            client.postgrest["profiles"].update({
                set("status", status)
                if (status == "active") {
                    set("suspension_reason", null as String?)
                }
            }) { filter { eq("id", userId) } }
        } catch (e: Exception) {
            println("updateUserStatus error: ${e.message}")
        }
    }

    suspend fun suspendUserWithReason(userId: String, reason: String, details: String? = null): Boolean {
        val fullReason = if (!details.isNullOrBlank()) "$reason — ${details.trim()}" else reason
        return try {
            try {
                client.postgrest["profiles"].update({
                    set("status", "suspended")
                    set("suspension_reason", fullReason)
                }) { filter { eq("id", userId) } }
            } catch (_: Exception) {
                // Fallback if suspension_reason column hasn't been added yet
                client.postgrest["profiles"].update({
                    set("status", "suspended")
                }) { filter { eq("id", userId) } }
            }
            try {
                val notifPayload = kotlinx.serialization.json.buildJsonObject {
                    put("user_id", kotlinx.serialization.json.JsonPrimitive(userId))
                    put("title", kotlinx.serialization.json.JsonPrimitive("Account Suspended"))
                    put("message", kotlinx.serialization.json.JsonPrimitive("Reason: $fullReason. If you believe this was a mistake or mistaken identity, tap 'Request Review' to appeal."))
                    put("is_read", kotlinx.serialization.json.JsonPrimitive(false))
                }
                client.postgrest["notifications"].insert(notifPayload)
            } catch (ne: Exception) {
                println("Error sending suspension notification: ${ne.message}")
            }
            true
        } catch (e: Exception) {
            println("suspendUserWithReason error: ${e.message}")
            false
        }
    }

    suspend fun submitSuspensionAppeal(
        userId: String,
        suspensionReason: String?,
        appealCategory: String,
        message: String
    ): Boolean {
        return try {
            val payload = kotlinx.serialization.json.buildJsonObject {
                put("user_id", kotlinx.serialization.json.JsonPrimitive(userId))
                if (!suspensionReason.isNullOrBlank()) {
                    put("suspension_reason", kotlinx.serialization.json.JsonPrimitive(suspensionReason))
                }
                put("appeal_category", kotlinx.serialization.json.JsonPrimitive(appealCategory))
                put("message", kotlinx.serialization.json.JsonPrimitive(message.trim()))
                put("status", kotlinx.serialization.json.JsonPrimitive("pending"))
            }
            client.postgrest["suspension_appeals"].insert(payload)
            true
        } catch (e: Exception) {
            println("submitSuspensionAppeal error: ${e.message}")
            false
        }
    }

    suspend fun fetchSuspensionAppeals(): List<com.nephclick.eyefield.models.SuspensionAppeal> {
        return try {
            client.postgrest["suspension_appeals"].select {
                order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            }.decodeList<com.nephclick.eyefield.models.SuspensionAppeal>()
        } catch (e: Exception) {
            println("fetchSuspensionAppeals error: ${e.message}")
            emptyList()
        }
    }

    suspend fun resolveSuspensionAppeal(appealId: String, userId: String, approve: Boolean): Boolean {
        return try {
            val newAppealStatus = if (approve) "approved" else "rejected"
            client.postgrest["suspension_appeals"].update({
                set("status", newAppealStatus)
            }) { filter { eq("id", appealId) } }

            if (approve) {
                updateUserStatus(userId, "active")
            }

            try {
                val notifTitle = if (approve) "Account Reinstated" else "Suspension Review Update"
                val notifMsg = if (approve) {
                    "Your review request was approved and your account has been reactivated. Welcome back to EyeField!"
                } else {
                    "We reviewed your appeal and your account suspension remains in place."
                }
                val notifPayload = kotlinx.serialization.json.buildJsonObject {
                    put("user_id", kotlinx.serialization.json.JsonPrimitive(userId))
                    put("title", kotlinx.serialization.json.JsonPrimitive(notifTitle))
                    put("message", kotlinx.serialization.json.JsonPrimitive(notifMsg))
                    put("is_read", kotlinx.serialization.json.JsonPrimitive(false))
                }
                client.postgrest["notifications"].insert(notifPayload)
            } catch (_: Exception) {}
            true
        } catch (e: Exception) {
            println("resolveSuspensionAppeal error: ${e.message}")
            false
        }
    }

    suspend fun updateUserBadge(userId: String, badge: String?): Boolean {
        return try {
            client.postgrest["profiles"].update({ set("badge", badge) }) { filter { eq("id", userId) } }
            true
        } catch (e: Exception) {
            println("Error updating user badge: ${e.message}")
            false
        }
    }

    suspend fun recordAppVisit(userId: String?, isReturning: Boolean, durationSeconds: Int = 60) {
        try {
            val payload = kotlinx.serialization.json.buildJsonObject {
                if (!userId.isNullOrBlank()) put("user_id", kotlinx.serialization.json.JsonPrimitive(userId))
                put("is_returning", kotlinx.serialization.json.JsonPrimitive(isReturning))
                put("duration_seconds", kotlinx.serialization.json.JsonPrimitive(durationSeconds))
            }
            client.postgrest["app_visits"].insert(payload)
        } catch (e: Exception) {
            println("Error recording app visit: ${e.message}")
        }
    }

    suspend fun fetchAppVisits(): List<com.nephclick.eyefield.models.AppVisit> {
        return offlineFirst<List<com.nephclick.eyefield.models.AppVisit>>("fetchAppVisits", emptyList()) {
            client.postgrest["app_visits"].select(columns = Columns.ALL)
                .decodeList<com.nephclick.eyefield.models.AppVisit>()
        }
    }

    suspend fun deleteProfile(userId: String) {
        try {
            client.postgrest["profiles"].delete { filter { eq("id", userId) } }
        } catch(e: Exception) {}
    }

    suspend fun createPromoCard(promoCard: com.nephclick.eyefield.models.PromoCard) {
        try {
            client.postgrest["promo_cards"].insert(promoCard)
        } catch(e: Exception) {}
    }

    suspend fun fetchPromoCards(): List<com.nephclick.eyefield.models.PromoCard> {
        return offlineFirst<List<com.nephclick.eyefield.models.PromoCard>>("fetchPromoCards", emptyList()) {
            client.postgrest["promo_cards"].select(columns = io.github.jan.supabase.postgrest.query.Columns.ALL)
                .decodeList<com.nephclick.eyefield.models.PromoCard>()
                .reversed()
        }
    }

    suspend fun fetchMyPostReports(userId: String): List<com.nephclick.eyefield.models.PostReport> {
        return offlineFirst<List<com.nephclick.eyefield.models.PostReport>>("fetchMyPostReports|${userId}", emptyList()) {
            client.postgrest["post_reports"].select(columns = io.github.jan.supabase.postgrest.query.Columns.ALL) {
                filter { eq("user_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.PostReport>()
        }
    }

    suspend fun fetchMyUserReports(userId: String): List<com.nephclick.eyefield.models.UserReport> {
        return offlineFirst<List<com.nephclick.eyefield.models.UserReport>>("fetchMyUserReports|${userId}", emptyList()) {
            client.postgrest["user_reports"].select(columns = io.github.jan.supabase.postgrest.query.Columns.ALL) {
                filter { eq("reporter_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.UserReport>()
        }
    }

    suspend fun fetchMyProductReports(userId: String): List<com.nephclick.eyefield.models.ProductReport> {
        return offlineFirst<List<com.nephclick.eyefield.models.ProductReport>>("fetchMyProductReports|${userId}", emptyList()) {
            client.postgrest["product_reports"].select(columns = io.github.jan.supabase.postgrest.query.Columns.ALL) {
                filter { eq("reporter_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.ProductReport>()
        }
    }

    suspend fun deletePostReport(reportId: String) {
        try {
            client.postgrest["post_reports"].delete { filter { eq("id", reportId) } }
        } catch (e: Exception) {}
    }

    suspend fun deleteUserReport(reportId: String) {
        try {
            client.postgrest["user_reports"].delete { filter { eq("id", reportId) } }
        } catch (e: Exception) {}
    }

    suspend fun deleteProductReport(reportId: String) {
        try {
            client.postgrest["product_reports"].delete { filter { eq("id", reportId) } }
        } catch (e: Exception) {}
    }

    suspend fun blockUser(blockerId: String, blockedId: String) {
        if (deferIfOffline("blockUser") { outboxArgs("blockerId" to blockerId, "blockedId" to blockedId) }) return
        try {
            val blockedUser = com.nephclick.eyefield.models.BlockedUser(blockerId = blockerId, blockedId = blockedId)
            client.postgrest["blocked_users"].insert(blockedUser)
        } catch (e: Exception) { if (deferOnNetworkError(e, "blockUser") { outboxArgs("blockerId" to blockerId, "blockedId" to blockedId) }) return;}
    }
    
    suspend fun unblockUser(blockerId: String, blockedId: String) {
        try {
            client.postgrest["blocked_users"].delete { 
                filter { 
                    eq("blocker_id", blockerId) 
                    eq("blocked_id", blockedId)
                } 
            }
        } catch (e: Exception) {}
    }

    suspend fun fetchBlockedUsers(userId: String): List<com.nephclick.eyefield.models.Profile> {
        return offlineFirst<List<com.nephclick.eyefield.models.Profile>>("fetchBlockedUsers|$userId", emptyList()) {
            val blocks = client.postgrest["blocked_users"].select(columns = io.github.jan.supabase.postgrest.query.Columns.ALL) {
                filter { eq("blocker_id", userId) }
            }.decodeList<com.nephclick.eyefield.models.BlockedUser>()
            
            val blockedIds = blocks.map { it.blockedId }
            if (blockedIds.isEmpty()) emptyList()
            else client.postgrest["profiles"].select(columns = io.github.jan.supabase.postgrest.query.Columns.ALL) {
                filter { isIn("id", blockedIds) }
            }.decodeList<com.nephclick.eyefield.models.Profile>()
        }
    }

    suspend fun fetchApiKeys(): com.nephclick.eyefield.models.ApiKeys {
        return try {
            val keys = client.postgrest["api_keys"].select {
                filter { eq("id", 1) }
            }.decodeList<com.nephclick.eyefield.models.ApiKeys>().firstOrNull()
            keys ?: com.nephclick.eyefield.models.ApiKeys(id = 1, openrouterKey = null, googleApiKey = null)
        } catch (e: Exception) {
            println("Error fetching api keys: ${e.message}")
            com.nephclick.eyefield.models.ApiKeys(id = 1, openrouterKey = null, googleApiKey = null)
        }
    }

    /** Saves the AI settings; false when the database refused (shown to the admin). */
    suspend fun updateApiKeys(apiKeys: com.nephclick.eyefield.models.ApiKeys): Boolean = try {
        client.postgrest["api_keys"].upsert(apiKeys)
        true
    } catch (e: Exception) {
        println("Error updating api keys: ${e.message}")
        false
    }
}



