// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeTopics
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What an on-device model (Gemini Nano on Android) is asked, and how its
 * answer is read: the same instructions as iOS's ModelTopicExtractor. The
 * model answers in JSON, since Nano has no guided generation like
 * Foundation Models; anything else counts as a failure, so the tagger
 * falls back to word analysis.
 */
object ModelTopicPrompt {
    const val NAME = "model-3"
    const val MAX_TOPICS = 5

    /**
     * The tagger's name with the model's own: a new model (a Nano update)
     * can answer the same prompt differently, so its name tags again.
     */
    fun name(model: String?): String {
        val clean = model?.trim()?.replace(Regex("[^A-Za-z0-9._-]+"), "-")?.trim('-')?.take(MODEL_NAME_LENGTH)
        return if (clean.isNullOrEmpty()) NAME else "$NAME/$clean"
    }

    private const val MODEL_NAME_LENGTH = 64

    /** How much of the show notes the model reads; its context is small. */
    const val MAX_BODY_LENGTH = 1_500

    val instructions = """
        You tag podcast episodes so a listener can find the topics they like. 
        From the title and show notes, give up to 5 topics: short nouns or names (1 to 3 words), 
        in the language of the episode, without hashtags. 
        Each topic must make sense on its own, without the episode's title: 
        no verbs, adjectives or everyday words, and people by their full name. 
        Prefer what this episode is specifically about over broad categories like "news" or "society". 
        Give fewer topics rather than vague ones. 
        Ignore ads, sponsors, discount codes, links and requests to follow, rate or subscribe. 
        Answer with JSON only, like {"topics": ["...", "..."]}.
    """.trimIndent().replace("\n", "")

    fun prompt(text: TopicText): String = instructions + "\n\n" + episode(text)

    /**
     * What the model is told about the episode: only its own text. Topics of
     * other episodes must stay out, as the model answers with them: every
     * episode then gets the same few, which makes them more common still.
     * [TopicNames.tidy] gives a known topic its spelling afterwards.
     */
    internal fun episode(text: TopicText): String = buildString {
        append("Title: ").append(text.title).append('\n')
        if (text.keywords.isNotEmpty()) append("Feed keywords: ").append(text.keywords.take(10).joinToString(", ")).append('\n')
        if (text.body.isNotEmpty()) append("Show notes:\n").append(text.body.take(MAX_BODY_LENGTH)).append('\n')
    }

    /**
     * The topics in the model's answer about [text], tidied like iOS's.
     * @throws IllegalArgumentException when the answer has no usable topics.
     */
    fun read(answer: String, known: List<String>, text: TopicText = TopicText("", "")): ExtractedTopics {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        require(start >= 0 && end > start) { "No JSON in the answer" }
        val json = Json.parseToJsonElement(answer.substring(start, end + 1)) as? JsonObject
            ?: throw IllegalArgumentException("The answer isn't a JSON object")
        val topics = (json["topics"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
        val tidy = TopicNames.tidy(topics, known, MAX_TOPICS, TextNames(text.body), text.show)
        require(tidy.isNotEmpty()) { "No topics in the answer" }
        return ExtractedTopics(tidy, EpisodeTopics.Source.Model)
    }
}
