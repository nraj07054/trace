package com.homeboundlabs.trace.ui.split

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homeboundlabs.trace.R
import com.homeboundlabs.trace.ui.theme.TraceColors

/**
 * The ink-drawn avatars people pick for splits. Only the number of the drawing travels to the other
 * phone; there are no photos.
 */
object Avatars {
    val drawables = listOf(
        R.drawable.avatar_0, R.drawable.avatar_1, R.drawable.avatar_2, R.drawable.avatar_3,
        R.drawable.avatar_4, R.drawable.avatar_5, R.drawable.avatar_6, R.drawable.avatar_7,
        R.drawable.avatar_8, R.drawable.avatar_9, R.drawable.avatar_10,
    )
    val count: Int get() = drawables.size

    /** A soft colour that goes with each drawing's background, for glows and rings. */
    private val tints = listOf(
        Color(0xFFFF8A5B), Color(0xFF5B8CFF), Color(0xFF3DBE7A), Color(0xFFF6B940), Color(0xFFF6B940), Color(0xFF5B8CFF),
        Color(0xFF3DBE7A), Color(0xFFFF8A5B), Color(0xFF9B7BFF), Color(0xFF3DBE7A), Color(0xFFFF8A5B),
    )

    fun safe(index: Int): Int = if (index in drawables.indices) index else 0
    fun tint(index: Int): Color = tints[safe(index)]
}

/** One avatar in a circle, with a white (or dark) ring so it sits cleanly on the blurred background. */
@Composable
fun InkAvatar(
    index: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    ring: Color = if (TraceColors.isDark) Color(0xFF1B1D22) else Color.White,
    faint: Boolean = false,
) {
    val grey = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.2f) }) }
    Box(
        modifier.size(size).let { if (faint) it else it.shadow(8.dp, CircleShape, ambientColor = Color(0x33281E50), spotColor = Color(0x33281E50)) }
            .clip(CircleShape).background(ring).border(if (size > 32.dp) 3.dp else 2.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(Avatars.drawables[Avatars.safe(index)]), contentDescription = null,
            modifier = Modifier.size(size).clip(CircleShape),
            colorFilter = if (faint) grey else null,
            alpha = if (faint) 0.55f else 1f,
        )
    }
}

/** Two to four avatars overlapping in a row, for tiles and list cards. */
@Composable
fun AvatarStack(indices: List<Int>, size: Dp = 26.dp, max: Int = 4) {
    Row(horizontalArrangement = Arrangement.spacedBy(-(size * 0.3f))) {
        indices.take(max).forEach { InkAvatar(it, size) }
    }
}
