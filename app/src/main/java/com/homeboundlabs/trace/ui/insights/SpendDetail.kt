@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.homeboundlabs.trace.ui.insights

import android.app.Application
import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homeboundlabs.trace.data.Categories
import com.homeboundlabs.trace.data.Category
import com.homeboundlabs.trace.data.Expense
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.CircleButton
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.components.timeLabel
import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.goals.colorWash
import com.homeboundlabs.trace.ui.theme.CapTextScale
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/** Which spends to show: a month and a set of categories (empty = all). Encoded into the route. */
data class SpendFilter(val month: YearMonth, val categoryIds: Set<String>) {
    fun route() = "spend/${if (categoryIds.isEmpty()) "all" else categoryIds.joinToString(",")}/$month"
    companion object {
        fun parse(cats: String?, ym: String?): SpendFilter = SpendFilter(
            runCatching { YearMonth.parse(ym) }.getOrElse { YearMonth.now() },
            cats?.takeIf { it != "all" }?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet(),
        )
    }
}

data class SpendDetailUi(
    val filter: SpendFilter = SpendFilter(YearMonth.now(), emptySet()),
    val expenses: List<Expense> = emptyList(),
    val total: Long = 0,
    /** Same span of the month before (whole month, or the same days so far for the current month). */
    val before: Long? = null,
    val byDay: Map<LocalDate, Long> = emptyMap(),
    /** Each day's spend split by category id, biggest first, for the multi-colour dots. */
    val byDayCat: Map<LocalDate, List<Pair<String, Long>>> = emptyMap(),
    val budget: Long? = null,
    val months: List<YearMonth> = emptyList(),
    val all: List<Expense> = emptyList(),
    val currency: String = "₹",
    val loaded: Boolean = false,
)

class SpendDetailViewModel(app: Application, saved: SavedStateHandle) : AndroidViewModel(app) {
    private val a = app.traceApp
    private val filter = MutableStateFlow(SpendFilter.parse(saved.get<String>("cats"), saved.get<String>("ym")))

