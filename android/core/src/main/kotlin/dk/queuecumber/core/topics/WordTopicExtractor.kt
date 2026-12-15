// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.storage.EpisodeTopics

/**
 * Topics on every phone, from the words themselves: names (capitalised
 * words and acronyms that aren't just starting a sentence), words in the
 * title, words that recur, plus the feed's own keywords. Android has no
 * word-class tagger like iOS's NaturalLanguage, so this stands in for
 * LanguageTopicExtractor there. Cheap enough to run on every episode;
 * used where there is no on-device model, and when the model can't handle
 * an episode.
 */
class WordTopicExtractor(private val maxTopics: Int = 5) : TopicExtractor {
    override val name = "words-1"

    override fun topics(text: TopicText, known: List<String>): ExtractedTopics {
        val scores = LinkedHashMap<String, Double>()
        val spelling = HashMap<String, String>()
        fun add(word: String, score: Double) {
            val key = TopicNames.key(word)
            if (key.length < 3 || key in stopwords || key.none(Char::isLetter)) return
            scores[key] = (scores[key] ?: 0.0) + score
            spelling.putIfAbsent(key, word)
        }

        // The feed's own keywords: editorial, so they count a lot.
        for (keyword in text.keywords) add(keyword, 3.0)

        val body = sentences(text.body)
        // A word capitalised in the middle of a sentence in the notes is a name.
        val namesInBody = HashSet<String>()
        for (sentence in body) {
            for (name in names(sentence, skipFirst = true)) namesInBody.add(TopicNames.key(name))
        }
        val names = HashSet<String>()
        for (sentence in body) {
            for (name in names(sentence, skipFirst = false)) {
                val key = TopicNames.key(name)
                // A capitalised first word only when it's a name elsewhere too.
                if (key in namesInBody || isAcronym(name)) {
                    names.add(key)
                    add(name, 2.0)
                }
            }
        }

        // The title: titles are often Title Case, so its capitals only count
        // for names the notes confirm, or acronyms.
        val titleWords = words(text.title)
        for (name in names(text.title, skipFirst = false)) {
            val key = TopicNames.key(name)
            if (key in names || key in namesInBody || isAcronym(name)) {
                names.add(key)
                add(name, 4.0)
            }
        }
        for (word in titleWords) {
            val key = TopicNames.key(word)
            if (word.length >= 4 && names.none { key in it.split(' ') }) add(word.lowercase(), 2.0)
        }

        // Words that recur in the notes.
        for (sentence in body) {
            for (word in words(sentence)) {
                val key = TopicNames.key(word)
                if (word.length >= 5 && names.none { key in it.split(' ') }) add(word.lowercase(), 1.0)
            }
        }

        // A topic needs some weight: in the title, a name, or recurring.
        val ranked = scores.entries
            .filter { it.value >= 2.0 }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .mapNotNull { spelling[it.key] }
        return ExtractedTopics(TopicNames.tidy(ranked, known, maxTopics), source = EpisodeTopics.Source.Language)
    }

    private fun sentences(text: String): List<String> =
        text.split(sentenceEnd).map(String::trim).filter(String::isNotEmpty)

    private fun words(text: String): List<String> = word.findAll(text).map { it.value }.toList()

    /** Runs of capitalised words ("New York", "NASA"), each a name candidate. */
    private fun names(sentence: String, skipFirst: Boolean): List<String> {
        val result = ArrayList<String>()
        var run = ArrayList<String>()
        var first = true
        var lastEnd = -1
        fun flush() {
            if (run.isNotEmpty()) result.add(run.joinToString(" "))
            run = ArrayList()
        }
        for (match in word.findAll(sentence)) {
            val value = match.value
            val gap = if (lastEnd < 0) "" else sentence.substring(lastEnd, match.range.first)
            if (gap.isNotBlank()) flush()
            val capital = value.first().isUpperCase() && TopicNames.key(value) !in stopwords
            if (capital && !(skipFirst && first)) run.add(value) else flush()
            if (run.size >= 3) flush()
            first = false
            lastEnd = match.range.last + 1
        }
        flush()
        return result
    }

