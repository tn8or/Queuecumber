// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import java.time.Instant
import java.util.Locale
import kotlin.math.pow

// The lists beside the queue: Topics and Suggestions (QueueLists.swift).
// Unlike the queue, these aren't stored and don't drive downloads or autoplay.

data class ListPick(
    val episodeKey: String,
    val podcastKey: String,
    val kind: Kind,
    val score: Double,
    /** For [Kind.Topic]: the liked topic that put it here. */
    val topic: String? = null,
    /** For [Kind.NotHeardLately]: when the show was last heard. */
    val lastHeard: Instant? = null,
) {
    enum class Kind {
        /** About a topic you like. */
        Topic,

        /** From a show you haven't heard lately. */
        NotHeardLately,

        /** From a show you haven't started an episode of yet. */
        NewShow,
    }
}

/** What listening says about one topic. */
data class TopicScore(
    /** The topic as first spelled. */
    val topic: String,
    /** The share of good outcomes, smoothed like a show's, in -1..<1. */
    val affinity: Double,
    val positive: Double,
    val negative: Double,
    /** Shows the outcomes came from. */
    val shows: Int,
)

/** How topics are compared: case and surrounding space don't matter. */
fun topicKey(topic: String): String = topic.trim().lowercase(Locale.ROOT)

/** Per topic (by [topicKey]): the outcomes of episodes that have it, and the smoothed share of good ones. */
fun QueueRanker.topicScores(
    history: List<ListeningSignal>,
    topics: Map<String, List<String>>,
    now: Instant,
): Map<String, TopicScore> {
    val positive = mutableMapOf<String, Double>()
    val negative = mutableMapOf<String, Double>()
    val shows = mutableMapOf<String, MutableSet<String>>()
    val spelling = mutableMapOf<String, String>()
    for (signal in history) {
        val episodeTopics = topics[signal.episodeKey]
        if (episodeTopics.isNullOrEmpty()) continue
        val faded = fadedWeight(signal, now)
        if (faded == 0.0) continue
        for (topic in episodeTopics.map(::topicKey).toSet()) {
            if (faded > 0) positive[topic] = (positive[topic] ?: 0.0) + faded else negative[topic] = (negative[topic] ?: 0.0) - faded
            shows.getOrPut(topic) { mutableSetOf() } += signal.podcastKey
        }
        for (topic in episodeTopics) spelling.putIfAbsent(topicKey(topic), topic)
    }
    val prior = maxOf(priorStrength, 0.000_1)
    return shows.mapValues { (key, showSet) ->
        val good = positive[key] ?: 0.0
        val bad = negative[key] ?: 0.0
        val rate = (good + prior / 2) / (good + bad + prior)
        TopicScore(spelling[key] ?: key, 2 * rate - 1, good, bad, showSet.size)
    }
}

private val byScoreThenKey = Comparator<ListPick> { a, b ->
    if (a.score != b.score) b.score.compareTo(a.score) else a.episodeKey.compareTo(b.episodeKey)
}

/**
 * The Topics list: episodes about topics you like, across shows. A topic
 * counts as liked once its outcomes lean good, add up to
 * topicMinimumEvidence and come from topicMinimumShows shows. Each episode
 * scores by its best liked topic, with a little for being new; at most
 * [perShow] episodes of one show.
 */
fun QueueRanker.topicList(
    candidates: List<QueueCandidate>,
    history: List<ListeningSignal>,
    topics: Map<String, List<String>>,
    now: Instant,
    limit: Int = 30,
    perShow: Int = 2,
): List<ListPick> {
    val liked = topicScores(history, topics, now).filterValues { score ->
        score.affinity > 0 && score.positive + score.negative >= topicMinimumEvidence && score.shows >= topicMinimumShows
    }
    if (liked.isEmpty()) return emptyList()
    val excluded = doneWith(history)

    val picks = mutableListOf<ListPick>()
    for (candidate in candidates) {
        if (candidate.completed || candidate.position != 0.0 || candidate.episodeKey in excluded) continue
        var best: TopicScore? = null
        for (topic in topics[candidate.episodeKey].orEmpty()) {
            val score = liked[topicKey(topic)] ?: continue
            if (best == null || score.affinity > best.affinity) best = score
        }
        if (best == null) continue
        val age = maxOf(0.0, secondsBetween(now, candidate.date))
        val freshness = 0.5.pow(age / freshnessHalfLife)
        picks += ListPick(
            candidate.episodeKey, candidate.podcastKey, ListPick.Kind.Topic,
            best.affinity + 0.25 * freshness, topic = best.topic,
        )
    }
    val perShowCount = mutableMapOf<String, Int>()
    return picks.sortedWith(byScoreThenKey)
        .filter { pick ->
            val count = (perShowCount[pick.podcastKey] ?: 0) + 1
            perShowCount[pick.podcastKey] = count
            count <= maxOf(1, perShow)
        }
        .take(limit)
}

/**
 * The Suggestions list: the newest episode of each show you haven't
 * started in your last explorationLookback plays, ordered as the
 * exploration slot picks. Stays put within a day.
 */
fun QueueRanker.suggestionList(
    candidates: List<QueueCandidate>,
    history: List<ListeningSignal>,
    now: Instant,
    limit: Int = 20,
): List<ListPick> {
    val excluded = doneWith(history)
    val recent = recentListening(history)

    val newest = mutableMapOf<String, QueueCandidate>()
    for (candidate in candidates) {
        if (candidate.completed || candidate.position != 0.0 || candidate.episodeKey in excluded ||
            candidate.podcastKey in recent.shows
        ) {
            continue
        }
        val known = newest[candidate.podcastKey]
        if (known != null && known.date >= candidate.date) continue
        newest[candidate.podcastKey] = candidate
    }

    val evidence = showEvidence(history, now)
    val day = dayNumber(now)
    return newest.values.map { candidate ->
        val show = candidate.podcastKey
        val lastHeard = recent.lastHeard[show]
        ListPick(
            candidate.episodeKey, show,
            if (lastHeard == null) ListPick.Kind.NewShow else ListPick.Kind.NotHeardLately,
            explorationScore(show, recent.lastHeard, evidence, day),
            lastHeard = lastHeard,
        )
    }.sortedWith(byScoreThenKey).take(limit)
}

/** Episodes finished, skipped or taken out of the queue. */
internal fun doneWith(history: List<ListeningSignal>): Set<String> =
    history.filter { it.kind in QueueRanker.doneKinds }.map { it.episodeKey }.toSet()
