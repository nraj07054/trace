package com.homeboundlabs.trace.ui.split

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import com.homeboundlabs.trace.ui.components.TextInput
import com.homeboundlabs.trace.ui.goals.CardBorder
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homeboundlabs.trace.clink.ClinkIo
import com.homeboundlabs.trace.clink.ClinkMessage
import com.homeboundlabs.trace.clink.KnownPhones
import com.homeboundlabs.trace.clink.PeerTrust
import com.homeboundlabs.trace.clink.SplitRound
import com.homeboundlabs.trace.data.Categories
import com.homeboundlabs.trace.data.Category
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.data.SplitMember
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.ChoiceChip
import com.homeboundlabs.trace.ui.components.CircleButton
import com.homeboundlabs.trace.ui.components.Keypad
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.SecondaryButton
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.launch

/** The Nearby link and the split on it, alive while the screen is open. */
@Composable
private fun rememberSession(): SplitSession {
    val context = LocalContext.current
    val app = context.traceApp
    val io = remember { ClinkIo(context.applicationContext) }
    val session = remember {
        // The phone's own key, kept in the Android Keystore; a phone that can't make one still splits, but shows as "check".
        val identity = runCatching { PeerTrust.Identity.forDevice() }.getOrNull()
        SplitSession(io, app.prefs.name.value.trim().substringBefore(' '), Avatars.safe(app.prefs.avatar.value), identity, KnownPhones(context))
    }
    DisposableEffect(Unit) { onDispose { session.stop(); io.release() } }
    HoldPortrait()
    return session
}

/**
 * Preview builds only: the last few connection events on this phone, newest first, so a pairing that
 * stops can be seen in one screenshot. Tap to hide or show. Release builds never show it.
 */
@Composable
private fun ConnectionLog(session: SplitSession) {
    if (!com.homeboundlabs.trace.BuildConfig.DEBUG) return
    var open by rememberSaveable { mutableStateOf(true) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.padding(horizontal = 18.dp, vertical = 6.dp).fillMaxWidth().clip(shape)
            .background(TraceColors.Ink.copy(alpha = 0.78f)).tap(label = "Connection log") { open = !open }.padding(10.dp),
    ) {
        Text(if (open) "Connection log (preview) · tap to hide" else "Connection log · tap to show", style = ts(10, 700, TraceColors.OnInk.copy(alpha = 0.7f)))
        if (open) session.log.take(10).forEach {
            Text(it, style = ts(10, 500, TraceColors.OnInk).copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), maxLines = 1)
        }
    }
}

/** Top row on the table screens: close on the left, a small pill on the right. */
@Composable
private fun TableHeader(pill: String?, pillColor: Color = TraceColors.Muted, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(TraceIcons.Close, "Close", onClose)
        Spacer(Modifier.weight(1f))
        pill?.let {
            Text(
                it, style = ts(12, 700, pillColor), maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(TraceColors.Surface.copy(alpha = 0.7f))
                    .border(1.dp, TraceColors.Border, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

/** What's in the way, as a Trace card: Location off, a missing permission, or a phone that can't be reached. */
@Composable
private fun ReadyProblem(ready: ClinkReady?, session: SplitSession): Boolean {
    val context = LocalContext.current
    val (title, body) = when {
        ready?.locationOff == true -> "Location is off" to "Nearby needs it to find the other phone. Trace never reads where you are."
        ready?.problem != null -> "Split can't start yet" to ready.problem!!
        session.problem != null -> "Almost there" to session.problem!!
        else -> return false
    }
    NoteCard(title, body, TraceColors.Negative, icon = { TIcon(TraceIcons.Alert, TraceColors.Negative, 18.dp) }) {
        if (ready?.locationOff == true) SecondaryButton("Open Location settings", Modifier.fillMaxWidth()) { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
    }
    return true
}

/** A small Trace card: a round tinted icon tile, a bold line and a muted one under it. */
@Composable
private fun NoteCard(title: String, body: String, tint: Color, icon: @Composable () -> Unit, extra: @Composable () -> Unit = {}) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface.copy(alpha = 0.86f)).border(1.5.dp, TraceColors.Border, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = if (TraceColors.isDark) 0.2f else 0.12f)), contentAlignment = Alignment.Center) { icon() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = ts(14, 700))
                Text(body, style = ts(12, 500, TraceColors.Muted))
            }
        }
        extra()
    }
}

