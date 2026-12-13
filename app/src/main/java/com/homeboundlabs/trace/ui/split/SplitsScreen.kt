package com.homeboundlabs.trace.ui.split

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.data.SplitWithMembers
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.ScreenHeader
import com.homeboundlabs.trace.ui.components.SecondaryButton
import com.homeboundlabs.trace.ui.components.dayLabel
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.components.TraceIcons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId

/** Splits, shared by Home's tile and the Splits screen. */
class SplitsViewModel(app: Application) : AndroidViewModel(app) {
    val splits = app.traceApp.splits.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val currency = app.traceApp.prefs.currency
    fun setMemberPaid(id: Long, paid: Boolean) = getApplication<Application>().traceApp.splits.setMemberPaid(id, paid)
    fun setSettled(id: Long, settled: Boolean) = getApplication<Application>().traceApp.splits.setSettled(id, settled)
}

/** Every split: open ones first with what's still coming back, settled ones a tab away. */
@Composable
fun SplitsScreen(onBack: () -> Unit, onNew: () -> Unit, onJoin: () -> Unit, vm: SplitsViewModel = viewModel()) {
    val all by vm.splits.collectAsStateWithLifecycle()
    val currency by vm.currency.collectAsStateWithLifecycle()
    var settledTab by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val list = all.orEmpty()
    val open = list.filter { !it.settled }
    val settled = list.filter { it.settled }
    val comingBack = open.sumOf { it.openMinor.coerceAtLeast(0) }
    val youOwe = open.sumOf { (-it.openMinor).coerceAtLeast(0) }
    val people = open.flatMap { s -> s.members.filter { it.paidAt == null }.map { it.name } }.distinct().size

    Box(Modifier.fillMaxSize().background(TraceColors.Surface)) {
        SplitBackdrop()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 12.dp)) {
            Box(Modifier.padding(horizontal = 18.dp)) { ScreenHeader("Splits", onBack = onBack) }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Coming back to you", style = ts(13, 500, TraceColors.Muted))
                        Text(Money.whole(comingBack, currency), style = ts(36, 700, letterSpacing = -1.2f), maxLines = 1)
                        Text(
                            buildString {
                                if (people > 0) append("from $people ${if (people == 1) "person" else "people"} · ")
                                append("${open.size} open ${if (open.size == 1) "split" else "splits"}")
                                if (youOwe > 0) append(" · you owe ${Money.whole(youOwe, currency)}")
                            },
                            style = ts(12, 500, TraceColors.Muted), textAlign = TextAlign.Center,
                        )
                    }
                }
                item { Tabs(open.size, settled.size, settledTab) { settledTab = it } }
                val shown = if (settledTab) settled else open
                if (all != null && shown.isEmpty()) item {
                    Text(
                        if (settledTab) "Nothing settled yet." else "No open splits. Start one, then clink phones with your friends.",
                        style = ts(14, 500, TraceColors.Muted), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 30.dp),
                    )
                }
                items(shown, key = { it.split.id }) { s ->
                    SplitCard(s, currency, expanded = openId == s.split.id, onToggle = { openId = if (openId == s.split.id) null else s.split.id }, vm)
                }
            }
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                com.homeboundlabs.trace.ui.components.FeatureButton("New split", com.homeboundlabs.trace.ui.components.TraceIcons.Table, Modifier.fillMaxWidth(), onClick = onNew)
                SecondaryButton("Join a friend's split", Modifier.fillMaxWidth(), onClick = onJoin)
            }
        }
    }
}

@Composable
private fun Tabs(open: Int, settled: Int, settledTab: Boolean, onPick: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TraceColors.Fill).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false to "Open · $open", true to "Settled · $settled").forEach { (tab, label) ->
            val on = settledTab == tab
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) TraceColors.Surface else Color.Transparent)
                    .tap(role = Role.Tab, label = label) { onPick(tab) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = ts(13, 700, if (on) TraceColors.Ink else TraceColors.Muted)) }
        }
    }
}

