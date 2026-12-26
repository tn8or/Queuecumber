// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

/**
 * Names found by their capitals in an episode's show notes, to spell
 * topics right and to turn half a name ("Berg") into the whole one ("Anna
 * Berg"). Plain text rules, the same as iOS's TextNames.swift;
 * shared-tests/topics/names.json checks both.
 *
 * @param people names a language tagger knows are people's. Android has
 *   no such tagger, so the app passes none.
 */
class TextNames(body: String, people: List<String> = emptyList()) {
    /** A name and how often the notes have it. */
    data class Count(val name: String, val count: Int)

    /** Whole names of people, by the first and the last word's key. */
    private val people = HashMap<String, String>()
    /** Names of two or three words found by capitals, by the same. */
    private val runs = HashMap<String, String>()
    /** How often each name (of one to three words) is in the notes. */
    private val counts = LinkedHashMap<String, Count>()
    /** Words that also stand alone, or without a capital. */
    private val alone = HashSet<String>()
    private val lowercase = HashSet<String>()

    init {
        for (person in people) {
            val words = person.split(' ').filter(String::isNotEmpty)
            if (words.size < 2) continue
            for (word in listOf(words.first(), words.last())) this.people.putIfAbsent(TopicNames.key(word), person)
        }
        for (sentence in sentences(body)) {
            val words = words(sentence)
            for (word in words) if (word.first().isLowerCase()) lowercase.add(TopicNames.key(word))
            // A heading in Title Case says nothing about names.
            val capitals = words.count { it.first().isUpperCase() }
            if (words.size >= 4 && capitals.toDouble() / words.size > 0.6) continue
            for (run in capitalRuns(sentence)) {
                val name = run.words.joinToString(" ")
                val key = TopicNames.key(name)
                if (run.words.size == 1) {
                    // The first word of a sentence always has a capital.
                    if (run.startsSentence && !isAcronym(run.words[0])) continue
                    alone.add(key)
                }
                val known = counts[key]
                counts[key] = Count(known?.name ?: name, (known?.count ?: 0) + 1)
                if (run.words.size < 2) continue
                for (word in listOf(run.words.first(), run.words.last())) runs.putIfAbsent(TopicNames.key(word), name)
            }
        }
    }

    /**
     * The whole name [word] is the first or last word of: a person's, or
     * one the notes never shorten to [word].
     */
    fun fullName(word: String): String? {
        val key = TopicNames.key(word)
        people[key]?.let { return it }
        return if (key in alone || key in lowercase) null else runs[key]
    }

    /** [word] as a name is written ("NASA", "Mars"), or null if the notes don't show it to be a name. */
    fun spelling(word: String): String? {
        val key = TopicNames.key(word)
        if (key in lowercase) return null
        if (key in alone) return counts[key]?.name
        return if (runs[key] == null) null else word
    }

    /**
     * Each name with its weight: 2 per mention in the notes, 4 in the
     * title. The title counts only for names the notes confirm, and
     * acronyms: titles are often in Title Case.
     */
    fun scored(title: String): List<Pair<String, Double>> {
        val result = counts.values
            .filter { TopicNames.key(it.name) !in lowercase }
            .map { it.name to 2.0 * it.count }
            .toMutableList()
        for (run in capitalRuns(title)) {
            val name = run.words.joinToString(" ")
            if (counts[TopicNames.key(name)] != null || (isAcronym(name) && title != title.uppercase())) {
                result.add(name to 4.0)
            }
        }
        return result
    }

    /** Up to three capitalised words in a row, with only space between. */
    data class Run(val words: List<String>, val startsSentence: Boolean)

    companion object {
        private val word = Regex("[\\p{L}\\p{N}]+(['’-][\\p{L}\\p{N}]+)*")
        private val sentenceEnd = Regex("(?<=[.!?:;])\\s+")
        private val newlines = Regex("\\r\\n|[\\n\\r\\u000B\\u000C\\u0085\\u2028\\u2029]")

        fun capitalRuns(sentence: String): List<Run> {
            val result = ArrayList<Run>()
            var words = ArrayList<String>()
            var startsSentence = false
            var lastEnd = -1
            fun flush() {
                if (words.isNotEmpty()) result.add(Run(words, startsSentence))
                words = ArrayList()
                startsSentence = false
            }
            for (match in word.findAll(sentence)) {
                if (lastEnd >= 0 && sentence.substring(lastEnd, match.range.first).any { !it.isWhitespace() }) flush()
                val value = match.value
                if (value.first().isUpperCase() && TopicNames.key(value) !in topicStopwords) {
                    if (words.isEmpty()) startsSentence = lastEnd < 0
                    words.add(value)
                    if (words.size == 3) flush()
                } else {
                    flush()
                }
                lastEnd = match.range.last + 1
            }
            flush()
            return result
        }

        fun sentences(text: String): List<String> =
            text.replace(sentenceEnd, "\n").split(newlines).filter(String::isNotEmpty)

        fun words(text: String): List<String> = word.findAll(text).map { it.value }.toList()

        fun isAcronym(word: String): Boolean =
            word.length in 2..6 && word.any(Char::isLetter) && word.all { it.isUpperCase() || it.isDigit() }
    }
}

/** Topic candidates and how much says each is what the episode is about. */
class TopicScores {
    private val scores = LinkedHashMap<String, Double>()
    private val spelling = HashMap<String, String>()

    fun add(topic: String, score: Double) {
        val key = TopicNames.key(topic)
        if (key.length < 2) return
        scores[key] = (scores[key] ?: 0.0) + score
        spelling.putIfAbsent(key, topic)
    }

    /** Adds what [other] found with a score of at least [needing]. */
    fun merge(other: TopicScores, needing: Double) {
        for ((key, score) in other.scores) if (score >= needing) add(other.spelling.getValue(key), score)
    }

    /** Heaviest first. */
    fun ranked(): List<String> = scores.entries
        .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
        .mapNotNull { spelling[it.key] }
}
