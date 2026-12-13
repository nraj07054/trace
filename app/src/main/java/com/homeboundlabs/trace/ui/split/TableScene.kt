package com.homeboundlabs.trace.ui.split

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Someone at the table: their avatar, name, a short line under it, and an optional ring colour and badge. */
data class SeatInfo(
    val key: Any,
    val avatar: Int,
    val name: String,
    val sub: String,
    val ring: Color? = null,
    val subColor: Color? = null,
    /** A small mark on the avatar: a lock once paired, a tick once their share arrived. */
    val badge: Badge = Badge.None,
)

enum class Badge { None, Paired, Got }

/**
 * Soft colour behind the split screens: three blurred blobs (lavender, peach, mint), as in the
 * mockup. Drawn as radial gradients, so there is no real blur to pay for.
 */
@Composable
fun SplitBackdrop(modifier: Modifier = Modifier, warm: Color? = null) {
    val dark = TraceColors.isDark
    Canvas(modifier.fillMaxSize()) {
        fun blob(c: Color, a: Float, x: Float, y: Float, r: Float) =
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), Offset(size.width * x, size.height * y), size.width * r), size.width * r, Offset(size.width * x, size.height * y))
        if (warm != null) {
            blob(warm, if (dark) 0.35f else 0.45f, 0.5f, 0.42f, 0.75f)
            blob(Color(if (dark) 0xFF6B4CFF else 0xFFCDBEFF), if (dark) 0.3f else 0.5f, 0.05f, 0.75f, 0.55f)
        } else {
            blob(Color(if (dark) 0xFF6B4CFF else 0xFFCDBEFF), if (dark) 0.32f else 0.6f, 0.02f, 0.32f, 0.62f)
            blob(Color(if (dark) 0xFFFF7A45 else 0xFFFFC0A0), if (dark) 0.3f else 0.62f, 1.0f, 0.5f, 0.66f)
            blob(Color(if (dark) 0xFF2E9E64 else 0xFFBFEBD3), if (dark) 0.22f else 0.5f, 0.35f, 0.9f, 0.55f)
        }
    }
}

/**
 * The bill on a soft round table with everyone loosely around it. Seats spread evenly but not on an
 * exact circle, nudged apart so avatars and names never touch, and they drift a little. People
 * nearby who haven't clinked roam faintly near the edges; tapping them does nothing.
 */
