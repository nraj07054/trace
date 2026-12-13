package com.homeboundlabs.trace.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import com.homeboundlabs.trace.ui.theme.CapTextScale
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.homeboundlabs.trace.traceApp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homeboundlabs.trace.ui.theme.Motion
import com.homeboundlabs.trace.data.Category
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.ui.components.ExpenseRow
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.components.ThemeToggle
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.settings.KOFI_URL
import com.homeboundlabs.trace.ui.settings.openLink
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.components.whenLabel
import com.homeboundlabs.trace.ui.theme.SpringEasing
import com.homeboundlabs.trace.ui.components.Wordmark
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.rememberReduceMotion
import com.homeboundlabs.trace.ui.theme.ts
import com.homeboundlabs.trace.ui.insights.BudgetSheet
import kotlin.math.roundToInt
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

@Composable
fun HomeScreen(
    onSettings: () -> Unit,
    onSeeAll: () -> Unit,
    onEdit: (Long) -> Unit,
    onHabits: () -> Unit,
    onPeople: () -> Unit,
    onSplits: () -> Unit,
    vm: HomeViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        vm.refreshClock()
        onPauseOrDispose { }
    }

    val scroll = rememberScrollState()
    var budgetFor by rememberSaveable { mutableStateOf<String?>(null) }
    val setBudget: (Category) -> Unit = { budgetFor = it.id }

    // The Trace header stays put; only the page under it scrolls.
    Column(Modifier.fillMaxSize().background(TraceColors.Surface)) {
        Header(ui.name, onSettings, Modifier.statusBarsPadding().padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 10.dp))
      Box(Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(scroll)
                .navigationBarsPadding().padding(top = 6.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.padding(horizontal = 18.dp)) {
                SpendCard(ui, vm::selectPeriod) {
                    if (ui.loaded) {
                        CapTextScale {
                            SpendChart(
                                buckets = ui.buckets, categories = ui.categories, selected = ui.selected, filter = ui.filter, currency = ui.currency,
                                reduceMotion = reduceMotion, onSelect = vm::selectBar,
                            )
                        }
                    } else {
                        Spacer(Modifier.height(190.dp))
                    }
                }
            }
            Box(Modifier.padding(horizontal = 18.dp)) { GlanceTiles(onHabits, onPeople, onSplits) }
            CategoryRow(ui, vm::selectFilter, setBudget)
            RecentCard(ui, onSeeAll, onEdit, Modifier.padding(horizontal = 18.dp))
        }
        HeaderFade(visible = scroll.value > 0, reduceMotion = reduceMotion)
      }
    }

    budgetFor?.let { id ->
        val c = ui.categories.firstOrNull { it.id == id }
        if (c == null) {
            budgetFor = null
        } else {
            BudgetSheet(
                category = c,
                current = ui.budgets[id],
                lastMonth = ui.lastMonthByCategory[id] ?: 0L,
                previousMonthName = ui.previousMonthName,
                currency = ui.currency,
                onSave = { vm.setBudget(id, it); budgetFor = null },
                onDismiss = { budgetFor = null },
            )
        }
    }
}

@Composable
private fun Header(name: String, onAvatar: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Wordmark(22, Modifier.semantics { heading() })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ThemeToggle()
            val avatar by LocalContext.current.traceApp.prefs.avatar.collectAsStateWithLifecycle()
            if (avatar >= 0) {
                Box(Modifier.clip(CircleShape).tap(label = "Settings", onClick = onAvatar)) {
                    com.homeboundlabs.trace.ui.split.InkAvatar(avatar, 38.dp)
                }
            } else Box(
                Modifier.size(36.dp).clip(CircleShape).background(TraceColors.Fill).tap(label = "Settings", onClick = onAvatar),
                contentAlignment = Alignment.Center,
            ) {
                CapTextScale { Text(name.trim().firstOrNull()?.uppercase() ?: "N", style = ts(13, 700, TraceColors.AvatarText)) }
            }
        }
    }
}

/** A soft fade under the fixed header once the page has scrolled, so cards slide under it cleanly. */
@Composable
private fun HeaderFade(visible: Boolean, reduceMotion: Boolean) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, if (reduceMotion) snap() else tween(Motion.QUICK), label = "fade")
    Spacer(
        Modifier.fillMaxWidth().height(44.dp).graphicsLayer { this.alpha = alpha }
            .background(
                Brush.verticalGradient(
                    0f to TraceColors.Surface,
                    0.35f to TraceColors.Surface.copy(alpha = 0.8f),
                    0.7f to TraceColors.Surface.copy(alpha = 0.3f),
                    1f to TraceColors.Surface.copy(alpha = 0f),
                ),
            ),
    )
}

