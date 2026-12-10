package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nephclick.eyefield.Supabase
import io.github.jan.supabase.auth.auth

/**
 * Single source of truth for admin + ownership checks.
 *
 * Previously each screen re-implemented this, and several only read
 * `currentSessionOrNull()?.user?.email`. When the session was still restoring
 * (or the email lived only on the cached profile) the admin check returned
 * false, so the Delete item never appeared in the Echoes / Cascadea menus.
 */
object AdminAccess {
    private val ADMIN_EMAILS = setOf("nephclick@gmail.com", "eyefieldholybusiness@gmail.com")

    fun isAdminEmail(email: String?): Boolean =
        !email.isNullOrBlank() && email.trim().lowercase() in ADMIN_EMAILS

    /** Best-effort email of the signed-in user: live session first, then cached profile. */
    fun currentEmail(): String =
        (Supabase.client.auth.currentSessionOrNull()?.user?.email
            ?: GlobalState.currentUser.value?.email
            ?: "").trim().lowercase()

    /** Strict live-session user ID (never falls back to stale cached IDs from previous accounts). */
    fun liveUserId(): String =
        Supabase.client.auth.currentSessionOrNull()?.user?.id?.trim() ?: ""

    /** Best-effort id of the signed-in user: live session first, then cached profile. */
    fun currentUserId(): String =
        liveUserId().ifBlank { GlobalState.currentUser.value?.id?.trim() ?: "" }

    fun isAdminNow(): Boolean = isAdminEmail(currentEmail())

    /**
     * Moderation check for deleting posts, pulses, and products on feeds/profiles:
     * Allowed for the Admin account OR the exact authenticated user who created the item.
     */
    fun canModerate(ownerId: String?): Boolean {
        if (isAdminNow()) return true
        val uid = liveUserId()
        return uid.isNotBlank() && !ownerId.isNullOrBlank() && ownerId.trim().equals(uid, ignoreCase = true)
    }
}

/** Recomposes when the auth session or cached profile changes. */
@Composable
fun rememberIsAdmin(): Boolean {
    val status by Supabase.client.auth.sessionStatus.collectAsState()
    val profile = GlobalState.currentUser.value
    return remember(status, profile?.email) { AdminAccess.isAdminNow() }
}

@Composable
fun rememberCanModerate(ownerId: String?): Boolean {
    val status by Supabase.client.auth.sessionStatus.collectAsState()
    val profile = GlobalState.currentUser.value
    return remember(status, profile?.id, profile?.email, ownerId) { AdminAccess.canModerate(ownerId) }
}
