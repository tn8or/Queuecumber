// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import java.time.Instant
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.tanh

// The Up Next ranking: a port of QueuecumberKit's Queue/QueueRanker.swift.
// The same rules and numbers; the shared test data (shared-tests/queue)
// checks that both apps build the same queue from the same history.

private const val DAY = 86_400.0

/** Seconds from [b] to [a], like Swift's a.timeIntervalSince(b). */
internal fun secondsBetween(a: Instant, b: Instant): Double =
    (a.epochSecond - b.epochSecond) + (a.nano - b.nano) / 1e9

/** Swift's timeIntervalSinceReferenceDate (seconds since 2001-01-01). */
internal fun sinceReferenceDate(instant: Instant): Double = secondsBetween(instant, Instant.ofEpochSecond(978_307_200))

/** Swift's Date.distantPast, as seconds since the reference date. */
internal const val DISTANT_PAST_SINCE_REFERENCE = -63_114_076_800.0

/** The day number the exploration draw is seeded with, so it stays put within a day. */
internal fun dayNumber(now: Instant): Int = floor(secondsBetween(now, Instant.EPOCH) / DAY).toInt()

/** An episode that could go in the queue. */
data class QueueCandidate(
    val episodeKey: String,
    val podcastKey: String,
    val publishedAt: Instant?,
    /** When this device first saw the episode; used when there is no date. */
    val firstSeenAt: Instant,
    /** Seconds already listened to. Above zero means started. */
    val position: Double = 0.0,
    val completed: Boolean = false,
) {
    internal val date: Instant get() = publishedAt ?: firstSeenAt
}

/** A listening event, as the ranking reads it. */
data class ListeningSignal(
    val episodeKey: String,
    val podcastKey: String,
    val kind: Kind,
    val at: Instant,
    /** How far into the episode (0..1) the user was, when known. */
    val fractionHeard: Double? = null,
    /** The episode was in the exploration slot: a skip counts half. */
    val explored: Boolean = false,
    /** For started: how the user came to start it. */
    val origin: Origin = Origin.Unknown,
    /** When the episode came out, when known. */
    val publishedAt: Instant? = null,
) {
    enum class Kind(val raw: String) {
        Started("started"), Finished("finished"), Skipped("skipped"), Abandoned("abandoned"),
        RemovedFromQueue("removedFromQueue"), MovedUp("movedUp"), MovedDown("movedDown"),

        /** "Skip This Episode": out of the queue, held against the show a little. */
        Dismissed("dismissed"),

        /** Left unfinished for another episode; neutral. */
        Switched("switched"),
        ;

        companion object {
            fun of(raw: String): Kind? = entries.firstOrNull { it.raw == raw }
        }
    }

    /** How an episode came to be started. */
    enum class Origin {
        /** Not known (older events). */
        Unknown,

        /** The player moved on by itself, or a remote's "next" button. */
        Automatic,

        /** The first entry in Up Next: what the queue suggested. */
        QueueTop,

        /** Picked over the queue's first suggestion. A clear "yes" to the show. */
        Chosen,
    }
}

/** An entry the user placed by hand. The ranking never moves it. */
data class ManualPlacement(val episodeKey: String, val position: Int)

/** Why an episode is where it is. The raw value is stored with the queue entry and with listening events. */
enum class QueueReason(val raw: String) {
    Manual("manual"),
    PinnedShow("pinnedShow"),
    InProgress("inProgress"),
    FavouriteShow("favouriteShow"),
    New("new"),

    /** Something different: a show you haven't heard lately (the exploration slot). */
    Explore("explore"),
}

data class RankedEntry(val episodeKey: String, val score: Double, val reason: QueueReason)

/**
 * Queue ranking (see "Queue ranking" in docs/ARCHITECTURE.md): plain,
 * explainable rules over listening history.
 */
