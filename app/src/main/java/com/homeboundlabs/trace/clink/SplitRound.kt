package com.homeboundlabs.trace.clink

/**
 * The rules of one clink-to-split bill, kept apart from sound and sensors so they can be tested.
 *
 * The payer's phone ([Host]) holds the bill. Friends ([Guest]) clink to take a seat; the number of
 * people is simply the number of seats plus the payer. The payer taps Cheers to lock the seats, then
 * each friend clinks once more to receive their share. Nothing is final on a friend's phone until
 * that share arrives, so a friend never holds a wrong amount.
 *
 * Shares are equal and in whole minor units; any paise left over stay with the payer.
 */
object SplitRound {
    /** Most friends one bill takes (the frame and the screen both stay small). */
    const val MAX_FRIENDS = 11

    /** How far apart, in ms, the payer's own clink and a friend's Join may land, in either order.
     *  Nearby usually delivers in well under a second, but a Bluetooth link can take a couple of
     *  seconds, and the two phones' sensors don't fire at the same instant. */
    const val BUMP_WINDOW_MS = 3_000L

    /** How long a friend's clink the payer's phone didn't feel stays on offer, for the payer to add by hand. */
    const val ASK_KEEP_MS = 60_000L

    fun shareOf(total: Long, people: Int): Long = if (people <= 0) 0 else total / people

    class Host(
        val roundId: Int,
        val hostName: String,
        val total: Long,
        /** Only seat a friend if this phone also felt the clink. Off for testing on a table. */
        var requireBump: Boolean = true,
        val hostAvatar: Int = 0,
        /** What the bill was for, such as "Food", so friends' phones file their share the same way. */
        val title: String = "",
        /** What the bill was for, such as "Dinner at Toit"; may be empty. */
        val note: String = "",
    ) {
        enum class Phase { Joining, Cheers }

        data class Seat(val guestId: Int, val name: String, val done: Boolean = false, val avatar: Int = 0)

        var phase = Phase.Joining
            private set
        val seats = mutableListOf<Seat>()
        private var lastBumpMs = Long.MIN_VALUE / 2
        /** Joins that arrived without a clink on this phone (yet), with when they arrived. Seated by a
         *  clink inside the window, or by the payer tapping Add ([admit]); dropped after [ASK_KEEP_MS]. */
        private val waiting = mutableListOf<Pair<ClinkMessage.Join, Long>>()

        val people: Int get() = seats.size + 1
        val share: Long get() = shareOf(total, people)
        val allDone: Boolean get() = phase == Phase.Cheers && seats.all { it.done }

        /** What to send back after hearing [msg], plus a short note for the screen's log. */
        data class Outcome(val reply: ClinkMessage?, val note: String)

        /**
         * This phone felt a clink. A friend's Join can land a moment before the payer's own sensor
         * reports the knock, so Joins that arrived within the window just before are seated now.
         * Returns their outcomes (each reply goes to the friend who sent that Join).
         */
        fun onBump(nowMs: Long): List<Outcome> {
            lastBumpMs = nowMs
            val ready = waiting.filter { nowMs - it.second <= BUMP_WINDOW_MS }
            waiting.removeAll { it in ready || nowMs - it.second > ASK_KEEP_MS }
            return ready.map { (join, _) -> seat(join) }
        }

        /**
         * Friends whose clink reached this phone, but this phone didn't feel it (a soft tap, or the
         * phone lying on a table). The payer can still add them by hand, so a missed knock never
         * leaves a friend stuck. Only once the window has passed, so a normal clink isn't offered too.
         */
        fun asking(nowMs: Long): List<ClinkMessage.Join> =
            if (phase != Phase.Joining) emptyList()
            else waiting.filter { (j, at) -> nowMs - at in (BUMP_WINDOW_MS + 1)..ASK_KEEP_MS && !seated(j.guestId) }.map { it.first }

        /** The payer tapped Add for a friend whose clink this phone didn't feel. */
        fun admit(guestId: Int): Outcome? {
            val join = waiting.firstOrNull { it.first.guestId == guestId }?.first ?: return null
            waiting.removeAll { it.first.guestId == guestId }
            return seat(join)
        }

        fun onHeard(msg: ClinkMessage, nowMs: Long): Outcome = when (msg) {
            is ClinkMessage.Join -> when {
                phase == Phase.Cheers && seated(msg.guestId) -> Outcome(shareFor(msg.guestId), "${nameOf(msg.guestId)} again: sending share")
                phase == Phase.Cheers -> Outcome(null, "${msg.name} tried to join after Cheers")
                requireBump && nowMs - lastBumpMs > BUMP_WINDOW_MS -> {
                    waiting.removeAll { it.first.guestId == msg.guestId || nowMs - it.second > ASK_KEEP_MS }
                    waiting += msg to nowMs
                    Outcome(null, "${msg.name} asked to join, waiting for this phone to feel the clink")
                }
                else -> seat(msg)
            }
            is ClinkMessage.Ready -> when {
                // A friend seated here who answers with another bill's round joined another table:
                // give the chair back, so they aren't counted twice.
                msg.roundId != roundId && seated(msg.guestId) && phase == Phase.Joining -> {
                    val who = nameOf(msg.guestId)
                    seats.removeAll { it.guestId == msg.guestId }
                    Outcome(null, "$who is at another table")
                }
                msg.roundId != roundId || !seated(msg.guestId) -> Outcome(null, "Clink from another bill")
                phase == Phase.Joining -> Outcome(seatFor(msg.guestId), "${nameOf(msg.guestId)} is waiting for Cheers")
                else -> Outcome(shareFor(msg.guestId), "Sending ${nameOf(msg.guestId)} their share")
            }
            is ClinkMessage.Ack -> {
                val i = seats.indexOfFirst { it.guestId == msg.guestId }
                if (msg.roundId == roundId && i >= 0 && phase == Phase.Cheers) {
                    seats[i] = seats[i].copy(done = true)
                    Outcome(null, "${seats[i].name} got it")
                } else Outcome(null, "Stray receipt")
            }
            // Hellos and proofs are handled by the screen; Seat and Share are our own kind of message.
            is ClinkMessage.Hello, is ClinkMessage.Proof, ClinkMessage.Knock, is ClinkMessage.Seat, is ClinkMessage.Share -> Outcome(null, "")
        }

        /** Everyone's share, to send the moment the payer splits (no second knock needed). */
        fun shares(): List<ClinkMessage.Share> =
            if (phase == Phase.Cheers) seats.filter { !it.done }.map { shareFor(it.guestId) } else emptyList()

        fun cheers(): Boolean {
            if (phase != Phase.Joining || seats.isEmpty()) return false
            phase = Phase.Cheers
            return true
        }

        fun remove(guestId: Int) {
            if (phase == Phase.Joining) seats.removeAll { it.guestId == guestId }
        }

        private fun seat(msg: ClinkMessage.Join): Outcome = when {
            phase == Phase.Cheers -> Outcome(null, "${msg.name} tried to join after Cheers")
            seated(msg.guestId) -> Outcome(seatFor(msg.guestId), "${msg.name} is already in")
            seats.size >= MAX_FRIENDS -> Outcome(null, "Full: ${msg.name} can't join")
            else -> {
                seats += Seat(msg.guestId, msg.name.ifBlank { "Friend" }, avatar = msg.avatar)
                Outcome(seatFor(msg.guestId), "${msg.name.ifBlank { "Friend" }} joined")
            }
        }

        private fun seated(id: Int) = seats.any { it.guestId == id }
        private fun nameOf(id: Int) = seats.firstOrNull { it.guestId == id }?.name ?: "Friend"
        private fun seatFor(id: Int) = ClinkMessage.Seat(roundId, id, total, hostName, hostAvatar, title, note)
        private fun shareFor(id: Int) = ClinkMessage.Share(roundId, id, share, people, total)
    }