    val ui: StateFlow<SpendDetailUi> = combine(a.repo.observeAll(), filter, a.prefs.currency, a.prefs.budgets) { all, f, cur, budgets ->
        val zone = ZoneId.systemDefault()
        fun day(e: Expense) = Instant.ofEpochMilli(e.createdAt).atZone(zone).toLocalDate()
        fun matches(e: Expense) = f.categoryIds.isEmpty() || e.categoryId in f.categoryIds
        val today = LocalDate.now()
        val inMonth = all.filter { matches(it) && YearMonth.from(day(it)) == f.month }.sortedByDescending { it.createdAt }
        val current = f.month == YearMonth.from(today)
        val upTo = if (current) today.dayOfMonth else 31
        val prev = all.filter { matches(it) && YearMonth.from(day(it)) == f.month.minusMonths(1) && day(it).dayOfMonth <= upTo }
        val first = all.minOfOrNull { it.createdAt }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val fair = first != null && !first.isAfter(f.month.minusMonths(1).atDay(1))
        val start = first?.let { YearMonth.from(it) } ?: YearMonth.from(today)
        val months = generateSequence(YearMonth.from(today)) { it.minusMonths(1) }.takeWhile { !it.isBefore(start.minusMonths(0)) }.take(24).toList().reversed()
        SpendDetailUi(
            filter = f,
            expenses = inMonth,
            total = inMonth.sumOf { it.amountMinor },
            before = if (fair) prev.sumOf { it.amountMinor } else null,
            byDay = inMonth.groupBy { day(it) }.mapValues { (_, l) -> l.sumOf { it.amountMinor } },
            byDayCat = inMonth.groupBy { day(it) }.mapValues { (_, l) ->
                l.groupBy { it.categoryId }.map { (id, es) -> id to es.sumOf { it.amountMinor } }.sortedByDescending { it.second }
            },
            budget = f.categoryIds.singleOrNull()?.let { budgets[it] }?.takeIf { it > 0 },
            months = months.ifEmpty { listOf(f.month) },
            all = all,
            currency = cur,
            loaded = true,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpendDetailUi())

    fun setFilter(f: SpendFilter) { filter.value = f }
    fun setMonth(m: YearMonth) { filter.value = filter.value.copy(month = m) }
}

private val dayHeader = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private fun SpendFilter.title(): String = when {
    categoryIds.isEmpty() -> "All spending"
    categoryIds.size == 1 -> Category.of(categoryIds.first()).name
    else -> "${categoryIds.size} categories"
}
private fun SpendFilter.color(): Color = if (categoryIds.size == 1) Category.of(categoryIds.first()).color else TraceColors.Accent

/**
 * Every expense for a category (or several, or all) in one month. A month strip to jump around, the
 * total against last month, a "spending rhythm" calendar where each day's dot grows with what was spent,
 * then the expenses grouped by day with each day's total.
 */
@Composable
fun SpendDetailScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, vm: SpendDetailViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var filtering by rememberSaveable { mutableStateOf(false) }
    // The day tapped in the rhythm calendar; it narrows the expense list to that day.
    var picked by remember(ui.filter) { mutableStateOf<LocalDate?>(null) }
    val listFocus = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(picked) { if (picked != null) listFocus.bringIntoView() }
    val f = ui.filter
    val color = f.color()
    Column(
        Modifier.fillMaxSize().background(TraceColors.Surface).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(TraceIcons.Back, "Back", onBack)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (f.categoryIds.size == 1) {
                    val c = Category.of(f.categoryIds.first())
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(c.color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { TIcon(TraceIcons.category(c), c.color, 15.dp) }
                    Spacer(Modifier.size(8.dp))
                }
                Text(f.title(), style = ts(16, 700), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            }
            CircleButton(TraceIcons.Filter, "Filter", { filtering = true })
        }
        MonthStrip(ui.months, f.month, vm::setMonth)
        if (ui.loaded) {
            Hero(ui, color)
            Rhythm(ui, color, picked) { picked = if (it == picked) null else it }
            Box(Modifier.bringIntoViewRequester(listFocus)) { ExpenseList(ui, picked, onClearDay = { picked = null }, onEdit = onEdit) }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (filtering) {
        FilterSheet(ui.all, f, ui.currency, onApply = { vm.setFilter(it); filtering = false }, onDismiss = { filtering = false })
    }
}

@Composable
private fun MonthStrip(months: List<YearMonth>, current: YearMonth, onPick: (YearMonth) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(current, months.size) {
        val i = months.indexOf(current)
        if (i >= 0) state.animateScrollToItem((i - 2).coerceAtLeast(0))
    }
    CapTextScale {
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(months, key = { it.toString() }) { m ->
                val on = m == current
                val label = if (on || m.monthValue == 1) "${m.month.getDisplayName(TextStyle.SHORT, Locale.US)} ${m.year}" else m.month.getDisplayName(TextStyle.SHORT, Locale.US)
                Box(
                    Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp))
                        .background(if (on) TraceColors.Ink else Color.Transparent)
                        .border(1.5.dp, if (on) TraceColors.Ink else CardBorder, RoundedCornerShape(18.dp))
                        .tap(role = Role.Tab, label = label) { onPick(m) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, style = ts(12, 700, if (on) TraceColors.OnInk else TraceColors.Muted)) }
            }
        }
    }
}

