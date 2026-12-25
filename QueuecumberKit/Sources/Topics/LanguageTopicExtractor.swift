// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import NaturalLanguage

/// Topics on every device, with the NaturalLanguage framework: names of
/// people, places and organisations, and nouns the episode keeps coming
/// back to, plus the feed's own keywords. Cheap enough to run on every
/// episode; used where Apple Intelligence isn't available, and when it
/// can't handle an episode. Rather no topic than a loose word.
public struct LanguageTopicExtractor: TopicExtractor {
    public let name = "language-2"
    public var maxTopics = 5

    public init() {}

    public func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        extract(text, known: known)
    }

    func extract(_ text: TopicText, known: [String]) -> ExtractedTopics {
        let full = text.body.isEmpty ? text.title : text.title + ".\n" + text.body
        let titleEnd = full.index(full.startIndex, offsetBy: text.title.count)
        let range = full.startIndex..<full.endIndex
        let tagged = Self.taggedNames(in: full)
        let names = TextNames(body: text.body, people: tagged.filter { $0.isPerson }.map(\.name))
        var scores = TopicScores()

        // The feed's own keywords: editorial, so they count a lot.
        for keyword in text.keywords { scores.add(keyword, 3) }

        var nameKeys = Set<String>()
        for found in tagged {
            nameKeys.insert(TopicNames.key(found.name))
            var name = found.name
            if found.isPerson, !name.contains(" ") {
                // Half a name says little: the whole one, or nothing.
                guard let whole = names.fullName(for: name) else { continue }
                name = whole
            }
            scores.add(name, found.range.upperBound <= titleEnd ? 4 : 2)
        }
        // Languages without name recognition (Danish): capitals instead.
        if tagged.isEmpty {
            for (name, score) in names.scored(title: text.title) {
                nameKeys.insert(TopicNames.key(name))
                scores.add(name, score)
            }
        }
        let nameWords = Set(nameKeys.flatMap { $0.split(separator: " ").map(String.init) })

        // Nouns: in the title and the notes, or three times in the notes.
        var words = TopicScores()
        var foundNoun = false
        let tagger = NLTagger(tagSchemes: [.lexicalClass, .lemma])
        tagger.string = full
        if let language = Self.language(of: full) { tagger.setLanguage(language, range: range) }
        tagger.enumerateTags(
            in: range, unit: .word, scheme: .lexicalClass,
            options: [.omitPunctuation, .omitWhitespace, .omitOther, .joinNames]
        ) { tag, wordRange in
            guard tag == .noun else { return true }
            foundNoun = true
            let word = String(full[wordRange])
            guard !nameWords.contains(TopicNames.key(word)), !nameKeys.contains(TopicNames.key(word)) else { return true }
            let score: Double = wordRange.upperBound <= titleEnd ? 2 : 1
            if let name = names.spelling(of: word) {
                words.add(names.fullName(for: name) ?? name, score)
            } else {
                let lemma = tagger.tag(at: wordRange.lowerBound, unit: .word, scheme: .lemma).0?.rawValue
                words.add((lemma ?? word).lowercased(), score)
            }
            return true
        }
        var needed = 3.0

        // Languages without word classes: any long word could be a verb or
        // an adjective, so it has to recur more.
        if !foundNoun {
            needed = 4
            for (sentence, score) in [(text.title, 2.0), (text.body, 1.0)] {
                for word in TextNames.words(in: sentence) where word.count >= 5 {
                    guard !nameWords.contains(TopicNames.key(word)) else { continue }
                    words.add(names.spelling(of: word) ?? word.lowercased(), score)
                }
            }
        }
        scores.merge(words, needing: needed)

        return ExtractedTopics(
            topics: TopicNames.tidy(scores.ranked(), known: known, limit: maxTopics, names: names, show: text.show),
            source: .language
        )
    }

    struct TaggedName {
        var name: String
        var range: Range<String.Index>
        var isPerson: Bool
    }

    /// Names of people, places and organisations, where the framework
    /// knows them in the text's language.
    static func taggedNames(in text: String) -> [TaggedName] {
        let range = text.startIndex..<text.endIndex
        let tagger = NLTagger(tagSchemes: [.nameType])
        tagger.string = text
        if let language = language(of: text) { tagger.setLanguage(language, range: range) }
        var names: [TaggedName] = []
        tagger.enumerateTags(
            in: range, unit: .word, scheme: .nameType,
            options: [.omitPunctuation, .omitWhitespace, .joinNames]
        ) { tag, wordRange in
            if let tag, [.personalName, .placeName, .organizationName].contains(tag) {
                names.append(TaggedName(name: String(text[wordRange]), range: wordRange, isPerson: tag == .personalName))
            }
            return true
        }
        return names
    }

    private static func language(of text: String) -> NLLanguage? {
        let recognizer = NLLanguageRecognizer()
        recognizer.processString(text)
        return recognizer.dominantLanguage
    }
}
