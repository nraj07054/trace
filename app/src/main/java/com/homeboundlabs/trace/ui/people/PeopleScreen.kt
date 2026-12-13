@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.homeboundlabs.trace.ui.people

import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.goals.colorWash

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.data.PersonBalance
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.Avatar
import com.homeboundlabs.trace.ui.components.CircleButton
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.ScreenHeader
import com.homeboundlabs.trace.ui.components.TCard
import com.homeboundlabs.trace.ui.components.TextInput
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.components.dayLabel
import com.homeboundlabs.trace.ui.components.personColor
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

data class PeopleUi(val people: List<PersonBalance> = emptyList(), val currency: String = "₹", val loaded: Boolean = false) {
    val owedToYou: Long get() = people.filter { it.balanceMinor > 0 }.sumOf { it.balanceMinor }
    val youOwe: Long get() = people.filter { it.balanceMinor < 0 }.sumOf { -it.balanceMinor }
}

class PeopleViewModel(app: Application) : AndroidViewModel(app) {
    private val a = app.traceApp
    val ui: StateFlow<PeopleUi> = combine(a.ledger.observeBalances(), a.prefs.currency) { list, cur -> PeopleUi(list, cur, true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PeopleUi())

    suspend fun addPerson(name: String, phone: String?) = a.ledger.addPerson(name, phone)
}

@Composable
fun PeopleScreen(onBack: () -> Unit, onPerson: (Long) -> Unit, vm: PeopleViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var addingUpi by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().background(TraceColors.Surface).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ScreenHeader("Lend & borrow", onBack) { CircleButton(TraceIcons.Plus, "Add person", { adding = true }) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Summary("You will get", ui.owedToYou, ui.currency, TraceColors.Positive, TraceColors.PositiveBg, Modifier.weight(1f))
            Summary("You will give", ui.youOwe, ui.currency, TraceColors.Negative, TraceColors.NegativeBg, Modifier.weight(1f))
        }

        if (ui.loaded && ui.people.isEmpty()) {
            TCard {
                Text("Keep track of money you lend or borrow", style = ts(15, 700))
                Text(
                    "Add a friend, then note what you gave or got. Trace keeps the running balance, reminds you on the due day, " +
                        "and can send a friendly reminder with a UPI QR. None of this counts as spending.",
                    style = ts(13, 400, TraceColors.Muted),
                )
                PrimaryButton("Add a person") { adding = true }
            }
        }

        val prefs = androidx.compose.ui.platform.LocalContext.current.traceApp.prefs
        val upi by prefs.upiId.collectAsStateWithLifecycle()
        val tips by prefs.dismissedTips.collectAsStateWithLifecycle()
        if (ui.currency == "₹" && ui.people.isNotEmpty() && upi.isBlank() && UPI_ASK !in tips) {
            UpiAskCard(onAdd = { addingUpi = true }, onLater = { prefs.dismissTip(UPI_ASK) })
        }

        val (open, settled) = ui.people.partition { it.balanceMinor != 0L }
        if (open.isNotEmpty()) {
            PeopleCard(open, ui.currency, onPerson)
        }
        if (settled.isNotEmpty()) {
            Text("Settled", style = ts(13, 600, TraceColors.Muted))
            PeopleCard(settled, ui.currency, onPerson)
        }
        Spacer(Modifier.height(24.dp))
    }

    if (addingUpi) {
        val prefs = androidx.compose.ui.platform.LocalContext.current.traceApp.prefs
        UpiSheet(ui.owedToYou, ui.currency, onSave = { prefs.setUpiId(it); addingUpi = false }, onDismiss = { addingUpi = false })
    }
    if (adding) {
        PersonSheet(
            title = "Add a person", initialName = "", initialPhone = null, button = "Add",
            onSave = { name, phone -> scope.launch { val id = vm.addPerson(name, phone); adding = false; onPerson(id) } },
            onDismiss = { adding = false },
        )
    }
}

private const val UPI_ASK = "upi_ask"

