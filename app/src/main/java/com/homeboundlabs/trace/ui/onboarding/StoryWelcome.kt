package com.homeboundlabs.trace.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.homeboundlabs.trace.data.Category
import com.homeboundlabs.trace.ui.components.tapNoRipple
import com.homeboundlabs.trace.ui.home.Bucket
import com.homeboundlabs.trace.ui.home.HomeUi
import com.homeboundlabs.trace.ui.home.Period
import com.homeboundlabs.trace.ui.home.SpendCard
import com.homeboundlabs.trace.ui.home.SpendChart
import com.homeboundlabs.trace.ui.theme.CapTextScale
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.absoluteValue

private val Orange = Color(0xFFFF7A45)

private class Scene(val lead: String, val keyword: String, val body: String, val glow: Color, val millis: Int)

private val scenes = listOf(
    Scene("Every rupee leaves\na ", "trace", "See where your money goes, by category.", Orange, 4200),
    Scene("Add it without\n", "unlocking", "Tap the card on your lock screen. Type, save, done.", Color(0xFF7B8CFF), 5200),
    Scene("Split with\na ", "clink", "Clink phones with friends. Everyone gets their share.", Color(0xFF0F9F8F), 4600),
)

/**
 * The one welcome page: three short scenes that play like stories, built from the app's own parts
 * (the Home chart card, the lock-screen card and Add, the Split table) with made-up numbers.
 * Tapping the picture skips to the next scene.
 */
@Composable
internal fun StoryPage(active: Boolean, reduceMotion: Boolean, offset: () -> Float) {
    var scene by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(active, scene) {
        if (!active) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, tween(scenes[scene].millis, easing = LinearEasing))
        scene = (scene + 1) % scenes.size
    }
    val glow by animateColorAsState(scenes[scene].glow, tween(700), label = "storyGlow")

    Column(
        Modifier.fillMaxSize().padding(horizontal = 22.dp).graphicsLayer {
            val o = offset()
            alpha = 1f - o.absoluteValue.coerceAtMost(1f)
            translationX = o * size.width * 0.3f
        },
    ) {
        StoryBars(scene) { progress.value }

        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 10.dp)
                .tapNoRipple { scene = (scene + 1) % scenes.size },
            contentAlignment = Alignment.Center,
        ) {
            // A soft round glow in the scene's colour; it fades out on every side, no box edges.
            Box(
                Modifier.requiredWidth(maxWidth + 60.dp).fillMaxSize().background(
                    Brush.radialGradient(
                        listOf(glow.copy(alpha = if (TraceColors.isDark) 0.26f else 0.30f), glow.copy(alpha = 0f)),
                    ),
                ),
            )
            // Shrinks the scene on short screens instead of cutting it off.
            val fit = (maxHeight / 400.dp).coerceIn(0.72f, 1f)
            AnimatedContent(
                targetState = scene,
                transitionSpec = {
                    (fadeIn(tween(380)) + scaleIn(tween(520), initialScale = 0.95f) + slideInVertically(tween(520)) { it / 14 }) togetherWith
                        fadeOut(tween(220))
                },
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = fit; scaleY = fit },
                contentAlignment = Alignment.Center,
                label = "storyScene",
            ) { s ->
                when (s) {
                    0 -> HomeScene(reduceMotion)
                    1 -> LockScene(reduceMotion)
                    else -> Box(Modifier.fillMaxSize()) { SplitArt(active = active, reduceMotion = reduceMotion) }
                }
            }
        }

        AnimatedContent(
            targetState = scene,
            transitionSpec = { (fadeIn(tween(380)) + slideInVertically(tween(380)) { it / 8 }) togetherWith fadeOut(tween(180)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(bottom = 6.dp),
            label = "storyText",
        ) { s ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    buildAnnotatedString {
                        append(scenes[s].lead)
                        withStyle(SpanStyle(color = Orange)) { append(scenes[s].keyword) }
                        append(".")
                    },
                    style = ts(32, 800, letterSpacing = -1.1f),
                    modifier = Modifier.semantics { heading() },
                )
                Text(scenes[s].body, style = ts(15, 500, TraceColors.Muted))
            }
        }
    }
}

/** Three bars like stories: past scenes full, the current one filling. */
@Composable
private fun StoryBars(scene: Int, progress: () -> Float) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(scenes.size) { k ->
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(TraceColors.Border)) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val f = when { k < scene -> 1f; k == scene -> progress(); else -> 0f }
                        scaleX = f
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                    }.clip(CircleShape).background(Orange),
                )
            }
        }
    }
}

