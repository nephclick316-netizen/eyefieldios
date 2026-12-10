package com.nephclick.eyefield.ui.home

import cafe.adriel.voyager.core.screen.Screen
import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.ChatMessage
import com.nephclick.eyefield.models.Post
import com.nephclick.eyefield.models.Product
import com.nephclick.eyefield.models.Profile
import com.nephclick.eyefield.models.displayName
import com.nephclick.eyefield.models.generateUUID
import com.nephclick.eyefield.models.getIsoTimestamp
import com.nephclick.eyefield.utils.AgentTool
import com.nephclick.eyefield.utils.BusinessAnalytics
import com.nephclick.eyefield.utils.CurrencyConverter
import com.nephclick.eyefield.utils.EndocardAgent.bool
import com.nephclick.eyefield.utils.EndocardAgent.num
import com.nephclick.eyefield.utils.EndocardAgent.str
import com.nephclick.eyefield.utils.GlobalState
import com.nephclick.eyefield.utils.PersistentCache

/** What Endocard's tools need from the screen. */
class EndocardToolContext(
    val currentUserId: String?,
    val currency: String,
    val products: suspend () -> List<Product>,
    val posts: suspend () -> List<Post>,
    val navigate: (Screen) -> Unit,
    val showProducts: (List<Product>) -> Unit,
    val showPosts: (List<Post>) -> Unit,
    val startCall: (Profile, Boolean) -> Unit,
    val language: String
)

/**
 * Everything Endocard can do in EyeField. Read-only tools run directly; tools that act for the
 * user (message, call, post, follow) have confirmText, so the user approves each one.
 */