/* ---------------- the payer ---------------- */

/** "New split": what you paid, then your phone becomes the table and friends clink to sit down. */
@Composable
fun NewSplitScreen(onClose: () -> Unit) {
    val app = LocalContext.current.traceApp
    val avatar by app.prefs.avatar.collectAsStateWithLifecycle()
    if (avatar < 0) {
        AvatarPickerScreen(onDone = { app.prefs.setAvatar(it) }, onBack = onClose)
        return
    }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf(Category.Food.id) }
    var atTable by rememberSaveable { mutableStateOf(false) }
    val session = rememberSession()
    val ready = rememberClinkReady()
    val scope = rememberCoroutineScope()
    val currency by app.prefs.currency.collectAsStateWithLifecycle()
    val category = Category.of(categoryId)
    val minor = Money.parseMinor(amount)

    fun close() { session.stop(); onClose() }
    BackHandler { if (atTable && session.host?.phase != SplitRound.Host.Phase.Cheers) { session.stop(); atTable = false } else close() }

    if (!atTable || session.role != SplitSession.Role.Host) {
        AmountStep(amount, { amount = it }, note, { note = it }, categoryId, { categoryId = it }, currency, ready, session, onClose = ::close) {
            ready.whenReady {
                session.startHost(minor, category.name, note.trim(), scope)
                atTable = true
            }
        }
        return
    }
    HostTable(session, currency, category, onClose = ::close)
}

@Composable
private fun AmountStep(
    amount: String, onAmount: (String) -> Unit, note: String, onNote: (String) -> Unit,
    categoryId: String, onCategory: (String) -> Unit, currency: String,
    ready: ClinkReady, session: SplitSession, onClose: () -> Unit, onStart: () -> Unit,
) {
    val cats by Categories.all.collectAsStateWithLifecycle()
    val minor = Money.parseMinor(amount)
    Box(Modifier.fillMaxSize().background(TraceColors.Surface)) {
        SplitBackdrop()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 12.dp, bottom = 18.dp)) {
            TableHeader("Split a bill", onClose = onClose)
            Column(Modifier.fillMaxWidth().padding(top = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("You paid", style = ts(13, 500, TraceColors.Muted))
                Text(currency + Money.keypadText(amount, currency), style = ts(48, 700, letterSpacing = -1.5f, tight = true), maxLines = 1)
                Row(
                    Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { cats.forEach { c -> ChoiceChip(c.name, c.id == categoryId) { onCategory(c.id) } } }
            }
            // Same field as Add expense. It travels to friends' phones inside the encrypted clink.
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What was it for?", style = ts(13, 600, TraceColors.Muted))
                TextInput(note, { onNote(ClinkMessage.fitBytes(it.take(40), ClinkMessage.NOTE_BYTES)) }, "e.g. Dinner at Toit")
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ReadyProblem(ready, session)
                Keypad(onKey = { onAmount(Money.press(amount, it)) }, keyColor = TraceColors.Key, textColor = TraceColors.Ink, keyHeight = 54)
                PrimaryButton("Set the table", enabled = minor > 0, onClick = onStart)
            }
        }
    }
}