/** One split: who, how much, how many paid back. Tap to mark people paid. */
@Composable
private fun SplitCard(s: SplitWithMembers, currency: String, expanded: Boolean, onToggle: () -> Unit, vm: SplitsViewModel) {
    val sp = s.split
    val tint = if (sp.iPaid) Color(0xFFFF8A5B) else Avatars.tint(sp.payerAvatar)
    val shape = RoundedCornerShape(20.dp)
    val day = dayLabel(Instant.ofEpochMilli(sp.createdAt).atZone(ZoneId.systemDefault()).toLocalDate())
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = if (TraceColors.isDark) 0.14f else 0.10f), TraceColors.Surface)))
            .border(1.5.dp, CardBorder, shape).tap(label = sp.title, onClick = onToggle).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AvatarStack(if (sp.iPaid) s.members.map { it.avatar } else listOf(sp.payerAvatar), size = 32.dp, max = 3)
            Column(Modifier.weight(1f)) {
                Text(sp.title, style = ts(15, 700), maxLines = 1)
                Text("$day · ${sp.people} of you", style = ts(12, 500, TraceColors.Muted), maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Money.whole(if (sp.iPaid) s.members.sumOf { it.shareMinor } else sp.myShareMinor, currency), style = ts(15, 700))
                Text(
                    if (sp.iPaid) "${s.paidCount} of ${s.members.size} paid" else if (sp.settledAt != null) "paid back" else "you owe",
                    style = ts(11, 600, if (s.settled) TraceColors.Positive else TraceColors.Muted),
                )
            }
        }
        if (sp.iPaid) {
            val frac = if (s.members.isEmpty()) 1f else s.paidCount.toFloat() / s.members.size
            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(TraceColors.Fill)) {
                Box(Modifier.fillMaxWidth(frac).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF3DBE7A)))
            }
        }
        Text(summary(s, currency), style = ts(12, 500, TraceColors.Muted), maxLines = if (expanded) 3 else 1)
        if (expanded) {
            if (sp.iPaid) s.members.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InkAvatar(m.avatar, 30.dp)
                    Text(m.name, style = ts(14, 600), modifier = Modifier.weight(1f))
                    Text(Money.whole(m.shareMinor, currency), style = ts(13, 600, TraceColors.Muted))
                    PaidChip(m.paidAt != null) { vm.setMemberPaid(m.id, m.paidAt == null) }
                }
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InkAvatar(sp.payerAvatar, 30.dp)
                Text("You paid ${sp.payerName} back", style = ts(14, 600), modifier = Modifier.weight(1f))
                PaidChip(sp.settledAt != null) { vm.setSettled(sp.id, sp.settledAt == null) }
            }
        }
    }
}

/** A round tick: empty until they've paid you back, then filled green. Tap to switch. */
@Composable
private fun PaidChip(paid: Boolean, onClick: () -> Unit) {
    val green = Color(0xFF1F8A50)
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .tap(role = Role.Checkbox, label = if (paid) "Paid back" else "Not paid back yet", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(if (paid) green else TraceColors.Surface)
                .border(1.5.dp, if (paid) green else TraceColors.Border, CircleShape),
            contentAlignment = Alignment.Center,
        ) { TIcon(TraceIcons.Check, if (paid) Color.White else TraceColors.Ghost, 16.dp) }
    }
}

private fun summary(s: SplitWithMembers, currency: String): String {
    val sp = s.split
    if (!sp.iPaid) return if (sp.settledAt != null) "You paid ${sp.payerName} back" else "${sp.payerName} paid · you owe ${Money.whole(sp.myShareMinor, currency)}"
    val paid = s.members.filter { it.paidAt != null }.map { it.name }
    val owe = s.members.filter { it.paidAt == null }
    return buildList {
        if (paid.isNotEmpty()) add(paid.joinToString(", ") + " paid")
        if (owe.size == 1) add("${owe[0].name} owes ${Money.whole(owe[0].shareMinor, currency)}")
        else if (owe.isNotEmpty()) add(owe.joinToString(", ") { it.name } + " owe ${Money.whole(owe[0].shareMinor, currency)} each")
    }.joinToString(" · ").ifEmpty { "Everyone paid" }
}
