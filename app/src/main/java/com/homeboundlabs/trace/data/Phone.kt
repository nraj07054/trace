package com.homeboundlabs.trace.data

/** Phone numbers for opening a person's WhatsApp chat. Pure functions, so they can be tested. */
object Phone {
    /**
     * Turns what the user typed or picked into WhatsApp's form: digits with the country code, no "+".
     * A 10-digit Indian mobile gets "91" in front; a leading 0 (trunk prefix) is dropped first.
     * Returns null for anything too short or too long to be a phone number.
     */
    fun normalize(raw: String, defaultCountry: String = "91"): String? {
        val trimmed = raw.trim()
        val plus = trimmed.startsWith("+") || trimmed.startsWith("00")
        var digits = trimmed.filter { it.isDigit() }
        if (trimmed.startsWith("00")) digits = digits.drop(2)
        if (!plus) {
            digits = digits.trimStart('0')
            if (digits.length == 10) digits = defaultCountry + digits
        }
        return digits.takeIf { it.length in 11..15 }
    }

    /** "+91 98765 43210" for display. */
    fun pretty(normalized: String): String {
        if (normalized.startsWith("91") && normalized.length == 12) {
            val n = normalized.drop(2)
            return "+91 ${n.take(5)} ${n.drop(5)}"
        }
        return "+$normalized"
    }
}
