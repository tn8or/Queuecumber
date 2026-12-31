// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// What someone asked Siri to play: "Play podcasts" is Up Next, "Play
/// Genstart in Queuecumber" that series. The same rules as Android's
/// VoiceRequest.kt; shared-tests/voice/requests.json checks both.
public enum VoiceRequest: Equatable, Sendable {
    case upNext
    /// The key of one of the user's series.
    case series(String)
    /// Something by name that isn't among the user's series.
    case unknown

    public struct Series: Sendable {
        public var key: String
        public var title: String

        public init(key: String, title: String) {
            self.key = key
            self.title = title
        }
    }

    /// - Parameter query: what Siri heard: often only the name, sometimes
    ///   the whole sentence, or nothing.
    public init(_ query: String?, series: [Series]) {
        let asked = Self.words(in: query ?? "")
        let titles = series.map { (key: $0.key, words: Self.words(in: $0.title)) }.filter { !$0.words.isEmpty }
        if let exact = titles.first(where: { $0.words == asked }) {
            self = .series(exact.key)
            return
        }

        let name = Self.withoutFiller(asked)
        guard !name.isEmpty else {
            self = .upNext
            return
        }
        // The first of the shortest, and of the longest: Swift's max(by:)
        // would give the last.
        let found = titles.first { Self.withoutFiller($0.words) == name }
            ?? titles.filter { Self.contains($0.words, name) }.min { $0.words.count < $1.words.count }
            ?? titles.filter { Self.contains(name, $0.words) }.min { $0.words.count > $1.words.count }
        self = found.map { .series($0.key) } ?? .unknown
    }

    /// The episode to play when a series was asked for: its first one in Up
    /// Next (which knows the order of a serial), else its newest unfinished
    /// one.
    public static func episode(of newestFirst: [String], upNext: [String], isFinished: (String) -> Bool) -> String? {
        upNext.first { newestFirst.contains($0) }
            ?? newestFirst.first { !isFinished($0) }
            ?? newestFirst.first
    }

    /// Lowercase words without accents and signs, which aren't heard.
    private static func words(in text: String) -> [String] {
        let scalars = text.decomposedStringWithCanonicalMapping.unicodeScalars
            .filter { $0.properties.generalCategory != .nonspacingMark }
        return String(String.UnicodeScalarView(scalars)).lowercased()
            .split { !($0.isLetter || $0.isNumber) }
            .map(String.init)
    }

    private static func withoutFiller(_ words: [String]) -> [String] {
        let start = words.drop { filler.contains($0) }
        guard let last = start.lastIndex(where: { !filler.contains($0) }) else { return [] }
        return Array(start[...last])
    }

    private static func contains(_ words: [String], _ run: [String]) -> Bool {
        guard run.count <= words.count else { return false }
        return (0...(words.count - run.count)).contains { Array(words[$0..<($0 + run.count)]) == run }
    }

    /// Words around a name, in English and Danish, that say nothing about
    /// which series is meant.
    private static let filler: Set<String> = [
        "play", "start", "listen", "to", "afspil", "spil", "lyt", "til", "hør",
        "podcast", "podcasts", "podcasten", "podcastene", "music", "musik",
        "a", "the", "my", "some", "en", "et", "min", "mine", "nogle", "noget",
        "on", "in", "from", "with", "pa", "i", "fra", "med", "app", "appen",
        "up", "next", "næste",
        // The app's name, and what speech recognition makes of it.
        "queuecumber", "cucumber", "queue", "cumber", "q",
    ]
}