@Composable
private fun Summary(label: String, amount: Long, currency: String, fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.clip(shape).background(TraceColors.Surface)
            .colorWash(fg, if (TraceColors.isDark) 0.22f else 0.14f)
            .border(1.5.dp, CardBorder, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = ts(13, 600, fg))
        Text(Money.whole(amount, currency), style = ts(22, 800, TraceColors.Ink, letterSpacing = -0.5f), maxLines = 1)
    }
}

@Composable
internal fun PersonRow(p: PersonBalance, currency: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).tap(label = "Open ${p.name}", onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(p.name, color = personColor(p.id))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.name, style = ts(15, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when {
                p.balanceMinor > 0 -> "You will get"
                p.balanceMinor < 0 -> "You will give"
                else -> "All settled"
            } + (p.lastAt?.let { " · " + dayLabel(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()) } ?: "")
            Text(sub, style = ts(12, 400, TraceColors.Muted), maxLines = 1)
        }
        val color = when {
            p.balanceMinor > 0 -> TraceColors.Positive
            p.balanceMinor < 0 -> TraceColors.Negative
            else -> TraceColors.Muted
        }
        Text(Money.compact(kotlin.math.abs(p.balanceMinor), currency), style = ts(15, 700, color), maxLines = 1)
    }
}

/**
 * Adding or editing a person: a name and an optional WhatsApp number. "Pick from contacts" uses
 * Android's own picker, which hands Trace only the one contact chosen, so no contacts permission is
 * needed and nothing else in the address book is visible. The number stays on this phone.
 */
@Composable
internal fun PersonSheet(
    title: String,
    initialName: String,
    initialPhone: String?,
    button: String,
    onSave: (name: String, phone: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var name by rememberSaveable { mutableStateOf(initialName) }
    var number by rememberSaveable { mutableStateOf(initialPhone?.let { com.homeboundlabs.trace.data.Phone.pretty(it) } ?: "") }
    val normalized = com.homeboundlabs.trace.data.Phone.normalize(number)
    val badNumber = number.isNotBlank() && normalized == null
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        val cols = arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER, android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
        try {
            context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    number = c.getString(0) ?: number
                    if (name.isBlank()) name = (c.getString(1) ?: "").take(30)
                }
            }
        } catch (_: SecurityException) {
            // The picker's one-time grant was refused; the user can still type the number.
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = ts(18, 800))
            TextInput(name, { name = it.take(30) }, "Name, e.g. Rahul", capitalization = KeyboardCapitalization.Words)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("WhatsApp number (optional)", style = ts(13, 600, TraceColors.Muted), modifier = Modifier.weight(1f))
                    Text(
                        "Pick from contacts", style = ts(13, 700, TraceColors.Positive),
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap(label = "Pick from contacts") {
                            try {
                                picker.launch(android.content.Intent(android.content.Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                            } catch (_: android.content.ActivityNotFoundException) {
                                // No contacts app; typing still works.
                            }
                        }.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
                TextInput(
                    number, { number = it.take(20) }, "98765 43210",
                    capitalization = KeyboardCapitalization.None, keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone, error = badNumber,
                )
                Text(
                    if (badNumber) "That doesn't look like a phone number yet."
                    else "Saved only on this phone. Used to open their WhatsApp chat when you send a request.",
                    style = ts(12, 500, if (badNumber) TraceColors.Negative else TraceColors.Faint),
                )
            }
            PrimaryButton(button, enabled = name.isNotBlank() && !badNumber) { onSave(name, normalized) }
        }
    }
}

/** People in one bordered card with dividers, the same list style as Recent on Home. */
@Composable
private fun PeopleCard(people: List<PersonBalance>, currency: String, onPerson: (Long) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface).border(1.5.dp, CardBorder, shape).padding(horizontal = 14.dp, vertical = 4.dp)) {
        people.forEachIndexed { i, p ->
            if (i > 0) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(1.dp).background(if (TraceColors.isDark) androidx.compose.ui.graphics.Color(0xFF1F2228) else androidx.compose.ui.graphics.Color(0xFFEEF0F3)))
            PersonRow(p, currency) { onPerson(p.id) }
        }
    }
}
