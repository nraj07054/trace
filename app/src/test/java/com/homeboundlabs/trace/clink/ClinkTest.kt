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
        ClinkMessage.Seat(42, 7, 1_200_00, "Nikhil"),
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
        assertTrue(ClinkMessage.Seat(1, 2, 3, "A very long name indeed").encode().size <= Frame.MAX_BODY + 3)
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

class ToneModemTest {
    private val modem = ToneModem()
    private val msg = ClinkMessage.Seat(0x1234_5678, 99, 1_200_00, "Nikhil")

    @Test fun `a clean tune decodes`() {
        val found = modem.demodulate(modem.modulate(msg.encode()))
        assertNotNull(found)
        assertEquals(msg, ClinkMessage.decode(Frame.unwrap(found!!.frame)!!))
    }

    @Test fun `the tune is short`() {
        assertTrue(modem.seconds(msg.encode().size) < 1.5)
    }

    @Test fun `decodes after silence, noise, a quieter speaker and a hum`() {
        val rnd = Random(7)
        val tune = modem.modulate(msg.encode(), volume = 0.25f)
        val lead = 12_345 // not a multiple of anything
        val s = FloatArray(lead + tune.size + 8_000)
        for (i in tune.indices) s[lead + i] = tune[i]
        for (i in s.indices) {
            s[i] += (rnd.nextFloat() - 0.5f) * 0.12f // hiss
            s[i] += 0.08f * sin(2 * PI * 150 * i / 44_100).toFloat() // fan or mains hum
        }
        val found = modem.demodulate(s)
        assertNotNull(found)
        assertEquals(msg, ClinkMessage.decode(Frame.unwrap(found!!.frame)!!))
        assertTrue(found.endIndex in lead until s.size)
    }

    @Test fun `half a tune is not a frame`() {
        val tune = modem.modulate(msg.encode())
        assertNull(modem.demodulate(tune.copyOf(tune.size / 2)))
    }

    @Test fun `silence and noise give nothing`() {
        val rnd = Random(1)
        assertNull(modem.demodulate(FloatArray(44_100)))
        assertNull(modem.demodulate(FloatArray(44_100) { (rnd.nextFloat() - 0.5f) * 0.6f }))
    }

    @Test fun `works at 48 kHz too`() {
        val m48 = ToneModem(48_000)
        val found = m48.demodulate(m48.modulate(msg.encode()))
        assertEquals(msg, ClinkMessage.decode(Frame.unwrap(found!!.frame)!!))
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
}
