// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Names found by their capitals in an episode's show notes, to spell
/// topics right and to turn half a name ("Berg") into the whole one ("Anna
/// Berg"). Plain text rules, the same on Android; no framework needed.
struct TextNames {
    /// Whole names of people, by the first and the last word's key.
    private var people: [String: String] = [:]
    /// Names of two or three words found by capitals, by the same.
    private var runs: [String: String] = [:]
    /// How often each name (of one to three words) is in the notes.
    private(set) var counts: [String: (name: String, count: Int)] = [:]
    /// Words that also stand alone, or without a capital.
    private var alone = Set<String>()
    private var lowercase = Set<String>()

    /// - Parameter people: names a language tagger knows are people's.
    init(body: String, people: [String] = []) {
        for person in people {
            let words = person.split(separator: " ")
            guard words.count > 1 else { continue }
            for word in [words.first!, words.last!] where self.people[TopicNames.key(String(word))] == nil {
                self.people[TopicNames.key(String(word))] = person
            }
        }
        for sentence in Self.sentences(in: body) {
            let words = Self.words(in: sentence)
            for word in words where word.first?.isLowercase == true { lowercase.insert(TopicNames.key(word)) }
            // A heading in Title Case says nothing about names.
            let capitals = words.filter { $0.first?.isUppercase == true }.count
            if words.count >= 4, Double(capitals) / Double(words.count) > 0.6 { continue }
            for run in Self.capitalRuns(in: sentence) {
                let key = TopicNames.key(run.words.joined(separator: " "))
                if run.words.count == 1 {
                    // The first word of a sentence always has a capital.
                    if run.startsSentence, !Self.isAcronym(run.words[0]) { continue }
                    alone.insert(key)
                }
                counts[key, default: (run.words.joined(separator: " "), 0)].count += 1
                guard run.words.count > 1 else { continue }
                for word in [run.words.first!, run.words.last!] where runs[TopicNames.key(word)] == nil {
                    runs[TopicNames.key(word)] = run.words.joined(separator: " ")
                }
            }
        }
    }

    /// The whole name `word` is the first or last word of: a person's, or
    /// one the notes never shorten to `word`.
    func fullName(for word: String) -> String? {
        let key = TopicNames.key(word)
        if let person = people[key] { return person }
        return alone.contains(key) || lowercase.contains(key) ? nil : runs[key]
    }

    /// `word` as a name is written ("NASA", "Mars"), or nil if the notes
    /// don't show it to be a name.
    func spelling(of word: String) -> String? {
        let key = TopicNames.key(word)
        guard !lowercase.contains(key) else { return nil }
        if alone.contains(key) { return counts[key]?.name }
        return runs[key] == nil ? nil : word
    }

    /// Each name with its weight: 2 per mention in the notes, 4 in the
    /// title. The title counts only for names the notes confirm, and
    /// acronyms: titles are often in Title Case.
    func scored(title: String) -> [(String, Double)] {
        var result = counts.values
            .filter { !lowercase.contains(TopicNames.key($0.name)) }
            .map { ($0.name, 2 * Double($0.count)) }
        for run in Self.capitalRuns(in: title) {
            let name = run.words.joined(separator: " ")
            if counts[TopicNames.key(name)] != nil || (Self.isAcronym(name) && title != title.uppercased()) {
                result.append((name, 4))
            }
        }
        return result
    }

    // MARK: Reading text

    struct Run {
        var words: [String]
        var startsSentence: Bool
    }

    /// Up to three capitalised words in a row, with only space between.
    static func capitalRuns(in sentence: String) -> [Run] {
        var result: [Run] = []
        var run = Run(words: [], startsSentence: false)
        var lastEnd: String.Index?
        func flush() {
            if !run.words.isEmpty { result.append(run) }
            run = Run(words: [], startsSentence: false)
        }
        for range in wordRanges(in: sentence) {
            if let lastEnd, !sentence[lastEnd..<range.lowerBound].allSatisfy(\.isWhitespace) { flush() }
            let word = String(sentence[range])
            if word.first!.isUppercase, !TopicNames.stopwords.contains(TopicNames.key(word)) {
                if run.words.isEmpty { run.startsSentence = lastEnd == nil }
                run.words.append(word)
                if run.words.count == 3 { flush() }
            } else {
                flush()
            }
            lastEnd = range.upperBound
        }
        flush()
        return result
    }

    static func sentences(in text: String) -> [String] {
        text.replacingOccurrences(of: "(?<=[.!?:;])\\s+", with: "\n", options: .regularExpression)
            .components(separatedBy: .newlines)
            .filter { !$0.isEmpty }
    }

    static func words(in text: String) -> [String] { wordRanges(in: text).map { String(text[$0]) } }

    private static func wordRanges(in text: String) -> [Range<String.Index>] {
        var ranges: [Range<String.Index>] = []
        var start = text.startIndex
        while let range = text.range(
            of: "[\\p{L}\\p{N}]+(['’-][\\p{L}\\p{N}]+)*", options: .regularExpression, range: start..<text.endIndex
        ) {
            ranges.append(range)
            start = range.upperBound
        }
        return ranges
    }

    static func isAcronym(_ word: String) -> Bool {
        (2...6).contains(word.count) && word.contains(where: \.isLetter)
            && word.allSatisfy { $0.isUppercase || $0.isNumber }
    }
}

/// Topic candidates and how much says each is what the episode is about.
struct TopicScores {
    private var scores: [String: Double] = [:]
    private var spelling: [String: String] = [:]

    mutating func add(_ topic: String, _ score: Double) {
        let key = TopicNames.key(topic)
        guard key.count >= 2 else { return }
        scores[key, default: 0] += score
        if spelling[key] == nil { spelling[key] = topic }
    }

    /// Adds what `other` found with a score of at least `needing`.
    mutating func merge(_ other: TopicScores, needing: Double) {
        for (key, score) in other.scores where score >= needing { add(other.spelling[key]!, score) }
    }

    /// Heaviest first.
    func ranked() -> [String] {
        scores
            .sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }
            .compactMap { spelling[$0.key] }
    }
}