@Composable
private fun HostTable(session: SplitSession, currency: String, category: Category, onClose: () -> Unit) {
    session.tick // redraw when the round changes
    val h = session.host ?: return
    val app = LocalContext.current.traceApp
    val scope = rememberCoroutineScope()
    val cheers = h.phase == SplitRound.Host.Phase.Cheers
    val seats = session.seats
    var confirm by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf<Int?>(null) }
    val trust = seats.associate { it.guestId to session.trustOf(session.endpointFor(it.guestId), it.name, it.avatar) }
    val needsCheck = seats.firstOrNull { trust[it.guestId]?.first == PeerTrust.Status.Check }
    val me = SeatInfo("me", Avatars.safe(app.prefs.avatar.value), "You", if (cheers) "${Money.whole(h.share, currency)} yours" else "paid")
    val others = seats.map { s ->
        SeatInfo(
            s.guestId, s.avatar, s.name,
            when { cheers && s.done -> "got ${Money.whole(h.share, currency)}"; cheers -> "sending…"; else -> Money.whole(h.share, currency) },
            subColor = if (cheers && s.done) TraceColors.Positive else null,
            badge = if (cheers && s.done) Badge.Got else Badge.Paired,
        )
    }.map { seat ->
        // Before the split, each chair shows what the phones found when they checked each other.
        val status = trust[seat.key]?.first
        if (cheers || status == null) seat else trustLabel(status).let { (text, color) -> seat.copy(sub = text, subColor = color) }
    }
    Box(Modifier.fillMaxSize().background(TraceColors.Surface)) {
        SplitBackdrop()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 12.dp, bottom = 18.dp)) {
            TableHeader(
                when {
                    cheers && h.allDone -> "All in"
                    cheers -> "Sent"
                    session.lastJoined != null -> "${session.lastJoined} joined"
                    session.waiting.isEmpty() -> "Looking for phones…"
                    else -> "${session.waiting.size} nearby"
                },
                pillColor = if (cheers || session.lastJoined != null) TraceColors.Positive else TraceColors.Muted,
                onClose = onClose,
            )
            ConnectionLog(session)
            TableScene(me, others, if (cheers) emptyList() else session.waiting, Modifier.weight(1f), searching = !cheers) {
                if (cheers) {
                    val back = h.share * seats.size
                    Text("Coming back", style = ts(12, 500, TraceColors.Muted))
                    Text("+" + Money.whole(back, currency), style = ts(30, 700, TraceColors.Positive, letterSpacing = -1f), maxLines = 1)
                    Text("from ${seats.size} ${if (seats.size == 1) "friend" else "friends"}", style = ts(12, 500, TraceColors.Muted))
                } else {
                    TableTag(category.name)
                    if (h.note.isNotBlank()) Text(h.note, style = ts(15, 700), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                    Text(Money.whole(h.total, currency), style = ts(30, 600, letterSpacing = -1f), maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                    Text(
                        if (seats.isEmpty()) "all on you" else "${Money.whole(h.share, currency)} each · ${h.people} of you",
                        style = ts(12, 500, TraceColors.Muted), textAlign = TextAlign.Center,
                    )
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val blocked = !cheers && ReadyProblem(null, session)
                // A friend clinked, but this phone didn't feel it: offer to add them by hand.
                val asking = if (cheers) null else session.asking.firstOrNull()
                when {
                    cheers -> PrimaryButton("Done", onClick = onClose)
                    asking != null -> NoteCard(
                        "${asking.name} clinked",
                        "Your phone didn't feel that tap. Add ${asking.name} to the bill?",
                        TraceColors.Positive, icon = { Text("+", style = ts(19, 800, TraceColors.Positive)) },
                    ) {
                        PrimaryButton("Add ${asking.name}", modifier = Modifier.padding(top = 4.dp)) { session.admit(asking.id) }
                    }
                    blocked -> Unit
                    seats.isEmpty() -> Hint(
                        if (session.waiting.isEmpty()) "Clink to pull up a chair" else "Clink with ${session.waiting.first().name}",
                        "Tap phones gently, like glasses. Each clink adds a friend to the bill.",
                    )
                    else -> {
                        Text(if (session.waiting.isEmpty()) "Clink more friends, or split now" else "Clink ${session.waiting.first().name} too, or split now", style = ts(13, 500, TraceColors.Muted))
                        if (needsCheck != null) {
                            NoteCard("Check ${needsCheck.name}'s phone", "Something about it didn't add up. Compare a code before splitting.", TrustColors.Check, icon = { Text("!", style = ts(19, 800, TrustColors.Check)) }) {
                                SecondaryButton("Check", Modifier.padding(top = 8.dp)) { checking = needsCheck.guestId }
                            }
                        } else {
                            Text("🔒 The phones check each other on their own.", style = ts(12, 500, TraceColors.Faint), textAlign = TextAlign.Center)
                        }
                        PrimaryButton("Split between ${h.people}") { if (needsCheck != null) checking = needsCheck.guestId else confirm = true }
                    }
                }
            }
        }
    }
    checking?.let { id ->
        val seat = seats.firstOrNull { it.guestId == id }
        val ep = session.endpointFor(id)
        if (seat == null || ep == null) { checking = null; return@let }
        CheckSheet(
            seat.name, trust[id]?.second, session.codeFor(id), noLabel = "Remove ${seat.name}",
            onYes = { session.confirm(ep); checking = null },
            onNo = { h.remove(id); session.confirm(ep); checking = null },
            onDismiss = { checking = null },
        )
    }
    if (confirm) ConfirmSheet(h, seats, currency, onNo = { confirm = false }) {
        confirm = false
        session.rememberPhones()
        if (session.split()) {
            val friends = seats.map { SplitMember(splitId = 0, name = it.name, avatar = it.avatar, shareMinor = h.share) }
            // Saved on the app's scope through the repository, so leaving the screen can't cancel it.
            scope.launch {
                app.splits.savePaid(h.note.ifBlank { category.name }, category, h.total, h.total - h.share * seats.size, app.prefs.name.value, Avatars.safe(app.prefs.avatar.value), friends)
            }
        }
    }
}

/** The nudge at the bottom, as a Trace card whose glasses tip towards each other now and then, like a toast. */
@Composable
private fun Hint(title: String, body: String) {
    val tilt by androidx.compose.animation.core.rememberInfiniteTransition(label = "toast").animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2_200, easing = androidx.compose.animation.core.LinearEasing)),
        label = "tilt",
    )
    // A quick double clink, then a rest.
    val angle = when {
        tilt < 0.1f -> -16f * (tilt / 0.1f)
        tilt < 0.2f -> -16f + 16f * ((tilt - 0.1f) / 0.1f)
        tilt < 0.3f -> -10f * ((tilt - 0.2f) / 0.1f)
        tilt < 0.4f -> -10f + 10f * ((tilt - 0.3f) / 0.1f)
        else -> 0f
    }
    NoteCard(title, body, Color(0xFFFF7A45), icon = { Text("🥂", style = ts(19, 400), modifier = Modifier.graphicsLayer { rotationZ = angle }) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmSheet(h: SplitRound.Host, seats: List<SplitRound.Host.Seat>, currency: String, onNo: () -> Unit, onYes: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onNo, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AvatarStack(seats.map { it.avatar }, size = 40.dp)
            val ways = when (h.people) { 2 -> "two"; 3 -> "three"; 4 -> "four"; 5 -> "five"; else -> "${h.people}" }
            Text("Split ${Money.whole(h.total, currency)} $ways ways?", style = ts(19, 800), textAlign = TextAlign.Center)
            Text(
                "${names(seats.map { it.name })} ${if (seats.size == 1) "gets" else "each get"} ${Money.whole(h.share, currency)} to pay you back. " +
                    "It goes phone to phone, nothing else. No one else can join after this.",
                style = ts(13, 500, TraceColors.Muted), textAlign = TextAlign.Center,
            )
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Not yet", Modifier.weight(1f), onClick = onNo)
                PrimaryButton("Yes, split", modifier = Modifier.weight(1.4f), onClick = onYes)
            }
        }
    }
}

