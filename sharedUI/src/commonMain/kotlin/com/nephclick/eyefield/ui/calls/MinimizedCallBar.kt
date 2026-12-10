package com.nephclick.eyefield.ui.calls

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eyefield.sharedui.generated.resources.Res
import eyefield.sharedui.generated.resources.telephone
import org.jetbrains.compose.resources.painterResource
import kotlin.math.roundToInt

/**
 * Floating "call in progress" bar shown while a call is minimized (the user pressed Back to use
 * the app during a call). The call keeps running; tap to return to it, or hang up from here.
 * It can be dragged up and down so it never covers what the user needs.
 *
 * Only the bar itself takes touches: the full-size container has no pointer handling, so taps
 * anywhere else reach the app underneath.
 */
@Composable
fun MinimizedCallBar(
    otherUserName: String,
    statusText: String,
    statusColor: Color = Color(0xFF4ADE80),
    onExpand: () -> Unit,
    onHangUp: () -> Unit
) {
    var offsetY by remember { mutableStateOf(0f) }
    Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .offset { IntOffset(0, offsetY.roundToInt()) }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        offsetY = (offsetY + drag.y).coerceIn(0f, size.height * 12f)
                    }
                }
                .clip(RoundedCornerShape(28.dp))
                .clickable(onClick = onExpand),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xF20F172A),
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.widthIn(max = 200.dp)) {
                    Text(
                        text = otherUserName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        color = statusColor,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444))
                        .clickable(onClick = onHangUp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(Res.drawable.telephone),
                        contentDescription = "End Call",
                        modifier = Modifier.size(20.dp).rotate(135f),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }
        }
    }
}
