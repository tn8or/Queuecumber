// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeTopics
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.allEpisodeTopics
import dk.queuecumber.core.storage.episodesToTag
import dk.queuecumber.core.storage.saveTopics
import java.time.Instant

/**
 * Tags episodes with topics and stores them on this device (see "Episode
 * topics" in ARCHITECTURE.md). The app runs it while it's open, after a
 * refresh; never from a background refresh. Blocking: run it off the main thread.
 *
 * @param extractor the on-device model where the phone has one, otherwise [WordTopicExtractor].
 * @param fallback used when [extractor] fails on an episode (unsupported
 *   language, a safety filter, the model busy).
 */
class TopicTagger(
    val library: Library,
    val extractor: TopicExtractor = WordTopicExtractor(),
    val fallback: TopicExtractor = WordTopicExtractor(),
) {
    /** True when topics come from an on-device model. */
    val usesModel: Boolean get() = extractor.name.startsWith("model")

    /**
     * Tags up to [limit] episodes that have no topics yet, whose text
     * changed, or that another extractor tagged. Most useful episodes first
     * (see [episodesToTag]). Stops early once [cancelled] says so, after
     * the episode it's on. Returns how many it tagged.
     */
    fun run(limit: Int = 40, now: Instant = Instant.now(), cancelled: () -> Boolean = { false }): Int {
        val episodes = library.episodesToTag(now)
        val stored = library.allEpisodeTopics()
        val known = commonTopics(stored.values).toMutableList()
        var tagged = 0
        for (episode in episodes) {
            if (tagged >= limit || cancelled()) break
            val text = TopicText.of(episode)
            val hash = text.hash
            val existing = stored[episode.key]
            if (existing != null && existing.tagger == extractor.name && existing.textHash == hash) continue
            val found = when {
                text.isEmpty -> ExtractedTopics(emptyList(), source = EpisodeTopics.Source.Language)
                else -> runCatching { extractor.topics(text, known) }.getOrElse { fallback.topics(text, known) }
            }
            library.saveTopics(
                EpisodeTopics(episode.key, found.topics, found.summary, found.source, extractor.name, hash, now),
            )
            for (topic in found.topics) if (topic !in known) known.add(topic)
            tagged++
        }
        return tagged
    }

    companion object {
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