fun buildEndocardTools(ctx: EndocardToolContext): List<AgentTool> {
    val me = ctx.currentUserId

    fun priceText(p: Product) = CurrencyConverter.formatConverted(p.currentPrice, p.currency, ctx.currency)

    fun productLine(p: Product) =
        "id=${p.id} | ${p.name} | ${priceText(p)} | ${p.mainCategory ?: "-"} | rating ${p.ratingAvg} | likes ${p.likesCount}"

    suspend fun findUser(query: String): Profile? {
        val q = query.trim().removePrefix("@")
        if (q.isBlank()) return null
        if (q.length == 36 && q.count { it == '-' } == 4) Supabase.fetchProfile(q)?.let { return it }
        val hits = Supabase.searchUsers(q).filter { it.id != me }
        return hits.firstOrNull { it.username.equals(q, ignoreCase = true) }
            ?: hits.firstOrNull { it.fullName.equals(q, ignoreCase = true) }
            ?: hits.firstOrNull()
    }

    val tools = mutableListOf<AgentTool>()

    // ---------- Cascadea ----------
    tools += AgentTool(
        name = "search_products",
        description = "Search Cascadea marketplace products and services. Shows matching product cards to the user.",
        parameters = AgentTool.params(
            listOf("query"),
            "query" to ("string" to "What to look for, e.g. 'red sneakers' or 'iphone'"),
            "max_price" to ("number" to "Optional maximum price in the user's currency (${ctx.currency})"),
            "category" to ("string" to "Optional category")
        )
    ) { args ->
        val words = args.str("query").lowercase().split(" ", ",").filter { it.length >= 2 }
        val maxPrice = args.num("max_price")
        val category = args.str("category").lowercase()
        val hits = ctx.products().filter { p ->
            val text = "${p.name} ${p.description.orEmpty()} ${p.mainCategory.orEmpty()} ${p.subCategory.orEmpty()}".lowercase()
            (words.isEmpty() || words.any { text.contains(it) }) &&
                (category.isBlank() || text.contains(category)) &&
                (maxPrice == null || CurrencyConverter.convert(p.currentPrice, p.currency, ctx.currency) <= maxPrice)
        }.sortedWith(compareByDescending<Product> { it.ratingAvg }.thenByDescending { it.likesCount }).take(8)
        ctx.showProducts(hits.take(4))
        if (hits.isEmpty()) "No matching products." else hits.joinToString("\n") { productLine(it) }
    }
    tools += AgentTool(
        name = "get_product_details",
        description = "Full details of one product: description, seller, reviews.",
        parameters = AgentTool.params(listOf("product_id"), "product_id" to ("string" to "Product id from search_products"))
    ) { args ->
        val p = Supabase.fetchProductDetails(args.str("product_id")) ?: return@AgentTool "Product not found."
        val seller = Supabase.fetchProfile(p.sellerId)
        val reviews = Supabase.fetchReviews(p.id)
        buildString {
            appendLine(productLine(p))
            appendLine("Seller: ${seller?.displayName() ?: "unknown"}")
            appendLine("Description: ${p.description?.take(600) ?: "none"}")
            if (p.availableColors.isNotEmpty()) appendLine("Colours: ${p.availableColors.joinToString()}")
            appendLine("Reviews (${reviews.size}):")
            reviews.take(5).forEach { appendLine("- ${it.rating}/5 ${it.reviewText?.take(150).orEmpty()}") }
        }
    }
    tools += AgentTool(
        name = "open_product",
        description = "Open a product's page in the app.",
        parameters = AgentTool.params(listOf("product_id"), "product_id" to ("string" to "Product id"))
    ) { args ->
        ctx.navigate(ProductDetailsScreen(args.str("product_id")))
        "Opened the product page."
    }

    // ---------- Echoes ----------
    tools += AgentTool(
        name = "search_echoes",
        description = "Search Echoes posts and events (by words, place or hashtag). Shows matching posts.",
        parameters = AgentTool.params(listOf("query"), "query" to ("string" to "Words, a place or a hashtag"))
    ) { args ->
        val words = args.str("query").lowercase().split(" ", ",").filter { it.length >= 2 }
        val hits = ctx.posts().filter { p ->
            val text = "${p.content.orEmpty()} ${p.location.orEmpty()} ${p.hashtags.joinToString(" ")}".lowercase()
            words.isEmpty() || words.any { text.contains(it) }
        }.take(6)
        ctx.showPosts(hits.take(3))
        if (hits.isEmpty()) "No matching posts." else hits.joinToString("\n") {
            "- ${it.content?.take(120) ?: "(media post)"}${it.location?.let { l -> " | at $l" } ?: ""} | applause ${it.applauseCount}"
        }
    }

    // ---------- Navigation & settings ----------
    tools += AgentTool(
        name = "open_section",
        description = "Open a part of EyeField: echoes, cascadea, chats, calls, profile, settings, notifications, business_insights.",
        parameters = AgentTool.params(listOf("section"), "section" to ("string" to "One of: echoes, cascadea, chats, calls, profile, settings, notifications, business_insights"))
    ) { args ->
        when (args.str("section").lowercase()) {
            "echoes" -> ctx.navigate(EchoesScreen())
            "cascadea", "products", "marketplace" -> ctx.navigate(AllProductsScreen())
            "chats", "messages" -> ctx.navigate(com.nephclick.eyefield.ui.chat.ChatsScreen())
            "calls" -> ctx.navigate(com.nephclick.eyefield.ui.calls.CallsScreen())
            "profile" -> ctx.navigate(com.nephclick.eyefield.ui.profile.ProfileScreen())
            "settings" -> ctx.navigate(com.nephclick.eyefield.ui.profile.SettingsScreen(GlobalState.currentUser.value, null))
            "notifications" -> {
                GlobalState.openNotificationsRequest.value = true
                ctx.navigate(EchoesScreen())
            }
            "business_insights", "business" -> ctx.navigate(com.nephclick.eyefield.ui.profile.BusinessInsightsScreen())
            else -> return@AgentTool "Unknown section."
        }
        "Opened."
    }
    tools += AgentTool(
        name = "change_setting",
        description = "Change an app setting on this phone: dark_mode (on/off), currency (e.g. UGX, USD, EUR, KES), accent (forest, navy).",
        parameters = AgentTool.params(
            listOf("setting", "value"),
            "setting" to ("string" to "dark_mode, currency or accent"),
            "value" to ("string" to "New value")
        )
    ) { args ->
        val value = args.str("value").trim()
        when (args.str("setting").lowercase()) {
            "dark_mode" -> {
                val on = value.lowercase() in setOf("on", "true", "dark", "yes")
                GlobalState.isDarkMode.value = on
                PersistentCache.saveString("dark_mode", on.toString())
                "Dark mode ${if (on) "on" else "off"}."
            }
            "currency" -> {
                val code = value.uppercase().take(3)
                GlobalState.selectedCurrency.value = code
                PersistentCache.saveString("selected_currency", code)
                "Prices now shown in $code."
            }
            "accent" -> {
                GlobalState.accentPaletteId.value = value.lowercase()
                PersistentCache.saveString("app_accent_palette", value.lowercase())
                "Accent colour changed."
            }
            else -> "That setting can't be changed by Endocard; open settings instead."
        }
    }

    if (me != null) {
        // ---------- The user's own data ----------
        tools += AgentTool(
            name = "my_notifications",
            description = "The user's latest notifications (reactions, comments, badges...)."
        ) {
            val list = Supabase.fetchNotifications(me).sortedByDescending { it.createdAt ?: "" }.take(10)
            if (list.isEmpty()) "No notifications." else list.joinToString("\n") { "- ${it.title}: ${it.message} (${it.createdAt?.take(10)})" }
        }
        tools += AgentTool(
            name = "my_recent_chats",
            description = "The user's recent conversations (private-mode chats never show content)."
        ) {
            val rooms = Supabase.fetchChatRooms(me).take(10)
            if (rooms.isEmpty()) "No chats." else rooms.map { room ->
                val otherId = if (room.user1Id == me) room.user2Id else room.user1Id
                val other = Supabase.fetchProfile(otherId)?.displayName() ?: "someone"
                val private = PersistentCache.getString("privacy_mode_${room.id}") != "false"
                "- $other: ${if (private) "(private chat)" else room.lastMessage?.take(80).orEmpty()}"
            }.joinToString("\n")
        }
        tools += AgentTool(
            name = "find_user",
            description = "Find EyeField users by name or @username.",
            parameters = AgentTool.params(listOf("query"), "query" to ("string" to "Name or username"))
        ) { args ->
            val hits = Supabase.searchUsers(args.str("query").removePrefix("@")).filter { it.id != me }.take(5)
            if (hits.isEmpty()) "No users found." else hits.joinToString("\n") {
                "- ${it.displayName()} (@${it.username ?: "-"})${it.badge?.let { b -> " badge: $b" } ?: ""}"
            }
        }
        tools += AgentTool(
            name = "my_business_overview",
            description = "The user's own Cascadea listings with likes, reviews, prices vs similar listings and detected problems. Use for business advice."
        ) {
            val snapshot = BusinessAnalytics.snapshot(me)
            if (snapshot.products.isEmpty()) "The user has no listings yet." else BusinessAnalytics.toPromptText(snapshot)
        }

        // ---------- Cart (saved items on this phone) ----------
        tools += AgentTool(
            name = "view_cart",
            description = "Products the user saved to their cart. Shows them as cards."
        ) {
            val ids = Supabase.getSavedCartProductIds(me)
            val items = ctx.products().filter { it.id in ids }
            ctx.showProducts(items.take(4))
            if (items.isEmpty()) "The cart is empty." else items.joinToString("\n") { productLine(it) } +
                "\nTotal: " + CurrencyConverter.formatConverted(items.sumOf { CurrencyConverter.convert(it.currentPrice, it.currency, ctx.currency) }, ctx.currency, ctx.currency)
        }
        tools += AgentTool(
            name = "save_to_cart",
            description = "Save a product to the user's cart.",
            parameters = AgentTool.params(listOf("product_id"), "product_id" to ("string" to "Product id"))
        ) { args ->
            val id = args.str("product_id")
            if (id in Supabase.getSavedCartProductIds(me)) return@AgentTool "Already in the cart."
            Supabase.toggleSavedCartProduct(me, id)
            Supabase.recordProductEvent(id, "save")
            "Saved to the cart."
        }
        tools += AgentTool(
            name = "remove_from_cart",
            description = "Remove a product from the user's cart.",
            parameters = AgentTool.params(listOf("product_id"), "product_id" to ("string" to "Product id"))
        ) { args ->
            val id = args.str("product_id")
            if (id !in Supabase.getSavedCartProductIds(me)) return@AgentTool "It wasn't in the cart."
            Supabase.toggleSavedCartProduct(me, id)
            "Removed from the cart."
        }

        // ---------- Selling ----------
        tools += AgentTool(
            name = "draft_listing",
            description = "Prepare a new Cascadea listing for the user to sell something. Opens the listing form prefilled; the user adds photos, checks it and publishes it themselves.",
            parameters = AgentTool.params(
                listOf("name", "description"),
                "name" to ("string" to "Short product title"),
                "description" to ("string" to "Clear, honest description: what it is, condition, size, what is included"),
                "price" to ("number" to "Suggested price"),
                "currency" to ("string" to "Currency code, e.g. UGX"),
                "category" to ("string" to "One of: ${CASCADEA_MAIN_CATEGORIES.joinToString()}")
            )
        ) { args ->
            ctx.navigate(
                CreateProductScreen(
                    draft = ProductDraft(
                        name = args.str("name"),
                        description = args.str("description"),
                        price = args.num("price")?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty(),
                        currency = args.str("currency").ifBlank { ctx.currency },
                        mainCategory = CASCADEA_MAIN_CATEGORIES.firstOrNull { it.equals(args.str("category"), ignoreCase = true) }.orEmpty()
                    )
                )
            )
            "Opened the listing form, prefilled. The user will add photos, check it and publish."
        }

        // ---------- Actions for the user (each one needs their OK) ----------
        tools += AgentTool(
            name = "send_message",
            description = "Send a chat message to another user.",
            parameters = AgentTool.params(
                listOf("recipient", "text"),
                "recipient" to ("string" to "Name or @username"),
                "text" to ("string" to "The message")
            ),
            confirmText = { args -> "Send \"${args.str("text")}\" to ${args.str("recipient")}?" }
        ) { args ->
            val other = findUser(args.str("recipient")) ?: return@AgentTool "User not found."
            val room = Supabase.createOrGetChatRoom(me, other.id) ?: return@AgentTool "Couldn't open the chat."
            val isPrivate = PersistentCache.getString("privacy_mode_${room.id}") != "false"
            Supabase.sendMessage(
                ChatMessage(id = generateUUID(), roomId = room.id, senderId = me, text = args.str("text"), createdAt = getIsoTimestamp()),
                isPrivate = isPrivate
            )
            "Message sent to ${other.displayName()}."
        }
        tools += AgentTool(
            name = "start_call",
            description = "Start a voice or video call with another user.",
            parameters = AgentTool.params(
                listOf("recipient"),
                "recipient" to ("string" to "Name or @username"),
                "video" to ("boolean" to "true for a video call")
            ),
            confirmText = { args -> "${if (args.bool("video")) "Video call" else "Call"} ${args.str("recipient")}?" }
        ) { args ->
            val other = findUser(args.str("recipient")) ?: return@AgentTool "User not found."
            ctx.startCall(other, args.bool("video"))
            "Calling ${other.displayName()}."
        }
        tools += AgentTool(
            name = "create_echo",
            description = "Publish a text post on Echoes for the user.",
            parameters = AgentTool.params(
                listOf("text"),
                "text" to ("string" to "Post text"),
                "location" to ("string" to "Optional place")
            ),
            confirmText = { args -> "Post on Echoes: \"${args.str("text").take(200)}\"?" }
        ) { args ->
            Supabase.createPost(Post(userId = me, content = args.str("text"), location = args.str("location").ifBlank { null }))
            "Posted on Echoes."
        }
        tools += AgentTool(
            name = "follow_user",
            description = "Follow another user.",
            parameters = AgentTool.params(listOf("user"), "user" to ("string" to "Name or @username")),
            confirmText = { args -> "Follow ${args.str("user")}?" }
        ) { args ->
            val other = findUser(args.str("user")) ?: return@AgentTool "User not found."
            if (Supabase.fetchFollowing(me).any { it.id == other.id }) return@AgentTool "Already following ${other.displayName()}."
            Supabase.toggleFollow(me, other.id)
            "Now following ${other.displayName()}."
        }
    }
    return tools
}

