// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// What an extractor found in one episode's text.
public struct ExtractedTopics: Equatable, Sendable {
    public var topics: [String]
    public var source: EpisodeTopics.Source

    public init(topics: [String], source: EpisodeTopics.Source) {
        self.topics = topics
        self.source = source
    }
}

/// The extractor is held back by the system for now: nothing is wrong with
/// the episode, so it's left for later.
struct TopicExtractorBusy: Error {}

/// Finds an episode's topics on this device.
public protocol TopicExtractor: Sendable {
    /// Kind and version, stored with the topics. A different name tags
    /// every episode again.
    var name: String { get }
    /// - Parameter known: topics already in use, most common first, so the
    ///   same subject gets the same name across episodes.
    func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics
}

enum TopicNames {
    /// How topics are compared: case and surrounding space don't matter.
    static func key(_ topic: String) -> String {
        topic.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    /// As `key`, but "Jule-show" and "Juleshow" are one.
    private static func looseKey(_ topic: String) -> String { key(topic).replacing("-", with: "") }

    /// What's worth showing of `topics`, from any extractor, at most
    /// `limit`: trimmed and without "#", empty ones and repeats. Out go
    /// words that say nothing on their own, "pt1" and the like (also at the end of a topic), the show's own name, and a word
    /// that is part of another topic ("generative" beside "generative AI").
    /// Half a name becomes the whole one when `names` has it. A topic that
    /// matches a known one takes its spelling.
    static func tidy(
        _ topics: [String], known: [String], limit: Int, names: TextNames? = nil, show: String = ""
    ) -> [String] {
        let knownByKey = Dictionary(known.map { (looseKey($0), $0) }, uniquingKeysWith: { first, _ in first })
        var seen = Set<String>()
        var result: [String] = []
        for raw in topics {
            var topic = raw.trimmingCharacters(in: .whitespacesAndNewlines.union(.punctuationCharacters))
            while topic.hasPrefix("#") { topic.removeFirst() }
            topic = EpisodeParts.withoutPart(topic)
            if !topic.contains(" "), let whole = names?.fullName(for: topic) { topic = whole }
            let topicKey = key(topic)
            guard topic.count >= 2, topic.count <= 40, topic.contains(where: \.isLetter),
                  !stopwords.contains(topicKey), !EpisodeParts.isMarker(topicKey), topicKey != key(show),
                  seen.insert(looseKey(topic)).inserted
            else { continue }
            result.append(knownByKey[looseKey(topic)] ?? topic)
        }
        // Only words in lower case: "AI" and "Google" stand on their own.
        let phraseWords = Set(result.filter { $0.contains(" ") }.flatMap { key($0).split(separator: " ").map(String.init) })
        result.removeAll { $0 == $0.lowercased() && phraseWords.contains($0) }
        return Array(result.prefix(limit))
    }
}
