package com.homeboundlabs.trace.ui.split

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.homeboundlabs.trace.clink.BumpDetector
import com.homeboundlabs.trace.clink.ClinkIo
import com.homeboundlabs.trace.clink.ClinkMessage
import com.homeboundlabs.trace.clink.SplitRound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
class SplitSession(private val io: ClinkIo, private val me: String, private val myAvatar: Int) {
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

    private val detector = BumpDetector()
    private var job: Job? = null
    /** Payer side: which connection each seated friend is on, so replies reach them. */
    private val endpointOf = HashMap<Int, String>()
    private val sentShare = HashSet<Int>()
    private var lastBumpAt = -10_000L
    /** What this phone shows others in its hello: a random id, never the secret id it joins a bill with. */
    private val helloId = Random.nextInt(1, Int.MAX_VALUE)
    /** Friend side: the payer's phone this one is seated with, and the phones its last clink went to.
     *  A bill or share is only taken from these, so a phone that merely connected can't put one here. */
    private var payerEp: String? = null
    private val clinkedTo = HashSet<String>()
    private var clinkedAt = -10_000L

    init {
        io.onMessage = { from, msg -> onHeard(from, msg) }
        io.onConnected = { ep ->
            problem = null
            io.send(ep, ClinkMessage.Hello(helloId, me, myAvatar))
        }
        io.onGone = { ep ->
            nearby.remove(ep)
            if (endpointOf.values.remove(ep)) tick++
            if (ep == payerEp) {
                payerEp = null
                if (guest?.state is SplitRound.Guest.State.Joined) problem = "Lost the payer's phone. Clink with them again to get your share."
                tick++
            }
        }
        io.onProblem = { problem = it }
        io.onSendFailed = send@{
            // Hellos go out on every connection and can fail quietly; only speak up about a clink the person just made.
            if (SystemClock.elapsedRealtime() - lastBumpAt > 4_000) return@send
            problem = if (role == Role.Guest) "That clink didn't reach the payer's phone. Clink again." else "A friend's phone missed a message. They can clink again."
        }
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
        nearby.clear(); endpointOf.clear(); sentShare.clear(); lastJoined = null; problem = null; payerCode = null
        payerEp = null; clinkedTo.clear()
    }

    private fun listen(scope: CoroutineScope) {
        job?.cancel()
        detector.threshold = BumpDetector.LIGHT
        job = scope.launch { io.bumps(detector).collect { onBump(it) } }
    }

    private fun onBump(now: Long) {
        lastBumpAt = SystemClock.elapsedRealtime()
        host?.let { h ->
            val before = h.seats.size
            h.onBump(now).forEach { out ->
                (out.reply as? ClinkMessage.Seat)?.let { seat -> endpointOf[seat.guestId]?.let { io.send(it, seat) } }
            }
            afterSeating(h, before)
        }
        guest?.let { g ->
            // Once seated, a clink only talks to that payer's phone, while it is still connected.
            val to = payerEp?.takeIf(io::isConnected)?.let(::listOf) ?: io.endpoints
            if (to.isEmpty()) { problem = "No payer's phone is connected yet. Keep both phones on this screen."; return }
            val msg = g.onBump()
            to.forEach { io.send(it, msg) }
            clinkedTo.clear(); clinkedTo += to; clinkedAt = SystemClock.elapsedRealtime()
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
        host?.let { h ->
            when (msg) {
                is ClinkMessage.Join -> endpointOf[msg.guestId] = from
                is ClinkMessage.Ready -> endpointOf[msg.guestId] = from
                is ClinkMessage.Ack -> endpointOf[msg.guestId] = from
                else -> Unit
            }
            val before = h.seats.size
            val out = h.onHeard(msg, SystemClock.elapsedRealtime())
            out.reply?.let { io.send(from, it) }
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
