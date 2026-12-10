package com.nephclick.eyefield.utils

import com.nephclick.eyefield.Supabase
import com.nephclick.eyefield.models.Product
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** One listing with its numbers and the problems we can detect without AI. */
data class ProductInsight(
    val product: Product,
    val reviewCount: Int,
    val reviewAverage: Double,
    val recentReviews: List<String>,
    /** Average price of the same category on Cascadea, in the product's currency (null = no peers). */
    val categoryAveragePrice: Double?,
    val categoryAverageLikes: Double?,
    val issues: List<String>,
    /** Last 30 days (other people only). */
    val views: Long = 0,
    val uniqueViewers: Long = 0,
    val contacts: Long = 0,
    val shares: Long = 0,
    val saves: Long = 0
)

/** Everything Business Insights knows about a seller. */
data class BusinessSnapshot(
    val userId: String,
    val sellerName: String,
    val followers: Int,
    val products: List<ProductInsight>
) {
    val totalLikes get() = products.sumOf { it.product.likesCount }
    val totalReviews get() = products.sumOf { it.reviewCount }
    val averageRating: Double
        get() = products.filter { it.reviewCount > 0 }.map { it.reviewAverage }.average().takeIf { !it.isNaN() } ?: 0.0
    val issueCount get() = products.sumOf { it.issues.size }
    val totalViews get() = products.sumOf { it.views }
    val totalContacts get() = products.sumOf { it.contacts }
}

object BusinessAnalytics {

    /** Builds the snapshot from Cascadea data (works offline from saved data). */
    suspend fun snapshot(userId: String): BusinessSnapshot = coroutineScope {
        val profileJob = async { Supabase.fetchProfile(userId) }
        val followersJob = async { Supabase.fetchFollowers(userId) }
        val allProductsJob = async { Supabase.fetchProducts() }
        val statsJob = async { if (userId == Supabase.currentUserId()) Supabase.fetchProductEventStats(30) else emptyMap() }
        val mine = Supabase.fetchProductsByUser(userId)
        val all = allProductsJob.await()

        // Category benchmarks (same currency only, so prices compare fairly)
        val byCategory = all.groupBy { (it.subCategory ?: it.mainCategory).orEmpty().lowercase() to it.currency }

        val stats = statsJob.await()
        val insights = mine.take(25).map { product ->
            async {
                val reviews = Supabase.fetchReviews(product.id)
                val peers = byCategory[(product.subCategory ?: product.mainCategory).orEmpty().lowercase() to product.currency]
                    .orEmpty().filter { it.id != product.id }
                val avgPrice = peers.map { it.currentPrice }.average().takeIf { peers.isNotEmpty() && !it.isNaN() }
                val avgLikes = peers.map { it.likesCount.toDouble() }.average().takeIf { peers.isNotEmpty() && !it.isNaN() }
                val st = stats[product.id]
                ProductInsight(
                    product = product,
                    reviewCount = reviews.size,
                    reviewAverage = reviews.map { it.rating.toDouble() }.average().takeIf { reviews.isNotEmpty() } ?: 0.0,
                    recentReviews = reviews.sortedByDescending { it.createdAt ?: "" }.mapNotNull { r ->
                        r.reviewText?.takeIf { it.isNotBlank() }?.let { "${r.rating}/5: ${it.take(160)}" }
                    }.take(3),
                    categoryAveragePrice = avgPrice,
                    categoryAverageLikes = avgLikes,
                    issues = detectIssues(product, reviews.size, avgPrice, st?.views ?: 0, st?.contacts ?: 0, stats.isNotEmpty() || st != null),
                    views = st?.views ?: 0,
                    uniqueViewers = st?.uniqueViewers ?: 0,
                    contacts = st?.contacts ?: 0,
                    shares = st?.shares ?: 0,
                    saves = st?.saves ?: 0
                )
            }
        }.map { it.await() }

        BusinessSnapshot(
            userId = userId,
            sellerName = profileJob.await()?.let { it.fullName ?: it.username } ?: "",
            followers = followersJob.await().size,
            products = insights
        )
    }

