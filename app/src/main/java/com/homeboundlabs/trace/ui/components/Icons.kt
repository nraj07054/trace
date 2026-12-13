package com.homeboundlabs.trace.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homeboundlabs.trace.data.Category
import com.homeboundlabs.trace.data.CategoryIcons

/** Line icons copied from the SVGs in the designs (24×24 viewBox). */
object TraceIcons {
    val Home = fill("M3 11.2a2 2 0 0 1 .7-1.5l7-6a2 2 0 0 1 2.6 0l7 6a2 2 0 0 1 .7 1.5V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val Insights = stroke("M6 20V12M12 20V5M18 20v-9", 2.2f)
    val Settings = stroke(
        "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0" +
            "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
        2.2f,
    )
    val Plus = stroke("M12 5v14M5 12h14", 2.6f)
    val Close = stroke("M6 6l12 12M18 6L6 18", 2.4f)
    val Back = stroke("M15 5l-7 7 7 7", 2.4f)
    val Check = stroke("M5 12.5l4.5 4.5L19 7.5", 3f)
    val ArrowDown = stroke("M7 7l10 10M17 8v9H8", 3f)
    val ArrowUp = stroke("M7 17L17 7M8 7h9v9", 3f)
    val Trash = stroke("M4 7h16M10 11v6M14 11v6M5.5 7l1 12a2 2 0 0 0 2 2h7a2 2 0 0 0 2-2l1-12M9 7V4.5A1.5 1.5 0 0 1 10.5 3h3A1.5 1.5 0 0 1 15 4.5V7", 2.2f)
    val Mic = stroke("M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM18.5 11a6.5 6.5 0 0 1-13 0M12 17.5V21", 2f)
    val Cup = stroke("M4 10h13v4a6 6 0 0 1-6 6h-1a6 6 0 0 1-6-6zM17 11.5h1.5a2.5 2.5 0 0 1 0 5H17M8 3.5v3M12 3.5v3", 2f)
    val Heart = fill("M12 21s-7.5-4.6-9.5-9.2C1.2 8.6 3.2 5 6.7 5c2.1 0 3.6 1.2 4.3 2.6h2C13.7 6.2 15.2 5 17.3 5c3.5 0 5.5 3.6 4.2 6.8C19.5 16.4 12 21 12 21z")
    val Code = stroke("M9 7l-5 5 5 5M15 7l5 5-5 5", 2.2f)
    val Bell = stroke("M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.94 1.94 0 0 0 3.4 0", 2f)
    val Sun = stroke("M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 2.5v2M12 19.5v2M4.6 4.6l1.4 1.4M18 18l1.4 1.4M2.5 12h2M19.5 12h2M4.6 19.4l1.4-1.4M18 6l1.4-1.4", 2f)
    val Wallet = stroke("M4 7.5A2.5 2.5 0 0 1 6.5 5H18v3M4 7.5V17a2 2 0 0 0 2 2h13a1 1 0 0 0 1-1v-9a1 1 0 0 0-1-1H6.5A2.5 2.5 0 0 1 4 7.5zM16 13.5h.01", 2f)
    val Bulb = stroke("M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2V16h5v-.1c0-.8.4-1.5 1-2A6 6 0 0 0 12 3z", 2f)
    val Alert = stroke("M12 4L2.8 19.5a1 1 0 0 0 .9 1.5h16.6a1 1 0 0 0 .9-1.5zM12 10v4M12 17.5h.01", 2f)
    val CheckCircle = stroke("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M8.5 12.2l2.4 2.4 4.6-4.8", 2f)
    val Moon = stroke("M12 3a6 6 0 0 0 9 9a9 9 0 1 1-9-9z", 2f)
    val Filter = stroke("M4 7h10M18 7h2M4 17h4M12 17h8M14 5v4M8 15v4", 2f)
    val Calendar = stroke("M5 6h14a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1zM4 10h16M8 3.5v4M16 3.5v4", 2f)
    val Flame = stroke("M12 3c.8 3.4 5 5.6 5 10.2a5 5 0 0 1-10 0c0-2.3 1.1-3.8 2.4-5 .3 1.6.9 2.7 1.9 3.3C11.6 8.6 11.2 5.6 12 3z", 2f)
    val Swap = stroke("M4 8.5h15l-4-4M20 15.5H5l4 4", 2f)
    /** A round table with four seats, for Split. */
    val Table = stroke("M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2.5v2.2M12 19.3v2.2M2.5 12h2.2M19.3 12h2.2", 2f)
    val Pencil = stroke("M4 20h4L19 9l-4-4L4 16zM13.5 6.5l4 4", 2f)
    val Piggy = stroke("M4.5 11.5A7 6 0 0 1 17 8.2h2.5v3.2l-1.4.9a6.3 6.3 0 0 1-2.6 3.6V19h-3v-1.5a8.6 8.6 0 0 1-3 0V19h-3v-2.9a6.2 6.2 0 0 1-2-4.6zM15.5 10.8h.01M9.2 7.6a3.2 3.2 0 0 1 4 0", 2f)

    private val iconCache = HashMap<String, ImageVector>()
    fun category(c: Category) = icon(c.icon)

    /** Category icon for a key in [CategoryIcons] (falls back to a tag). */
    fun icon(key: String): ImageVector = iconCache.getOrPut(key) {
        stroke(CategoryIcons[key] ?: CategoryIcons.getValue("tag"), 2f)
    }

    private fun stroke(d: String, width: Float) = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(d),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

    private fun fill(d: String) = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black)).build()
}

@Composable
fun TIcon(icon: ImageVector, tint: Color, size: Dp, modifier: Modifier = Modifier, contentDescription: String? = null) {
    Icon(icon, contentDescription, modifier.size(size), tint = tint)
}

/** Backspace key icon from the keypad screenshots. */
val BackspaceIcon: ImageVector = ImageVector.Builder(
    defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
).addPath(
    pathData = addPathNodes("M21 5H9l-6 7 6 7h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1zM12.5 9.5l5 5M17.5 9.5l-5 5"),
    stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f,
    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
).build()