private fun names(list: List<String>): String = when (list.size) {
    0 -> ""
    1 -> list[0]
    else -> list.dropLast(1).joinToString(", ") + " and " + list.last()
}

/* ---------------- a friend ---------------- */

/** "Join a split": clink with the payer's phone; the share lands here when they split. */
@Composable
fun JoinSplitScreen(onClose: () -> Unit) {
    val app = LocalContext.current.traceApp
    val avatar by app.prefs.avatar.collectAsStateWithLifecycle()
    if (avatar < 0) {
        AvatarPickerScreen(onDone = { app.prefs.setAvatar(it) }, onBack = onClose)
        return
    }
    val session = rememberSession()
    val ready = rememberClinkReady()
    val scope = rememberCoroutineScope()
    val currency by app.prefs.currency.collectAsStateWithLifecycle()
    var savedId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { ready.whenReady { session.startGuest(scope) } }
    fun close() { session.stop(); onClose() }
    BackHandler { close() }

    session.tick
    val state = session.guest?.state
    val payer = session.nearby.values.firstOrNull()
    val hostOf = when (state) { is SplitRound.Guest.State.Joined -> state.hostName to state.hostAvatar; is SplitRound.Guest.State.Done -> state.hostName to state.hostAvatar; else -> "" to 0 }
    val (trust, reason) = session.trustOf(session.payerEndpoint, hostOf.first, hostOf.second)
    var details by remember { mutableStateOf(false) }
    var checkOpen by remember { mutableStateOf(false) }
    // Something's off: open the check on its own, once.
    LaunchedEffect(trust == PeerTrust.Status.Check) { if (trust == PeerTrust.Status.Check) checkOpen = true }
    // Save once, the moment the share arrives from a phone that checked out. The clink is the yes.
    LaunchedEffect(state is SplitRound.Guest.State.Done, trust) {
        val s = state as? SplitRound.Guest.State.Done ?: return@LaunchedEffect
        if (savedId != null || trust == PeerTrust.Status.Check || trust == PeerTrust.Status.Checking) return@LaunchedEffect
        session.rememberPhones()
        val cat = Categories.all.value.firstOrNull { it.name.trim().equals(s.title.trim(), ignoreCase = true) } ?: Category.Food
        savedId = app.splits.saveOwed(s.note.ifBlank { s.title.ifBlank { cat.name } }, cat, s.total, s.people, s.share, s.hostName, s.hostAvatar)
    }

    val myAvatar = Avatars.safe(avatar)
    val glow = (state as? SplitRound.Guest.State.Done)?.let { Avatars.tint(it.hostAvatar) }
    Box(
        Modifier.fillMaxSize().background(TraceColors.Surface).let { m ->
            if (glow != null) m.border(3.dp, glow.copy(alpha = 0.8f), RoundedCornerShape(28.dp)) else m
        },
    ) {
        SplitBackdrop(warm = glow)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 12.dp, bottom = 18.dp)) {
            when (state) {
                is SplitRound.Guest.State.Done -> {
                    TableHeader("✓ Paired with ${state.hostName}", TraceColors.Positive, onClose = ::close)
                    ConnectionLog(session)
                    TableScene(
                        SeatInfo("me", myAvatar, "You", Money.whole(state.share, currency), ring = Color(0xFF5B8CFF)),
                        listOf(SeatInfo("payer", state.hostAvatar, state.hostName, "paid ${Money.whole(state.total, currency)}", ring = Avatars.tint(state.hostAvatar))),
                        emptyList(), Modifier.weight(1f), faceToFace = true, tableGlow = Avatars.tint(state.hostAvatar),
                    ) {
                        Text("You owe ${state.hostName}", style = ts(12, 500, TraceColors.Muted), maxLines = 1)
                        Text(Money.whole(state.share, currency), style = ts(32, 600, letterSpacing = -1f), maxLines = 1)
                        Text("of ${Money.whole(state.total, currency)}", style = ts(12, 500, TraceColors.Muted))
                    }
                    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (savedId == null) TrustLine(trust) { if (trust == PeerTrust.Status.Check) checkOpen = true else details = true }
                        else Text(
                            "${state.note.ifBlank { state.title.ifBlank { "Food" } }} · ${Money.whole(state.share, currency)} added to your spending. It stays in Splits until you pay ${state.hostName} back.",
                            style = ts(13, 500, TraceColors.Muted), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Undo", Modifier.weight(1f)) { savedId?.let { app.splits.undo(it) }; close() }
                            PrimaryButton("Done", modifier = Modifier.weight(1.4f), onClick = ::close)
                        }
                    }
                }
                is SplitRound.Guest.State.Joined -> {
                    TableHeader("✓ At ${state.hostName}'s table", TraceColors.Positive, onClose = ::close)
                    ConnectionLog(session)
                    TableScene(
                        SeatInfo("me", myAvatar, "You", "in"),
                        listOf(SeatInfo("payer", state.hostAvatar, state.hostName, "paid", badge = Badge.Paired)),
                        emptyList(), Modifier.weight(1f), faceToFace = true,
                    ) {
                        TableTag(state.title.ifBlank { "Bill" })
                        if (state.note.isNotBlank()) Text(state.note, style = ts(15, 700), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                        Text(Money.whole(state.total, currency), style = ts(28, 600, letterSpacing = -1f), maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                    }
                    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BillDetails(state, currency)
                        TrustLine(trust) { if (trust == PeerTrust.Status.Check) checkOpen = true else details = true }
                        Text(
                            "Your share arrives when ${state.hostName} splits. Keep this screen open.", style = ts(13, 500, TraceColors.Muted),
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                else -> {
                    TableHeader(if (payer == null) "Looking for phones…" else "Found ${payer.name}", onClose = ::close)
                    ConnectionLog(session)
                    TableScene(
                        SeatInfo("me", myAvatar, "You", ""), emptyList(), listOfNotNull(payer), Modifier.weight(1f), searching = true,
                    ) {
                        Text(if (payer == null) "Looking for the payer's phone…" else "${payer.name}'s phone is here", style = ts(14, 700), textAlign = TextAlign.Center)
                    }
                    Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!ReadyProblem(ready, session)) Hint(
                            if (payer == null) "Waiting for the payer" else "Clink with ${payer.name}",
                            if (payer == null) "Ask whoever paid to tap New split on their phone. They'll show up here." else "Tap your phone gently against ${payer.name}'s, like glasses.",
                        )
                        if (ready.problem != null || ready.locationOff) PrimaryButton("Try again") { ready.whenReady { session.startGuest(scope) } }
                    }
                }
            }
        }
    }
    if (details) DetailsSheet(hostOf.first, trust, session.splitsWith(session.payerEndpoint), session.payerCode) { details = false }
    if (checkOpen && trust == PeerTrust.Status.Check) {
        val two = session.otherAnswer != null
        CheckSheet(
            hostOf.first, reason, session.payerCode, noLabel = if (two) "Not this phone" else "Leave",
            onYes = { if (two) session.pickAnswer(keep = true) else session.payerEndpoint?.let(session::confirm); checkOpen = false },
            onNo = { checkOpen = false; if (two) session.pickAnswer(keep = false) else close() },
            onDismiss = { checkOpen = false },
        )
    }
}