/** A frosted rim around a card, with a soft, deep shadow, so it floats over the glow. */
@Composable
private fun Glass(radius: Dp, modifier: Modifier = Modifier, rim: Dp = 5.dp, content: @Composable () -> Unit) {
    val outer: Shape = RoundedCornerShape(radius + rim)
    val dark = TraceColors.isDark
    Box(
        modifier
            .shadow(22.dp, outer, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.28f))
            .clip(outer)
            .background(if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.78f))
            .border(1.dp, if (dark) Color.White.copy(alpha = 0.08f) else Color(0x0F0E0F12), outer)
            .padding(rim),
    ) { Box(Modifier.clip(RoundedCornerShape(radius))) { content() } }
}

/** Fades and rises in after [delayMs], then bobs gently. */
@Composable
private fun Floating(delayMs: Long, reduceMotion: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(Unit) { delay(delayMs); shown = true }
    val appear by animateFloatAsState(if (shown) 1f else 0f, tween(520), label = "float")
    val bob = rememberInfiniteTransition(label = "bob").animateFloat(
        0f, if (reduceMotion) 0f else 1f,
        infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "bobY",
    )
    Box(
        modifier.graphicsLayer {
            alpha = appear
            translationY = (1f - appear) * 14.dp.toPx() - bob.value * 4.dp.toPx()
        },
    ) { content() }
}

/* ---------- scene 1: the Home chart card ---------- */

private val sampleHome: HomeUi by lazy {
    // Six months ending this one, with a made-up mix of categories.
    val totals = listOf(21_400L, 28_900L, 31_200L, 32_100L, 41_760L, 11_829L)
    val mix = listOf(Category.Food to 0.3, Category.Shopping to 0.24, Category.Bills to 0.2, Category.Travel to 0.1, Category.Fun to 0.16)
    val now = YearMonth.now()
    val buckets = totals.mapIndexed { i, t ->
        val label = now.minusMonths((5 - i).toLong()).month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        Bucket(label, byCat = mix.associate { (c, share) -> c.id to (t * share * 100).toLong() }.toMutableMap())
    }
    HomeUi(
        period = Period.HalfYear, selected = 4, buckets = buckets, periodTotal = buckets.sumOf { it.total(null) },
        categories = Category.defaults, currency = "₹", loaded = true,
    )
}

@Composable
private fun HomeScene(reduceMotion: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.wrapContentSize().padding(top = 26.dp, bottom = 60.dp)) {
            Glass(24.dp, Modifier.width(292.dp)) {
                SpendCard(sampleHome, onPeriod = {}) {
                    CapTextScale {
                        SpendChart(
                            buckets = sampleHome.buckets, categories = sampleHome.categories, selected = sampleHome.selected,
                            filter = null, currency = "₹", reduceMotion = reduceMotion, onSelect = {},
                        )
                    }
                }
            }
            Floating(350, reduceMotion, Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = (-30).dp).graphicsLayer { rotationZ = 3f }) {
                Glass(16.dp, rim = 4.dp) { StreakChip() }
            }
            Floating(600, reduceMotion, Modifier.align(Alignment.BottomStart).offset(x = (-18).dp, y = 58.dp).graphicsLayer { rotationZ = -5f }) {
                Glass(16.dp, rim = 4.dp) { CategoryChip(Category.Food, "₹53,925") }
            }
        }
    }
}

@Composable
private fun StreakChip() {
    Row(
        Modifier.background(TraceColors.Surface).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("🔥", style = ts(13, 600))
        Text("19", style = ts(18, 700, letterSpacing = -0.5f))
        Text("days", style = ts(12, 500, TraceColors.Muted))
        Text(
            "7-day milestone", style = ts(11, 700, Orange),
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Orange.copy(alpha = 0.12f)).padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun CategoryChip(c: Category, amount: String) {
    Column(
        Modifier.background(TraceColors.Surface).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(c.color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                com.homeboundlabs.trace.ui.components.TIcon(com.homeboundlabs.trace.ui.components.TraceIcons.category(c), c.color, 14.dp)
            }
            Text(c.label, style = ts(13, 600))
        }
        Text(amount, style = ts(17, 800, letterSpacing = -0.4f))
    }
}

/* ---------- scene 2: the lock-screen card, then Add ---------- */

@Composable
private fun LockScene(reduceMotion: Boolean) {
    // 0 lock screen · 1 tapped · 2 Add, typing
    var stage by remember { mutableIntStateOf(if (reduceMotion) 2 else 0) }
    var amount by remember { mutableStateOf(if (reduceMotion) "60" else "") }
    var note by remember { mutableStateOf(if (reduceMotion) "Vada pav" else "") }
    var picked by remember { mutableStateOf(reduceMotion) }
    LaunchedEffect(Unit) {
        if (reduceMotion) return@LaunchedEffect
        delay(1300); stage = 1
        delay(450); stage = 2
        delay(500)
        for (a in listOf("6", "60")) { amount = a; delay(260) }
        delay(200)
        "Vada pav".forEachIndexed { i, _ -> note = "Vada pav".take(i + 1); delay(70) }
        delay(250); picked = true
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = stage >= 2,
            transitionSpec = { (fadeIn(tween(300)) + scaleIn(tween(420), initialScale = 0.94f)) togetherWith fadeOut(tween(200)) },
            label = "lockToAdd",
        ) { adding ->
            if (adding) AddCard(amount, note, picked) else LockCard(tapped = stage == 1)
        }
    }
}

