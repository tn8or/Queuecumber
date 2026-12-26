// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeParts
import dk.queuecumber.core.storage.EpisodeTopics

// Episode topics (QueuecumberKit Topics): found on this device from the
// text the feeds already gave, never synced.

/** What an extractor found in one episode's text. */
data class ExtractedTopics(
    val topics: List<String>,
    val source: EpisodeTopics.Source,
)

/**
 * The extractor is held back by the system for now (busy, or its battery
 * quota used up): nothing is wrong with the episode, so it's left for later.
 */
class TopicExtractorBusy(cause: Throwable? = null) : Exception(cause)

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

    /** Words that on their own say nothing about what an episode is about. */
    val stopwords: Set<String> get() = topicStopwords

    /** How topics are compared: case and surrounding space don't matter. */
    fun key(topic: String): String = topic.trim().lowercase()

    /** As [key], but "Jule-show" and "Juleshow" are one. */
    private fun looseKey(topic: String): String = key(topic).replace("-", "")

    /**
     * What's worth showing of [topics], from any extractor, at most
     * [limit]: trimmed and without "#", empty ones and repeats. Out go
     * words that say nothing on their own, "pt1" and the like (also at the end of a topic), the show's own name, and a word
     * that is part of another topic ("generative" beside "generative AI").
     * Half a name becomes the whole one when [names] has it. A topic that
     * matches a known one takes its spelling. As on iOS (TopicNames.tidy);
     * shared-tests/topics/tidy.json checks both.
     */
    fun tidy(
        topics: List<String>,
        known: List<String>,
        limit: Int,
        names: TextNames? = null,
        show: String = "",
    ): List<String> {
        val knownByKey = LinkedHashMap<String, String>()
        for (topic in known) knownByKey.putIfAbsent(looseKey(topic), topic)
        val showKey = key(show)
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (raw in topics) {
            var topic = EpisodeParts.withoutPart(raw.replace(edges, "").trimStart('#'))
            if (' ' !in topic) names?.fullName(topic)?.let { topic = it }
            val topicKey = key(topic)
            if (topic.length !in 2..40 || topic.none(Char::isLetter)) continue
            if (topicKey in topicStopwords || EpisodeParts.isMarker(topicKey) || topicKey == showKey || !seen.add(looseKey(topic))) continue
            result.add(knownByKey[looseKey(topic)] ?: topic)
        }
        // Only words in lower case: "AI" and "Google" stand on their own.
        val phraseWords = result.filter { ' ' in it }.flatMap { key(it).split(' ').filter(String::isNotEmpty) }.toSet()
        result.removeAll { it == it.lowercase() && it in phraseWords }
        return result.take(limit)
    }
}
