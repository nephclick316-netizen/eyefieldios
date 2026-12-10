package com.nephclick.eyefield.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import com.nephclick.eyefield.utils.PlatformSerializable
import io.ktor.util.date.GMTDate

@Serializable
data class Profile(
    val id: String,
    val email: String,
    @SerialName("full_name") val fullName: String? = null,
    val username: String? = null,
    val bio: String? = null,
    @SerialName("date_of_birth") val dateOfBirth: String? = null,
    val country: String? = null,
    @SerialName("phone_number") val phoneNumber: String? = null,
    @SerialName("city_address") val cityAddress: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("banner_url") val bannerUrl: String? = null,
    val status: String = "active",
    @SerialName("suspension_reason") val suspensionReason: String? = null,
    @SerialName("onboarding_completed") val onboardingCompleted: Boolean = false,
    @SerialName("followers_count") val followersCount: Int = 0,
    @SerialName("following_count") val followingCount: Int = 0,
    @SerialName("last_seen") val lastSeen: String? = null,
    val badge: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class AppVisit(
    val id: String = "",
    @SerialName("user_id") val userId: String? = null,
    @SerialName("is_returning") val isReturning: Boolean = false,
    @SerialName("duration_seconds") val durationSeconds: Int = 60,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

/**
 * Returns the best available display name for this profile.
 * Priority: fullName → username → email prefix → "User"
 */
fun Profile.displayName(): String {
    if (!fullName.isNullOrBlank()) return fullName
    if (!username.isNullOrBlank()) return username
    val emailPrefix = email.substringBefore("@").trim()
    if (emailPrefix.isNotBlank()) {
        return emailPrefix.replace(".", " ")
            .replace("_", " ")
            .replace("-", " ")
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
    }
    return "User"
}

@Serializable
data class Business(
    @SerialName("user_id") val userId: String,
    @SerialName("business_name") val businessName: String,
    val category: String? = null,
    @SerialName("website_url") val websiteUrl: String? = null,
    @SerialName("business_address") val businessAddress: String? = null
) : PlatformSerializable

@Serializable
data class PromotionalCard(
    val id: String = "",
    val title: String,
    @SerialName("image_url") val imageUrl: String,
    val link: String? = null,
    val active: Boolean = true,
    @SerialName("product_ids") val productIds: List<String> = emptyList(),
    @SerialName("expires_at") val expiresAt: String? = null
) : PlatformSerializable

@Serializable
data class Product(
    val id: String = "",
    @SerialName("seller_id") val sellerId: String,
    val name: String,
    val description: String? = null,
    @SerialName("regular_price") val regularPrice: Double? = null,
    @SerialName("current_price") val currentPrice: Double,
    val currency: String = "UGX",
    @SerialName("media_urls") val mediaUrls: List<String> = emptyList(),
    @SerialName("is_limited_edition") val isLimitedEdition: Boolean = false,
    val deadline: String? = null,
    @SerialName("main_category") val mainCategory: String? = null,
    @SerialName("sub_category") val subCategory: String? = null,
    @SerialName("available_colors") val availableColors: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("likes_count") val likesCount: Int = 0,
    @SerialName("rating_avg") val ratingAvg: Double = 0.0,
    // Online Services listing fields (populated when mainCategory == "Services" or listingType == "service")
    @SerialName("listing_type") val listingType: String = "product",
    @SerialName("service_category") val serviceCategory: String? = null,
    @SerialName("payment_model") val paymentModel: String? = null,
    @SerialName("salary_min") val salaryMin: Double? = null,
    @SerialName("salary_max") val salaryMax: Double? = null,
    @SerialName("delivery_time") val deliveryTime: String? = null,
    @SerialName("available_hours") val availableHours: String? = null,
    @SerialName("experience_level") val experienceLevel: String? = null,
    @SerialName("work_mode") val workMode: String? = null,
    val skills: List<String>? = null,
    @SerialName("portfolio_url") val portfolioUrl: String? = null,
    @SerialName("is_suspended") val isSuspended: Boolean = false,
    /** Real size given by the seller, e.g. "W 60 x D 55 x H 90 cm" (used by "See it in your space"). */
    val dimensions: String? = null,
    /** Endocard preview: null = automatic, "outfit" = Try it on, "room" = See it in your space, "off". */
    @SerialName("try_on") val tryOn: String? = null
) : PlatformSerializable

@Serializable
data class ProductLike(
    @SerialName("product_id") val productId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class ProductReview(
    val id: String = "",
    @SerialName("product_id") val productId: String,
    @SerialName("user_id") val userId: String,
    val rating: Int,
    @SerialName("review_text") val reviewText: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class KopeCompany(
    val id: String = "",
    @SerialName("user_id") val userId: String,
    val country: String? = null,
    @SerialName("company_name") val companyName: String,
    val description: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class KopeIndividual(
    val id: String = "",
    @SerialName("user_id") val userId: String,
    val country: String? = null,
    @SerialName("full_name") val fullName: String,
    val description: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class MediaItem(
    val url: String,
    val type: String, // "image" or "video"
    @SerialName("aspect_ratio") val aspectRatio: Float = 1f
) : PlatformSerializable

@Serializable
data class Pulse(
    val id: String = "",
    @SerialName("user_id") val userId: String,
    @SerialName("media_url") val mediaUrl: String,
    @SerialName("media_type") val mediaType: String, // "image" or "video"
    @SerialName("link_url") val linkUrl: String? = null,
    val caption: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null
) : PlatformSerializable

@Serializable
data class Post(
    val id: String = "",
    @SerialName("user_id") val userId: String,
    val content: String? = null,
    @SerialName("media_urls") val mediaUrls: List<MediaItem> = emptyList(),
    val location: String? = null,
    @SerialName("link_url") val linkUrl: String? = null,
    val hashtags: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("comments_count") val commentsCount: Int = 0,
    @SerialName("emojis_count") val emojisCount: Int = 0,
    @SerialName("applause_count") val applauseCount: Int = 0,
    @SerialName("is_suspended") val isSuspended: Boolean = false
) : PlatformSerializable

@Serializable
data class PostComment(
    val id: String = "",
    @SerialName("post_id") val postId: String,
    @SerialName("user_id") val userId: String,
    val text: String,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class PostCommentLike(
    val id: String = "",
    @SerialName("comment_id") val commentId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class PostEmoji(
    val id: String = "",
    @SerialName("post_id") val postId: String,
    @SerialName("user_id") val userId: String,
    val emoji: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class PostApplause(
    val id: String = "",
    @SerialName("post_id") val postId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class PostReport(
    val id: String = "",
    @SerialName("post_id") val postId: String,
    @SerialName("user_id") val userId: String,
    val reason: String,
    @SerialName("custom_reason") val customReason: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class PostSave(
    val id: String = "",
    @SerialName("post_id") val postId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class ChatRoom(
    val id: String = "",
    @SerialName("user1_id") val user1Id: String,
    @SerialName("user2_id") val user2Id: String,
    @SerialName("last_message") val lastMessage: String? = null,
    @SerialName("last_message_time") val lastMessageTime: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class ChatRoomUpdate(
    @SerialName("last_message") val lastMessage: String,
    @SerialName("last_message_time") val lastMessageTime: String
)

@Serializable
data class ChatMessage(
    val id: String = "",
    @SerialName("room_id") val roomId: String,
    @SerialName("sender_id") val senderId: String,
    val text: String,
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    // Privacy Mode (server-managed; never sent on insert, see sql/privacy_server_delete.sql)
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("seen_at") val seenAt: String? = null,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("expires_at") val expiresAt: String? = null,
    // When the recipient's phone downloaded the message (server-managed; two grey ticks)
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    @SerialName("delivered_at") val deliveredAt: String? = null
) : PlatformSerializable

/** Status of the last message in a chat, for the ticks in the chat list. */
@Serializable
data class LastMessageStatus(
    @SerialName("room_id") val roomId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null
)

/** What a message's ticks should show. */
enum class MessageReceipt { PENDING, SENT, DELIVERED, READ }

fun messageReceipt(isRead: Boolean, deliveredAt: String?, isOnServer: Boolean = true): MessageReceipt = when {
    isRead -> MessageReceipt.READ
    !deliveredAt.isNullOrBlank() -> MessageReceipt.DELIVERED
    isOnServer -> MessageReceipt.SENT
    else -> MessageReceipt.PENDING
}


@Serializable
data class UserFollow(
    val id: String = "",
    @SerialName("follower_id") val followerId: String,
    @SerialName("following_id") val followingId: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class CallLog(
    val id: String = "",
    @SerialName("caller_id") val callerId: String,
    @SerialName("receiver_id") val receiverId: String,
    @SerialName("call_type") val callType: String, // "voice" or "video"
    @SerialName("call_status") val callStatus: String = "initiated", // "initiated", "ringing", "accepted", "missed", "declined", "ended"
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("channel_name") val channelName: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("ended_at") val endedAt: String? = null
) : PlatformSerializable

@Serializable
data class CallLogInsert(
    @SerialName("caller_id") val callerId: String,
    @SerialName("receiver_id") val receiverId: String,
    @SerialName("call_type") val callType: String,
    @SerialName("call_status") val callStatus: String,
    @SerialName("channel_name") val channelName: String
) : PlatformSerializable

@Serializable
data class CallLogUpdate(
    @SerialName("call_status") val callStatus: String,
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("ended_at") val endedAt: String? = null
)


@Serializable
data class Notification(
    val id: String = "",
    @SerialName("user_id") val userId: String,
    val title: String,
    val message: String,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class SuspensionAppeal(
    val id: String = "",
    @SerialName("user_id") val userId: String,
    @SerialName("suspension_reason") val suspensionReason: String? = null,
    @SerialName("appeal_category") val appealCategory: String = "Mistaken Identity",
    val message: String,
    val status: String = "pending", // "pending", "approved", "rejected"
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("reviewed_at") val reviewedAt: String? = null
) : PlatformSerializable

@Serializable
data class UserReport(
    val id: String = "",
    @SerialName("reporter_id") val reporterId: String,
    @SerialName("reported_user_id") val reportedUserId: String,
    val reason: String,
    @SerialName("custom_reason") val customReason: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class PromoCard(
    val id: String = "",
    val title: String? = null,
    @SerialName("image_url") val imageUrl: String,
    @SerialName("product_id") val productId: String? = null,
    @SerialName("product_ids") val productIds: List<String> = emptyList(),
    @SerialName("external_url") val externalUrl: String? = null,
    val country: String = "Global",
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class ProductReport(
    val id: String = "",
    @SerialName("reporter_id") val reporterId: String,
    @SerialName("product_id") val productId: String,
    val reason: String,
    @SerialName("custom_reason") val customReason: String? = null,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class BlockedUser(
    @SerialName("blocker_id") val blockerId: String,
    @SerialName("blocked_id") val blockedId: String,
    @SerialName("created_at") val createdAt: String? = null
) : PlatformSerializable

@Serializable
data class AgoraTokenResponse(
    val token: String,
    val appId: String
) : PlatformSerializable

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

fun getIsoTimestamp(): String {
    val date = GMTDate()
    val month = (date.month.ordinal + 1).toString().padStart(2, '0')
    val day = date.dayOfMonth.toString().padStart(2, '0')
    val hours = date.hours.toString().padStart(2, '0')
    val minutes = date.minutes.toString().padStart(2, '0')
    val seconds = date.seconds.toString().padStart(2, '0')
    return "${date.year}-$month-${day}T$hours:$minutes:${seconds}Z"
}
