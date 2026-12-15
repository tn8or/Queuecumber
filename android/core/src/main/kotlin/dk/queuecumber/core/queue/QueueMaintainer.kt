// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.QueueInputs
import dk.queuecumber.core.storage.QueueOrigin
import dk.queuecumber.core.storage.QueuePick
import dk.queuecumber.core.storage.episodeTopics
import dk.queuecumber.core.storage.queueInputs
import dk.queuecumber.core.storage.updateQueue
import java.time.Instant

/**
 * Rebuilds the queue from the library with [QueueRanker]: after a refresh,
 * and when the listening history changes. Manual placements stay put.
 * The port of QueuecumberKit's Refresh/QueueMaintainer.swift.
 */
data class QueueMaintainer(
    val ranker: QueueRanker = QueueRanker(),
    /** Only the newest this many unplayed episodes of a show are candidates. Started ones always are. */
    val perShowLimit: Int = 3,
    /** How far back the listening history counts (it fades anyway), in seconds. */
    val historyWindow: Double = 180 * 86_400.0,
) {
    private val limit = maxOf(1, perShowLimit)

    private fun historySince(now: Instant): Instant = now.minusMillis((historyWindow * 1000).toLong())

    fun rebuild(library: Library, now: Instant = Instant.now()) =
        library.updateQueue(historySince = historySince(now), now = now) { inputs -> order(inputs, now) }

    /** The ranking itself, separate from the database so it can be tested. */
    internal fun order(inputs: QueueInputs, now: Instant): List<QueuePick> {
        val candidates = candidates(inputs)
        val history = signals(inputs.history, inputs.publishedDates)
        // A finished episode leaves the queue even if it was placed by hand.
        val manual = inputs.queue
            .filter { it.origin == QueueOrigin.Manual && inputs.playStates[it.episodeKey]?.completedAt == null }
            .map { ManualPlacement(it.episodeKey, it.position) }
        return ranker.rank(candidates, history, manual, now = now).map { QueuePick(it.episodeKey, it.reason.raw) }
    }

    /** Newest [perShowLimit] per show, plus anything started; not what was placed by hand. */
    internal fun candidates(inputs: QueueInputs): List<QueueCandidate> {
        val manualKeys = inputs.queue.filter { it.origin == QueueOrigin.Manual }.map { it.episodeKey }.toSet()
        val startedKeys = inputs.playStates.values
            .filter { it.completedAt == null && it.position > 0 }.map { it.episodeKey }.toSet()
        val chosen = mutableListOf<Episode>()
        for (episodes in inputs.candidates.filter { it.key !in manualKeys }.groupBy { it.podcastKey }.values) {
            episodes.sortedByDescending { it.publishedAt ?: it.firstSeenAt }.forEachIndexed { offset, episode ->
                if (offset < limit || episode.key in startedKeys) chosen += episode
            }
        }
        return chosen.map { episode ->
            val state = inputs.playStates[episode.key]
            QueueCandidate(
                episode.key, episode.podcastKey, episode.publishedAt, episode.firstSeenAt,
                position = state?.position ?: 0.0,
                completed = state?.completedAt != null,
            )
        }
    }

    /** The Topics and Suggestions lists, from the same candidates and history as the queue. Read-only. */
    fun lists(library: Library, now: Instant = Instant.now()): Pair<List<ListPick>, List<ListPick>> {
        val inputs = library.queueInputs(historySince = historySince(now), now = now)
        val candidates = candidates(inputs)
        val history = signals(inputs.history, inputs.publishedDates)
        val keys = candidates.map { it.episodeKey }.toSet() + history.map { it.episodeKey }
        val topics = library.episodeTopics(keys).mapValues { it.value.topics }
        return ranker.topicList(candidates, history, topics, now) to ranker.suggestionList(candidates, history, now)
    }

    companion object {
        /** Listening events as the ranking reads them. */
        fun signals(events: List<ListeningEvent>, publishedDates: Map<String, Instant> = emptyMap()): List<ListeningSignal> {
            // An episode started as the exploration pick stays one: once
            // started, a rebuild calls it "in progress", so a later skip no
            // longer says "explore" by itself.
            val exploreReason = QueueReason.Explore.raw
            val firstExploredStart = mutableMapOf<String, Instant>()
            for (event in events) {
                if (event.kind.raw == "started" && event.queueReason == exploreReason) {
                    val known = firstExploredStart[event.episodeKey]
                    firstExploredStart[event.episodeKey] = if (known == null || event.at < known) event.at else known
                }
            }
            return events.mapNotNull { event ->
                val kind = ListeningSignal.Kind.of(event.kind.raw) ?: return@mapNotNull null
                val since = firstExploredStart[event.episodeKey]
                val explored = event.queueReason == exploreReason || (since != null && event.at >= since)
                ListeningSignal(
                    event.episodeKey, event.podcastKey, kind, event.at,
                    fractionHeard = event.fractionHeard, explored = explored,
                    origin = origin(event), publishedAt = publishedDates[event.episodeKey],
                )
            }
        }

        /** How a started episode came to be started. */
        internal fun origin(event: ListeningEvent): ListeningSignal.Origin {
            val source = event.source
            if (event.kind.raw != "started" || source == null) return ListeningSignal.Origin.Unknown
            return when (source) {
                ListeningSource.Automatic, ListeningSource.Remote -> ListeningSignal.Origin.Automatic
                ListeningSource.Other -> ListeningSignal.Origin.Unknown
                ListeningSource.UpNext, ListeningSource.Latest, ListeningSource.Show, ListeningSource.Player, ListeningSource.Car ->
                    if (event.queuePosition == 0) ListeningSignal.Origin.QueueTop else ListeningSignal.Origin.Chosen
            }
        }
    }
}