/** Endocard's instructions. */
fun endocardSystemPrompt(language: String, currency: String, userName: String?, signedIn: Boolean): String = buildString {
    appendLine("You are Endocard, the assistant built into EyeField (a social marketplace app: Echoes posts and pulses, Cascadea marketplace, chats and calls).")
    appendLine(if (language == "fr") "Always answer in natural, clear French." else "Always answer in natural, clear English.")
    if (!userName.isNullOrBlank()) appendLine("The user is $userName.")
    appendLine("Prices: show them in $currency.")
    appendLine("Use the tools to actually do things instead of describing how: search, open screens, change settings, read the user's notifications and chats, analyse their business.")
    appendLine("Actions for the user (send_message, start_call, create_echo, follow_user) are confirmed by the user in the app; just call the tool with the exact details. If the user declines, accept it.")
    appendLine("Never invent products, prices, users or numbers: only use what tools return. If a tool finds nothing, say so.")
    appendLine("To help someone sell, use draft_listing (they publish it themselves). For shopping, search, show details, and save to the cart when asked.")
    if (!signedIn) appendLine("The user is not signed in: personal tools are unavailable; suggest signing in for those.")
    appendLine("Keep answers short and easy to listen to aloud: no markdown symbols like ** or ##, no long lists.")
}
