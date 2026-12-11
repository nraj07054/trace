package com.homeboundlabs.trace.ui.home

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homeboundlabs.trace.data.Category
import com.homeboundlabs.trace.data.Expense
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.components.dayLabel
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.components.timeLabel
import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.goals.Gullak
import com.homeboundlabs.trace.ui.goals.GoalsViewModel
import com.homeboundlabs.trace.ui.goals.colorWash
import com.homeboundlabs.trace.ui.habits.HabitsViewModel
import com.homeboundlabs.trace.ui.people.PeopleViewModel
import com.homeboundlabs.trace.ui.theme.CapTextScale
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/* Home's look, from design/home-redesign.png and design/home-glance-v3.png. */

private val Orange: Color get() = if (TraceColors.isDark) Color(0xFFFF8A5B) else Color(0xFFF26A30)
private val Green: Color get() = if (TraceColors.isDark) Color(0xFF34D399) else Color(0xFF14915A)
private val Blue: Color get() = if (TraceColors.isDark) Color(0xFF6FA8FF) else Color(0xFF2F6BEA)
private val Track: Color get() = if (TraceColors.isDark) Color.White.copy(alpha = 0.07f) else Color(0x120E0F12)
private val SoftInk: Color get() = if (TraceColors.isDark) Color(0xFF6E7480) else Color(0xFF8A8F9C)

/** A soft blurred stroke or dot behind a shape, so it glows into the tile. Skipped where blur isn't drawn (Android 8). */
private fun DrawScope.glow(color: Color, alpha: Float, blur: Float, draw: (android.graphics.Canvas, android.graphics.Paint) -> Unit) {
    drawIntoCanvas { c ->
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = alpha).toArgb()
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        draw(c.nativeCanvas, p)
    }
}

/** The shared tile surface: one neutral face for every glance tile, colour only from the glow inside it. */
@Composable
private fun GlanceTile(
    label: String,
    glow: Color,
    glowAt: (Size) -> Offset,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    padding: PaddingValues = PaddingValues(start = 16.dp, end = 14.dp, top = 15.dp, bottom = 14.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    val dark = TraceColors.isDark
    Box(
        modifier.clip(shape)
            .background(
                if (dark) Brush.verticalGradient(listOf(Color(0xFF25272D), Color(0xFF141519)))
                else Brush.verticalGradient(listOf(Color(0xFFFBFBFC), Color(0xFFF4F5F7))),
            )
            .drawBehind {
                val c = glowAt(size)
                val r = size.minDimension * 0.75f
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = if (dark) 0.24f else 0.13f), Color.Transparent), c, r), r, c)
                // A hairline of light along the top edge in dark mode.
                if (dark) drawLine(Color.White.copy(alpha = 0.08f), Offset(26.dp.toPx(), 0.5f), Offset(size.width - 26.dp.toPx(), 0.5f), 1f)
            }
            .border(1.dp, if (dark) Color.White.copy(alpha = 0.06f) else Color(0xFFE6E8EC), shape)
            .tap(label = label, onClick = onClick)
            .padding(padding),
        content = content,
    )
}

@Composable
private fun TileHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, sub: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TIcon(icon, tint, 18.dp, Modifier.padding(top = 1.dp))
        Column {
            Text(title, style = ts(14, 600).copy(lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = ts(11, 400, TraceColors.Muted), maxLines = 1)
        }
    }
}

@Composable
private fun BoxScope.GoArrow(size: Dp = 32.dp) = Box(Modifier.align(Alignment.BottomEnd)) { Arrow(size) }

/** The round "open" arrow, sized for its tile. */
@Composable
private fun Arrow(size: Dp) {
    val dark = TraceColors.isDark
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (dark) Color.White.copy(alpha = 0.07f) else Color.White)
            .border(1.dp, if (dark) Color.White.copy(alpha = 0.05f) else Color(0xFFE6E8EC), CircleShape),
        contentAlignment = Alignment.Center,
    ) { TIcon(TraceIcons.ArrowUp, TraceColors.Ink.copy(alpha = 0.75f), size * 0.42f) }
}

