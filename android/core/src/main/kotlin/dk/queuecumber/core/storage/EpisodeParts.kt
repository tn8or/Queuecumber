// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import java.util.Locale

/**
 * Episodes published in parts ("Harbours pt1", "Harbours pt2"). The same
 * rules as iOS's EpisodeParts.swift; both check them against
 * shared-tests/topics/parts.json.
 */
object EpisodeParts {
    private val marker = Regex("(pt|part|del|ep|eps|episode|afsnit|kapitel|chapter|season|sæson)[ .:#-]*[0-9]+( *(/|of|af) *[0-9]+)?")
    private val part = Regex("(^|[^\\p{L}\\p{N}])((pt|part|del)[ .:#-]*[0-9]+( *(/|of|af) *[0-9]+)?|[0-9]+ */ *[0-9]+)(?![\\p{L}\\p{N}])")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val trailingPart = Regex(
        "[^\\p{L}\\p{N}]+(pt|part|del)[ .:#-]*[0-9]+( *(/|of|af) *[0-9]+)?[^\\p{L}\\p{N}]*$",
        setOf(RegexOption.IGNORE_CASE),
    )

    /** True for a topic that only says which part or episode it is, such as "pt1", "Del 2" or "Episode 12". */
    fun isMarker(topic: String): Boolean = marker.matches(topic.trim().lowercase(Locale.ROOT))

    /** A topic without the part at its end: "Harbours pt1" is "Harbours". */
    fun withoutPart(topic: String): String = topic.replace(trailingPart, "")

    /**
     * The title without its part, in lower case and without punctuation:
     * the same for every part of one episode. A title that is nothing but
     * its part is kept, so "Part 1" and "Part 2" stay apart.
     */
    fun title(title: String): String {
        val lower = title.lowercase(Locale.ROOT)
        val whole = words(lower.replace(part, " "))
        return whole.ifEmpty { words(lower) }
    }

    private fun words(text: String): String = text.split(separators).filter(String::isNotEmpty).joinToString(" ")
}
