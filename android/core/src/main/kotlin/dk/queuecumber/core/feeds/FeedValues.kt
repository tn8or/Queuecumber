// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * RSS pubDate values (RFC 822, with the usual real-world variations):
 * an optional day name, a one- or two-digit day, seconds optional, and a
 * numeric offset or a zone name.
 */
internal object Rfc822Date {
    private val pattern = Regex(
        """^(?:[A-Za-z]{3},\s*)?(\d{1,2})\s+([A-Za-z]{3})\s+(\d{4})\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s+([+-]\d{4}|[A-Za-z]{1,5})$""",
    )
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val zones = mapOf(
        "GMT" to 0, "UT" to 0, "UTC" to 0, "Z" to 0,
        "EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5,
        "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7,
        "BST" to 1, "CET" to 1, "CEST" to 2,
    )

    /** Seconds since 1970, or null. */
    fun parse(string: String): Long? {
        val m = pattern.matchEntire(string.trim()) ?: return null
        val (d, mon, y, h, min, s, zone) = m.destructured
        val month = months.indexOf(mon.lowercase()).takeIf { it >= 0 } ?: return null
        val offsetSeconds = if (zone[0] == '+' || zone[0] == '-') {
            val sign = if (zone[0] == '-') -1 else 1
            sign * (zone.substring(1, 3).toInt() * 3600 + zone.substring(3, 5).toInt() * 60)
        } else {
            (zones[zone.uppercase()] ?: return null) * 3600
        }
        return try {
            LocalDateTime.of(y.toInt(), month + 1, d.toInt(), h.toInt(), min.toInt(), s.ifEmpty { "0" }.toInt())
                .toEpochSecond(ZoneOffset.ofTotalSeconds(offsetSeconds))
        } catch (_: java.time.DateTimeException) {
            null
        }
    }
}

/** <itunes:duration>: plain seconds ("3600", "3600.5"), "MM:SS" or "HH:MM:SS". */
internal object ITunesDuration {
    private val number = Regex("""[0-9]+(\.[0-9]+)?""")

    fun parse(string: String): Double? {
        val parts = string.split(':')
        if (parts.size !in 1..3) return null
        var total = 0.0
        for (part in parts) {
            if (!number.matches(part)) return null
            val value = part.toDoubleOrNull() ?: return null
            if (!value.isFinite()) return null
            total = total * 60 + value
        }
        return if (total > 0 && total.isFinite()) total else null
    }
}