@Composable
fun TableScene(
    me: SeatInfo,
    others: List<SeatInfo>,
    roaming: List<Peer>,
    modifier: Modifier = Modifier,
    /** Put [others] above the table and [me] below (a friend's phone: the payer at the head). */
    faceToFace: Boolean = false,
    tableGlow: Color = Color(0xFFFF7A45),
    /** While looking for phones, soft ripples spread out from the table like waves on water. */
    searching: Boolean = false,
    center: @Composable () -> Unit,
) {
    val loop = rememberInfiniteTransition(label = "drift")
    val t by loop.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(9_000, easing = LinearEasing)), label = "t")
    val pulse by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing)), label = "pulse")
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth.value
        val h = maxHeight.value
        val cx = w / 2
        val cy = h * 0.46f
        val all = listOf(me) + others
        val n = all.size
        val avatar = when { n <= 4 -> 56f; n <= 6 -> 50f; n <= 8 -> 44f; else -> 40f }
        val tableSize = (minOf(w, h) * 0.62f).coerceAtMost(250f)

        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(cx.dp.toPx(), cy.dp.toPx())
            val r = tableSize.dp.toPx() / 2
            val white = if (TraceColors.isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.82f)
            drawCircle(Brush.radialGradient(listOf(tableGlow.copy(alpha = if (TraceColors.isDark) 0.18f else 0.10f), Color.Transparent), c, r * 1.5f), r * 1.5f, c)
            if (searching) {
                // Ripples, as on water: soft bands that spread out from the table and fade into the background.
                val reach = r * 1.9f
                val band = r * 0.22f
                val strength = if (TraceColors.isDark) 0.22f else 0.2f
                for (k in 0 until 3) {
                    val p = (pulse + k / 3f) % 1f
                    val eased = 1f - (1f - p) * (1f - p)
                    val ring = r * 0.92f + (reach - r * 0.92f) * eased
                    val outer = ring + band
                    val a = strength * (1f - p) * minOf(1f, p * 6f)
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color.Transparent,
                            ((ring - band) / outer).coerceAtLeast(0f) to Color.Transparent,
                            (ring / outer) to tableGlow.copy(alpha = a),
                            1f to Color.Transparent,
                            center = c, radius = outer,
                        ),
                        outer, c,
                    )
                }
            }
            // A soft shadow just past the edge, so the table reads without a hard outline.
            val sc = c + Offset(0f, r * 0.04f)
            val shade = if (TraceColors.isDark) Color.Black.copy(alpha = 0.35f) else Color(0xFF8A5A3C).copy(alpha = 0.13f)
            drawCircle(Brush.radialGradient(0.82f to shade, 1f to Color.Transparent, center = sc, radius = r * 1.1f), r * 1.1f, sc)
            drawCircle(
                Brush.radialGradient(
                    0f to white, 0.6f to white.copy(alpha = white.alpha * 0.85f), 0.85f to white.copy(alpha = white.alpha * 0.4f), 1f to Color.Transparent,
                    center = c, radius = r,
                ),
                r, c,
            )
        }
        Box(
            Modifier.offset(x = (cx - tableSize / 2).dp, y = (cy - tableSize / 2).dp).size(tableSize.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.width((tableSize * 0.78f).dp), horizontalAlignment = Alignment.CenterHorizontally) { center() }
        }

        val spots = if (faceToFace) faceSpots(n, cx, cy, tableSize) else ringSpots(n, cx, cy, tableSize, avatar, w, h)
        all.forEachIndexed { i, s ->
            val (x, y) = spots[i]
            val dx = sin(t + i * 1.7f) * 3f
            val dy = cos(t * 1.3f + i * 2.1f) * 3f
            SeatView(s, avatar.dp, Modifier.offset { IntOffset(((x + dx - 46f).dp.toPx()).roundToInt(), ((y + dy - avatar / 2).dp.toPx()).roundToInt()) })
        }
        roaming.take(ROAM_SPOTS.size).forEachIndexed { i, p ->
            val (fx, fy) = ROAM_SPOTS[i]
            val dx = sin(t * 0.8f + i * 2.3f) * 12f
            val dy = cos(t * 0.6f + i * 1.1f) * 10f
            RoamingView(p, Modifier.offset { IntOffset(((fx * w + dx - 46f).dp.toPx()).roundToInt(), ((fy * h + dy - 20f).dp.toPx()).roundToInt()) })
        }
    }
}

/** Places near the screen's edges where people nearby wander, away from the table. */
private val ROAM_SPOTS = listOf(0.80f to 0.08f, 0.17f to 0.86f, 0.86f to 0.84f, 0.15f to 0.06f, 0.5f to 0.02f, 0.5f to 0.94f)