@Composable
private fun LockCard(tapped: Boolean) {
    val date = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())) }
    val press by animateFloatAsState(if (tapped) 0.96f else 1f, tween(160), label = "press")
    Glass(24.dp, Modifier.width(292.dp)) {
        Column(
            Modifier.fillMaxWidth().background(
                Brush.linearGradient(listOf(Color(0xFFB9C0D0), Color(0xFF5B6B8E), Color(0xFF151B2B))),
            ).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("9:41", style = ts(46, 600, Color.White.copy(alpha = 0.92f), -2f, tight = true))
                Text(date, style = ts(13, 600, Color.White.copy(alpha = 0.85f)), modifier = Modifier.padding(bottom = 8.dp))
            }
            Spacer(Modifier.height(18.dp))
            Box {
                Row(
                    Modifier.fillMaxWidth().graphicsLayer { scaleX = press; scaleY = press }
                        .clip(RoundedCornerShape(20.dp)).background(Color(0xFFF2F3F7)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF0E0F12)), contentAlignment = Alignment.Center) {
                        Text(
                            buildAnnotatedString { append("T"); withStyle(SpanStyle(color = Orange)) { append(".") } },
                            style = ts(15, 800, Color.White, letterSpacing = -0.5f),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Add an expense", style = ts(13, 600, Color(0xFF1C1F25)))
                        Text("Tap here, no unlock needed", style = ts(12, 500, Color(0xFF4A4F5C)))
                    }
                }
                if (tapped) TapRing(Modifier.align(Alignment.Center))
            }
        }
    }
}

/** The orange ring a tap leaves. */
@Composable
private fun TapRing(modifier: Modifier) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(450)) }
    Box(
        modifier.size(38.dp).graphicsLayer {
            val s = 0.5f + grow.value
            scaleX = s; scaleY = s; alpha = 1f - grow.value
        }.clip(CircleShape).background(Orange.copy(alpha = 0.35f)).border(2.dp, Orange, CircleShape),
    )
}

@Composable
private fun AddCard(amount: String, note: String, picked: Boolean) {
    Glass(24.dp, Modifier.width(292.dp)) {
        Column(
            Modifier.fillMaxWidth().background(TraceColors.Surface).padding(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Amount", style = ts(12, 500, TraceColors.Muted), modifier = Modifier.align(Alignment.CenterHorizontally))
            Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Text("₹" + amount.ifEmpty { "0" }, style = ts(44, 800, if (amount.isEmpty()) TraceColors.Faint else TraceColors.Ink, -1.6f, tight = true))
                Spacer(Modifier.width(3.dp))
                Box(Modifier.width(2.dp).height(36.dp).background(Orange))
            }
            Text("What was it for?", style = ts(12, 500, TraceColors.Muted))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TraceColors.Field).padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(note.ifEmpty { "e.g. Vada pav" }, style = ts(14, 500, if (note.isEmpty()) TraceColors.Faint else TraceColors.Ink))
                if (note.isNotEmpty()) Box(Modifier.padding(start = 1.dp).width(1.5.dp).height(16.dp).background(Orange))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Category.Food, Category.Travel, Category.Shopping).forEachIndexed { i, c ->
                    val on = picked && i == 0
                    val bg by animateColorAsState(if (on) c.color else TraceColors.Surface, label = "chip")
                    Row(
                        Modifier.clip(CircleShape).background(bg)
                            .border(1.dp, if (on) c.color else TraceColors.Border, CircleShape).padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (on) Color.White else c.color))
                        Text(c.label, style = ts(12, 600, if (on) Color.White else TraceColors.Ink), maxLines = 1)
                    }
                }
            }
        }
    }
}