/** "31 days", "+₹700": medium weight, the unit small and light. */
@Composable
private fun BigValue(value: String, unit: String? = null, size: Int = 28, color: Color = TraceColors.Ink) {
    Text(
        buildAnnotatedString {
            append(value)
            unit?.let { withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = TraceColors.Muted, letterSpacing = 0.sp)) { append(" $it") } }
        },
        style = ts(size, 500, color, letterSpacing = -1f), maxLines = 1,
    )
}

/* ---------------- spending card ---------------- */

private fun Period.vsLabel() = when (this) {
    Period.Week -> "vs last week"
    Period.Month -> "vs last month"
    Period.HalfYear -> "vs the 6 months before"
    Period.Year -> "vs last year"
}

/** "Spent this week," in grey then the amount in ink, the change, the period switch, and the chart, in one bordered card. */
@Composable
internal fun SpendCard(ui: HomeUi, onPeriod: (Period) -> Unit, chart: @Composable () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface)
            .colorWash(TraceColors.Accent, if (TraceColors.isDark) 0.22f else 0.14f) { Offset(it.width * 0.1f, 0f) }
            .border(1.5.dp, CardBorder, shape).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = SoftInk)) { append("Spent ${ui.period.label},") }
                append("\n")
                append(Money.whole(ui.periodTotal, ui.currency))
            },
            style = ts(23, 700, letterSpacing = -0.5f).copy(lineHeight = 29.sp),
            modifier = Modifier.semantics { heading() },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ui.deltaPct?.let { d ->
                    val down = d <= 0
                    val fg = if (down) TraceColors.Positive else TraceColors.Negative
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(if (down) TraceColors.PositiveBg else TraceColors.NegativeBg).padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        TIcon(if (down) TraceIcons.ArrowDown else TraceIcons.ArrowUp, fg, 10.dp)
                        Text("${kotlin.math.abs(d)}%", style = ts(11, 700, fg))
                    }
                    Text(ui.period.vsLabel(), style = ts(12, 500, TraceColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PeriodSwitch(ui.period, onPeriod)
        }
        Spacer(Modifier.height(4.dp))
        chart()
    }
}

@Composable
private fun PeriodSwitch(current: Period, onPick: (Period) -> Unit) {
    val dark = TraceColors.isDark
    CapTextScale {
        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(TraceColors.Fill).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Period.entries.forEach { p ->
                val on = p == current
                Box(
                    Modifier.clip(RoundedCornerShape(11.dp)).background(if (on) (if (dark) Color(0xFF2A2D35) else Color.White) else Color.Transparent)
                        .tap(role = Role.Tab, label = p.label) { onPick(p) }.padding(horizontal = 9.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(p.id, style = ts(11, 700, if (on) TraceColors.Ink else TraceColors.Faint)) }
            }
        }
    }
}

/* ---------------- glance tiles ---------------- */

/** The wide streak tile and, below it, Lend & borrow and Goals side by side. */
@Composable
internal fun GlanceTiles(
    onHabits: () -> Unit,
    onPeople: () -> Unit,
    onGoals: () -> Unit,
    habits: HabitsViewModel = viewModel(),
    people: PeopleViewModel = viewModel(),
    goals: GoalsViewModel = viewModel(),
) {
    val h by habits.ui.collectAsStateWithLifecycle()
    val p by people.ui.collectAsStateWithLifecycle()
    val g by goals.ui.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (h.loaded) StreakTile(h, onOpen = { h.newMilestone?.let(habits::celebrated); onHabits() })
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LendTile(p, onPeople, Modifier.weight(1f).fillMaxHeight())
            GoalsTile(g, onGoals, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** A slim streak strip: flame, "30 days", a pill, and this week as seven tiny dots. Just a nudge. */
@Composable
private fun StreakTile(h: com.homeboundlabs.trace.ui.habits.HabitsUi, onOpen: () -> Unit) {
    val s = h.streak
    GlanceTile(
        "Logging streak, ${s.current} days", Color(0xFFFF7A45), { Offset(it.width * 0.15f, it.height * 0.5f) },
        Modifier.fillMaxWidth(), onOpen, padding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TIcon(TraceIcons.Flame, Orange, 18.dp)
            Spacer(Modifier.width(8.dp))
            BigValue("${s.current}", if (s.current == 1) "day" else "days", size = 20)
            val pill = when {
                h.newMilestone != null -> "🎉 ${h.newMilestone}-day milestone"
                s.current > 0 && s.current >= s.best -> "Best yet"
                s.current == 0 && s.best > 0 -> "Start again"
                s.best > 0 -> "Best ${s.best}"
                else -> null
            }
            pill?.let {
                Spacer(Modifier.width(8.dp))
                Text(it, style = ts(11, 600, Orange), maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Orange.copy(alpha = 0.12f)).padding(horizontal = 7.dp, vertical = 3.dp))
            }
            Spacer(Modifier.weight(1f).width(8.dp))
            MiniWeek(h.week, h.today.dayOfWeek.value - 1)
        }
    }
}

