// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// What an extractor found in one episode's text.
public struct ExtractedTopics: Equatable, Sendable {
    public var topics: [String]
    public var summary: String?
    public var source: EpisodeTopics.Source

    public init(topics: [String], summary: String? = nil, source: EpisodeTopics.Source) {
        self.topics = topics
        self.summary = summary
        self.source = source
    }
}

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

    /// Trimmed, without "#", empty ones and repeats; a topic that matches a
    /// known one takes its spelling. At most `limit`.
    static func tidy(_ topics: [String], known: [String], limit: Int) -> [String] {
        let knownByKey = Dictionary(known.map { (key($0), $0) }, uniquingKeysWith: { first, _ in first })
        var seen = Set<String>()
        var result: [String] = []
        for raw in topics {
            var topic = raw.trimmingCharacters(in: .whitespacesAndNewlines.union(.punctuationCharacters))
            while topic.hasPrefix("#") { topic.removeFirst() }
            guard !topic.isEmpty, topic.count <= 40 else { continue }
            let topicKey = key(topic)
            guard seen.insert(topicKey).inserted else { continue }
            result.append(knownByKey[topicKey] ?? topic)
            if result.count == limit { break }
        }
        return result
    }
}