/** What the friend just joined: the bill and who paid. */
@Composable
private fun BillDetails(state: SplitRound.Guest.State.Joined, currency: String) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface.copy(alpha = 0.85f))
            .border(1.5.dp, CardBorder, shape).padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        @Composable
        fun Line(label: String, last: Boolean = false, value: @Composable () -> Unit) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = ts(14, 500, TraceColors.Muted), modifier = Modifier.weight(1f))
                value()
            }
            if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(TraceColors.Border))
        }
        Line("Bill") { Text(Money.whole(state.total, currency), style = ts(14, 700)) }
        Line("Paid by", last = true) { Text(state.hostName, style = ts(14, 700)) }
    }
}

/* ---------------- avatar ---------------- */

/** Pick the drawing friends see when you clink. Asked once, before the first split; changeable in Settings. */
@Composable
fun AvatarPickerScreen(onDone: (Int) -> Unit, onBack: () -> Unit) {
    val app = LocalContext.current.traceApp
    var pick by rememberSaveable { mutableStateOf(Avatars.safe(app.prefs.avatar.value)) }
    val name = app.prefs.name.value.trim().substringBefore(' ').ifBlank { "You" }
    Box(Modifier.fillMaxSize().background(TraceColors.Surface)) {
        SplitBackdrop()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(TraceIcons.Back, "Back", onBack)
                Text("Your avatar", style = ts(16, 700), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(44.dp))
            }
            InkAvatar(pick, 108.dp, Modifier.padding(top = 26.dp), ring = Avatars.tint(pick))
            Text(name, style = ts(18, 700), modifier = Modifier.padding(top = 12.dp))
            Text(
                "Friends see this and your first name when you clink. No photo ever leaves your phone.",
                style = ts(13, 500, TraceColors.Muted), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp),
            )
            Spacer(Modifier.height(22.dp))
            (0 until Avatars.count).chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                    row.forEach { i ->
                        Box(
                            Modifier.size(66.dp).clip(CircleShape)
                                .border(if (i == pick) 3.dp else 0.dp, if (i == pick) Avatars.tint(i) else Color.Transparent, CircleShape)
                                .tap(label = "Avatar ${i + 1}") { pick = i }.padding(5.dp),
                            contentAlignment = Alignment.Center,
                        ) { InkAvatar(i, 56.dp) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            PrimaryButton("Save") { onDone(pick) }
        }
    }
}
