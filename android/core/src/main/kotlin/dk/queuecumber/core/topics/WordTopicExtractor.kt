// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeTopics

/**
 * Topics on every phone, from the words themselves: names (capitalised
 * words and acronyms, see [TextNames]), long words the episode keeps
 * coming back to, and the feed's own keywords. Android has no word-class
 * or name tagger like iOS's NaturalLanguage, so this follows
 * LanguageTopicExtractor where it has none (as for Danish). Cheap enough
 * to run on every episode; used where there is no on-device model, and
 * when the model can't handle an episode. Rather no topic than a loose word.
 */
class WordTopicExtractor(private val maxTopics: Int = 5) : TopicExtractor {
    override val name = "words-2"

    override fun topics(text: TopicText, known: List<String>): ExtractedTopics {
        val names = TextNames(text.body)
        val scores = TopicScores()

        // The feed's own keywords: editorial, so they count a lot.
        for (keyword in text.keywords) scores.add(keyword, 3.0)

        // Names, by their capitals: 2 per mention in the notes, 4 in the title.
        val nameKeys = HashSet<String>()
        for ((name, score) in names.scored(text.title)) {
            nameKeys.add(TopicNames.key(name))
            scores.add(name, score)
        }
        val nameWords = nameKeys.flatMap { it.split(' ') }.toSet()

        // Without word classes any long word could be a verb or an
        // adjective, so it has to recur: 2 in the title, 1 per mention in
        // the notes, and 4 in all.
        val words = TopicScores()
        for ((sentence, score) in listOf(text.title to 2.0, text.body to 1.0)) {
            for (word in TextNames.words(sentence)) {
                if (word.length < 5 || TopicNames.key(word) in nameWords) continue
                words.add(names.spelling(word) ?: word.lowercase(), score)
            }
        }
        scores.merge(words, needing = LOOSE_WORD_SCORE)

        return ExtractedTopics(
            TopicNames.tidy(scores.ranked(), known, maxTopics, names, text.show),
            source = EpisodeTopics.Source.Language,
        )
    }

    companion object {
        /** What a word that isn't a name or a keyword needs to be a topic. */
        const val LOOSE_WORD_SCORE = 4.0
    }
}
