package com.homeboundlabs.trace.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.people.QrTile
import com.homeboundlabs.trace.ui.people.rememberUpiQr
import com.homeboundlabs.trace.ui.split.InkAvatar
import com.homeboundlabs.trace.ui.split.SeatInfo
import com.homeboundlabs.trace.ui.split.TableScene
import androidx.compose.foundation.layout.fillMaxHeight
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.delay

private val Orange = Color(0xFFFF7A45)

/**
 * Page 3: the real Split table (same water ripples, table and seats as the Split screen). Friends
 * take their seats one by one and the bill divides as they arrive.
 */
@Composable
internal fun SplitArt(active: Boolean, reduceMotion: Boolean) {
    val friends = remember { listOf(1 to "Priya", 2 to "Rahul", 0 to "Asha") }
    var seated by remember { mutableIntStateOf(if (reduceMotion) 3 else 0) }
    LaunchedEffect(active) {
        if (!active || reduceMotion) { seated = 3; return@LaunchedEffect }
        while (true) {
            seated = 0; delay(900)
            for (n in 1..3) { seated = n; delay(750) }
            delay(2800)
        }
    }
    val total = 2400L * 100
    val each = total / (seated + 1)
    // Reaches into the page margins, so the waves can fade off the screen's edges.
    BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(0.95f), contentAlignment = Alignment.Center) {
        val wide = maxWidth + 44.dp
        // The waves fade out on every side instead of stopping in a hard line.
        Box(
            Modifier.requiredWidth(wide).fillMaxHeight()
                .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.97f to Color.Black, 1f to Color.Transparent),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, 0.05f to Color.Black, 0.95f to Color.Black, 1f to Color.Transparent),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                },
        ) {
            TableScene(
                me = SeatInfo("me", 3, "You", Money.whole(each, "₹")),
                others = friends.take(seated).map { (a, n) -> SeatInfo(n, a, n, Money.whole(each, "₹")) },
                roaming = emptyList(),
                searching = !reduceMotion,
            ) {
                Text("Dinner", style = ts(12, 600, TraceColors.Muted))
                Text(Money.whole(total, "₹"), style = ts(26, 800, letterSpacing = -1f))
            }
        }
    }
}

