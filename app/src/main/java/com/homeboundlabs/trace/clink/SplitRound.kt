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

    /** How long after the payer's own phone feels a clink a Join still counts, in ms. */
    const val BUMP_WINDOW_MS = 4_000L

    fun shareOf(total: Long, people: Int): Long = if (people <= 0) 0 else total / people

    class Host(
        val roundId: Int,
        val hostName: String,
        val total: Long,
        /** Only seat a friend if this phone also felt the clink. Off for testing on a table. */
        var requireBump: Boolean = true,
    ) {
        enum class Phase { Joining, Cheers }

        data class Seat(val guestId: Int, val name: String, val done: Boolean = false)

        var phase = Phase.Joining
            private set
        val seats = mutableListOf<Seat>()
        private var lastBumpMs = Long.MIN_VALUE / 2

        val people: Int get() = seats.size + 1
        val share: Long get() = shareOf(total, people)
        val allDone: Boolean get() = phase == Phase.Cheers && seats.all { it.done }

        fun onBump(nowMs: Long) { lastBumpMs = nowMs }

        /** What to play back after hearing [msg], plus a short note for the screen's log. */
        data class Outcome(val reply: ClinkMessage?, val note: String)

        fun onHeard(msg: ClinkMessage, nowMs: Long): Outcome = when (msg) {
            is ClinkMessage.Join -> when {
                phase == Phase.Cheers && seated(msg.guestId) -> Outcome(shareFor(msg.guestId), "${nameOf(msg.guestId)} again: sending share")
                phase == Phase.Cheers -> Outcome(null, "${msg.name} tried to join after Cheers")
                requireBump && nowMs - lastBumpMs > BUMP_WINDOW_MS -> Outcome(null, "Heard ${msg.name}, but this phone felt no clink")
                seated(msg.guestId) -> Outcome(seatFor(msg.guestId), "${msg.name} is already in")
                seats.size >= MAX_FRIENDS -> Outcome(null, "Full: ${msg.name} can't join")
                else -> {
                    seats += Seat(msg.guestId, msg.name.ifBlank { "Friend" })
                    Outcome(seatFor(msg.guestId), "${msg.name} joined")
                }
            }
            is ClinkMessage.Ready -> when {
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
            // Our own kind of message, heard back from the speaker or another payer nearby.
            is ClinkMessage.Seat, is ClinkMessage.Share -> Outcome(null, "")
        }

        fun cheers(): Boolean {
            if (phase != Phase.Joining || seats.isEmpty()) return false
            phase = Phase.Cheers
            return true
        }

        fun remove(guestId: Int) {
            if (phase == Phase.Joining) seats.removeAll { it.guestId == guestId }
        }

        private fun seated(id: Int) = seats.any { it.guestId == id }
        private fun nameOf(id: Int) = seats.firstOrNull { it.guestId == id }?.name ?: "Friend"
        private fun seatFor(id: Int) = ClinkMessage.Seat(roundId, id, total, hostName)
        private fun shareFor(id: Int) = ClinkMessage.Share(roundId, id, share, people, total)
    }

    class Guest(val guestId: Int, val name: String) {
        sealed class State {
            object Idle : State()
            data class Joined(val roundId: Int, val hostName: String, val total: Long) : State()
            data class Done(val roundId: Int, val hostName: String, val share: Long, val people: Int, val total: Long) : State()
        }

        var state: State = State.Idle
            private set

        /** What to play when this phone feels a clink. */
        fun onBump(): ClinkMessage = when (val s = state) {
            State.Idle -> ClinkMessage.Join(guestId, name)
            is State.Joined -> ClinkMessage.Ready(s.roundId, guestId)
            is State.Done -> ClinkMessage.Ack(s.roundId, guestId) // in case the payer missed it
        }

        /** Handles what the payer played; returns what to play back, if anything. */
        fun onHeard(msg: ClinkMessage): ClinkMessage? {
            when (msg) {
                is ClinkMessage.Seat -> if (msg.guestId == guestId && state !is State.Done) {
                    state = State.Joined(msg.roundId, msg.hostName, msg.total)
                }
                is ClinkMessage.Share -> if (msg.guestId == guestId) {
                    val s = state
                    val host = when (s) {
                        is State.Joined -> s.hostName.takeIf { s.roundId == msg.roundId }
                        is State.Done -> s.hostName.takeIf { s.roundId == msg.roundId }
                        State.Idle -> null
                    } ?: return null
                    state = State.Done(msg.roundId, host, msg.share, msg.people, msg.total)
                    return ClinkMessage.Ack(msg.roundId, guestId)
                }
                else -> Unit
            }
            return null
        }
    }
}
