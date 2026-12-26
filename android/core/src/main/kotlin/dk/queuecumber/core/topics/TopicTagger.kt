// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeTopics
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.allEpisodeTopics
import dk.queuecumber.core.storage.confirmedTopicNames
import dk.queuecumber.core.storage.episodesToTag
import dk.queuecumber.core.storage.playedEpisodeKeys
import dk.queuecumber.core.storage.saveTopics
import java.time.Duration
import java.time.Instant

/**
 * Tags episodes with topics and stores them on this device (see "Episode
 * topics" in ARCHITECTURE.md). The app runs it while it's open, after a
 * refresh; never from a background refresh. Blocking: run it off the main thread.
 *
 * @param extractor the on-device model where the phone has one, otherwise [WordTopicExtractor].
 * @param fallback used when [extractor] fails on an episode (unsupported
 *   language, a safety filter).
 * @param pace asked before each episode: how hard it may work now.
 */
class TopicTagger(
    val library: Library,
    val extractor: TopicExtractor = WordTopicExtractor(),
    val fallback: TopicExtractor = WordTopicExtractor(),
    private val pace: () -> TaggingPace = { TaggingPace.Full },
    private val sleep: (Duration) -> Unit = { Thread.sleep(it.toMillis()) },
) {
    /** True when topics come from an on-device model. */
    val usesModel: Boolean get() = extractor.name.startsWith("model")

    /** What a record says when [extractor] failed and [fallback] stood in: tried again after [RETRY_AFTER]. */
    val retryName: String get() = extractor.name + "-retry"

    /**
     * Tags up to [limit] episodes that have no topics yet, whose text
     * changed, or that another extractor tagged. Most useful episodes first
     * (see [episodesToTag]). Stops early once [cancelled] says so, after
     * the episode it's on; an episode it was stopped halfway through is
     * left as it was. Returns how many it tagged: fewer when there are no
     * more, or the phone needs a rest ([pace]) or the model is held back.
     */
    fun run(limit: Int = 40, now: Instant = Instant.now(), cancelled: () -> Boolean = { false }): Int {
        val episodes = library.episodesToTag(now)
        val stored = library.allEpisodeTopics()
        // Only this extractor's own: an older one's noise would be handed on.
        val known = knownTopics(
            library.confirmedTopicNames(),
            commonTopics(stored.values.filter { it.tagger.startsWith(extractor.name) }),
        ).toMutableList()
        val knownKeys = known.mapTo(HashSet(), TopicNames::key)
        val shows = library.subscriptions().associate { it.key to it.title }
        var tagged = 0
        var lastTook = Duration.ZERO
        for (episode in episodes) {
            if (tagged >= limit || cancelled()) break
            val text = TopicText.of(episode, shows[episode.podcastKey] ?: "")
            val hash = text.hash
            val existing = stored[episode.key]?.takeIf { it.textHash == hash }
            if (existing?.tagger == extractor.name) continue
            val failedBefore = existing?.tagger == retryName
            if (failedBefore && Duration.between(existing!!.taggedAt, now) < RETRY_AFTER) continue
            when (pace()) {
                is TaggingPace.Waiting -> return tagged
                // Resting twice as long as it works lets the phone cool.
                TaggingPace.Eased -> {
                    rest(lastTook.multipliedBy(2), cancelled)
                    if (cancelled()) return tagged
                }
                TaggingPace.Full -> Unit
            }
            val started = System.nanoTime()
            var tagger = extractor.name
            val found: ExtractedTopics
            if (text.isEmpty) {
                found = ExtractedTopics(emptyList(), source = EpisodeTopics.Source.Language)
            } else {
                val result = try {
                    extractor.topics(text, known)
                } catch (busy: TopicExtractorBusy) {
                    return tagged
                } catch (e: Exception) {
                    null
                }
                if (result != null) {
                    found = result
                } else {
                    // Stopped halfway, as the app left the front: not a failure.
                    if (cancelled()) break
                    if (!failedBefore) tagger = retryName
                    found = fallback.topics(text, known)
                }
            }
            library.saveTopics(
                EpisodeTopics(episode.key, found.topics, null, found.source, tagger, hash, now),
            )
            for (topic in found.topics) if (knownKeys.add(TopicNames.key(topic))) known.add(topic)
            tagged++
            lastTook = Duration.ofNanos(System.nanoTime() - started)
        }
        return tagged
    }

    /** Waits [time], in short steps so [cancelled] is heard. */
    private fun rest(time: Duration, cancelled: () -> Boolean) {
        var left = time
        while (!left.isNegative && !left.isZero && !cancelled()) {
            val step = minOf(left, REST_STEP)
            sleep(step)
            left -= step
        }
    }

    /**
     * How far the tagging is. Reads and hashes every episode's text, so
     * keep it off the main thread.
     */
    fun progress(now: Instant = Instant.now()): TopicProgress {
        val episodes = library.episodesToTag(now)
        val stored = library.allEpisodeTopics()
        val played = library.playedEpisodeKeys()
        var tagged = 0
        var playedAreTagged = true
        for (episode in episodes) {
            val topics = stored[episode.key]
            if (topics != null && topics.tagger in setOf(extractor.name, retryName) && topics.textHash == TopicText.of(episode).hash) {
                tagged++
            } else if (episode.key in played) {
                playedAreTagged = false
            }
        }
        return TopicProgress(tagged, episodes.size, playedAreTagged)
    }

    companion object {
        /** How long a model that failed on an episode waits before it tries that episode again. */
        val RETRY_AFTER: Duration = Duration.ofDays(1)

        private val REST_STEP: Duration = Duration.ofMillis(200)

        /**
         * What the extractors are told is known: confirmed topics first, by
         * how many episodes here have them, then those only other devices
         * use (newest first, as [confirmed] comes), then the rest, most common
         * first. So other devices' names are used again, and the model's
         * window doesn't fill with the oldest.
         */
        fun knownTopics(confirmed: List<String>, common: List<String>): List<String> {
            val rank = HashMap<String, Int>()
            common.forEachIndexed { index, topic -> rank.putIfAbsent(TopicNames.key(topic), index) }
            val ranked = confirmed.withIndex()
                .sortedWith(compareBy({ rank[TopicNames.key(it.value)] ?: Int.MAX_VALUE }, { it.index }))
                .map { it.value }
            val seen = HashSet<String>()
            return (ranked + common).filter { seen.add(TopicNames.key(it)) }
        }

        /** Topics in use, most common first. */
        fun commonTopics(records: Collection<EpisodeTopics>): List<String> {
            val counts = LinkedHashMap<String, Pair<String, Int>>()
            for (record in records) {
                for (topic in record.topics) {
                    val key = TopicNames.key(topic)
                    val (spelling, count) = counts[key] ?: (topic to 0)
                    counts[key] = spelling to count + 1
                }
            }
            return counts.values
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
                .map { it.first }
        }
    }
}

/** How far [TopicTagger] is. */
data class TopicProgress(
    /** Episodes that have been through the tagger in use. */
    val tagged: Int,
    val total: Int,
    /**
     * Whether that includes every episode you've played, so what recurs
     * among them is known ([dk.queuecumber.core.storage.updateConfirmedTopics]).
     */
    val playedAreTagged: Boolean,
)

/** How hard the tagging may work now: the model keeps the phone busy, and a big library takes a while. */
sealed interface TaggingPace {
    enum class Reason { Warm, PowerSaver }

    data object Full : TaggingPace

    /** With rests, as the phone is getting warm. */
    data object Eased : TaggingPace

    /** Not until [reason] has passed. */
    data class Waiting(val reason: Reason) : TaggingPace
}
