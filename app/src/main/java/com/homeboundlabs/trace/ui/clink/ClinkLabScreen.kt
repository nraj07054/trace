package com.homeboundlabs.trace.ui.clink

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.Intent
import android.location.LocationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.os.Build
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import android.provider.Settings
import androidx.core.location.LocationManagerCompat
import android.util.Log
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.homeboundlabs.trace.clink.BumpDetector
import com.homeboundlabs.trace.clink.ClinkIo
import com.homeboundlabs.trace.clink.ClinkMessage
import com.homeboundlabs.trace.clink.SplitRound
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.ChoiceChip
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.ScreenHeader
import com.homeboundlabs.trace.ui.components.SecondaryButton
import com.homeboundlabs.trace.ui.components.TCard
import com.homeboundlabs.trace.ui.components.TextInput
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Clink lab: a test bench for clink-to-split on two real phones. One phone is the payer, the
 * other joins. Knock them together to join, then the payer taps Split and every friend's phone gets
 * their share at once. (Knocking again still re-sends a share, in case one went missing.)
 * A soft piano note plays on both phones only when a clink really connects two Trace apps; the
 * bill itself travels over Google Nearby, encrypted.
 * Nothing here is saved.
 */
class ClinkLab(private val io: ClinkIo, private val myName: String) {
    enum class Role { None, Host, Guest }

    var role by mutableStateOf(Role.None)
        private set
    var host by mutableStateOf<SplitRound.Host?>(null)
        private set
    var guest by mutableStateOf<SplitRound.Guest?>(null)
        private set
    /** Bumped on every change to the round, so Compose redraws (the round objects are plain classes). */
    var tick by mutableStateOf(0)
        private set
    var peers by mutableStateOf(0)
        private set
    var bumps by mutableStateOf(0)
        private set
    var requireBump by mutableStateOf(true)
    var sensitivity by mutableStateOf(BumpDetector.LIGHT)
    val log = mutableStateListOf<String>()

    private val detector = BumpDetector()
    private var jobs: List<Job> = emptyList()
    /** Payer side: which connection each friend's Join came from, so late replies reach them. */
    private val endpointOf = HashMap<Int, String>()
    /** Payer side: friends already sent their share once (so a resend doesn't chime again). */
    private val sentShare = HashSet<Int>()
    /** Friend side: the code of the connection to the payer, shown once joined. */
    var payerCode by mutableStateOf<String?>(null)
        private set

    /** The connection code for a seated friend, as both phones show it. */
    fun codeFor(guestId: Int): String? = endpointOf[guestId]?.let(io::codeFor)

    init {
        io.onMessage = { from, msg -> onHeard(from, msg) }
        io.onPeers = { n ->
            if (n > peers) note(if (role == Role.Host) "A friend's phone is nearby" else "Found the payer's phone")
            peers = n
        }
        io.onProblem = { note(it) }
        io.onSendFailed = {
            note(if (role == Role.Guest) "That clink didn't reach the payer's phone. Knock again." else "A message didn't reach a friend's phone. They can knock again.")
        }
    }

    fun startHost(total: Long, scope: CoroutineScope) {
        host = SplitRound.Host(Random.nextInt(), myName.ifBlank { "Payer" }, total, requireBump)
        role = Role.Host
        note("Bill started. Knock phones with each friend.")
        io.startHost()
        run(scope)
    }

    fun startGuest(scope: CoroutineScope) {
        guest = SplitRound.Guest(Random.nextInt(), myName.ifBlank { "Friend" })
        role = Role.Guest
        note("Looking for the payer's phone…")
        io.startGuest()
        run(scope)
    }

    fun cheers() {
        val h = host ?: return
        if (!h.cheers()) return
        // Send every friend their share right away, over the connection their Join came on.
        var sent = 0
        h.shares().forEach { share ->
            val to = endpointOf[share.guestId] ?: return@forEach
            io.send(to, share)
            sentShare += share.guestId
            sent++
        }
        if (sent > 0) io.chime()
        note(if (sent == h.seats.size) "Split! Sent everyone their share." else "Split! Sent $sent of ${h.seats.size}; the rest can knock again.")
        tick++
    }

    fun remove(id: Int) { host?.remove(id); tick++ }