@Composable
private fun Hero(ui: SpendDetailUi, color: Color) {
    val f = ui.filter
    val shape = RoundedCornerShape(22.dp)
    val soft = if (TraceColors.isDark) Color(0xFF6E7480) else Color(0xFF8A8F9C)
    Column(
        Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(shape).background(TraceColors.Surface)
            .colorWash(color, if (TraceColors.isDark) 0.24f else 0.16f) { Offset(it.width * 0.1f, 0f) }
            .border(1.5.dp, CardBorder, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val monthName = f.month.month.getDisplayName(TextStyle.FULL, Locale.US)
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = soft)) { append("${f.title()} in $monthName,") }
                append("\n")
                append(Money.whole(ui.total, ui.currency))
            },
            style = ts(23, 700, letterSpacing = -0.5f).copy(lineHeight = 29.sp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ui.before?.let { b ->
                val d = ui.total - b
                val up = d > 0
                val fg = if (up) TraceColors.Negative else TraceColors.Positive
                Text(
                    (if (up) "↑ " else "↓ ") + Money.whole(abs(d), ui.currency), style = ts(11, 700, fg),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (up) TraceColors.NegativeBg else TraceColors.PositiveBg).padding(horizontal = 7.dp, vertical = 3.dp),
                )
                Text("vs ${f.month.minusMonths(1).month.getDisplayName(TextStyle.SHORT, Locale.US)} ·", style = ts(12, 500, TraceColors.Muted))
            }
            Text("${ui.expenses.size} ${if (ui.expenses.size == 1) "expense" else "expenses"}", style = ts(12, 500, TraceColors.Muted))
        }
        ui.budget?.let { b ->
            val used = (ui.total.toFloat() / b).coerceAtLeast(0f)
            val c = com.homeboundlabs.trace.ui.home.budgetColor((used * 100).toInt(), color)
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.copy(alpha = 0.16f))) {
                    Box(Modifier.fillMaxWidth(used.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c))
                }
                Row {
                    Text("Budget ${Money.whole(b, ui.currency)}", style = ts(12, 500, TraceColors.Muted), modifier = Modifier.weight(1f))
                    val left = b - ui.total
                    Text(if (left >= 0) "${Money.whole(left, ui.currency)} left" else "${Money.whole(-left, ui.currency)} over", style = ts(12, 700, if (left >= 0) TraceColors.Ink else TraceColors.Negative))
                }
            }
        }
    }
}

/**
 * The month as a calendar of dots: each day's dot grows with what was spent, the biggest day glows,
 * empty days are faint rings, and today is outlined. One line under it says what stands out.
 */