/** This week as seven small dots: glowing for logged days, a ring for today, faint for the rest. */
@Composable
private fun MiniWeek(week: List<Boolean?>, todayIndex: Int) {
    val dark = TraceColors.isDark
    val orange = Color(0xFFFF7A45)
    val faint = if (dark) Color.White.copy(alpha = 0.08f) else Color(0x140E0F12)
    Column(Modifier.width(118.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val step = size.width / 7
        val cy = size.height / 2
        val r = 4.5.dp.toPx()
        week.forEachIndexed { i, logged ->
            val c = Offset(step * (i + 0.5f), cy)
            when {
                logged == true -> {
                    glow(orange, if (dark) 0.8f else 0.5f, 5.dp.toPx()) { cv, p -> cv.drawCircle(c.x, c.y, r, p) }
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB089), Color(0xFFFF6A2E)), Offset(c.x - r * 0.3f, c.y - r * 0.4f), r * 1.6f), r, c)
                }
                i == todayIndex -> {
                    drawCircle(orange, r, c, style = Stroke(1.5.dp.toPx()))
                }
                else -> drawCircle(faint, r, c)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, l ->
            Text(
                l, style = ts(9, if (i == todayIndex) 700 else 500, if (i == todayIndex) TraceColors.Ink else TraceColors.Faint),
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
    }
}

@Composable
private fun LendTile(p: com.homeboundlabs.trace.ui.people.PeopleUi, onOpen: () -> Unit, modifier: Modifier) {
    val open = p.people.count { it.balanceMinor != 0L }
    val inM = p.owedToYou
    val outM = p.youOwe
    GlanceTile("Lend and borrow", Color(0xFF2FBF84), { Offset(it.width * 0.4f, it.height * 0.45f) }, modifier, onOpen) {
        Column(Modifier.fillMaxHeight()) {
            TileHeader(TraceIcons.Swap, Green, "Lend & borrow", if (open == 0) "Nothing open" else "$open ${if (open == 1) "person" else "people"}")
            if (inM == 0L && outM == 0L) {
                Text("Track who owes whom", style = ts(13, 500, TraceColors.Muted), modifier = Modifier.padding(top = 14.dp))
                Spacer(Modifier.weight(1f))
                BottomRow { Text("+ Add a person", style = ts(12, 700, Green)) }
            } else {
                SplitGauge(inM, outM, Modifier.fillMaxWidth().height(62.dp).padding(top = 10.dp))
                // A key for the gauge: which colour is which.
                // Key for the gauge, as symbols: ↙ coming back to you, ↗ you owe (as on the people screens).
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                    GaugeKey(TraceIcons.ArrowDown, Green, shortRupees(inM, p.currency), "To get")
                    GaugeKey(TraceIcons.ArrowUp, Orange, shortRupees(outM, p.currency), "To give")
                }
                Spacer(Modifier.weight(1f).height(10.dp))
                val net = inM - outM
                BottomRow { BigValue((if (net >= 0) "+" else "−") + Money.whole(kotlin.math.abs(net), p.currency), size = 23) }
            }
        }
    }
}

/** The last row of a money tile: its number on the left, the open arrow on the right, at the same spot in every tile. */
@Composable
private fun BottomRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { content() }
        Arrow(30.dp)
    }
}

