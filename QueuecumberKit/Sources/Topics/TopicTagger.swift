// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// Tags episodes with topics and stores them on this device (see "Episode
/// topics" in ARCHITECTURE.md). The app runs it while it's open, after a
/// refresh; never from a background refresh.
public struct TopicTagger: Sendable {
    public let library: Library
    /// Apple Intelligence where it's available, otherwise NaturalLanguage.
    public let extractor: any TopicExtractor
    /// Used when the main extractor fails on an episode (unsupported
    /// language, a guardrail, the model busy).
    public let fallback: any TopicExtractor

    public init(library: Library, extractor: (any TopicExtractor)? = nil, fallback: (any TopicExtractor)? = nil) {
        self.library = library
        self.extractor = extractor ?? Self.bestExtractor()
        self.fallback = fallback ?? LanguageTopicExtractor()
    }

    /// The best extractor this device has.
    public static func bestExtractor() -> any TopicExtractor {
        #if canImport(FoundationModels) && !os(tvOS)
        if ModelTopicExtractor.isAvailable { return ModelTopicExtractor() }
        #endif
        return LanguageTopicExtractor()
    }

    /// True when topics come from Apple Intelligence on this device.
    public var usesModel: Bool { extractor.name.hasPrefix("model") }

    /// Tags up to `limit` episodes that have no topics yet, whose text
    /// changed, or that another extractor tagged. Most useful episodes
    /// first (see `Library.episodesToTag`). Returns how many it tagged.
    @discardableResult
    public func run(limit: Int = 40, now: Date = Date()) async throws -> Int {
        let episodes = try library.episodesToTag(now: now)
        let stored = try library.allEpisodeTopics()
        var known = Self.commonTopics(stored.values)
        var tagged = 0
        for episode in episodes {
            guard tagged < limit, !Task.isCancelled else { break }
            let text = TopicText(episode: episode)
            let hash = text.hash
            if let existing = stored[episode.key], existing.tagger == extractor.name, existing.textHash == hash {
                continue
            }
            let found: ExtractedTopics
            if text.isEmpty {
                found = ExtractedTopics(topics: [], source: .language)
            } else if let result = try? await extractor.topics(for: text, known: known) {
                found = result
            } else {
                found = try await fallback.topics(for: text, known: known)
            }
            try library.saveTopics(EpisodeTopics(
                episodeKey: episode.key, topics: found.topics, summary: found.summary,
                source: found.source, tagger: extractor.name, textHash: hash, taggedAt: now
            ))
            for topic in found.topics where !known.contains(topic) { known.append(topic) }
            tagged += 1
        }
        return tagged
    }

    /// Topics in use, most common first.
    static func commonTopics(_ records: some Sequence<EpisodeTopics>) -> [String] {
        var counts: [String: (spelling: String, count: Int)] = [:]
        for record in records {
            for topic in record.topics {
                let key = TopicNames.key(topic)
                counts[key, default: (topic, 0)].count += 1
            }
        }
        return counts.values
            .sorted { $0.count != $1.count ? $0.count > $1.count : $0.spelling < $1.spelling }
            .map(\.spelling)
    }
}
