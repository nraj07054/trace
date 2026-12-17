package com.homeboundlabs.trace.clink

/**
 * The few things two phones say to each other during a clink, packed into a small frame:
 * [length][type][body…][crc16]. Sent over Google Nearby, which encrypts the connection.
 * Money is in minor units (paise).
 *
 * Pure Kotlin, so it is unit-tested on the JVM.
 */
sealed class ClinkMessage {
    /** Either phone, as soon as the two connect: who is here, so each screen can show the other nearby.
     *  The payer sends id 0. [avatar] is the index of the drawing the person picked. */
    data class Hello(val id: Int, val name: String, val avatar: Int = 0) : ClinkMessage()

    /** Friend → payer, on a clink before the bill is locked: "seat me". */
    data class Join(val guestId: Int, val name: String, val avatar: Int = 0) : ClinkMessage()

    /** Payer → friend: "you're in", with the bill so the friend's screen can show it.
     *  [title] is the category name; [note] is what the bill was for, such as "Dinner at Toit". */
    data class Seat(
        val roundId: Int, val guestId: Int, val total: Long, val hostName: String, val hostAvatar: Int = 0,
        val title: String = "", val note: String = "",
    ) : ClinkMessage()

    /** Friend → payer, on a clink after Cheers: "send my share". */
    data class Ready(val roundId: Int, val guestId: Int) : ClinkMessage()

    /** Payer → friend: the friend's final share and how many people split the bill. */
    data class Share(val roundId: Int, val guestId: Int, val share: Long, val people: Int, val total: Long) : ClinkMessage()

    /** Friend → payer: "got it", so the payer can mark the seat as done. */
    data class Ack(val roundId: Int, val guestId: Int) : ClinkMessage()

    /** Payer → friends not seated yet: "my phone just felt a clink". A friend's phone that felt a lighter
     *  tap at that moment counts it as its clink ([BumpDetector.ASSIST]). */
    object Knock : ClinkMessage()

    /** Either phone, right after connecting: its public key and its signature over this connection's
     *  token, so the other phone can check it's really on the other end ([PeerTrust]). */
    class Proof(val publicKey: ByteArray, val signature: ByteArray) : ClinkMessage() {
        override fun equals(other: Any?) = other is Proof && publicKey.contentEquals(other.publicKey) && signature.contentEquals(other.signature)
        override fun hashCode() = publicKey.contentHashCode() * 31 + signature.contentHashCode()
    }

    fun encode(): ByteArray {
        val w = Writer()
        when (this) {
            is Hello -> { w.u8(T_HELLO); w.i32(id); w.u8(avatar); w.name(name) }
            is Join -> { w.u8(T_JOIN); w.i32(guestId); w.u8(avatar); w.name(name) }
            is Seat -> { w.u8(T_SEAT); w.i32(roundId); w.i32(guestId); w.u40(total); w.u8(hostAvatar); w.short(title, TITLE_BYTES); w.short(note, NOTE_BYTES); w.name(hostName) }
            is Ready -> { w.u8(T_READY); w.i32(roundId); w.i32(guestId) }
            is Share -> { w.u8(T_SHARE); w.i32(roundId); w.i32(guestId); w.u40(share); w.u8(people); w.u40(total) }
            is Ack -> { w.u8(T_ACK); w.i32(roundId); w.i32(guestId) }
            is Proof -> { w.u8(T_PROOF); w.blob(publicKey); w.blob(signature) }
            Knock -> w.u8(T_KNOCK)
        }
        return Frame.wrap(w.bytes())
    }

