package com.homeboundlabs.trace.clink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class ClinkMessageTest {
    private val all = listOf(
        ClinkMessage.Join(-123456, "Priya"),
        ClinkMessage.Join(5, "Rahul", avatar = 7),
        ClinkMessage.Seat(42, 7, 1_200_00, "Nikhil"),
        ClinkMessage.Seat(42, 7, 1_200_00, "Asha", hostAvatar = 3, title = "Food"),
        ClinkMessage.Seat(42, 7, 2_400_00, "Asha", hostAvatar = 3, title = "Food", note = "Dinner at Toit"),
        ClinkMessage.Hello(0, "Asha", 10),
        ClinkMessage.Ready(42, 7),
        ClinkMessage.Share(42, 7, 300_00, 4, 1_200_00),
        ClinkMessage.Ack(42, 7),
    )

    @Test fun `every message survives a round trip`() {
        for (m in all) assertEquals(m, ClinkMessage.decode(Frame.unwrap(m.encode())!!))
    }

    @Test fun `frames fit the tune`() {
        val big = ClinkMessage.Share(Int.MAX_VALUE, Int.MIN_VALUE, (1L shl 40) - 1, 12, (1L shl 40) - 1)
        assertTrue(big.encode().size <= Frame.MAX_BODY + 3)
        assertTrue(ClinkMessage.Seat(1, 2, 3, "A very long name indeed", 255, "A very long category").encode().size <= Frame.MAX_BODY + 3)
        // The longest possible Seat: every text at its limit, in 3-byte characters.
        val longest = ClinkMessage.Seat(Int.MAX_VALUE, Int.MIN_VALUE, (1L shl 40) - 1, "नाम".repeat(9), 255, "श्रेणी".repeat(9), "बिल का नोट".repeat(9))
        assertTrue(Frame.unwrap(longest.encode()) != null)
        assertTrue(ClinkMessage.shortName(longest.note, ClinkMessage.NOTE_BYTES).toByteArray().size <= ClinkMessage.NOTE_BYTES)
    }

    @Test fun `an emoji is never cut in half`() {
        val note = "Pizza night " + "\uD83C\uDF55".repeat(4)
        val cut = ClinkMessage.shortName(note, ClinkMessage.NOTE_BYTES.coerceAtMost(27))
        assertFalse(cut.contains('?'))
        assertEquals(cut, String(cut.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertEquals("Pizza night " + "\uD83C\uDF55".repeat(3), ClinkMessage.fitBytes(note, 27))
    }

    @Test fun `long category names reach the friend whole`() {
        val seat = ClinkMessage.Seat(1, 2, 3, "Asha", title = "Entertainment", note = "Dinner at Toit with college gang")
        val back = ClinkMessage.decode(Frame.unwrap(seat.encode())!!) as ClinkMessage.Seat
        assertEquals("Entertainment", back.title)
        assertEquals("Dinner at Toit with college gang", back.note)
    }

    @Test fun `long names are cut on a character boundary`() {
        assertEquals("Priyadarsh", ClinkMessage.shortName("Priyadarshini"))
        val hindi = ClinkMessage.shortName("प्रियंका")
        assertTrue(hindi.toByteArray().size <= ClinkMessage.NAME_BYTES)
        assertEquals(hindi, String(hindi.toByteArray()))
    }

    @Test fun `a flipped bit fails the check`() {
        val f = all[3].encode()
        f[4] = (f[4].toInt() xor 0x10).toByte()
        assertNull(Frame.unwrap(f))
    }

    @Test fun `unknown types are ignored`() {
        assertNull(ClinkMessage.decode(byteArrayOf(99, 1, 2)))
        assertNull(ClinkMessage.decode(byteArrayOf(3, 0, 0))) // Ready, too short
    }
}

class BumpDetectorTest {
    private fun still(d: BumpDetector, fromMs: Long, ms: Long, rnd: Random = Random(3)): Boolean {
        var hit = false
        var t = fromMs
        while (t < fromMs + ms) {
            hit = hit or d.feed(t, rnd.nextFloat() * 0.2f, 9.8f + rnd.nextFloat() * 0.2f, rnd.nextFloat() * 0.2f)
            t += 5
        }
        return hit
    }

    @Test fun `a sharp knock on a still phone is a clink`() {
        val d = BumpDetector()
        assertFalse(still(d, 0, 500))
        assertTrue(d.feed(500, 14f, 9.8f, 6f))
    }

    @Test fun `a light tap counts`() {
        val d = BumpDetector()
        assertFalse(still(d, 0, 500))
        assertTrue(d.feed(500, 2.5f, 9.8f, 1.5f))
    }

    @Test fun `resting noise never counts, even on very light`() {
        val d = BumpDetector(threshold = BumpDetector.VERY_LIGHT)
        assertFalse(still(d, 0, 5_000))
    }

    @Test fun `only one clink per knock`() {
        val d = BumpDetector()
        still(d, 0, 500)
        assertTrue(d.feed(500, 14f, 9.8f, 6f))
        assertFalse(d.feed(505, -8f, 9.8f, -4f)) // the ring-down
        assertFalse(still(d, 510, 300))
        assertTrue(d.feed(1_400, 14f, 9.8f, 6f)) // a second clink later is fine
    }

    @Test fun `shaking the phone is not a clink`() {
        val d = BumpDetector()
        var hits = 0
        var t = 0L
        while (t < 3_000) {
            val v = 12f * sin(2 * PI * 6 * t / 1000).toFloat() // vigorous shake
            if (d.feed(t, v, 9.8f, v / 2)) hits++
            t += 5
        }
        assertTrue("hits=$hits", hits <= 1) // at most the first jolt before the average catches up
    }

    @Test fun `lifting the phone smoothly is not a clink`() {
        val d = BumpDetector()
        var t = 0L
        var any = false
        while (t < 1_000) {
            any = any or d.feed(t, 0f, 9.8f + 3f * sin(PI * t / 1000).toFloat(), 0f)
            t += 5
        }
        assertFalse(any)
    }
}

class SplitRoundTest {
    @Test fun `the number of people is the number of clinks`() {
        val host = SplitRound.Host(roundId = 5, hostName = "Nikhil", total = 1_200_00)
        val friends = listOf("Priya", "Rahul", "Aman").mapIndexed { i, n -> SplitRound.Guest(100 + i, n) }

        for (g in friends) {
            host.onBump(1_000)
            val join = g.onBump()
            val seat = host.onHeard(join, 2_000).reply
            assertNotNull(seat)
            assertNull(g.onHeard(seat!!))
            assertTrue(g.state is SplitRound.Guest.State.Joined)
        }
        assertEquals(4, host.people)
        assertTrue(host.cheers())

        for (g in friends) {
            val share = host.onHeard(g.onBump(), 9_000).reply as ClinkMessage.Share
            assertEquals(300_00, share.share)
            val ack = g.onHeard(share)!!
            host.onHeard(ack, 9_500)
            val done = g.state as SplitRound.Guest.State.Done
            assertEquals(300_00, done.share)
            assertEquals("Nikhil", done.hostName)
        }
        assertTrue(host.allDone)
    }

    @Test fun `a join without a clink on the payer's phone is ignored`() {
        val host = SplitRound.Host(1, "N", 100_00)
        host.onBump(0)
        val o = host.onHeard(ClinkMessage.Join(9, "Far away"), 10_000)
        assertNull(o.reply)
        assertEquals(0, host.seats.size)
        host.requireBump = false
        assertNotNull(host.onHeard(ClinkMessage.Join(9, "On a table"), 10_000).reply)
    }

    @Test fun `a join that lands just before the payer's own clink is seated on that clink`() {
        val host = SplitRound.Host(1, "N", 100_00)
        assertNull(host.onHeard(ClinkMessage.Join(9, "Priya"), 5_000).reply)
        val seated = host.onBump(5_040)
        assertTrue(seated.single().reply is ClinkMessage.Seat)
        assertEquals(1, host.seats.size)
    }

    @Test fun `an old waiting join is not seated by a later clink`() {
        val host = SplitRound.Host(1, "N", 100_00)
        host.onHeard(ClinkMessage.Join(9, "Priya"), 5_000)
        assertTrue(host.onBump(5_000 + SplitRound.BUMP_WINDOW_MS + 1).isEmpty())
        assertEquals(0, host.seats.size)
    }

    @Test fun `split sends every seated friend their share without a second knock`() {
        val host = SplitRound.Host(1, "N", 300_00)
        val a = SplitRound.Guest(7, "A"); val b = SplitRound.Guest(8, "B")
        host.onBump(0)
        a.onHeard(host.onHeard(a.onBump(), 100).reply!!)
        b.onHeard(host.onHeard(b.onBump(), 200).reply!!)
        assertTrue(host.shares().isEmpty()) // nothing before the split
        assertTrue(host.cheers())
        host.shares().forEach { share -> listOf(a, b).forEach { g -> g.onHeard(share)?.let { host.onHeard(it, 300) } } }
        assertEquals(100_00L, (a.state as SplitRound.Guest.State.Done).share)
        assertEquals(100_00L, (b.state as SplitRound.Guest.State.Done).share)
        assertTrue(host.allDone)
    }

    @Test fun `clinking twice keeps one seat`() {
        val host = SplitRound.Host(1, "N", 100_00, requireBump = false)
        host.onHeard(ClinkMessage.Join(9, "Priya"), 0)
        host.onHeard(ClinkMessage.Join(9, "Priya"), 0)
        assertEquals(1, host.seats.size)
    }

    @Test fun `ready before cheers just re-seats`() {
        val host = SplitRound.Host(1, "N", 100_00, requireBump = false)
        host.onHeard(ClinkMessage.Join(9, "Priya"), 0)
        assertTrue(host.onHeard(ClinkMessage.Ready(1, 9), 0).reply is ClinkMessage.Seat)
    }

    @Test fun `no new seats after cheers, and cheers needs a friend`() {
        val host = SplitRound.Host(1, "N", 100_00, requireBump = false)
        assertFalse(host.cheers())
        host.onHeard(ClinkMessage.Join(9, "Priya"), 0)
        assertTrue(host.cheers())
        assertNull(host.onHeard(ClinkMessage.Join(10, "Late"), 0).reply)
        assertEquals(1, host.seats.size)
    }

    @Test fun `leftover paise stay with the payer`() {
        assertEquals(333_33, SplitRound.shareOf(1_000_00, 3))
    }

    @Test fun `a share for someone else or another bill is ignored`() {
        val g = SplitRound.Guest(9, "Priya")
        g.onHeard(ClinkMessage.Seat(1, 9, 100_00, "N"))
        assertNull(g.onHeard(ClinkMessage.Share(1, 8, 50_00, 2, 100_00)))
        assertNull(g.onHeard(ClinkMessage.Share(2, 9, 50_00, 2, 100_00)))
        assertTrue(g.state is SplitRound.Guest.State.Joined)
    }

    @Test fun `a share without joining is ignored`() {
        val g = SplitRound.Guest(9, "Priya")
        assertNull(g.onHeard(ClinkMessage.Share(1, 9, 50_00, 2, 100_00)))
        assertEquals(SplitRound.Guest.State.Idle, g.state)
    }

    @Test fun `the payer's avatar and what the bill was for reach the friend`() {
        val host = SplitRound.Host(1, "Asha", 900_00, requireBump = false, hostAvatar = 4, title = "Travel", note = "Goa cab")
        val g = SplitRound.Guest(9, "Priya", avatar = 2)
        val join = g.onBump() as ClinkMessage.Join
        assertEquals(2, join.avatar)
        g.onHeard(host.onHeard(join, 0).reply!!)
        assertEquals(2, host.seats.single().avatar)
        val joined = g.state as SplitRound.Guest.State.Joined
        assertEquals(4, joined.hostAvatar)
        assertEquals("Travel", joined.title)
        assertEquals("Goa cab", joined.note)
        host.cheers()
        g.onHeard(host.shares().single())
        val done = g.state as SplitRound.Guest.State.Done
        assertEquals(450_00, done.share)
        assertEquals(4, done.hostAvatar)
        assertEquals("Travel", done.title)
        assertEquals("Goa cab", done.note)
    }

    @Test fun `a friend seated at two tables is given back by the second`() {
        val a = SplitRound.Host(1, "Asha", 900_00, requireBump = false)
        val b = SplitRound.Host(2, "Bina", 600_00, requireBump = false)
        val g = SplitRound.Guest(9, "Priya")
        val join = g.onBump()
        assertNull(g.onHeard(a.onHeard(join, 0).reply!!))
        // The same Join reached the other payer, who also seated her.
        val back = g.onHeard(b.onHeard(join, 0).reply!!)
        assertEquals(ClinkMessage.Ready(1, 9), back)
        assertEquals(1, (g.state as SplitRound.Guest.State.Joined).roundId)
        b.onHeard(back!!, 0)
        assertTrue(b.seats.isEmpty())
        assertEquals(1, a.seats.size)
    }

    @Test fun `a friend who clinks again after the split gets their share`() {
        val host = SplitRound.Host(1, "Asha", 900_00, requireBump = false)
        val g = SplitRound.Guest(9, "Priya")
        g.onHeard(host.onHeard(g.onBump(), 0).reply!!)
        host.cheers()
        val share = host.onHeard(g.onBump(), 0).reply as ClinkMessage.Share
        assertEquals(450_00, share.share)
        assertNotNull(g.onHeard(share))
    }

    @Test fun `a share that doesn't add up to the bill is ignored`() {
        val g = SplitRound.Guest(9, "Priya")
        g.onHeard(ClinkMessage.Seat(1, 9, 900_00, "Asha"))
        assertNull(g.onHeard(ClinkMessage.Share(1, 9, 900_00, 2, 900_00)))   // more than half
        assertNull(g.onHeard(ClinkMessage.Share(1, 9, 450_00, 2, 5_000_00))) // another total
        assertNull(g.onHeard(ClinkMessage.Share(1, 9, 900_00, 1, 900_00)))   // nobody to split with
        assertNull(g.onHeard(ClinkMessage.Share(1, 9, 0, 2, 900_00)))
        assertTrue(g.state is SplitRound.Guest.State.Joined)
        assertNotNull(g.onHeard(ClinkMessage.Share(1, 9, 450_00, 2, 900_00)))
        assertTrue(g.state is SplitRound.Guest.State.Done)
    }

    @Test fun `a bill with no money is not taken`() {
        val g = SplitRound.Guest(9, "Priya")
        g.onHeard(ClinkMessage.Seat(1, 9, 0, "Asha"))
        assertEquals(SplitRound.Guest.State.Idle, g.state)
    }
}

class PeerTrustTest {
    private fun keyPair() = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private fun sign(k: java.security.KeyPair, token: ByteArray) =
        java.security.Signature.getInstance(PeerTrust.SIG_ALG).run { initSign(k.private); update(PeerTrust.signed(token)); sign() }

    @Test fun proofTravelsInOneFrame() {
        val k = keyPair()
        val token = Random(1).nextBytes(32)
        val proof = ClinkMessage.Proof(k.public.encoded, sign(k, token))
        val back = ClinkMessage.decode(Frame.unwrap(proof.encode())!!)
        assertEquals(proof, back)
    }

    @Test fun proofForThisConnectionChecksOut() {
        val k = keyPair()
        val token = Random(2).nextBytes(32)
        assertTrue(PeerTrust.verify(k.public.encoded, token, sign(k, token)))
    }

    @Test fun relayedProofFails() {
        // A phone in between has a different connection, so a different token, on each side.
        val k = keyPair()
        val mine = Random(3).nextBytes(32)
        val theirs = Random(4).nextBytes(32)
        assertFalse(PeerTrust.verify(k.public.encoded, mine, sign(k, theirs)))
    }

    @Test fun someoneElsesKeyFails() {
        val real = keyPair(); val fake = keyPair()
        val token = Random(5).nextBytes(32)
        assertFalse(PeerTrust.verify(real.public.encoded, token, sign(fake, token)))
        assertFalse(PeerTrust.verify(byteArrayOf(1, 2, 3), token, sign(fake, token)))
    }

    @Test fun fingerprintIsStablePerKey() {
        val a = keyPair(); val b = keyPair()
        assertEquals(PeerTrust.fingerprint(a.public.encoded), PeerTrust.fingerprint(a.public.encoded))
        assertTrue(PeerTrust.fingerprint(a.public.encoded) != PeerTrust.fingerprint(b.public.encoded))
    }

    @Test fun guestCanLeaveAWrongTable() {
        val g = SplitRound.Guest(9, "Priya")
        g.onHeard(ClinkMessage.Seat(1, 9, 100_00, "Asha"))
        g.reset()
        assertEquals(SplitRound.Guest.State.Idle, g.state)
        g.onHeard(ClinkMessage.Seat(2, 9, 100_00, "Asha"))
        assertEquals(2, (g.state as SplitRound.Guest.State.Joined).roundId)
    }
}

class MissedKnockTest {
    @Test fun `a join two and a half seconds after the payer's clink is still seated`() {
        val host = SplitRound.Host(1, "N", 100_00)
        host.onBump(10_000)
        assertTrue(host.onHeard(ClinkMessage.Join(9, "Priya"), 12_500).reply is ClinkMessage.Seat)
    }

    @Test fun `a clink the payer's phone didn't feel is offered to add by hand`() {
        val host = SplitRound.Host(1, "N", 100_00)
        host.onHeard(ClinkMessage.Join(9, "Priya", 3), 5_000)
        assertTrue(host.asking(5_500).isEmpty()) // still inside the window: a clink may yet come
        assertEquals("Priya", host.asking(5_000 + SplitRound.BUMP_WINDOW_MS + 1).single().name)
        val out = host.admit(9)!!
        assertTrue(out.reply is ClinkMessage.Seat)
        assertEquals(1, host.seats.size)
        assertEquals(3, host.seats.single().avatar)
        assertTrue(host.asking(9_000).isEmpty())
        assertNull(host.admit(9)) // only once
    }

    @Test fun `an offer runs out, and none after the split`() {
        val host = SplitRound.Host(1, "N", 100_00)
        host.onHeard(ClinkMessage.Join(9, "Priya"), 0)
        assertTrue(host.asking(SplitRound.ASK_KEEP_MS + 1).isEmpty())
        host.onHeard(ClinkMessage.Join(10, "Rahul"), 0)
        assertNotNull(host.admit(10))
        host.onHeard(ClinkMessage.Join(11, "Aman"), 100)
        assertTrue(host.cheers())
        assertTrue(host.asking(10_000).isEmpty())
    }

    @Test fun `a later clink still doesn't seat an old ask, but leaves it on offer`() {
        val host = SplitRound.Host(1, "N", 100_00)
        host.onHeard(ClinkMessage.Join(9, "Priya"), 5_000)
        assertTrue(host.onBump(5_000 + SplitRound.BUMP_WINDOW_MS + 1).isEmpty())
        assertEquals(1, host.asking(5_000 + SplitRound.BUMP_WINDOW_MS + 2).size)
    }
}

class KnockAssistTest {
    @Test fun knockTravels() {
        assertEquals(ClinkMessage.Knock, ClinkMessage.decode(Frame.unwrap(ClinkMessage.Knock.encode())!!))
    }

    @Test fun lightTapIsSeenButNotCounted() {
        // A tap too soft to count alone (below LIGHT) still shows as a jolt the payer's clink can be matched with.
        val d = BumpDetector()
        var t = 0L
        repeat(200) { assertFalse(d.feed(t, 0f, 9.8f, 0f)); t += 5 }
        assertFalse(d.feed(t, 1.6f, 9.8f, 0f))
        assertTrue(d.lastJolt >= BumpDetector.ASSIST && d.lastJolt < BumpDetector.LIGHT)
    }
}