@Composable
private fun Rhythm(ui: SpendDetailUi, color: Color, picked: LocalDate?, onPick: (LocalDate?) -> Unit) {
    val m = ui.filter.month
    val today = LocalDate.now()
    val max = ui.byDay.values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val peak = ui.byDay.maxByOrNull { it.value }?.key
    val dark = TraceColors.isDark
    val shape = RoundedCornerShape(22.dp)
    // One category: one colour. Several (or all): each day becomes a pie of its categories.
    val single = ui.filter.categoryIds.size == 1
    Column(
        Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(shape).background(TraceColors.Surface)
            .border(1.5.dp, CardBorder, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Spending rhythm", style = ts(15, 700), modifier = Modifier.weight(1f))
            val d = picked
            Text(
                if (d != null) "${d.format(dayHeader)} · ${Money.whole(ui.byDay[d] ?: 0, ui.currency)}" else "Tap a day to see it",
                style = ts(12, 600, if (d != null) TraceColors.Ink else TraceColors.Faint),
            )
        }
        // The tapped day's categories, each in its own colour.
        picked?.let { d ->
            val parts = ui.byDayCat[d].orEmpty()
            if (parts.size > 1 || ui.filter.categoryIds.size != 1) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    parts.forEach { (id, amt) ->
                        val c = Category.of(id)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(c.color))
                            Text("${c.name} ${Money.whole(amt, ui.currency)}", style = ts(11, 600, TraceColors.Muted))
                        }
                    }
                }
            }
        }
        CapTextScale {
            Row { DayOfWeek.entries.forEach { Text(it.getDisplayName(TextStyle.NARROW, Locale.US), style = ts(10, 600, TraceColors.Faint), modifier = Modifier.weight(1f), textAlign = TextAlign.Center) } }
        }
        val lead = m.atDay(1).dayOfWeek.value - 1
        // Each day's date is drawn on the canvas: white on a dot, grey on a quiet day, faint ahead.
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val numStyle = ts(12, 700)
        val quiet = TraceColors.Muted
        val ahead = TraceColors.Faint.copy(alpha = 0.6f)
        val cells = lead + m.lengthOfMonth()
        val rows = (cells + 6) / 7
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(7f / rows).pointerInput(m, ui.byDay) {
                detectTapGestures { p ->
                    val cw = size.width / 7f
                    val ch = size.height / rows.toFloat()
                    val idx = (p.y / ch).toInt() * 7 + (p.x / cw).toInt() - lead
                    // A day with spending selects (or, tapped again, clears); an empty spot clears.
                    onPick(if (idx in 0 until m.lengthOfMonth()) m.atDay(idx + 1).takeIf { it in ui.byDay } else null)
                }
            },
        ) {
            val cw = size.width / 7f
            val ch = size.height / rows.toFloat()
            val maxR = minOf(cw, ch) * 0.42f
            for (d in 1..m.lengthOfMonth()) {
                val i = lead + d - 1
                val c = Offset(cw * (i % 7 + 0.5f), ch * (i / 7 + 0.5f))
                val date = m.atDay(d)
                val amt = ui.byDay[date] ?: 0L
                fun number(col: Color, shadow: Boolean) {
                    val t = measurer.measure(d.toString(), numStyle.copy(color = col,
                        shadow = if (shadow) androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.25f), Offset(0f, 1.dp.toPx()), 2.dp.toPx()) else null))
                    drawText(t, topLeft = Offset(c.x - t.size.width / 2f, c.y - t.size.height / 2f))
                }
                if (date.isAfter(today)) {
                    number(ahead, false)
                    continue
                }
                if (amt == 0L) {
                    number(quiet, false)
                } else {
                    // Area grows with spend, so a day twice as big looks twice as big; never too small for its date.
                    val r = (maxR * sqrt(amt.toFloat() / max)).coerceAtLeast(minOf(13.dp.toPx(), maxR))
                    if (date == peak) {
                        val glowColor = if (single) color else Category.of(ui.byDayCat[date]?.firstOrNull()?.first ?: "").color
                        drawIntoCanvas { cv ->
                            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                this.color = glowColor.copy(alpha = if (dark) 0.7f else 0.45f).toArgb()
                                maskFilter = BlurMaskFilter(10.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                            }
                            cv.nativeCanvas.drawCircle(c.x, c.y, r, p)
                        }
                    }
                    // Kept fairly solid so the white date stays readable even on the smallest days.
                    val alpha = if (date == peak) 1f else 0.78f + 0.2f * (amt.toFloat() / max)
                    val parts = ui.byDayCat[date].orEmpty()
                    if (single || parts.size <= 1) {
                        val dc = if (single) color else Category.of(parts.firstOrNull()?.first ?: "").color
                        drawCircle(Brush.radialGradient(listOf(dc.copy(alpha = alpha * 0.75f), dc.copy(alpha = alpha)), Offset(c.x - r * 0.3f, c.y - r * 0.3f), r * 1.4f), r, c)
                    } else {
                        // A blended orb: the day's main colour as the base, then each category as a soft
                        // radial blob placed around the dot in proportion to its share, fading into the others.
                        val clip = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
                        clipPath(clip) {
                            drawCircle(Category.of(parts.first().first).color.copy(alpha = alpha), r, c)
                            var at = -90f
                            parts.forEach { (id, v) ->
                                val share = v.toFloat() / amt
                                val mid = Math.toRadians((at + 180f * share).toDouble())
                                val bc = Offset(c.x + r * 0.55f * kotlin.math.cos(mid).toFloat(), c.y + r * 0.55f * kotlin.math.sin(mid).toFloat())
                                val br = r * (0.75f + 0.9f * share)
                                val col = Category.of(id).color.copy(alpha = alpha)
                                drawCircle(Brush.radialGradient(listOf(col, col.copy(alpha = alpha * 0.6f), col.copy(alpha = 0f)), bc, br), br, bc)
                                at += 360f * share
                            }
                        }
                        // A soft highlight so the orb looks round and glossy, like the single-colour dots.
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), Offset(c.x - r * 0.35f, c.y - r * 0.4f), r), r, c)
                    }
                    number(Color.White, true)
                }
                if (date == today) drawCircle(if (dark) Color.White else Color(0xFF0E0F12), maxR + 2.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                if (date == picked) drawCircle(color, maxR + 3.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            }
        }
        insightLine(ui)?.let { Text(it, style = ts(12, 500, TraceColors.Muted)) }
    }
}