/** Me at the bottom, everyone else spread round, then pushed apart until nothing overlaps. */
private fun ringSpots(n: Int, cx: Float, cy: Float, table: Float, avatar: Float, w: Float, h: Float): List<Pair<Float, Float>> {
    val r = table / 2 + avatar / 2 + 8f
    val jr = floatArrayOf(0f, 10f, -8f, 12f, -4f, 8f, -10f, 6f, -6f, 10f, -8f, 6f)
    val ja = floatArrayOf(0f, .14f, -.1f, .08f, -.14f, .12f, -.06f, .16f, -.12f, .05f, -.1f, .08f)
    val calm = if (n <= 6) 1f else 0.45f
    val pts = Array(n) { i ->
        val a = PI / 2 + 2 * PI * i / n + (if (i == 0) 0f else ja[i % ja.size] * calm)
        val rr = r + jr[i % jr.size] * calm
        floatArrayOf((cx + rr * cos(a)).toFloat(), (cy + rr * sin(a)).toFloat())
    }
    val gapX = avatar + 26f
    val gapY = avatar + 38f
    repeat(160) {
        for (i in 0 until n) for (j in i + 1 until n) {
            val dx = pts[j][0] - pts[i][0]
            val dy = pts[j][1] - pts[i][1]
            if (abs(dx) < gapX && abs(dy) < gapY) {
                val ox = (gapX - abs(dx)) / 2
                val oy = (gapY - abs(dy)) / 2
                if (ox < oy) { val s = if (dx >= 0) 1 else -1; pts[i][0] -= s * ox; pts[j][0] += s * ox }
                else { val s = if (dy >= 0) 1 else -1; pts[i][1] -= s * oy; pts[j][1] += s * oy }
            }
        }
        for (p in pts) {
            // The table can be squeezed very small (for example when the keyboard opens on the welcome
            // screen next to it), so keep each range valid instead of crashing on an empty one.
            p[0] = p[0].coerceIn(40f, maxOf(40f, w - 40f))
            p[1] = p[1].coerceIn(avatar / 2 + 4f, maxOf(avatar / 2 + 4f, h - avatar - 40f))
            val dx = p[0] - cx
            val dy = p[1] - cy
            val d = hypot(dx, dy)
            val min = table / 2 - 4f
            if (d in 0.001f..min) { p[0] = cx + dx / d * min; p[1] = cy + dy / d * min }
        }
    }
    return pts.map { it[0] to it[1] }
}

/** A friend's phone: the payer above the table, the user below. */
private fun faceSpots(n: Int, cx: Float, cy: Float, table: Float): List<Pair<Float, Float>> {
    val below = cx to (cy + table / 2 + 10f)
    val above = cx to (cy - table / 2 - 64f)
    return listOf(below) + List(n - 1) { above }
}

@Composable
private fun SeatView(s: SeatInfo, size: Dp, modifier: Modifier) {
    Column(modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            InkAvatar(s.avatar, size, ring = s.ring ?: if (TraceColors.isDark) Color(0xFF1B1D22) else Color.White)
            if (s.badge != Badge.None) {
                val got = s.badge == Badge.Got
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).size(20.dp).clip(CircleShape)
                        .background(if (got) Color(0xFF1F8A50) else if (TraceColors.isDark) Color(0xFF2A2D34) else Color.White)
                        .border(2.dp, if (TraceColors.isDark) Color(0xFF1B1D22) else Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(if (got) "✓" else "🔒", style = ts(if (got) 11 else 9, 800, Color.White)) }
            }
        }
        Text(s.name, style = ts(12, 700), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        if (s.sub.isNotEmpty()) Text(s.sub, style = ts(11, 600, s.subColor ?: TraceColors.Muted), maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** Someone nearby who hasn't clinked: small, faint, dashed. */
@Composable
private fun RoamingView(p: Peer, modifier: Modifier) {
    Column(modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(contentAlignment = Alignment.Center) {
            InkAvatar(p.avatar, 40.dp, faint = true, ring = Color.Transparent)
            val dash = TraceColors.Faint
            Canvas(Modifier.size(44.dp)) {
                drawCircle(dash, size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))))
            }
        }
        Text(p.name, style = ts(11, 700, TraceColors.Faint), maxLines = 1)
        Text("nearby", style = ts(10, 500, TraceColors.Faint), maxLines = 1)
    }
}

/** The small bold tag above the amount, like "FOOD". */
@Composable
fun TableTag(text: String) {
    val dark = TraceColors.isDark
    Text(
        text.uppercase(), style = ts(10, 800, if (dark) Color(0xFFFFB08E) else Color(0xFFC2410C), letterSpacing = 1.4f), maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (dark) Color(0x29FF7A45) else Color(0xE6FFEDE2)).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}