    private fun isAcronym(name: String) = name.length in 2..6 && name.all { it.isUpperCase() || it.isDigit() } && name.any(Char::isLetter)

    companion object {
        private val word = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*[\\p{L}\\p{N}]|\\p{L}")
        private val sentenceEnd = Regex("(?<=[.!?:;])\\s+|\\n+")

        /**
         * Words that say nothing about what an episode is about, including
         * everyday words a word-class tagger would have skipped. Lower case;
         * Danish and English.
         */
        val stopwords: Set<String> = setOf(
            // English, as on iOS
            "episode", "episodes", "podcast", "podcasts", "show", "shows", "part", "today", "week", "weeks",
            "time", "times", "year", "years", "day", "days", "thing", "things", "people", "host", "hosts",
            "guest", "guests", "question", "questions", "minute", "minutes", "hour", "hours", "link", "links",
            "listener", "listeners", "way", "lot", "kind", "sort", "bit", "conversation", "talk", "story",
            "stories", "season", "series", "everything", "something", "anything", "nothing", "world", "life",
            "news", "update", "special", "bonus", "interview", "the", "and", "with", "this", "that", "you",
            // English everyday words
            "about", "above", "after", "again", "against", "also", "always", "among", "another", "around",
            "because", "been", "before", "being", "below", "best", "better", "between", "both", "bring",
            "came", "come", "comes", "could", "does", "doing", "done", "down", "during", "each", "even",
            "ever", "every", "first", "from", "gets", "getting", "give", "gives", "goes", "going", "good",
            "great", "have", "having", "here", "into", "just", "keep", "keeps", "know", "last", "like",
            "little", "look", "looks", "made", "make", "makes", "many", "maybe", "more", "most", "much",
            "must", "need", "never", "next", "only", "other", "others", "over", "really", "right",
            "same", "says", "should", "since", "some", "still", "such", "take", "takes", "tell", "than",
            "their", "them", "then", "there", "these", "they", "think", "those", "though", "through", "under",
            "until", "very", "want", "wants", "were", "what", "when", "where", "which", "while", "will",
            "would", "your", "yours", "here's", "what's", "it's", "we're", "they're", "don't", "isn't",
            "new", "how", "why", "who", "our", "out", "all", "are", "was", "has", "had", "not", "but",
            "can", "its", "his", "her", "him", "she", "one", "two", "three", "may", "now", "get", "got",
            "let", "see", "say", "use", "via", "per", "for", "off", "own", "too", "any", "few",
            // Danish, as on iOS
            "afsnit", "udsendelse", "uge", "ugen", "dag", "dage", "dagen", "år", "året", "gang", "gange",
            "ting", "tingene", "folk", "vært", "værter", "gæst", "gæster", "spørgsmål", "minut", "minutter",
            "timer", "lytter", "lyttere", "måde", "del", "samtale", "historie", "historier", "sæson",
            "serie", "alt", "noget", "intet", "verden", "liv", "livet", "nyheder", "snak", "og", "med",
            "det", "den", "der", "som", "har", "for", "til", "jeg", "vi", "du", "de", "om", "på", "af",
            // Danish everyday words
            "altid", "aldrig", "andre", "andet", "anden", "bare", "blev", "bliver", "blive", "både", "deres",
            "dette", "disse", "efter", "eller", "endnu", "fordi", "fik", "fra", "får", "gør", "gøre", "havde",
            "hele", "helt", "hende", "hans", "hvad", "hvem", "hvor", "hvordan", "hvorfor", "hvilke", "hvis",
            "ikke", "inden", "imellem", "kan", "kom", "kommer", "komme", "kunne", "lige", "lidt", "man",
            "mange", "måske", "mellem", "men", "mere", "meget", "mest", "mig", "min", "mine", "nogle", "når",
            "også", "rigtig", "selv", "sig", "sin", "sine", "skal", "skulle", "stadig", "store", "stor",
            "så", "taler", "tager", "under", "ved", "vil", "ville", "vores", "være", "været", "var", "end",
            "over", "op", "ud", "ind", "nu", "her", "jo", "da", "et", "en", "ny", "nye", "går", "får",
        )
    }
}