    private fun detectIssues(
        p: Product,
        reviewCount: Int,
        categoryAvgPrice: Double?,
        views: Long,
        contacts: Long,
        hasTracking: Boolean
    ): List<String> = buildList {
        val ageDays = (getCurrentTimeMillis() - parseIsoToEpochMillis(p.createdAt)) / 86_400_000L
        if (hasTracking && views >= 20 && contacts == 0L) {
            add("$views views in 30 days but nobody contacted you: check the price, photos and description")
        }
        if (hasTracking && views == 0L && ageDays > 7) {
            add("No views in the last 30 days: share it on Echoes or refresh the photos and title")
        }
        when (p.mediaUrls.size) {
            0 -> add("No photos: listings with photos sell far better")
            1 -> add("Only one photo: add 3-5 from different angles")
        }
        val descLen = p.description?.trim()?.length ?: 0
        if (descLen < 80) add("Short description ($descLen characters): explain size, condition, delivery and what is included")
        if (p.mainCategory.isNullOrBlank()) add("No category: buyers browsing categories can't find it")
        if (reviewCount == 0) add("No reviews yet: ask your first buyers to leave one")
        if (categoryAvgPrice != null && categoryAvgPrice > 0) {
            val diff = (p.currentPrice - categoryAvgPrice) / categoryAvgPrice
            if (diff > 0.3) add("Priced ${(diff * 100).toInt()}% above similar listings: justify it or adjust")
            if (diff < -0.4) add("Priced ${(-diff * 100).toInt()}% below similar listings: you may be leaving money on the table")
        }
        if (p.isLimitedEdition && p.deadline != null &&
            parseIsoToEpochMillis(p.deadline) in 1 until getCurrentTimeMillis()
        ) add("Limited offer has expired: renew or remove it")
        if (p.availableColors.isEmpty() && p.listingType == "product") add("No colour / variant options listed")
    }

    /** Compact text the AI reads (keeps tokens and cost low). */
    fun toPromptText(s: BusinessSnapshot): String = buildString {
        appendLine("Seller: ${s.sellerName.ifBlank { "EyeField seller" }} | followers: ${s.followers} | listings: ${s.products.size} | total likes: ${s.totalLikes} | reviews: ${s.totalReviews} | average rating: ${"%.1f".fmt(s.averageRating)} | last 30 days: ${s.totalViews} views, ${s.totalContacts} contacts")
        s.products.forEach { i ->
            val p = i.product
            appendLine("- id=${p.id} | ${p.name} | ${p.listingType} | category: ${p.mainCategory ?: "none"}${p.subCategory?.let { " / $it" } ?: ""}")
            appendLine("  price ${p.currentPrice} ${p.currency}${p.regularPrice?.let { " (regular $it)" } ?: ""}" +
                (i.categoryAveragePrice?.let { " | similar listings avg ${"%.0f".fmt(it)} ${p.currency}" } ?: " | no similar listings"))
            appendLine("  last 30 days: ${i.views} views (${i.uniqueViewers} people), ${i.contacts} contacts, ${i.saves} saves, ${i.shares} shares")
            appendLine("  likes ${p.likesCount}${i.categoryAverageLikes?.let { " (category avg ${"%.1f".fmt(it)})" } ?: ""} | reviews ${i.reviewCount} avg ${"%.1f".fmt(i.reviewAverage)} | photos ${p.mediaUrls.size} | description ${p.description?.length ?: 0} chars | listed ${p.createdAt?.take(10) ?: "?"}")
            p.description?.takeIf { it.isNotBlank() }?.let { appendLine("  description: ${it.take(220)}") }
            i.recentReviews.forEach { appendLine("  review: $it") }
            if (i.issues.isNotEmpty()) appendLine("  detected issues: ${i.issues.joinToString("; ")}")
        }
    }

    private fun String.fmt(value: Double): String {
        // Minimal "%.Nf" formatter for common code (no String.format on all targets)
        val decimals = this.substringAfter(".").substringBefore("f").toIntOrNull() ?: 0
        var factor = 1.0
        repeat(decimals) { factor *= 10 }
        val rounded = kotlin.math.round(value * factor) / factor
        return if (decimals == 0) rounded.toLong().toString() else rounded.toString()
    }
}