private fun shortRupees(minor: Long, currency: String) = currency + shortAmount(minor)

/** "↙ ₹1.5k": the direction arrow in the gauge's colour, then the amount. [label] is read out by screen readers. */
@Composable
private fun GaugeKey(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, amount: String, label: String) {
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "$label $amount" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        TIcon(icon, color, 11.dp)
        Text(amount, style = ts(12, 700, color), maxLines = 1)
    }
}

/** A thin half-ring: green for money coming back, orange for money owed, with ticks, a glow and a knob where they meet. */
@Composable
private fun SplitGauge(inMinor: Long, outMinor: Long, modifier: Modifier) {
    val dark = TraceColors.isDark
    val green = Color(0xFF2FBF84)
    val orange = Color(0xFFFF7A45)
    val split = if (inMinor + outMinor == 0L) 0.5f else inMinor.toFloat() / (inMinor + outMinor)
    Canvas(modifier) {
        val stroke = 6.dp.toPx()
        val r = minOf(size.width / 2 - stroke, size.height - stroke)
        val center = Offset(size.width / 2, size.height - stroke / 2)
        val box = androidx.compose.ui.geometry.Rect(center.x - r, center.y - r, center.x + r, center.y + r)
        val gap = 6f
        drawArc(Track, 180f, 180f, false, box.topLeft, box.size, style = Stroke(stroke, cap = StrokeCap.Round))
        // Ticks along the inside.
        for (k in 0..20) {
            val a = PI * (1 - k / 20.0)
            val r1 = r - 11.dp.toPx()
            val r2 = r - (if (k % 5 == 0) 15 else 13).dp.toPx()
            drawLine(
                if (dark) Color.White.copy(alpha = 0.16f) else Color(0x240E0F12),
                Offset(center.x + (r1 * cos(a)).toFloat(), center.y - (r1 * sin(a)).toFloat()),
                Offset(center.x + (r2 * cos(a)).toFloat(), center.y - (r2 * sin(a)).toFloat()),
                (if (k % 5 == 0) 1.5f else 1f).dp.toPx(), StrokeCap.Round,
            )
        }
        val inSweep = (180f * split - gap).coerceAtLeast(0f)
        val outStart = 180f + 180f * split + gap
        val outSweep = (360f - outStart).coerceAtLeast(0f)
        fun native(color: Color, a: Float, start: Float, sweep: Float) = glow(color, a, 7.dp.toPx()) { cv, p ->
            p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = stroke * 2; p.strokeCap = android.graphics.Paint.Cap.ROUND
            cv.drawArc(box.left, box.top, box.right, box.bottom, start, sweep, false, p)
        }
        if (inSweep > 0) native(green, if (dark) 0.5f else 0.3f, 180f, inSweep)
        if (outSweep > 0) native(orange, if (dark) 0.5f else 0.28f, outStart, outSweep)
        if (inSweep > 0) drawArc(Brush.sweepGradient(listOf(green.copy(alpha = 0.4f), green), center), 180f, inSweep, false, box.topLeft, box.size, style = Stroke(stroke, cap = StrokeCap.Round))
        if (outSweep > 0) drawArc(Brush.linearGradient(listOf(orange, Color(0xFFFFB089)), box.topLeft, box.bottomRight), outStart, outSweep, false, box.topLeft, box.size, style = Stroke(stroke, cap = StrokeCap.Round))
        // Knob where the two meet.
        val ka = PI * (1 - split)
        val k = Offset(center.x + (r * cos(ka)).toFloat(), center.y - (r * sin(ka)).toFloat())
        glow(green, if (dark) 0.45f else 0.25f, 8.dp.toPx()) { cv, p -> cv.drawCircle(k.x, k.y, 9.dp.toPx(), p) }
        drawCircle(if (dark) Color(0xFF1B1D22) else Color.White, 6.5.dp.toPx(), k)
        drawCircle(green, 6.5.dp.toPx(), k, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun GoalsTile(g: com.homeboundlabs.trace.ui.goals.GoalsUi, onOpen: () -> Unit, modifier: Modifier) {
    val active = g.goals.filter { !it.done }
    val saved = active.sumOf { it.savedMinor }
    val target = active.sumOf { it.targetMinor }
    val frac = if (target <= 0) 0f else (saved.toFloat() / target).coerceIn(0f, 1f)
    val top = active.firstOrNull { !it.reached } ?: active.firstOrNull()
    GlanceTile("Savings goals", Color(0xFF4F8BFF), { Offset(it.width * 0.5f, it.height * 0.42f) }, modifier, onOpen) {
        Column(Modifier.fillMaxHeight()) {
            TileHeader(TraceIcons.Piggy, Blue, "Goals", if (active.isEmpty()) "None yet" else "${active.size} saving")
            if (top == null) {
                Text("Save up for something", style = ts(13, 500, TraceColors.Muted), modifier = Modifier.padding(top = 14.dp))
                Spacer(Modifier.weight(1f))
                BottomRow { Text("+ Start a goal", style = ts(12, 700, Blue)) }
            } else {
                // The pot shows the overall level across active goals.
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    Gullak(top.copy(savedMinor = saved, targetMinor = target.coerceAtLeast(1), argb = 0xFF4F8BFF), size = 52.dp)
                }
                GlowBar(frac, Modifier.fillMaxWidth().padding(top = 8.dp))
                Text(
                    "${(frac * 100).roundToInt()}% of ${currencyShort(target, g.currency)}", style = ts(11, 500, Blue), maxLines = 1,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.weight(1f).height(10.dp))
                BottomRow { BigValue(currencyShort(saved, g.currency), size = 23) }
            }
        }
    }
}

private fun currencyShort(minor: Long, currency: String) = currency + shortAmount(minor)

/** A thin bar with a soft glow under the filled part and a ring knob at its end. */
@Composable
private fun GlowBar(fraction: Float, modifier: Modifier) {
    val dark = TraceColors.isDark
    val blue = Color(0xFF4F8BFF)
    Canvas(modifier.height(10.dp)) {
        val h = 6.dp.toPx()
        val cy = size.height / 2
        val end = size.width * fraction
        drawLine(Track, Offset(h / 2, cy), Offset(size.width - h / 2, cy), h, StrokeCap.Round)
        if (fraction > 0f) {
            glow(blue, if (dark) 0.6f else 0.35f, 6.dp.toPx()) { cv, p ->
                p.strokeWidth = h * 2; p.strokeCap = android.graphics.Paint.Cap.ROUND
                cv.drawLine(h / 2, cy, end, cy, p)
            }
            drawLine(Brush.horizontalGradient(listOf(blue.copy(alpha = 0.35f), blue), 0f, end), Offset(h / 2, cy), Offset(end.coerceAtLeast(h / 2), cy), h, StrokeCap.Round)
            drawCircle(if (dark) Color(0xFF1B1D22) else Color.White, 5.dp.toPx(), Offset(end.coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), cy))
            drawCircle(blue, 5.dp.toPx(), Offset(end.coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), cy), style = Stroke(2.dp.toPx()))
        }
    }
}