    companion object {
        private const val T_JOIN = 1
        private const val T_SEAT = 2
        private const val T_READY = 3
        private const val T_SHARE = 4
        private const val T_ACK = 5
        private const val T_HELLO = 6
        private const val T_PROOF = 7
        private const val T_KNOCK = 8

        /** Longest name sent, in UTF-8 bytes; keeps every frame under [Frame.MAX_BODY]. */
        const val NAME_BYTES = 10

        /** Longest category name sent, in UTF-8 bytes: room for "Entertainment" and most custom names,
         *  so the friend's phone can find the same category. */
        const val TITLE_BYTES = 24

        /** Longest bill note sent, in UTF-8 bytes. The note field stops at this too, so both phones
         *  save the same words. */
        const val NOTE_BYTES = 60

        /** Decodes a frame body (CRC already checked), or null if it is not a message we know. */
        fun decode(body: ByteArray): ClinkMessage? = runCatching {
            val r = Reader(body)
            val m = when (r.u8()) {
                T_HELLO -> { val id = r.i32(); val a = r.u8(); Hello(id, r.rest(), a) }
                T_JOIN -> { val id = r.i32(); val a = r.u8(); Join(id, r.rest(), a) }
                T_SEAT -> { val round = r.i32(); val id = r.i32(); val t = r.u40(); val a = r.u8(); val title = r.short(); val note = r.short(); Seat(round, id, t, r.rest(), a, title, note) }
                T_READY -> Ready(r.i32(), r.i32())
                T_SHARE -> Share(r.i32(), r.i32(), r.u40(), r.u8(), r.u40())
                T_ACK -> Ack(r.i32(), r.i32())
                T_PROOF -> Proof(r.blob(), r.blob())
                T_KNOCK -> Knock
                else -> null
            }
            m?.takeIf { r.done() }
        }.getOrNull()

        /** Trims a name to [NAME_BYTES] of UTF-8 without cutting a character in half. */
        fun shortName(name: String, max: Int = NAME_BYTES): String = fitBytes(name.trim(), max).trim()

        /** Cuts [s] to at most [max] bytes of UTF-8, dropping whole characters (an emoji's two halves go together). */
        fun fitBytes(s: String, max: Int): String {
            var out = s
            while (out.toByteArray(Charsets.UTF_8).size > max) {
                val n = out.length
                out = if (n >= 2 && out[n - 1].isLowSurrogate() && out[n - 2].isHighSurrogate()) out.dropLast(2) else out.dropLast(1)
            }
            return out
        }
    }

    private class Writer {
        private val out = java.io.ByteArrayOutputStream()
        fun u8(v: Int) = out.write(v and 0xFF)
        fun i32(v: Int) = repeat(4) { u8(v ushr (24 - 8 * it)) }
        fun u40(v: Long) {
            require(v in 0 until (1L shl 40)) { "amount out of range" }
            repeat(5) { u8((v ushr (32 - 8 * it)).toInt()) }
        }
        fun name(s: String) = out.write(shortName(s).toByteArray(Charsets.UTF_8))
        /** A short text with its length first, for when another text follows it. */
        fun short(s: String, max: Int = NAME_BYTES) { val b = shortName(s, max).toByteArray(Charsets.UTF_8); u8(b.size); out.write(b) }
        /** Raw bytes with their length first (up to 120). */
        fun blob(b: ByteArray) { require(b.size <= 120) { "blob too long" }; u8(b.size); out.write(b) }
        fun bytes(): ByteArray = out.toByteArray()
    }

    private class Reader(private val b: ByteArray) {
        private var i = 0
        fun u8(): Int = b[i++].toInt() and 0xFF
        fun i32(): Int = (0 until 4).fold(0) { acc, _ -> (acc shl 8) or u8() }
        fun u40(): Long = (0 until 5).fold(0L) { acc, _ -> (acc shl 8) or u8().toLong() }
        fun short(): String { val n = u8(); require(i + n <= b.size); return String(b, i, n, Charsets.UTF_8).also { i += n } }
        fun blob(): ByteArray { val n = u8(); require(i + n <= b.size); return b.copyOfRange(i, i + n).also { i += n } }
        fun rest(): String = String(b, i, b.size - i, Charsets.UTF_8).also { i = b.size }
        fun done() = i == b.size
    }
}

/** Length prefix and CRC around a message body. */
object Frame {
    /** Room for a [ClinkMessage.Proof]: a P-256 public key (91 bytes) and its signature (up to 72). */
    const val MAX_BODY = 200

    fun wrap(body: ByteArray): ByteArray {
        require(body.size in 1..MAX_BODY) { "body too long: ${body.size}" }
        val crc = crc16(body)
        return byteArrayOf(body.size.toByte()) + body + byteArrayOf((crc ushr 8).toByte(), crc.toByte())
    }

    /** Total frame length implied by its first byte, or null if the length is impossible. */
    fun lengthFromHeader(first: Int): Int? = (first and 0xFF).takeIf { it in 1..MAX_BODY }?.let { it + 3 }

    /** The body if the frame is complete and its CRC matches. */
    fun unwrap(frame: ByteArray): ByteArray? {
        if (frame.isEmpty()) return null
        val total = lengthFromHeader(frame[0].toInt()) ?: return null
        if (frame.size != total) return null
        val body = frame.copyOfRange(1, total - 2)
        val crc = ((frame[total - 2].toInt() and 0xFF) shl 8) or (frame[total - 1].toInt() and 0xFF)
        return body.takeIf { crc16(it) == crc }
    }

    /** CRC-16/CCITT-FALSE. */
    fun crc16(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }
}
