// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.queue
import java.text.Normalizer
import java.util.Locale

/**
 * What someone asked the assistant to play: "Play podcasts" is Up Next, "Play
 * Genstart on Queuecumber" that series. The same rules as iOS's
 * VoiceRequest.swift; shared-tests/voice/requests.json checks both.
 */
sealed interface VoiceRequest {
    data object UpNext : VoiceRequest

    /** The key of one of the user's series. */
    data class OneSeries(val key: String) : VoiceRequest

    /** Something by name that isn't among the user's series. */
    data object Unknown : VoiceRequest

    data class Series(val key: String, val title: String)

    companion object {
        /** @param query what the assistant heard: often only the name, sometimes the whole sentence, or nothing. */
        fun of(query: String?, series: List<Series>): VoiceRequest {
            val asked = words(query.orEmpty())
            val titles = series.map { it.key to words(it.title) }.filter { it.second.isNotEmpty() }
            titles.firstOrNull { it.second == asked }?.let { return OneSeries(it.first) }

            val name = withoutFiller(asked)
            if (name.isEmpty()) return UpNext
            val found = titles.firstOrNull { withoutFiller(it.second) == name }
                ?: titles.filter { it.second.containsRun(name) }.minByOrNull { it.second.size }
                ?: titles.filter { name.containsRun(it.second) }.maxByOrNull { it.second.size }
            return found?.let { OneSeries(it.first) } ?: Unknown
        }

        /**
         * The episode to play when a series was asked for: its first one in Up
         * Next (which knows the order of a serial), else its newest unfinished one.
         */
        fun episode(newestFirst: List<String>, upNext: List<String>, isFinished: (String) -> Boolean): String? =
            upNext.firstOrNull { it in newestFirst }
                ?: newestFirst.firstOrNull { !isFinished(it) }
                ?: newestFirst.firstOrNull()

        /** Lowercase words without accents and signs, which aren't heard. */
        private fun words(text: String): List<String> =
            Normalizer.normalize(text, Normalizer.Form.NFD)
                .replace(accents, "")
                .lowercase(Locale.ROOT)
                .split(notWord)
                .filter(String::isNotEmpty)

        private fun withoutFiller(words: List<String>): List<String> =
            words.dropWhile { it in filler }.dropLastWhile { it in filler }

        private fun List<String>.containsRun(run: List<String>): Boolean =
            windowed(run.size).any { it == run }

        private val accents = Regex("\\p{Mn}+")
        private val notWord = Regex("[^\\p{L}\\p{Nd}]+")

        /** Words around a name, in English and Danish, that say nothing about which series is meant. */
        private val filler = setOf(
            "play", "start", "listen", "to", "afspil", "spil", "lyt", "til", "hør",
            "podcast", "podcasts", "podcasten", "podcastene", "music", "musik",
            "a", "the", "my", "some", "en", "et", "min", "mine", "nogle", "noget",
            "on", "in", "from", "with", "pa", "i", "fra", "med", "app", "appen",
            "up", "next", "næste",
            // The app's name, and what speech recognition makes of it.
            "queuecumber", "cucumber", "queue", "cumber", "q",
        )
    }
}

/** The key of the episode [query] asks for; null when no series fits, or there's nothing to play. */
fun Library.episodeForVoice(query: String?): String? {
    val upNext = queue().map { it.episodeKey }
    val request = VoiceRequest.of(query, subscriptions().map { VoiceRequest.Series(it.key, it.title) })
    return when (request) {
        VoiceRequest.UpNext -> upNext.firstOrNull()
        is VoiceRequest.OneSeries -> VoiceRequest.episode(episodes(request.key).map { it.key }, upNext) { playState(it)?.completedAt != null }
        VoiceRequest.Unknown -> null
    }
}