data class QueueRanker(
    /** How fast the history of a show fades. */
    val affinityHalfLife: Double = 60 * DAY,
    /** How fast an episode stops counting as fresh. */
    val freshnessHalfLife: Double = 7 * DAY,
    /** The same, for shows that publish about daily. */
    val dailyFreshnessHalfLife: Double = DAY,
    /** A started episode gets this much on top. */
    val inProgressBonus: Double = 2.0,
    /** The longest queue the ranking builds; manual entries further down still keep their place. */
    val maxLength: Int = 50,
    /** Zero-based place of the exploration slot: the 5th entry. */
    val explorationSlot: Int = 4,
    /** A show counts as heard lately when one of its episodes is among the last this many started. */
    val explorationLookback: Int = 10,
    /** A skip or "Skip This Episode" past this share of the episode doesn't count against the show. */
    val mostlyHeard: Double = 0.5,
    /** What "Skip This Episode" counts against the show. */
    val dismissWeight: Double = -0.3,
    val affinityModel: AffinityModel = AffinityModel.SmoothedRate,
    /** How many made-up outcomes, half good and half bad, a show's rate starts from. */
    val priorStrength: Double = 2.0,
    /** What starting an episode picked over the queue's first suggestion counts for the show. */
    val chosenWeight: Double = 0.5,
    /** Learn per show how soon after release the user starts its episodes. */
    val learnsListenLag: Boolean = true,
    /** A show typically started within this long of release is news. */
    val newsLag: Double = 1.5 * DAY,
    /** A show typically started this long or more after release is back catalogue. */
    val archiveLag: Double = 21 * DAY,
    val archiveFreshnessHalfLife: Double = 60 * DAY,
    /** Starts needed before a show's listen lag counts. */
    val listenLagMinimumSamples: Int = 3,
    val exploration: Exploration = Exploration.Sampled,
    /** The Topics list: a topic counts as liked once its faded outcomes add up to this much... */
    val topicMinimumEvidence: Double = 1.5,
    /** ...and come from at least this many shows. */
    val topicMinimumShows: Int = 2,
) {
    /** How a show's history becomes its affinity. */
    enum class AffinityModel {
        /** v1: the faded sum of weights, squashed with tanh. */
        FadedSum,

        /** The faded share of good outcomes, smoothed towards 50 %. */
        SmoothedRate,
    }

    /** How the exploration slot picks its show. */
    enum class Exploration {
        /** v1: the show heard longest ago. */
        LongestUnheard,

        /** Thompson sampling, seeded by the day. */
        Sampled,
    }

    companion object {
        /** The first version (POD-20), kept so the replay can compare against it. */
        val v1 = QueueRanker(
            affinityModel = AffinityModel.FadedSum,
            chosenWeight = 0.0,
            learnsListenLag = false,
            exploration = Exploration.LongestUnheard,
        )

        internal val doneKinds = setOf(
            ListeningSignal.Kind.Finished, ListeningSignal.Kind.Skipped,
            ListeningSignal.Kind.RemovedFromQueue, ListeningSignal.Kind.Dismissed,
        )
    }

    fun rank(
        candidates: List<QueueCandidate>,
        history: List<ListeningSignal>,
        manual: List<ManualPlacement> = emptyList(),
        pinnedShows: Set<String> = emptySet(),
        now: Instant,
    ): List<RankedEntry> {
        // Episodes that are done with, or that the user took out of the queue.
        val excluded = history.filter { it.kind in doneKinds }.map { it.episodeKey }.toSet()
        val manualKeys = manual.map { it.episodeKey }.toSet()
        val evidence = showEvidence(history, now)
        val affinity = showAffinity(evidence)
        val daily = dailyShows(candidates)
        val lag = if (learnsListenLag) listenLag(history) else emptyMap()

        val ranked = mutableListOf<RankedEntry>()
        for (candidate in candidates) {
            if (candidate.completed || candidate.episodeKey in excluded || candidate.episodeKey in manualKeys) continue
            val show = affinity[candidate.podcastKey] ?: 0.0
            val halfLife = freshnessHalfLife(candidate.podcastKey, daily, lag)
            val age = maxOf(0.0, secondsBetween(now, candidate.date))
            val freshness = 0.5.pow(age / halfLife)
            val started = candidate.position > 0
            val score = show + freshness + if (started) inProgressBonus else 0.0
            val reason = when {
                candidate.podcastKey in pinnedShows -> QueueReason.PinnedShow
                started -> QueueReason.InProgress
                show > freshness -> QueueReason.FavouriteShow
                else -> QueueReason.New
            }
            ranked += RankedEntry(candidate.episodeKey, score, reason)
        }

        ranked.sortWith { a, b ->
            val aPinned = a.reason == QueueReason.PinnedShow
            val bPinned = b.reason == QueueReason.PinnedShow
            when {
                aPinned != bPinned -> if (aPinned) -1 else 1
                a.score != b.score -> if (a.score > b.score) -1 else 1
                else -> a.episodeKey.compareTo(b.episodeKey)
            }
        }
        explore(ranked, candidates, history, evidence, now)

        // Trim the ranked entries before placing the manual ones, so trimming
        // never shifts a manual entry. Keep enough to fill the slots in front
        // of every manual entry.
        val placements = manual.sortedBy { it.position }
        var needed = 0
        placements.forEachIndexed { earlier, placement -> needed = maxOf(needed, maxOf(0, placement.position) - earlier) }
        val keep = maxOf(maxLength - placements.size, needed)
        val queue = ranked.take(maxOf(0, keep)).toMutableList()

        // Manual entries go back where the user put them.
        for (placement in placements) {
            val index = minOf(maxOf(0, placement.position), queue.size)
            queue.add(index, RankedEntry(placement.episodeKey, Double.POSITIVE_INFINITY, QueueReason.Manual))
        }
        return queue
    }

    /** Shows of the last [explorationLookback] episodes started, and when each show was last heard. */
    internal class RecentListening(val shows: Set<String>, val lastHeard: Map<String, Instant>)

    internal fun recentListening(history: List<ListeningSignal>): RecentListening {
        val recentShows = mutableSetOf<String>()
        val recentEpisodes = mutableSetOf<String>()
        val lastHeard = mutableMapOf<String, Instant>()
        // Newest first; Swift's sort isn't stable either, but equal times
        // never change the outcome here.
        for (signal in history.sortedByDescending { it.at }) {
            if (signal.kind != ListeningSignal.Kind.Started && signal.kind != ListeningSignal.Kind.Finished) continue
            lastHeard.putIfAbsent(signal.podcastKey, signal.at)
            if (signal.kind == ListeningSignal.Kind.Started && recentEpisodes.size < explorationLookback &&
                recentEpisodes.add(signal.episodeKey)
            ) {
                recentShows += signal.podcastKey
            }
        }
        return RecentListening(recentShows, lastHeard)
    }

    /** Higher is better: how long ago the show was heard, or its draw for the day. */
    internal fun explorationScore(
        show: String,
        lastHeard: Map<String, Instant>,
        evidence: Map<String, ShowEvidence>,
        day: Int,
    ): Double = when (exploration) {
        Exploration.LongestUnheard -> -(lastHeard[show]?.let(::sinceReferenceDate) ?: DISTANT_PAST_SINCE_REFERENCE)
        Exploration.Sampled -> {
            val seen = evidence[show] ?: ShowEvidence()
            SeededGenerator("$day|$show").nextBeta(seen.positive + priorStrength / 2, seen.negative + priorStrength / 2)
        }
    }

    /**
     * Makes sure the first explorationSlot + 1 entries hold an episode of a
     * show not heard lately. If none does, the best such episode moves to
     * the exploration slot (after any pinned shows).
     */
    internal fun explore(
        ranked: MutableList<RankedEntry>,
        candidates: List<QueueCandidate>,
        history: List<ListeningSignal>,
        evidence: Map<String, ShowEvidence> = emptyMap(),
        now: Instant = Instant.EPOCH,
    ) {
        val slot = maxOf(0, explorationSlot)
        if (ranked.size <= slot + 1) return
        val byKey = HashMap<String, QueueCandidate>()
        for (candidate in candidates) byKey.putIfAbsent(candidate.episodeKey, candidate)
        val recent = recentListening(history)

        fun isFresh(entry: RankedEntry): Boolean {
            val show = byKey[entry.episodeKey]?.podcastKey ?: return false
            return show !in recent.shows
        }
        // Pinned shows are the user's own choice, not something different.
        if (ranked.take(slot + 1).any { it.reason != QueueReason.PinnedShow && isFresh(it) }) return

        val day = dayNumber(now)
        val scores = mutableMapOf<String, Double>()
        var bestIndex = -1
        var bestScore = 0.0
        var bestDate = Instant.EPOCH
        for (index in slot + 1 until ranked.size) {
            val entry = ranked[index]
            if (entry.reason == QueueReason.PinnedShow || !isFresh(entry)) continue
            val candidate = byKey[entry.episodeKey] ?: continue
            val score = scores.getOrPut(candidate.podcastKey) {
                explorationScore(candidate.podcastKey, recent.lastHeard, evidence, day)
            }
            if (bestIndex >= 0) {
                if (score < bestScore) continue
                if (score == bestScore && candidate.date <= bestDate) continue
            }
            bestIndex = index
            bestScore = score
            bestDate = candidate.date
        }
        if (bestIndex < 0) return
        val entry = ranked.removeAt(bestIndex).copy(reason = QueueReason.Explore)
        val pinned = ranked.takeWhile { it.reason == QueueReason.PinnedShow }.size
        ranked.add(minOf(maxOf(slot, pinned), ranked.size), entry)
    }

    /** What a show's history adds up to: faded good and bad outcomes. */
    data class ShowEvidence(val positive: Double = 0.0, val negative: Double = 0.0)

    /**
     * Per show: finished episodes count up; early skips, "Less From This
     * Show" and abandoned ones count down; "Skip This Episode" a little;
     * switching nothing. Moving up or down counts half, and so does
     * starting one picked over the queue's first suggestion. A skip of the
     * exploration pick counts half too. Everything fades over time.
     */
    internal fun showEvidence(history: List<ListeningSignal>, now: Instant): Map<String, ShowEvidence> {
        val evidence = mutableMapOf<String, ShowEvidence>()
        for (signal in history) {
            val faded = fadedWeight(signal, now)
            val known = evidence[signal.podcastKey] ?: ShowEvidence()
            if (faded > 0) {
                evidence[signal.podcastKey] = known.copy(positive = known.positive + faded)
            } else if (faded < 0) {
                evidence[signal.podcastKey] = known.copy(negative = known.negative - faded)
            }
        }
        return evidence
    }

    /** What one listening signal counts for, faded by its age. Zero when it says nothing. */
    internal fun fadedWeight(signal: ListeningSignal, now: Instant): Double {
        val heardMost = (signal.fractionHeard ?: 0.0) >= mostlyHeard
        var weight = when (signal.kind) {
            ListeningSignal.Kind.Finished -> 1.0
            ListeningSignal.Kind.Skipped -> if (heardMost) 0.0 else -1.0
            ListeningSignal.Kind.Dismissed -> if (heardMost) 0.0 else dismissWeight
            ListeningSignal.Kind.Abandoned, ListeningSignal.Kind.RemovedFromQueue -> -1.0
            ListeningSignal.Kind.MovedUp -> 0.5
            ListeningSignal.Kind.MovedDown -> -0.5
            // The exploration pick was the queue's idea: starting it isn't
            // choosing the show over the queue.
            ListeningSignal.Kind.Started ->
                if (signal.origin == ListeningSignal.Origin.Chosen && !signal.explored) chosenWeight else 0.0
            ListeningSignal.Kind.Switched -> 0.0
        }
        if (signal.explored && (signal.kind == ListeningSignal.Kind.Skipped || signal.kind == ListeningSignal.Kind.Dismissed)) {
            weight /= 2
        }
        if (weight == 0.0) return 0.0
        val age = maxOf(0.0, secondsBetween(now, signal.at))
        return weight * 0.5.pow(age / affinityHalfLife)
    }

    /** Per show, in -1..<1 so a long history can't drown out freshness completely. */
    internal fun showAffinity(evidence: Map<String, ShowEvidence>): Map<String, Double> = evidence.mapValues { (_, seen) ->
        when (affinityModel) {
            AffinityModel.FadedSum -> tanh((seen.positive - seen.negative) / 3)
            AffinityModel.SmoothedRate -> {
                val prior = maxOf(priorStrength, 0.000_1)
                val rate = (seen.positive + prior / 2) / (seen.positive + seen.negative + prior)
                2 * rate - 1
            }
        }
    }

    internal fun showAffinity(history: List<ListeningSignal>, now: Instant): Map<String, Double> =
        showAffinity(showEvidence(history, now))

    /**
     * Per show, the median time from an episode's release to the user first
     * starting it, for shows with at least [listenLagMinimumSamples] starts.
     */
    internal fun listenLag(history: List<ListeningSignal>): Map<String, Double> {
        val firstStart = mutableMapOf<String, Pair<String, Double>>()
        for (signal in history) {
            if (signal.kind != ListeningSignal.Kind.Started) continue
            val published = signal.publishedAt ?: continue
            val lag = maxOf(0.0, secondsBetween(signal.at, published))
            val known = firstStart[signal.episodeKey]
            if (known != null && known.second <= lag) continue
            firstStart[signal.episodeKey] = signal.podcastKey to lag
        }
        return firstStart.values.groupBy({ it.first }, { it.second })
            .filterValues { it.size >= maxOf(1, listenLagMinimumSamples) }
            .mapValues { (_, lags) -> lags.sorted()[lags.size / 2] }
    }

    /** How fast a show's episodes stop counting as fresh: listen lag wins over how often it comes out. */
    internal fun freshnessHalfLife(show: String, daily: Set<String>, lag: Map<String, Double>): Double {
        lag[show]?.let { typical ->
            if (typical <= newsLag) return dailyFreshnessHalfLife
            if (typical >= archiveLag) return archiveFreshnessHalfLife
        }
        return if (show in daily) dailyFreshnessHalfLife else freshnessHalfLife
    }

    /** Shows whose episodes come out about once a day or more often. */
    internal fun dailyShows(candidates: List<QueueCandidate>): Set<String> =
        candidates.filter { it.publishedAt != null }
            .groupBy({ it.podcastKey }, { it.publishedAt!! })
            .filterValues { it.size >= 3 }
            .filterValues { dates ->
                val sorted = dates.sorted()
                val gaps = sorted.zipWithNext { a, b -> secondsBetween(b, a) }.sorted()
                gaps[gaps.size / 2] <= 1.5 * DAY
            }
            .keys
}