    /** Acts as if this phone felt a knock, for testing with the phones on a table. */
    fun fakeBump() = onBump(SystemClock.elapsedRealtime())

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        io.stop()
        role = Role.None; host = null; guest = null; log.clear(); bumps = 0; peers = 0
        endpointOf.clear(); sentShare.clear(); payerCode = null
    }

    private fun run(scope: CoroutineScope) {
        jobs.forEach { it.cancel() }
        detector.threshold = sensitivity
        jobs = listOf(
            scope.launch {
                try {
                    io.bumps(detector).collect { onBump(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    note("Motion sensor stopped: ${e.message}")
                }
            },
        )
    }

    private fun onBump(now: Long) {
        bumps++
        host?.let { h ->
            h.requireBump = requireBump
            note("Felt a clink")
            // Friends whose Join landed a moment before this phone felt the knock.
            val before = h.seats.size
            h.onBump(now).forEach { out ->
                if (out.note.isNotEmpty()) note(out.note)
                val seat = out.reply as? ClinkMessage.Seat ?: return@forEach
                endpointOf[seat.guestId]?.let { io.send(it, seat) }
            }
            if (h.seats.size > before) io.chime() // someone new was seated
            tick++
        }
        guest?.let { g ->
            val sent = io.sendAll(g.onBump())
            note(if (sent == 0) "Felt a clink, but no payer's phone is connected yet" else "Felt a clink, sent")
        }
    }

    private fun onHeard(from: String, msg: ClinkMessage) {
        host?.let { h ->
            h.requireBump = requireBump
            when (msg) {
                is ClinkMessage.Join -> endpointOf[msg.guestId] = from
                is ClinkMessage.Ready -> endpointOf[msg.guestId] = from
                is ClinkMessage.Ack -> endpointOf[msg.guestId] = from
                else -> Unit
            }
            val seatsBefore = h.seats.size
            val out = h.onHeard(msg, SystemClock.elapsedRealtime())
            if (out.note.isNotEmpty()) note(out.note)
            tick++
            out.reply?.let { io.send(from, it) }
            // Chime only when something really happened, the same moment the friend's phone chimes:
            // a new seat, or a share sent for the first time. Re-seats and repeats stay quiet.
            val firstShare = (out.reply as? ClinkMessage.Share)?.let { sentShare.add(it.guestId) } == true
            if (h.seats.size > seatsBefore || firstShare) io.chime()
        }
        guest?.let { g ->
            val before = g.state
            val reply = g.onHeard(msg)
            tick++
            if (g.state != before) {
                io.chime() // joined or got the share: the clink connected
                payerCode = io.codeFor(from)
            }
            if (g.state != before) when (val s = g.state) {
                is SplitRound.Guest.State.Joined -> note("In ${s.hostName}'s bill. Your share arrives when ${s.hostName} taps Split.")
                is SplitRound.Guest.State.Done -> note("Share received from ${s.hostName}")
                else -> Unit
            }
            reply?.let { io.send(from, it) }
        }
    }

    private fun note(text: String) {
        Log.i("ClinkLab", "[${role}] $text") // test builds only: lets adb logcat show what happened
        log.add(0, text)
        while (log.size > 8) log.removeAt(log.size - 1)
    }
}

@Composable
fun ClinkLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.traceApp
    val currency = app.prefs.currency.value
    val io = remember { ClinkIo(context.applicationContext) }
    val lab = remember { ClinkLab(io, app.prefs.name.value) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var nearbyOk by remember { mutableStateOf(hasNearby(context)) }
    val askNearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { nearbyOk = hasNearby(context) }
    var locationRefused by remember { mutableStateOf(false) }
    var locationOff by remember { mutableStateOf(false) }
    var bluetoothOff by remember { mutableStateOf(false) }
    // Start the bill or Join: first get the phone ready, one system pop-up at a time, then start.
    // Google Nearby needs, on both phones: location allowed, the Location switch on, and Bluetooth on.
    var pendingStart by remember { mutableStateOf<(() -> Unit)?>(null) }
    val next = remember { mutableStateOf({}) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locationRefused = !hasLocation(context)
        if (!locationRefused) next.value()
    }
    val turnOnLocation = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        locationOff = !locationOn(context)
        if (!locationOff) next.value()
    }
    val turnOnBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        bluetoothOff = !bluetoothOn(context)
        if (!bluetoothOff) next.value()
    }
    next.value = {
        when {
            !hasLocation(context) ->
                askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            !locationOn(context) -> {
                // Google's "Turn on location" pop-up; if it can't be shown, the card below links to Settings.
                val request = LocationSettingsRequest.Builder()
                    .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10_000).build())
                    .build()
                LocationServices.getSettingsClient(context).checkLocationSettings(request)
                    .addOnSuccessListener { locationOff = !locationOn(context); if (!locationOff) next.value() }
                    .addOnFailureListener { e ->
                        if (e is ResolvableApiException) turnOnLocation.launch(IntentSenderRequest.Builder(e.resolution).build())
                        else locationOff = true
                    }
            }
            !bluetoothOn(context) -> turnOnBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> {
                locationRefused = false; locationOff = false; bluetoothOff = false
                pendingStart?.invoke()
                pendingStart = null
            }
        }
    }
    fun whenReady(start: () -> Unit) {
        pendingStart = start
        next.value()
    }
    DisposableEffect(Unit) { onDispose { lab.stop(); io.release() } }
    BackHandler(enabled = lab.role != ClinkLab.Role.None) { lab.stop() }
    // Knocking tilts the phone; turning the screen would restart it and lose the bill, so hold portrait here.
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (before != null) activity.requestedOrientation = before }
    }

    Column(
        Modifier.fillMaxSize().background(TraceColors.Surface).statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Back steps out of a bill to the "I paid / I'm joining" choice first, then leaves the lab.
        ScreenHeader("Clink lab", onBack = { if (lab.role != ClinkLab.Role.None) lab.stop() else onBack() })

        if (!nearbyOk) {
            TCard {
                Text("Clinks travel between the phones", style = ts(16, 700))
                Text(
                    "Trace uses Nearby devices (Bluetooth and Wi-Fi between the phones) only while this screen is open. " +
                        "The bill is encrypted and never goes on the internet.",
                    style = ts(13, 400, TraceColors.Muted),
                )
                PrimaryButton("Allow nearby devices") { askNearby.launch(nearbyPermissions()) }
            }
            return@Column
        }

        when (lab.role) {
            ClinkLab.Role.None -> {
                RolePicker(
                    currency,
                    onHost = { total -> whenReady { lab.startHost(total, scope) } },
                    onGuest = { whenReady { lab.startGuest(scope) } },
                )
                if (locationOff) TCard {
                    Text("Turn on Location", style = ts(16, 700))
                    Text(
                        "The phone's Location switch is off, so Google Nearby can't find other phones. " +
                            "Turn it on, come back, and tap your button again. Trace never reads where you are.",
                        style = ts(13, 400, TraceColors.Muted),
                    )
                    PrimaryButton("Open Location settings") {
                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    }
                }
                if (bluetoothOff) Text(
                    "Clink needs Bluetooth on to reach the other phone. Tap your button again and choose Allow.",
                    style = ts(13, 500, TraceColors.Negative),
                )
                if (locationRefused) Text(
                    "Clink needs precise location, because Google Nearby won't find phones without it. Trace never reads where you are.",
                    style = ts(13, 500, TraceColors.Negative),
                )
            }
            ClinkLab.Role.Host -> HostView(lab, currency)
            ClinkLab.Role.Guest -> GuestView(lab, currency)
        }

        if (lab.role != ClinkLab.Role.None) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("Pretend to knock", Modifier.weight(1f)) { lab.fakeBump() }
                SecondaryButton("Start over", Modifier.weight(1f)) { lab.stop() }
            }
            Text(
                "Nearby · ${lab.peers} ${if (lab.peers == 1) "phone" else "phones"} connected · ${lab.bumps} clinks felt",
                style = ts(12, 600, TraceColors.Muted),
            )
            TCard {
                Text("What happened", style = ts(13, 700, TraceColors.Muted))
                if (lab.log.isEmpty()) Text("Nothing yet", style = ts(13, 400, TraceColors.Faint))
                lab.log.forEachIndexed { i, line -> Text(line, style = ts(13, if (i == 0) 700 else 400, if (i == 0) TraceColors.Ink else TraceColors.Muted)) }
            }
        }

        TestOptions(lab)
        Spacer(Modifier.navigationBarsPadding().height(40.dp))
    }
}

