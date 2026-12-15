// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.text.format.DateUtils
import java.time.Instant
import java.util.Locale
import kotlin.math.max

object Format {
    /** "1:02:03" or "2:03", for the player's clock. */
    fun clock(seconds: Double): String {
        val total = max(0.0, seconds).toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** "1 h 5 min" or "45 min", for a list row. */
    fun length(seconds: Double, hours: String, minutes: String): String {
        // Round to the minute first, so 1:59:40 reads "2 h", not "1 h 60 min".
        val minutesTotal = (max(0.0, seconds).toLong() + 30) / 60
        val h = minutesTotal / 60
        val m = minutesTotal % 60
        return when {
            h > 0 && m > 0 -> "$h $hours $m $minutes"
            h > 0 -> "$h $hours"
            else -> "${max(1, m)} $minutes"
        }
    }

    /** "2 hours ago", "Yesterday", "3 Dec": in the device's language. */
    fun ago(at: Instant, now: Instant = Instant.now()): String =
        DateUtils.getRelativeTimeSpanString(at.toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_MONTH).toString()

    /** "1.5×", "1×". */
    fun speed(speed: Double): String = speed.toBigDecimal().stripTrailingZeros().toPlainString() + "×"

    /** The speeds the player offers, on every platform (PlaybackSpeeds.swift). */
    val speeds = listOf(0.8, 1.0, 1.2, 1.5, 1.75, 2.0, 2.5, 3.0)
}
