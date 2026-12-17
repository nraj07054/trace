package com.homeboundlabs.trace.ui.split

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.homeboundlabs.trace.clink.BumpDetector
import com.homeboundlabs.trace.clink.ClinkIo
import com.homeboundlabs.trace.clink.ClinkMessage
import com.homeboundlabs.trace.clink.KnownPhones
import com.homeboundlabs.trace.clink.PeerTrust
import com.homeboundlabs.trace.clink.SplitRound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Someone whose phone is connected: their first name and the avatar they picked. */
data class Peer(val id: Int, val name: String, val avatar: Int)

/**
 * One split in progress, on either phone. The payer's phone ([startHost]) holds the bill and seats
 * friends who clink; a friend's phone ([startGuest]) clinks to join and then receives its share.
 * Phones say hello as soon as they connect, so each screen can show who's nearby before anyone
 * clinks. Only a clink adds someone to the bill. Everything travels over Google Nearby, encrypted.
 */
class SplitSession(
    private val io: ClinkIo,
    private val me: String,
    private val myAvatar: Int,
    /** This phone's key; null if the phone can't make one (then it sends no proof and others see a check). */
    private val identity: PeerTrust.Identity? = null,
    private val known: KnownPhones? = null,
) {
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
    /** Phones connected right now, by connection. On the payer's phone these are friends; on a friend's, the payer. */
    val nearby = mutableStateMapOf<String, Peer>()
    /** The last friend seated, for a moment's "Rahul joined". */
    var lastJoined by mutableStateOf<String?>(null)
        private set
    /** Something went wrong, in plain words. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** Preview builds: the last few Nearby and clink events, newest first, to see where a pairing stops. */
    val log = mutableStateListOf<String>()
    private val logStart = SystemClock.elapsedRealtime()
    private fun trace(s: String) {
        log.add(0, "%5.1f  %s".format((SystemClock.elapsedRealtime() - logStart) / 1000.0, s))
        while (log.size > 14) log.removeAt(log.size - 1)
    }

    private val detector = BumpDetector()
    private var job: Job? = null
    /** Payer side: which connection each seated friend is on, so replies reach them. */
    private val endpointOf = HashMap<Int, String>()
    /** Payer side: the key of the phone each friend asked from, so only that phone can come back for the seat. */
    private val keyOf = HashMap<Int, String?>()
    private val sentShare = HashSet<Int>()
    private var lastBumpAt = -10_000L
    /** What this phone shows others in its hello: a random id, never the secret id it joins a bill with. */
    private val helloId = Random.nextInt(1, Int.MAX_VALUE)
    /** Friend side: the payer's phone this one is seated with, and the phones its last clink went to.
     *  A bill or share is only taken from these, so a phone that merely connected can't put one here. */
    private var payerEp: String? = null
    private val clinkedTo = HashSet<String>()
    private var clinkedAt = -10_000L
    private var scope: CoroutineScope? = null

    // ---- checking phones (see PeerTrust) ----
    /** Key fingerprint of each connection whose proof checked out; [badProof] for ones whose didn't. */
    private val proven = HashMap<String, String>()
    private val badProof = HashSet<String>()
    private val connectedAt = HashMap<String, Long>()
    /** Connections the person looked at and said "it matches". */
    private val confirmed = HashSet<String>()
    /** Friend side: a second phone that answered the same clink with another bill, and its Seat. */
    var otherAnswer by mutableStateOf<Pair<String, ClinkMessage.Seat>?>(null)
        private set

    init {
        io.onMessage = { from, msg -> onHeard(from, msg) }
        io.onConnected = { ep ->
            problem = null
            connectedAt[ep] = SystemClock.elapsedRealtime()
            io.send(ep, ClinkMessage.Hello(helloId, me, myAvatar))
            sendProof(ep)
            // A phone whose proof never comes turns from "checking" to "check" after a moment.
            scope?.launch { delay(PROOF_WAIT_MS + 100); tick++ }
            // The first messages on a new connection can be lost while Nearby settles the link, so say
            // hello again until the other phone answers.
            scope?.launch {
                repeat(HELLO_TRIES) {
                    delay(HELLO_RETRY_MS)
                    if (!io.isConnected(ep) || ep in nearby) return@launch
                    trace("no hello from ${ep.takeLast(4)} yet, saying it again")
                    io.send(ep, ClinkMessage.Hello(helloId, me, myAvatar))
                    if (ep !in proven && ep !in badProof) sendProof(ep)
                }
            }
            // Still no hello back: the other phone can't read this one's messages, almost always
            // because the two phones have different Trace Preview builds.
            scope?.launch {
                delay(HELLO_WAIT_MS)
                if (io.isConnected(ep) && ep !in nearby) {
                    problem = "Found a phone, but it isn't answering. Install the same Trace Preview build on both phones, then try again."
                    tick++
                }
            }
        }
        io.onGone = { ep ->
            nearby.remove(ep)
            proven.remove(ep); badProof.remove(ep); connectedAt.remove(ep); confirmed.remove(ep)
            if (otherAnswer?.first == ep) otherAnswer = null
            if (endpointOf.values.remove(ep)) tick++
            if (ep == payerEp) {
                payerEp = null
                if (guest?.state is SplitRound.Guest.State.Joined) problem = "Lost the payer's phone. Clink with them again to get your share."
                tick++
            }
        }
        io.onProblem = { problem = it; trace("problem: $it") }
        io.onTrace = ::trace
        io.onSendFailed = send@{
            // Hellos go out on every connection and can fail quietly; only speak up about a clink the person just made.
            if (SystemClock.elapsedRealtime() - lastBumpAt > 4_000) return@send
            problem = if (role == Role.Guest) "That clink didn't reach the payer's phone. Clink again." else "A friend's phone missed a message. They can clink again."
        }
    }

    private fun sendProof(ep: String) {
        val id = identity ?: return
        val token = io.tokenFor(ep) ?: return
        runCatching { io.send(ep, ClinkMessage.Proof(id.publicKey, id.sign(token))) }
    }

    /** What this phone can say about the phone on connection [ep], whose person goes by [name] and [avatar]. */
    fun trustOf(ep: String?, name: String, avatar: Int): Pair<PeerTrust.Status, PeerTrust.Reason?> {
        tick
        ep ?: return PeerTrust.Status.Checking to null
        if (role == Role.Guest && otherAnswer != null) return PeerTrust.Status.Check to PeerTrust.Reason.TwoAnswers
        val fp = proven[ep]
        val knownBefore = fp?.let { known?.get(it) } != null
        val verdict = when {
            fp == null && ep !in badProof && SystemClock.elapsedRealtime() - (connectedAt[ep] ?: 0L) < PROOF_WAIT_MS -> PeerTrust.Status.Checking to null
            fp == null -> PeerTrust.Status.Check to PeerTrust.Reason.NoProof
            knownBefore -> PeerTrust.Status.Known to null
            known?.lookalike(fp, name, avatar) == true -> PeerTrust.Status.Check to PeerTrust.Reason.NewPhone
            else -> PeerTrust.Status.Verified to null
        }
        // Once the person has compared codes and said it matches, a check counts as verified.
        return if (verdict.first == PeerTrust.Status.Check && ep in confirmed) PeerTrust.Status.Verified to null else verdict
    }

    /** How many times this phone has split with the phone on [ep], or 0. */
    fun splitsWith(ep: String?): Int = ep?.let(proven::get)?.let { known?.get(it)?.splits } ?: 0

    /** The payer looked at a friend's code (or a friend at the payer's) and said it matches. */
    fun confirm(ep: String) { confirmed += ep; tick++ }

    /** Payer side: the connection a seated friend is on. */
    fun endpointFor(guestId: Int): String? = endpointOf[guestId]

    /** Friend side: the payer's connection. */
    val payerEndpoint: String? get() { tick; return payerEp }

    /** Friend side, after two phones answered one clink: keep the first ([keep] true) or take the other. */
    fun pickAnswer(keep: Boolean) {
        val (otherEp, otherSeat) = otherAnswer ?: return
        val g = guest ?: return
        otherAnswer = null
        if (keep) {
            payerEp?.let(::confirm)
            // Give the other phone its chair back, without telling it which bill this phone is at.
            io.send(otherEp, ClinkMessage.Ready(otherSeat.roundId xor 1, g.guestId))
        } else {
            val wrong = payerEp
            val wrongRound = when (val st = g.state) { is SplitRound.Guest.State.Joined -> st.roundId; is SplitRound.Guest.State.Done -> st.roundId; else -> null }
            g.reset()
            g.onHeard(otherSeat)
            payerEp = otherEp
            payerCode = io.codeFor(otherEp)
            confirm(otherEp)
            if (wrong != null && wrongRound != null) io.send(wrong, ClinkMessage.Ready(wrongRound xor 1, g.guestId))
        }
        tick++
    }

    /** Both sides, once the split is through: remember the phones so next time they show as known. */
    fun rememberPhones() {
        host?.seats?.forEach { s -> endpointOf[s.guestId]?.let(proven::get)?.let { known?.remember(it, s.name, s.avatar) } }
        (guest?.state as? SplitRound.Guest.State.Done)?.let { d -> payerEp?.let(proven::get)?.let { known?.remember(it, d.hostName, d.hostAvatar) } }
    }

    fun startHost(total: Long, title: String, note: String, scope: CoroutineScope) {
        host = SplitRound.Host(Random.nextInt(), me.ifBlank { "Payer" }, total, requireBump = true, hostAvatar = myAvatar, title = title, note = note)
        role = Role.Host
        io.startHost()
        listen(scope)
    }

    fun startGuest(scope: CoroutineScope) {
        guest = SplitRound.Guest(Random.nextInt(1, Int.MAX_VALUE), me.ifBlank { "Friend" }, myAvatar)
        role = Role.Guest
        io.startGuest()
        listen(scope)
    }

    /**
     * The match code of the encrypted connection to a seated friend (payer side). Nearby derives it
     * from the connection's key exchange, so both phones show the same digits only if they are really
     * connected to each other, with nobody in between.
     */
    fun codeFor(guestId: Int): String? = endpointOf[guestId]?.let(io::codeFor)

    /** Friend side: the match code of the connection to the payer who seated this phone. */
    var payerCode by mutableStateOf<String?>(null)
        private set

    /** Seated friends with their avatars, in the order they clinked. */
    val seats: List<SplitRound.Host.Seat> get() { tick; return host?.seats?.toList().orEmpty() }

    /** Payer side: people connected but not at the table yet. */
    val waiting: List<Peer> get() {
        val seated = host?.seats?.mapNotNull { endpointOf[it.guestId] }.orEmpty().toSet()
        return nearby.filterKeys { it !in seated }.values.sortedBy { it.id }
    }

    /** Payer side: friends whose clink reached this phone but this phone didn't feel it. Tap Add to seat them. */
    val asking: List<Peer> get() {
        tick
        val h = host ?: return emptyList()
        return h.asking(SystemClock.elapsedRealtime())
            .filter { j -> endpointOf[j.guestId]?.let(io::isConnected) == true }
            .map { Peer(it.guestId, it.name.ifBlank { "Friend" }, it.avatar) }
    }

    /** Payer side: seat a friend from [asking]. */
    fun admit(guestId: Int) {
        val h = host ?: return
        val before = h.seats.size
        val out = h.admit(guestId) ?: return
        (out.reply as? ClinkMessage.Seat)?.let { seat -> endpointOf[seat.guestId]?.let { io.send(it, seat) } }
        afterSeating(h, before)
    }

    /** The payer confirmed: lock the table and send every friend their share. Returns false if there was nothing to split. */
    fun split(): Boolean {
        val h = host ?: return false
        if (!h.cheers()) return false
        h.shares().forEach { share ->
            endpointOf[share.guestId]?.let { io.send(it, share); sentShare += share.guestId }
        }
        io.chime()
        tick++
        return true
    }

    fun stop() {
        job?.cancel(); job = null
        io.stop()
        role = Role.None; host = null; guest = null
        nearby.clear(); endpointOf.clear(); keyOf.clear(); sentShare.clear(); lastJoined = null; problem = null; payerCode = null
        payerEp = null; clinkedTo.clear()
        proven.clear(); badProof.clear(); connectedAt.clear(); confirmed.clear(); otherAnswer = null
    }

    private fun listen(scope: CoroutineScope) {
        job?.cancel()
        this.scope = scope
        detector.threshold = BumpDetector.LIGHT
        job = scope.launch { io.bumps(detector).collect { onBump(it) } }
    }

    private fun onBump(now: Long) {
        lastBumpAt = SystemClock.elapsedRealtime()
        trace("felt a clink, jolt %.1f (${io.peerCount} connected, ${nearby.size} said hello)".format(io.lastHitJolt))
        host?.let { h ->
            val before = h.seats.size
            h.onBump(now).forEach { out ->
                (out.reply as? ClinkMessage.Seat)?.let { seat -> endpointOf[seat.guestId]?.let { io.send(it, seat) } }
            }
            afterSeating(h, before)
            // Tell friends' phones not seated yet, so one that felt only a light tap can still join.
            if (h.phase == SplitRound.Host.Phase.Joining) {
                val seated = h.seats.mapNotNull { endpointOf[it.guestId] }.toSet()
                io.endpoints.filter { it !in seated }.forEach { io.send(it, ClinkMessage.Knock) }
            }
        }
        guest?.let { joinOrReady(it, null) }
    }

    /** Friend side: this phone's clink. [only] limits it to one payer's phone (a clink that payer felt). */
    private fun joinOrReady(g: SplitRound.Guest, only: String?) {
        run {
            // Once seated, a clink only talks to that payer's phone, while it is still connected.
            val to = only?.let(::listOf) ?: payerEp?.takeIf(io::isConnected)?.let(::listOf) ?: io.endpoints
            if (to.isEmpty()) { problem = "No payer's phone is connected yet. Keep both phones on this screen."; return }
            val msg = g.onBump()
            to.forEach { io.send(it, msg) }
            clinkedTo.clear(); clinkedTo += to; clinkedAt = SystemClock.elapsedRealtime()
            if (msg is ClinkMessage.Join) {
                val at = clinkedAt
                scope?.launch {
                    delay(SplitRound.BUMP_WINDOW_MS + 1_500)
                    if (clinkedAt == at && guest?.state == SplitRound.Guest.State.Idle) {
                        // Maybe the right payer's phone isn't the one this phone connected to: look around again.
                        io.lookAgain()
                        // Only blame the tap if the payer's phone has said hello; otherwise it can't read us at all.
                        problem = if (nearby.isEmpty()) "The other phone isn't answering. Install the same Trace Preview build on both phones, then try again."
                        else "Your clink reached ${nearby.values.first().name}'s phone, but it didn't feel the tap. Clink again a little firmer, or ask them to tap Add on their screen."
                        tick++
                    }
                }
            }
        }
    }

    private fun onHeard(from: String, msg: ClinkMessage) {
        if (msg is ClinkMessage.Hello) {
            // Say hello back the first time we hear someone, in case our own hello was lost on a new connection.
            if (from !in nearby) io.send(from, ClinkMessage.Hello(helloId, me, myAvatar))
            nearby[from] = Peer(msg.id, msg.name.ifBlank { if (role == Role.Host) "Friend" else "Payer" }, msg.avatar)
            tick++
            return
        }
        if (msg == ClinkMessage.Knock) {
            val g = guest ?: return
            // The payer's phone felt a clink. If this one already counted it, nothing to do. Otherwise a
            // lighter tap felt just now counts, sent only to that payer.
            if (g.state != SplitRound.Guest.State.Idle || SystemClock.elapsedRealtime() - lastBumpAt <= SplitRound.BUMP_WINDOW_MS) return
            val jolt = io.recentJolt(KNOCK_MATCH_MS)
            if (jolt >= BumpDetector.ASSIST) {
                trace("payer felt a clink, this phone a light tap (%.1f): joining".format(jolt))
                lastBumpAt = SystemClock.elapsedRealtime()
                joinOrReady(g, from)
            } else {
                trace("payer felt a clink, this phone barely moved (%.1f)".format(jolt))
            }
            return
        }
        if (msg is ClinkMessage.Proof) {
            val token = io.tokenFor(from)
            if (token != null && PeerTrust.verify(msg.publicKey, token, msg.signature)) {
                proven[from] = PeerTrust.fingerprint(msg.publicKey); badProof.remove(from)
            } else {
                proven.remove(from); badProof += from
            }
            tick++
            return
        }
        host?.let { h ->
            // A friend is tied to the phone that first asked for their seat. A Join from another phone with
            // the same id is ignored, and Ready or Ack only count from that phone, so nobody can take
            // over someone else's chair or share.
            val id = when (msg) {
                is ClinkMessage.Join -> msg.guestId
                is ClinkMessage.Ready -> msg.guestId
                is ClinkMessage.Ack -> msg.guestId
                else -> null
            }
            if (id != null) {
                val bound = endpointOf[id]
                val seated = h.seats.any { it.guestId == id }
                when {
                    bound == from -> Unit
                    // First ask, or the asking phone left before it was seated.
                    msg is ClinkMessage.Join && !seated && (bound == null || !io.isConnected(bound)) -> { endpointOf[id] = from; keyOf[id] = proven[from] }
                    // A seated friend whose phone reconnected: only the same phone, proven by its key.
                    bound == null && seated && keyOf[id] != null && proven[from] == keyOf[id] -> endpointOf[id] = from
                    else -> return
                }
            }
            val before = h.seats.size
            val out = h.onHeard(msg, SystemClock.elapsedRealtime())
            out.reply?.let { io.send(from, it) }
            if (msg is ClinkMessage.Join && out.reply == null) scope?.launch { delay(SplitRound.BUMP_WINDOW_MS + 100); tick++ }
            val firstShare = (out.reply as? ClinkMessage.Share)?.let { sentShare.add(it.guestId) } == true
            if (firstShare) io.chime()
            afterSeating(h, before)
        }
        guest?.let { g ->
            // A bill or share only counts from the payer this phone is seated with, or from a phone its
            // own clink just reached (a friend who reconnected clinks again). Anything else is ignored.
            if (msg is ClinkMessage.Seat || msg is ClinkMessage.Share) {
                val clinked = from in clinkedTo && SystemClock.elapsedRealtime() - clinkedAt <= CLINK_REPLY_MS
                if (from != payerEp && !clinked) return
            }
            // Two phones answered the same clink with different bills: one may be posing as the payer.
            // Keep the first for now, but ask the person to check, and say nothing to the second yet.
            val st = g.state
            if (msg is ClinkMessage.Seat && msg.guestId == g.guestId && from != payerEp && from in clinkedTo &&
                st is SplitRound.Guest.State.Joined && st.roundId != msg.roundId
            ) {
                otherAnswer = from to msg
                tick++
                return
            }
            val before = g.state
            val reply = g.onHeard(msg)
            val now = g.state
            // The phone whose bill this one now holds becomes its payer (also after a reconnect).
            val accepted = (msg is ClinkMessage.Seat && now is SplitRound.Guest.State.Joined && now.roundId == msg.roundId) ||
                (msg is ClinkMessage.Share && now is SplitRound.Guest.State.Done && now.roundId == msg.roundId)
            if (accepted && msg.let { it is ClinkMessage.Seat && it.guestId == g.guestId || it is ClinkMessage.Share && it.guestId == g.guestId }) payerEp = from
            // The code belongs to the payer whose table this phone is at, never to another payer's Seat.
            val s = g.state
            if (msg is ClinkMessage.Seat && msg.guestId == g.guestId && s is SplitRound.Guest.State.Joined && s.roundId == msg.roundId) {
                payerCode = io.codeFor(from)
            }
            if (g.state != before) { io.chime(); problem = null }
            reply?.let { io.send(from, it) }
            tick++
        }
    }

    private companion object {
        /** How long after this phone's clink a payer's answer still counts. */
        const val CLINK_REPLY_MS = 5_000L
        /** How long a phone gets to send its proof after connecting. */
        const val PROOF_WAIT_MS = 3_000L
        /** How far back a light tap on this phone may be, when the payer's "felt a clink" arrives. */
        const val KNOCK_MATCH_MS = 2_000L
        /** How long a connected phone gets to say hello before we say it isn't answering. */
        const val HELLO_WAIT_MS = 8_000L
        /** Hello is said again this often, this many times, until the other phone answers. */
        const val HELLO_RETRY_MS = 1_500L
        const val HELLO_TRIES = 4
    }

    private fun afterSeating(h: SplitRound.Host, before: Int) {
        if (h.seats.size > before) {
            io.chime()
            lastJoined = h.seats.last().name
            problem = null
        }
        tick++
    }
}
