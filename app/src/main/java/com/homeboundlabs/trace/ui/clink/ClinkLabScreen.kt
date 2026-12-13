package com.homeboundlabs.trace.ui.clink

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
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
import androidx.compose.material3.Switch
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/**
 * Clink lab: a test bench for clink-to-split on two real phones. One phone is the payer, the
 * other joins. Knock them together to join, the payer taps Cheers, knock again to get the share.
 * Nothing here is saved; it only proves the sound and motion parts work in a real room.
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
    var busy by mutableStateOf(false)
        private set
    var bumps by mutableStateOf(0)
        private set
    var requireBump by mutableStateOf(true)
    var sensitivity by mutableStateOf(9f)
    val log = mutableStateListOf<String>()

    private val detector = BumpDetector()
    private val speak = Mutex()
    private var jobs: List<Job> = emptyList()

    fun startHost(total: Long, scope: CoroutineScope) {
        host = SplitRound.Host(Random.nextInt(), myName.ifBlank { "Payer" }, total, requireBump)
        role = Role.Host
        note("Bill started. Knock phones with each friend.")
        run(scope)
    }

    fun startGuest(scope: CoroutineScope) {
        guest = SplitRound.Guest(Random.nextInt(), myName.ifBlank { "Friend" })
        role = Role.Guest
        note("Ready. Knock phones with the payer.")
        run(scope)
    }

    fun cheers() {
        if (host?.cheers() == true) { tick++; note("Cheers! Each friend knocks once more.") }
    }

    fun remove(id: Int) { host?.remove(id); tick++ }

    /** Plays this phone's tune as if it had felt a knock, for testing with the phones on a table. */
    fun fakeBump(scope: CoroutineScope) = onBump(scope, SystemClock.elapsedRealtime())

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        role = Role.None; host = null; guest = null; log.clear(); bumps = 0
    }

    private fun run(scope: CoroutineScope) {
        jobs.forEach { it.cancel() }
        detector.threshold = sensitivity
        jobs = listOf(
            scope.launch {
                try {
                    io.listen().collect { onHeard(scope, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    note("Microphone stopped: ${e.message}")
                }
            },
            scope.launch {
                try {
                    io.bumps(detector).collect { onBump(scope, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    note("Motion sensor stopped: ${e.message}")
                }
            },
        )
        if (io.volumeTooLow()) note("Turn the media volume up so the other phone can hear.")
    }

    private fun onBump(scope: CoroutineScope, now: Long) {
        bumps++
        host?.let { it.requireBump = requireBump; it.onBump(now); note("Felt a clink") }
        guest?.let { g -> say(scope, g.onBump(), "Felt a clink, playing") }
    }

    private fun onHeard(scope: CoroutineScope, msg: ClinkMessage) {
        host?.let { h ->
            h.requireBump = requireBump
            val out = h.onHeard(msg, SystemClock.elapsedRealtime())
            if (out.note.isNotEmpty()) note(out.note)
            tick++
            out.reply?.let { say(scope, it, null) }
        }
        guest?.let { g ->
            val before = g.state
            val reply = g.onHeard(msg)
            tick++
            if (g.state != before) when (val s = g.state) {
                is SplitRound.Guest.State.Joined -> note("In ${s.hostName}'s bill. Wait for Cheers, then knock again.")
                is SplitRound.Guest.State.Done -> note("Share received from ${s.hostName}")
                else -> Unit
            }
            reply?.let { say(scope, it, null) }
        }
    }

    private fun say(scope: CoroutineScope, msg: ClinkMessage, why: String?) {
        scope.launch {
            speak.withLock {
                busy = true
                why?.let(::note)
                try {
                    io.play(msg)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    note("Speaker failed: ${e.message}")
                } finally {
                    busy = false
                }
            }
        }
    }

    private fun note(text: String) {
        log.add(0, text)
        while (log.size > 8) log.removeAt(log.size - 1)
    }
}

@Composable
fun ClinkLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.traceApp
    val currency = app.prefs.currency.value
    val lab = remember { ClinkLab(ClinkIo(context.applicationContext), app.prefs.name.value) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var micOk by remember { mutableStateOf(hasMic(context)) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micOk = it }
    DisposableEffect(Unit) { onDispose { lab.stop() } }

    Column(
        Modifier.fillMaxSize().background(TraceColors.Surface).statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ScreenHeader("Clink lab", onBack = { lab.stop(); onBack() })

        if (!micOk) {
            TCard {
                Text("Clinks travel as a short tune", style = ts(16, 700))
                Text(
                    "Trace listens with the microphone only while this screen is open, and the sound never leaves the phone.",
                    style = ts(13, 400, TraceColors.Muted),
                )
                PrimaryButton("Allow microphone") { askMic.launch(Manifest.permission.RECORD_AUDIO) }
            }
            return@Column
        }

        val tick = lab.tick // read so the screen redraws when the round changes
        when (lab.role) {
            ClinkLab.Role.None -> RolePicker(currency, onHost = { lab.startHost(it, scope) }, onGuest = { lab.startGuest(scope) })
            ClinkLab.Role.Host -> HostView(lab, currency, tick)
            ClinkLab.Role.Guest -> GuestView(lab, currency, tick)
        }

        if (lab.role != ClinkLab.Role.None) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("Play tune now", Modifier.weight(1f)) { lab.fakeBump(scope) }
                SecondaryButton("Start over", Modifier.weight(1f)) { lab.stop() }
            }
            Text(
                if (lab.busy) "Playing…" else "Listening · ${lab.bumps} clinks felt",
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
private fun HostView(lab: ClinkLab, currency: String, @Suppress("UNUSED_PARAMETER") tick: Int) {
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
                sub = when { !cheers -> "tap to remove"; s.done -> "got it"; else -> "knock to send" },
                onTap = if (!cheers) ({ lab.remove(s.guestId) }) else null,
            )
        }
    }
    when {
        !cheers -> PrimaryButton(
            if (h.seats.isEmpty()) "Cheers · needs a friend" else "Cheers 🥂 · lock ${h.people} of us",
            enabled = h.seats.isNotEmpty(),
        ) { lab.cheers() }
        h.allDone -> Text("All in! 🥂 Everyone has their share.", style = ts(16, 700, TraceColors.Positive), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        else -> Text("${h.seats.count { it.done }} of ${h.seats.size} have their share", style = ts(15, 700), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun GuestView(lab: ClinkLab, currency: String, @Suppress("UNUSED_PARAMETER") tick: Int) {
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
                Text("${Money.whole(s.total, currency)} · your share comes at Cheers", style = ts(13, 500, TraceColors.Muted))
                Text("${currency} · · ·", style = ts(40, 700, TraceColors.Faint), modifier = Modifier.blur(8.dp))
                Text("When ${s.hostName} taps Cheers, knock again.", style = ts(13, 400, TraceColors.Muted))
            }
            is SplitRound.Guest.State.Done -> {
                Text("Cheers! 🥂", style = ts(26, 700))
                Text("You owe ${s.hostName}", style = ts(14, 600, TraceColors.Muted))
                Text(Money.whole(s.share, currency), style = ts(48, 700, letterSpacing = -1.5f))
                Text("${Money.whole(s.total, currency)} split ${s.people} ways · not saved (lab)", style = ts(13, 500, TraceColors.Muted))
            }
        }
    }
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
            listOf("Gentle" to 6f, "Normal" to 9f, "Firm" to 13f).forEach { (label, v) ->
                ChoiceChip(label, lab.sensitivity == v) { lab.sensitivity = v }
            }
        }
        Text("Applies when you start a bill or join.", style = ts(12, 400, TraceColors.Muted))
    }
}

private val PEOPLE = listOf(Color(0xFF2F6BFF), Color(0xFF12A35A), Color(0xFFFF6A2E), Color(0xFF7C4DDB), Color(0xFFD9467A))

private fun hasMic(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