@Composable
private fun RolePicker(currency: String, onHost: (Long) -> Unit, onGuest: () -> Unit) {
    var amount by remember { mutableStateOf("") }
    Text("Try it with two phones, both on this screen.", style = ts(14, 500, TraceColors.Muted))
    Text("Both phones ask for location once (choose Precise): Google Nearby needs it to find each other. Trace never reads where you are.", style = ts(12, 400, TraceColors.Muted))
    TCard {
        Text("I paid", style = ts(17, 700))
        Text("Enter the bill, then knock phones with each friend.", style = ts(13, 400, TraceColors.Muted))
        TextInput(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, "Bill amount, $currency", keyboardType = KeyboardType.Decimal)
        val minor = Money.parseMinor(amount)
        PrimaryButton("Start the bill", enabled = minor > 0) { onHost(minor) }
    }
    TCard {
        Text("I'm joining", style = ts(17, 700))
        Text("Knock your phone against the payer's.", style = ts(13, 400, TraceColors.Muted))
        SecondaryButton("Join a bill", Modifier.fillMaxWidth(), onClick = onGuest)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostView(lab: ClinkLab, currency: String) {
    // The round is a plain object; reading the tick here is what makes this view redraw when it changes.
    // (Passing the tick in as an unused parameter didn't work: Compose skips redraws for unused parameters.)
    lab.tick
    val h = lab.host ?: return
    val cheers = h.phase == SplitRound.Host.Phase.Cheers
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(Money.whole(h.total, currency), style = ts(40, 700, letterSpacing = -1.5f))
        Text(
            if (h.seats.isEmpty()) "just you so far" else "${Money.whole(h.share, currency)} each · ${h.people} of you",
            style = ts(14, 500, TraceColors.Muted),
        )
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Person("You", TraceColors.Accent, inFocus = true, sub = null)
        h.seats.forEachIndexed { i, s ->
            Person(
                s.name, PEOPLE[i % PEOPLE.size], inFocus = !cheers || s.done,
                sub = listOfNotNull(
                    lab.codeFor(s.guestId)?.let { "code $it" },
                    when { !cheers -> "tap to remove"; s.done -> "got it"; else -> "sent, waiting" },
                ).joinToString(" · "),
                onTap = if (!cheers) ({ lab.remove(s.guestId) }) else null,
            )
        }
    }
    // Only the payer confirms; friends' phones just receive their share.
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        containerColor = TraceColors.Sheet,
        title = { Text("Split ${Money.whole(h.total, currency)}?", style = ts(18, 800)) },
        text = {
            Text(
                "Between you and ${h.seats.joinToString { it.name }}: ${Money.whole(h.share, currency)} each. " +
                    "No one else can join after this.",
                style = ts(14, 500, TraceColors.Muted),
            )
        },
        confirmButton = { TextButton(onClick = { confirm = false; lab.cheers() }) { Text("Yes, split", style = ts(14, 700)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Not yet", style = ts(14, 700, TraceColors.Muted)) } },
    )
    when {
        !cheers -> PrimaryButton(
            if (h.seats.isEmpty()) "Split · knock a friend first" else "Split between ${h.people} 🥂",
            enabled = h.seats.isNotEmpty(),
        ) { confirm = true }
        h.allDone -> Text("All in! 🥂 Everyone has their share.", style = ts(16, 700, TraceColors.Positive), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        else -> Text("${h.seats.count { it.done }} of ${h.seats.size} have their share", style = ts(15, 700), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun GuestView(lab: ClinkLab, currency: String) {
    lab.tick // redraw when the round changes, as in HostView
    val g = lab.guest ?: return
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (val s = g.state) {
            SplitRound.Guest.State.Idle -> {
                Person("You", PEOPLE[0], inFocus = false, sub = null, size = 120.dp)
                Text("Knock phones with the payer", style = ts(18, 700))
            }
            is SplitRound.Guest.State.Joined -> {
                Person(s.hostName, TraceColors.Accent, inFocus = true, sub = null, size = 96.dp)
                Text("You're in ${s.hostName}'s bill", style = ts(18, 700))
                CodeCheck(lab.payerCode, s.hostName)
                Text("${Money.whole(s.total, currency)} · your share comes when they split", style = ts(13, 500, TraceColors.Muted))
                Text("${currency} · · ·", style = ts(40, 700, TraceColors.Faint), modifier = Modifier.blur(8.dp))
                Text("When ${s.hostName} taps Split, your share appears here.", style = ts(13, 400, TraceColors.Muted))
            }
            is SplitRound.Guest.State.Done -> {
                Text("Cheers! 🥂", style = ts(26, 700))
                CodeCheck(lab.payerCode, s.hostName)
                Text("You owe ${s.hostName}", style = ts(14, 600, TraceColors.Muted))
                Text(Money.whole(s.share, currency), style = ts(48, 700, letterSpacing = -1.5f))
                Text("${Money.whole(s.total, currency)} split ${s.people} ways · not saved (lab)", style = ts(13, 500, TraceColors.Muted))
            }
        }
    }
}

/** The connection code, so both people can see their phones are talking to each other. */
@Composable
private fun CodeCheck(code: String?, hostName: String) {
    if (code == null) return
    Text("Code $code · $hostName's phone shows the same under your name", style = ts(12, 600, TraceColors.Muted), textAlign = TextAlign.Center)
}

/** A soft round person, blurred until they're "in focus" (joined or paid), like the Split mockup. */
@Composable
private fun Person(name: String, color: Color, inFocus: Boolean, sub: String?, size: Dp = 64.dp, onTap: (() -> Unit)? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(size).let { if (onTap != null) it.clip(CircleShape).tap(label = "Remove $name", onClick = onTap) else it },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(size).blur(if (inFocus) 3.dp else 10.dp).alpha(if (inFocus) 1f else 0.6f).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(color.copy(alpha = 0.18f), color.copy(alpha = 0.45f)))),
            )
            Text(name.take(1).uppercase(), style = ts((size.value * 0.36f).toInt(), 800, color), modifier = Modifier.alpha(if (inFocus) 1f else 0.6f))
        }
        Text(name, style = ts(12, 700), maxLines = 1)
        sub?.let { Text(it, style = ts(11, 500, TraceColors.Muted)) }
    }
}

@Composable
private fun TestOptions(lab: ClinkLab) {
    TCard {
        Text("Test options", style = ts(13, 700, TraceColors.Muted))
        Row(
            Modifier.fillMaxWidth().tap(role = Role.Switch) { lab.requireBump = !lab.requireBump },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Payer must feel the clink too", style = ts(14, 700))
                Text("Stops a phone across the room from joining. Turn off to test on a table.", style = ts(12, 400, TraceColors.Muted))
            }
            Switch(
                checked = lab.requireBump, onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedTrackColor = TraceColors.SwitchOn, checkedThumbColor = TraceColors.SwitchThumb),
            )
        }
        Text("Knock sensitivity", style = ts(14, 700))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Very light" to BumpDetector.VERY_LIGHT, "Light" to BumpDetector.LIGHT, "Firm" to BumpDetector.FIRM).forEach { (label, v) ->
                ChoiceChip(label, lab.sensitivity == v) { lab.sensitivity = v }
            }
        }
        Text("Applies when you start a bill or join.", style = ts(12, 400, TraceColors.Muted))
    }
}

private val PEOPLE = listOf(Color(0xFF2F6BFF), Color(0xFF12A35A), Color(0xFFFF6A2E), Color(0xFF7C4DDB), Color(0xFFD9467A))

/** What Google Nearby needs on this Android version. Location only on Android 12L and older. */
private fun nearbyPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_ADVERTISE); add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    else add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Whether Bluetooth is on. */
private fun bluetoothOn(context: Context) =
    context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled ?: false

/** The phone-wide Location switch (separate from Trace's permission). */
private fun locationOn(context: Context) =
    context.getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) ?: true

/** Nearby's discovery insists on precise location (error 8036 without it). */
private fun hasLocation(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun hasNearby(context: Context) = nearbyPermissions().all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}
