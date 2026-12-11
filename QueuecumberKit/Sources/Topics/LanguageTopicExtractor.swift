// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import NaturalLanguage

/// Topics on every device, with the NaturalLanguage framework: names of
/// people, places and organisations, and nouns that recur or are in the
/// title, plus the feed's own keywords. Cheap enough to run on every
/// episode; used where Apple Intelligence isn't available, and when it
/// can't handle an episode.
public struct LanguageTopicExtractor: TopicExtractor {
    public let name = "language-1"
    public var maxTopics = 5

    public init() {}

    public func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        extract(text, known: known)
    }

    func extract(_ text: TopicText, known: [String]) -> ExtractedTopics {
        let full = text.body.isEmpty ? text.title : text.title + ".\n" + text.body
        let titleEnd = full.index(full.startIndex, offsetBy: text.title.count)

        var scores: [String: Double] = [:]
        var spelling: [String: String] = [:]
        func add(_ word: String, _ score: Double) {
            let key = TopicNames.key(word)
            guard key.count >= 3, !Self.stopwords.contains(key), key.contains(where: \.isLetter) else { return }
            scores[key, default: 0] += score
            if spelling[key] == nil { spelling[key] = word }
        }

        // The feed's own keywords: editorial, so they count a lot.
        for keyword in text.keywords { add(keyword, 3) }

        let range = full.startIndex..<full.endIndex
        let recognizer = NLLanguageRecognizer()
        recognizer.processString(full)
        let language = recognizer.dominantLanguage

        let tagger = NLTagger(tagSchemes: [.nameType, .lexicalClass, .lemma])
        tagger.string = full
        if let language { tagger.setLanguage(language, range: range) }

        var names = Set<String>()
        tagger.enumerateTags(
            in: range, unit: .word, scheme: .nameType,
            options: [.omitPunctuation, .omitWhitespace, .joinNames]
        ) { tag, wordRange in
            if let tag, [.personalName, .placeName, .organizationName].contains(tag) {
                let name = String(full[wordRange])
                names.insert(TopicNames.key(name))
                add(name, wordRange.upperBound <= titleEnd ? 4 : 2)
            }
            return true
        }

        var foundNoun = false
        tagger.enumerateTags(
            in: range, unit: .word, scheme: .lexicalClass,
            options: [.omitPunctuation, .omitWhitespace, .omitOther, .joinNames]
        ) { tag, wordRange in
            guard tag == .noun else { return true }
            foundNoun = true
            let word = String(full[wordRange])
            guard !names.contains(TopicNames.key(word)) else { return true }
            let lemma = tagger.tag(at: wordRange.lowerBound, unit: .word, scheme: .lemma).0?.rawValue
            add((lemma ?? word).lowercased(), wordRange.upperBound <= titleEnd ? 2 : 1)
            return true
        }

        // Languages without word classes: recurring long words instead.
        if !foundNoun {
            let tokenizer = NLTokenizer(unit: .word)
            tokenizer.string = full
            tokenizer.enumerateTokens(in: range) { wordRange, _ in
                let word = String(full[wordRange])
                if word.count >= 5, !names.contains(TopicNames.key(word)) {
                    add(word.lowercased(), wordRange.upperBound <= titleEnd ? 2 : 1)
                }
                return true
            }
        }

        // A topic needs some weight: in the title, a name, or recurring.
        let ranked = scores
            .filter { $0.value >= 2 }
            .sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }
            .compactMap { spelling[$0.key] }
        return ExtractedTopics(
            topics: TopicNames.tidy(ranked, known: known, limit: maxTopics),
            source: .language
        )
    }

    /// Words that say nothing about what an episode is about. Lower case;
    /// Danish and English.
    static let stopwords: Set<String> = [
        // English
        "episode", "episodes", "podcast", "podcasts", "show", "shows", "part", "today", "week", "weeks",
        "time", "times", "year", "years", "day", "days", "thing", "things", "people", "host", "hosts",
        "guest", "guests", "question", "questions", "minute", "minutes", "hour", "hours", "link", "links",
        "listener", "listeners", "way", "lot", "kind", "sort", "bit", "conversation", "talk", "story",
        "stories", "season", "series", "everything", "something", "anything", "nothing", "world", "life",
        "news", "update", "special", "bonus", "interview", "the", "and", "with", "this", "that", "you",
        // Danish
        "afsnit", "udsendelse", "uge", "ugen", "dag", "dage", "dagen", "år", "året", "gang", "gange",
        "ting", "tingene", "folk", "vært", "værter", "gæst", "gæster", "spørgsmål", "minut", "minutter",
        "time", "timer", "lytter", "lyttere", "måde", "del", "samtale", "historie", "historier", "sæson",
        "serie", "alt", "noget", "intet", "verden", "liv", "livet", "nyheder", "snak", "og", "med",
        "det", "den", "der", "som", "har", "for", "til", "jeg", "vi", "du", "de", "om", "på", "af",
    ]
}