/* ---------------- categories ---------------- */

/** One chip style in both themes: coloured icon, name, amount, and a thin budget bar on 1M when there's a budget. */
@Composable
internal fun CategoryRow(ui: HomeUi, onPick: (Category?) -> Unit, onSetBudget: (Category) -> Unit) {
    val month = ui.period == Period.Month
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.Bottom) {
            Text(ui.categoriesTitle(), style = ts(16, 700), modifier = Modifier.weight(1f).semantics { heading() })
            Text(ui.period.label.replaceFirstChar { it.uppercase() }, style = ts(12, 500, TraceColors.Muted))
        }
        CapTextScale {
            LazyRow(contentPadding = PaddingValues(horizontal = 22.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "all") {
                    Chip("All", TraceColors.Ink, TraceIcons.Wallet, Money.whole(ui.chipTotals.firstOrNull() ?: 0L, ui.currency), null, null, ui.filter == null, null) { onPick(null) }
                }
                itemsIndexed(ui.categories, key = { _, c -> c.id }) { i, c ->
                    val spent = ui.chipTotals.getOrElse(i + 1) { 0L }
                    val budget = ui.monthBudget(c)
                    Chip(
                        c.label, c.color, TraceIcons.category(c), Money.whole(spent, ui.currency),
                        budget?.let { "/ " + shortAmount(it) }, budget?.let { (spent.toFloat() / it).coerceAtLeast(0f) },
                        c == ui.filter, if (month && budget == null) ({ onSetBudget(c) }) else null,
                    ) { onPick(if (c == ui.filter) null else c) }
                }
            }
        }
    }
}

