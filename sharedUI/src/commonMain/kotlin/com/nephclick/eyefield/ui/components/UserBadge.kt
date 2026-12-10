package com.nephclick.eyefield.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class BadgeSpec(
    val id: String,
    val label: String,
    val symbol: String,
    val color: Color,
    val privilegeSummary: String
)

val EyeFieldBadges = listOf(
    BadgeSpec("verified", "Verified", "✓", Color(0xFF2563EB), "Identity verified trust checkmark across EyeField"),
    BadgeSpec("seller", "Trusted Seller", "★", Color(0xFFFF9800), "Trusted Cascadea merchant & Spotlight promo priority"),
    BadgeSpec("creator", "Top Creator", "✦", Color(0xFF8B5CF6), "Highlighted Echoes & Pulse creator discovery"),
    BadgeSpec("vip", "EyeField VIP", "♛", Color(0xFFD97706), "Pro Endocard AI model & EyeField One early access")
)

fun badgeSpecFor(badge: String?): BadgeSpec? =
    EyeFieldBadges.firstOrNull { it.id.equals(badge?.trim(), ignoreCase = true) }

/**
 * Compact inline badge chip rendered next to usernames on Echoes, Profiles, Cascadea & Chat.
 */
@Composable
fun UserBadgeChip(badge: String?, showLabel: Boolean = false, modifier: Modifier = Modifier) {
    val spec = badgeSpecFor(badge) ?: return
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = spec.color.copy(alpha = 0.16f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (showLabel) 7.dp else 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = spec.symbol,
                color = spec.color,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black
            )
            if (showLabel) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = spec.label,
                    color = spec.color,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
