// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateUtils
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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

    /** The largest whole unit of an age, for [shortAge]. */
    enum class AgeUnit(val chrono: ChronoUnit) {
        Year(ChronoUnit.YEARS), Month(ChronoUnit.MONTHS), Week(ChronoUnit.WEEKS),
        Day(ChronoUnit.DAYS), Hour(ChronoUnit.HOURS), Minute(ChronoUnit.MINUTES),
    }

    /**
     * How old something is, in its largest whole unit, by the calendar.
     * Under a minute counts as one minute; nothing for a time in the future.
     */
    fun age(at: Instant, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, AgeUnit>? {
        if (at > now) return null
        val from = minOf(at, now.minusSeconds(60)).atZone(zone)
        val to = now.atZone(zone)
        for (unit in AgeUnit.entries) {
            val count = unit.chrono.between(from, to)
            if (count >= 1) return count to unit
        }
        return null
    }

    /**
     * "45 min", "3 hr", "2 days" ("3 t", "2 d." in Danish): short, in the
     * device's language, for the car's rows (CarPlayTab.shortAge).
     */
    fun shortAge(at: Instant, now: Instant = Instant.now(), locale: Locale = Locale.getDefault()): String? {
        val (count, unit) = age(at, now) ?: return null
        val measure = when (unit) {
            AgeUnit.Year -> MeasureUnit.YEAR
            AgeUnit.Month -> MeasureUnit.MONTH
            AgeUnit.Week -> MeasureUnit.WEEK
            AgeUnit.Day -> MeasureUnit.DAY
            AgeUnit.Hour -> MeasureUnit.HOUR
            AgeUnit.Minute -> MeasureUnit.MINUTE
        }
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).format(Measure(count, measure))
    }

    /** "Series · 3 hr": the series first, so a cut-off line loses the age, not the series. */
    fun withAge(show: String?, at: Instant?, now: Instant = Instant.now()): String? {
        val age = at?.let { shortAge(it, now) } ?: return show
        return if (show.isNullOrEmpty()) age else "$show · $age"
    }

    /** "1.5×", "1×". */
    fun speed(speed: Double): String = speed.toBigDecimal().stripTrailingZeros().toPlainString() + "×"

    /** The speeds the player offers, on every platform (PlaybackSpeeds.swift). */
    val speeds = listOf(0.8, 1.0, 1.2, 1.5, 1.75, 2.0, 2.5, 3.0)
}
