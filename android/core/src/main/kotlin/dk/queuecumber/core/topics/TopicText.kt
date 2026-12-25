// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.Episode

/**
 * The text topics are found in: the episode's title, its show notes with
 * the HTML, links and usual boilerplate (sponsors, "follow us", codes)
 * taken out, and the feed's own keywords. Only what the feed already gave
 * this device; nothing is fetched for it.
 */
data class TopicText(
    val title: String,
    val body: String,
    val keywords: List<String> = emptyList(),
    /** The show's name, which is never a topic of its episodes. Not part of [hash]. */
    val show: String = "",
) {
    /** Changes when the text does, so changed show notes are tagged again. FNV-1a, as on iOS. */
    val hash: String
        get() {
            var value = 0xcbf29ce484222325uL
            val joined = (listOf(title, body) + keywords).joinToString("\u001F")
            for (byte in joined.toByteArray(Charsets.UTF_8)) {
                value = value xor (byte.toUByte().toULong())
                value *= 0x00000100000001B3uL
            }
            return value.toString(16)
        }

    val isEmpty: Boolean get() = title.isEmpty() && body.isEmpty() && keywords.isEmpty()

    companion object {
        /** The longer of the cleaned show notes and description, cut at about [maxBodyLength] characters. */
        fun of(episode: Episode, show: String = "", maxBodyLength: Int = 2_000): TopicText {
            val notes = episode.showNotes?.let(::clean) ?: ""
            val summary = episode.summary?.let(::clean) ?: ""
            val body = if (notes.length >= summary.length) notes else summary
            return TopicText(episode.title.trim(), body.take(maxBodyLength), episode.keywords, show)
        }

        /**
         * Lines with any of these are ads, calls to action or credits, not
         * what the episode is about. Lower case; Danish and English.
         */
        val boilerplate = listOf(
            "sponsor", "annonce", "reklame", "promo code", "promokode", "rabatkode", "discount code",
            "use code", "brug koden", "patreon", "support the show", "support us", "støt podcasten", "støt os",
            "follow us", "følg os", "subscribe", "abonnér", "abonner på", "rate and review", "rate us",
            "giv os en anmeldelse", "ad choices", "privacy policy", "privatlivspolitik", "acast", "podtrac",
            "omny", "megaphone", "simplecast", "libsyn", "hosted on", "hosted by", "learn more about",
            "instagram", "facebook", "twitter", "tiktok", "youtube", "linkedin", "newsletter", "nyhedsbrev",
            "produced by", "produceret af", "redigeret af", "edited by", "music by", "musik:", "copyright",
            "©", "all rights reserved", "transcript", "timestamps", "chapters:", "kapitler:",
        )

        private val blocks = Regex("<\\s*(br|/p|p|/li|li|/div|div|/h[1-6]|h[1-6]|/tr|hr)\\b[^>]*>", RegexOption.IGNORE_CASE)
        private val tags = Regex("<[^>]+>")
        private val links = Regex("(https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)
        private val emails = Regex("\\S+@\\S+\\.\\S+")
        private val spaces = Regex("\\s+")
        private val numeric = Regex("&#(x?)([0-9a-fA-F]+);")

        /** Plain text from show notes: HTML and links out, entities decoded, boilerplate lines dropped. */
        fun clean(html: String): String {
            var text = html.replace(blocks, "\n")
            text = text.replace(tags, " ")
            text = decodeEntities(text)
            text = text.replace(links, " ").replace(emails, " ")
            return text.split('\n', '\r', ' ', ' ').mapNotNull { line ->
                val collapsed = line.replace(spaces, " ").trim()
                val lower = collapsed.lowercase()
                when {
                    collapsed.isEmpty() -> null
                    boilerplate.any { lower.contains(it) } -> null
                    // Lines of only punctuation, numbers or a timestamp.
                    collapsed.none(Char::isLetter) -> null
                    else -> collapsed
                }
            }.joinToString("\n")
        }

        private val named = mapOf(
            "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'", "&#39;" to "'",
            "&nbsp;" to " ", "&aelig;" to "æ", "&oslash;" to "ø", "&aring;" to "å", "&AElig;" to "Æ",
            "&Oslash;" to "Ø", "&Aring;" to "Å", "&hellip;" to "…", "&ndash;" to "–", "&mdash;" to "—",
            "&rsquo;" to "’", "&lsquo;" to "‘", "&rdquo;" to "”", "&ldquo;" to "“",
        )

        fun decodeEntities(text: String): String {
            if ('&' !in text) return text
            var result = text
            for ((entity, value) in named) result = result.replace(entity, value)
            // Numeric entities: &#228; and &#xE4;
            result = numeric.replace(result) { match ->
                val code = match.groupValues[2].toIntOrNull(if (match.groupValues[1] == "x") 16 else 10)
                if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
            }
            // Last, so "&amp;lt;" stays "&lt;" as written.
            return result.replace("&amp;", "&")
        }
    }
}
