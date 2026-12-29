// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import java.time.Instant
import java.util.Locale

/**
 * Measures a ranking against real listening history (QueueReplay.swift):
 * for every episode the user started, rebuild the queue as the ranking
 * would have built it just before, and see where the episode was.
 */
data class QueueReplay(
    val ranker: QueueRanker,
    val perShowLimit: Int = 3,
    /** How old a candidate may be, in seconds. */
    val window: Double = 90 * 86_400.0,
    /** How far back history counts, in seconds. */
    val historyWindow: Double = 180 * 86_400.0,
) {
    data class Episode(val key: String, val podcastKey: String, val publishedAt: Instant?, val firstSeenAt: Instant) {
        internal val date: Instant get() = publishedAt ?: firstSeenAt
    }

    data class Result(
        val plays: Int = 0,
        val first: Int = 0,
        val topFive: Int = 0,
        val missing: Int = 0,
        val reciprocalRankSum: Double = 0.0,
        val topSkips: Int = 0,
    ) {
        val firstRate: Double get() = if (plays == 0) 0.0 else first.toDouble() / plays
        val topFiveRate: Double get() = if (plays == 0) 0.0 else topFive.toDouble() / plays
        val meanReciprocalRank: Double get() = if (plays == 0) 0.0 else reciprocalRankSum / plays

        val summary: String
            get() {
                fun percent(value: Double) = String.format(Locale.ROOT, "%.0f %%", value * 100)
                return "$plays plays: first ${percent(firstRate)}, top 5 ${percent(topFiveRate)}, " +
                    "MRR ${String.format(Locale.ROOT, "%.2f", meanReciprocalRank)}, not queued $missing, top skipped $topSkips"
            }
    }

    private val limit = maxOf(1, perShowLimit)

    fun run(episodes: List<Episode>, history: List<ListeningSignal>): Result {
        val sorted = history.sortedBy { it.at }
        var result = Result()
        val counted = mutableSetOf<String>()
        sorted.forEachIndexed { index, play ->
            if (play.kind != ListeningSignal.Kind.Started || play.origin == ListeningSignal.Origin.Automatic) return@forEachIndexed
            if (!counted.add(play.episodeKey)) return@forEachIndexed
            val before = sorted.subList(0, index).filter { secondsBetween(play.at, it.at) <= historyWindow }
            val queue = rebuild(episodes, before, play.at)
            result = result.copy(plays = result.plays + 1)
            val place = queue.indexOf(play.episodeKey)
            if (place < 0) {
                result = result.copy(missing = result.missing + 1)
                return@forEachIndexed
            }
            result = result.copy(
                first = result.first + if (place == 0) 1 else 0,
                topFive = result.topFive + if (place < 5) 1 else 0,
                reciprocalRankSum = result.reciprocalRankSum + 1.0 / (place + 1),
            )
        }

        // How often the queue's first suggestion was a miss: started from the
        // top of Up Next, then skipped early.
        val startedFromTop = mutableSetOf<String>()
        for (signal in sorted) {
            when {
                signal.kind == ListeningSignal.Kind.Started && signal.origin == ListeningSignal.Origin.QueueTop ->
                    startedFromTop += signal.episodeKey
                signal.kind == ListeningSignal.Kind.Skipped || signal.kind == ListeningSignal.Kind.Dismissed ->
                    if (startedFromTop.remove(signal.episodeKey) && (signal.fractionHeard ?: 0.0) < ranker.mostlyHeard) {
                        result = result.copy(topSkips = result.topSkips + 1)
                    }
            }
        }
        return result
    }

    /** The queue as the ranking would have built it at [date]. */
    internal fun rebuild(episodes: List<Episode>, history: List<ListeningSignal>, date: Instant): List<String> =
        ranker.rank(candidates(episodes, history, date), history, now = date).map { it.episodeKey }

    /** The candidates the queue would have been built from at [date]. */
    internal fun candidates(episodes: List<Episode>, history: List<ListeningSignal>, date: Instant): List<QueueCandidate> {
        val finished = history.filter { it.kind == ListeningSignal.Kind.Finished }.map { it.episodeKey }.toSet()
        val started = history.filter { it.kind == ListeningSignal.Kind.Started }.map { it.episodeKey }.toSet()
        val byShow = episodes
            .filter { it.date <= date && it.key !in finished }
            .filter { it.key in started || secondsBetween(date, it.date) <= window }
            .groupBy { it.podcastKey }
        val candidates = mutableListOf<QueueCandidate>()
        for (showEpisodes in byShow.values) {
            showEpisodes.sortedByDescending { it.date }.forEachIndexed { offset, episode ->
                if (offset < limit || episode.key in started) {
                    candidates += QueueCandidate(
                        episode.key, episode.podcastKey, episode.publishedAt,
                        minOf(episode.firstSeenAt, episode.date),
                        // Only whether it was started matters to the ranking.
                        position = if (episode.key in started) 1.0 else 0.0,
                    )
                }
            }
        }
        return candidates.sortedBy { it.episodeKey }
    }

    data class ListResult(val plays: Int = 0, val inTopics: Int = 0, val inSuggestions: Int = 0, val topicsShown: Int = 0) {
        val summary: String
            get() = "$plays picks off the top: in Topics $inTopics, in Suggestions $inSuggestions; " +
                "Topics list had entries at $topicsShown of them"
    }

    /**
     * For each episode the user picked other than from the top of Up Next,
     * rebuilds the Topics and Suggestions lists as they would have been just
     * before, and checks whether it was in the first [depth].
     */
    fun runLists(
        episodes: List<Episode>,
        history: List<ListeningSignal>,
        topics: Map<String, List<String>>,
        depth: Int = 10,
    ): ListResult {
        val sorted = history.sortedBy { it.at }
        var result = ListResult()
        val counted = mutableSetOf<String>()
        sorted.forEachIndexed { index, play ->
            if (play.kind != ListeningSignal.Kind.Started || play.origin != ListeningSignal.Origin.Chosen) return@forEachIndexed
            if (!counted.add(play.episodeKey)) return@forEachIndexed
            val before = sorted.subList(0, index).filter { secondsBetween(play.at, it.at) <= historyWindow }
            val pool = candidates(episodes, before, play.at)
            val topicList = ranker.topicList(pool, before, topics, play.at)
            val suggestions = ranker.suggestionList(pool, before, play.at)
            result = result.copy(
                plays = result.plays + 1,
                topicsShown = result.topicsShown + if (topicList.isNotEmpty()) 1 else 0,
                inTopics = result.inTopics + if (topicList.take(depth).any { it.episodeKey == play.episodeKey }) 1 else 0,
                inSuggestions = result.inSuggestions +
                    if (suggestions.take(depth).any { it.episodeKey == play.episodeKey }) 1 else 0,
            )
        }
        return result
    }
}