    class Guest(val guestId: Int, val name: String, val avatar: Int = 0) {
        sealed class State {
            object Idle : State()
            data class Joined(val roundId: Int, val hostName: String, val total: Long, val hostAvatar: Int = 0, val title: String = "", val note: String = "") : State()
            data class Done(val roundId: Int, val hostName: String, val share: Long, val people: Int, val total: Long, val hostAvatar: Int = 0, val title: String = "", val note: String = "") : State()
        }

        var state: State = State.Idle
            private set

        /** Leave the table this phone took from the wrong phone, before anything was saved. */
        fun reset() { state = State.Idle }

        private fun sane(m: ClinkMessage.Share, total: Long) =
            m.total == total && m.people in 2..(MAX_FRIENDS + 1) && m.share in 1..total && m.share * m.people <= total

        /** What to play when this phone feels a clink. */
        fun onBump(): ClinkMessage = when (val s = state) {
            State.Idle -> ClinkMessage.Join(guestId, name, avatar)
            is State.Joined -> ClinkMessage.Ready(s.roundId, guestId)
            is State.Done -> ClinkMessage.Ack(s.roundId, guestId) // in case the payer missed it
        }

        /** Handles what the payer played; returns what to play back, if anything. */
        fun onHeard(msg: ClinkMessage): ClinkMessage? {
            when (msg) {
                is ClinkMessage.Seat -> if (msg.guestId == guestId && msg.total > 0) {
                    val mine = when (val s = state) {
                        State.Idle -> null
                        is State.Joined -> s.roundId
                        is State.Done -> s.roundId
                    }
                    when {
                        // Already at a table: tell this other payer so they give the chair back.
                        mine != null && mine != msg.roundId -> return ClinkMessage.Ready(mine, guestId)
                        state !is State.Done -> state = State.Joined(msg.roundId, msg.hostName, msg.total, msg.hostAvatar, msg.title, msg.note)
                    }
                }
                is ClinkMessage.Share -> if (msg.guestId == guestId) {
                    val s = state
                    val next = when (s) {
                        // Only a share that adds up to the bill this phone joined: same round, same total,
                        // at least two people, and no more than an even part of the total.
                        is State.Joined -> s.takeIf { s.roundId == msg.roundId && sane(msg, s.total) }?.let { State.Done(msg.roundId, it.hostName, msg.share, msg.people, msg.total, it.hostAvatar, it.title, it.note) }
                        is State.Done -> s.takeIf { s.roundId == msg.roundId }
                        State.Idle -> null
                    } ?: return null
                    state = next
                    return ClinkMessage.Ack(msg.roundId, guestId)
                }
                else -> Unit
            }
            return null
        }
    }
}
