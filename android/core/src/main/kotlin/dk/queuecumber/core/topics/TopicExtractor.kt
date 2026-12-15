// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeTopics

// Episode topics (QueuecumberKit Topics): found on this device from the
// text the feeds already gave, never synced.

/** What an extractor found in one episode's text. */
data class ExtractedTopics(
    val topics: List<String>,
    val summary: String? = null,
    val source: EpisodeTopics.Source,
)

/** Finds an episode's topics on this device. Blocking: call it off the main thread. */
interface TopicExtractor {
    /** Kind and version, stored with the topics. A different name tags every episode again. */
    val name: String

    /**
     * @param known topics already in use, most common first, so the same
     *   subject gets the same name across episodes.
     * @throws Exception when it can't handle this episode; the tagger then
     *   uses its fallback.
     */
    fun topics(text: TopicText, known: List<String>): ExtractedTopics
}

object TopicNames {
    private val edges = Regex("^[\\p{P}\\s]+|[\\p{P}\\s]+$")

    /** How topics are compared: case and surrounding space don't matter. */
    fun key(topic: String): String = topic.trim().lowercase()

    /**
     * Trimmed, without "#", empty ones and repeats; a topic that matches a
     * known one takes its spelling. At most [limit].
     */
    fun tidy(topics: List<String>, known: List<String>, limit: Int): List<String> {
        val knownByKey = LinkedHashMap<String, String>()
        for (topic in known) knownByKey.putIfAbsent(key(topic), topic)
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (raw in topics) {
            if (result.size >= limit) break
            val topic = raw.replace(edges, "").trimStart('#')
            if (topic.isEmpty() || topic.length > 40) continue
            val topicKey = key(topic)
            if (!seen.add(topicKey)) continue
            result.add(knownByKey[topicKey] ?: topic)
        }
        return result
    }
}