@Composable
private fun Chip(
    label: String, color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, amount: String,
    of: String?, used: Float?, on: Boolean, onAddBudget: (() -> Unit)?, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.widthIn(min = 118.dp).clip(shape).background(TraceColors.Surface)
            .border(1.5.dp, if (on) TraceColors.Ink else CardBorder, shape)
            .tap(role = Role.Tab, label = label, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = if (label == "All") 0.08f else 0.13f)), contentAlignment = Alignment.Center) {
                TIcon(icon, color, 16.dp)
            }
            Text(label, style = ts(12, 700), maxLines = 1)
            if (onAddBudget != null) {
                Spacer(Modifier.weight(1f, fill = false).width(4.dp))
                Box(
                    Modifier.size(22.dp).clip(CircleShape).border(1.dp, CardBorder, CircleShape).tap(label = "Set a $label budget", onClick = onAddBudget),
                    contentAlignment = Alignment.Center,
                ) { TIcon(TraceIcons.Plus, TraceColors.Muted, 11.dp) }
            }
        }
        Text(
            buildAnnotatedString {
                append(amount)
                of?.let { withStyle(SpanStyle(color = TraceColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)) { append(" $it") } }
            },
            style = ts(15, 800, letterSpacing = -0.3f), maxLines = 1,
        )
        if (used != null) {
            val c = budgetColor((used * 100).roundToInt(), color)
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.copy(alpha = 0.16f))) {
                Box(Modifier.fillMaxWidth(used.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c))
            }
        }
    }
}

/* ---------------- recent ---------------- */

/** Recent expenses in one bordered card, grouped under Today, Yesterday or the date. */
@Composable
internal fun RecentCard(ui: HomeUi, onSeeAll: () -> Unit, onEdit: (Long) -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Recent", style = ts(16, 700), modifier = Modifier.weight(1f).semantics { heading() })
            Text("See all", style = ts(13, 600, TraceColors.Muted), modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap(onClick = onSeeAll).padding(vertical = 10.dp, horizontal = 4.dp))
        }
        if (ui.loaded && ui.recent.isEmpty()) {
            Text("No expenses yet. Tap + to add one.", style = ts(14, 500, TraceColors.Muted), modifier = Modifier.padding(vertical = 8.dp))
            return@Column
        }
        val shape = RoundedCornerShape(22.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface).border(1.5.dp, CardBorder, shape)) {
            val zone = ZoneId.systemDefault()
            var lastDay: String? = null
            ui.recent.forEachIndexed { i, e ->
                val day = dayLabel(Instant.ofEpochMilli(e.createdAt).atZone(zone).toLocalDate())
                if (day != lastDay) {
                    Text(day.uppercase(), style = ts(11, 700, SoftInk, letterSpacing = 0.8f), modifier = Modifier.padding(start = 14.dp, top = if (i == 0) 12.dp else 14.dp, bottom = 2.dp))
                    lastDay = day
                } else {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(if (TraceColors.isDark) Color(0xFF1F2228) else Color(0xFFEEF0F3)))
                }
                RecentRow(e, ui.currency) { onEdit(e.id) }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun RecentRow(e: Expense, currency: String, onClick: () -> Unit) {
    val c = e.category
    Row(
        Modifier.fillMaxWidth().tap(label = "Edit ${e.title}", onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.color.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            TIcon(TraceIcons.category(c), c.color, 17.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(e.title, style = ts(14, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(timeLabel(e.createdAt) + " · " + c.label, style = ts(12, 400, TraceColors.Muted), maxLines = 1)
        }
        Text("−" + Money.compact(e.amountMinor, currency), style = ts(14, 700), maxLines = 1)
    }
}