/** "Biggest: Electricity ₹1,764 on 12 Nov · most on Wednesdays". */
private fun insightLine(ui: SpendDetailUi): String? {
    val big = ui.expenses.maxByOrNull { it.amountMinor } ?: return null
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(big.createdAt).atZone(zone).toLocalDate()
    val parts = mutableListOf("Biggest: ${big.title} ${Money.whole(big.amountMinor, ui.currency)} on ${d.format(dayHeader)}")
    val byDow = ui.expenses.groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).dayOfWeek }.mapValues { (_, l) -> l.sumOf { it.amountMinor } }
    if (ui.expenses.size >= 4) byDow.maxByOrNull { it.value }?.let { parts += "most on ${it.key.getDisplayName(TextStyle.FULL, Locale.US)}s" }
    return parts.joinToString(" · ")
}

@Composable
private fun ExpenseList(ui: SpendDetailUi, day: LocalDate?, onClearDay: () -> Unit, onEdit: (Long) -> Unit) {
    val zoneId = ZoneId.systemDefault()
    val shown = if (day == null) ui.expenses else ui.expenses.filter { Instant.ofEpochMilli(it.createdAt).atZone(zoneId).toLocalDate() == day }
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Expenses", style = ts(16, 700), modifier = Modifier.weight(1f).semantics { heading() })
            // "16 Nov ✕": showing one day; tap to see the whole month again.
            if (day != null) {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(TraceColors.Ink).tap(label = "Show the whole month", onClick = onClearDay)
                        .padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Showing ${day.format(dayHeader)}", style = ts(12, 700, TraceColors.OnInk))
                    TIcon(TraceIcons.Close, TraceColors.OnInk, 11.dp)
                }
            }
        }
        if (ui.expenses.isEmpty()) {
            Text("Nothing spent here this month.", style = ts(14, 500, TraceColors.Muted), modifier = Modifier.padding(4.dp))
            return@Column
        }
        val shape = RoundedCornerShape(22.dp)
        val zone = ZoneId.systemDefault()
        Column(Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface).border(1.5.dp, CardBorder, shape)) {
            shown.groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }.forEach { (day, list) ->
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp)) {
                    Text(day.format(dayHeader).uppercase(), style = ts(11, 700, TraceColors.Faint, letterSpacing = 0.8f), modifier = Modifier.weight(1f))
                    Text(Money.whole(list.sumOf { it.amountMinor }, ui.currency), style = ts(11, 700, TraceColors.Faint))
                }
                list.forEachIndexed { i, e ->
                    if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(if (TraceColors.isDark) Color(0xFF1F2228) else Color(0xFFEEF0F3)))
                    val c = e.category
                    Row(
                        Modifier.fillMaxWidth().tap(label = "Edit ${e.title}") { onEdit(e.id) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.color.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { TIcon(TraceIcons.category(c), c.color, 17.dp) }
                        Column(Modifier.weight(1f)) {
                            Text(e.title, style = ts(14, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(timeLabel(e.createdAt) + if (ui.filter.categoryIds.size != 1) " · ${c.label}" else "", style = ts(12, 400, TraceColors.Muted), maxLines = 1)
                        }
                        Text("−" + Money.compact(e.amountMinor, ui.currency), style = ts(14, 700), maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** Pick a month (by year) and any categories; the button previews how many expenses and how much. */
@Composable
internal fun FilterSheet(all: List<Expense>, initial: SpendFilter, currency: String, onApply: (SpendFilter) -> Unit, onDismiss: () -> Unit) {
    val cats by Categories.all.collectAsStateWithLifecycle()
    var year by rememberSaveable { mutableStateOf(initial.month.year) }
    var month by rememberSaveable { mutableStateOf(initial.month.toString()) }
    var picked by rememberSaveable { mutableStateOf(initial.categoryIds.joinToString(",")) }
    val sel = picked.split(',').filter { it.isNotBlank() }.toSet()
    val ym = YearMonth.parse(month)
    val now = YearMonth.now()
    val zone = ZoneId.systemDefault()
    val matching = all.filter {
        YearMonth.from(Instant.ofEpochMilli(it.createdAt).atZone(zone)) == ym && (sel.isEmpty() || it.categoryId in sel)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show spends for", style = ts(18, 800), modifier = Modifier.weight(1f))
                Text("Reset", style = ts(13, 700, TraceColors.Muted), modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap(label = "Reset") { year = now.year; month = now.toString(); picked = "" }.padding(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircleButton(TraceIcons.Back, "Previous year", { year -= 1 })
                Text("$year", style = ts(15, 700), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Box(Modifier.size(44.dp).clip(CircleShape).background(TraceColors.Fill).tap(label = "Next year") { if (year < now.year) year += 1 }, contentAlignment = Alignment.Center) {
                    TIcon(TraceIcons.Back, if (year < now.year) TraceColors.Ink else TraceColors.Ghost, 18.dp, Modifier.graphicsLayer { scaleX = -1f })
                }
            }
            CapTextScale {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..12).chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { mo ->
                                val m = YearMonth.of(year, mo)
                                val future = m.isAfter(now)
                                val on = m == ym
                                Box(
                                    Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (on) TraceColors.Ink else Color.Transparent)
                                        .border(1.5.dp, if (on) TraceColors.Ink else CardBorder, RoundedCornerShape(12.dp))
                                        .then(if (future) Modifier else Modifier.tap(role = Role.RadioButton, label = m.toString()) { month = m.toString() }),
                                    contentAlignment = Alignment.Center,
                                ) { Text(m.month.getDisplayName(TextStyle.SHORT, Locale.US), style = ts(13, 700, when { on -> TraceColors.OnInk; future -> TraceColors.Ghost; else -> TraceColors.Ink })) }
                            }
                        }
                    }
                }
            }
            Text("Categories", style = ts(13, 600, TraceColors.Muted))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip("All", null, null, sel.isEmpty()) { picked = "" }
                cats.forEach { c ->
                    FilterChip(c.name, c.color, TraceIcons.category(c), c.id in sel) {
                        picked = (if (c.id in sel) sel - c.id else sel + c.id).joinToString(",")
                    }
                }
            }
            PrimaryButton("Show ${matching.size} ${if (matching.size == 1) "expense" else "expenses"} · ${Money.whole(matching.sumOf { it.amountMinor }, currency)}") {
                onApply(SpendFilter(ym, sel))
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, color: Color?, icon: androidx.compose.ui.graphics.vector.ImageVector?, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.heightIn(min = 36.dp).clip(shape)
            .background(if (on) (color ?: TraceColors.Ink) else Color.Transparent)
            .border(1.5.dp, if (on) (color ?: TraceColors.Ink) else CardBorder, shape)
            .tap(role = Role.Checkbox, label = label, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { TIcon(it, if (on) Color.White else (color ?: TraceColors.Muted), 14.dp) }
        Text(label, style = ts(13, 700, if (on) (if (color == null) TraceColors.OnInk else Color.White) else TraceColors.Muted))
    }
}
