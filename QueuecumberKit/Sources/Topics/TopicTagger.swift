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
    /// Asked before each episode.
    let pace: @Sendable () -> TaggingPace

    public init(
        library: Library, extractor: (any TopicExtractor)? = nil, fallback: (any TopicExtractor)? = nil,
        pace: @escaping @Sendable () -> TaggingPace = { .current }
    ) {
        self.pace = pace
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

    /// The main extractor is tried once more on an episode it failed on,
    /// after this long: the model may just have been busy or not ready.
    static let retryAfter: TimeInterval = 86_400

    /// Stored as the tagger after a first failure, until that second try.
    private var retryName: String { extractor.name + "-retry" }

    /// Tags up to `limit` episodes that have no topics yet, whose text
    /// changed, that another extractor tagged, or that the main extractor
    /// failed on a day ago. Most useful episodes
    /// first (see `Library.episodesToTag`). Returns how many it tagged:
    /// fewer when there are no more, or the device needs a rest (`pace`).
    @discardableResult
    public func run(limit: Int = 40, now: Date = Date()) async throws -> Int {
        let episodes = try library.episodesToTag(now: now)
        let stored = try library.allEpisodeTopics()
        // Only this extractor's own: an older one's noise would be handed on.
        var known = Self.knownTopics(
            confirmed: try library.confirmedTopicNames(),
            common: Self.commonTopics(stored.values.filter { $0.tagger.hasPrefix(extractor.name) })
        )
        var knownKeys = Set(known.map(TopicNames.key))
        let shows = Dictionary(try library.subscriptions().map { ($0.key, $0.title) }, uniquingKeysWith: { first, _ in first })
        var tagged = 0
        var lastTook = Duration.zero
        for episode in episodes {
            guard tagged < limit, !Task.isCancelled else { break }
            let text = TopicText(episode: episode, show: shows[episode.podcastKey] ?? "")
            let hash = text.hash
            let existing = stored[episode.key].flatMap { $0.textHash == hash ? $0 : nil }
            if existing?.tagger == extractor.name { continue }
            let failedBefore = existing?.tagger == retryName
            if failedBefore, let existing, now.timeIntervalSince(existing.taggedAt) < Self.retryAfter { continue }
            switch pace() {
            case .waiting: return tagged
            case .eased:
                // Resting twice as long as it works lets the device cool.
                guard (try? await Task.sleep(for: lastTook * 2)) != nil else { return tagged }
            case .full: break
            }
            let started = ContinuousClock.now
            var tagger = extractor.name
            let found: ExtractedTopics
            do {
                found = text.isEmpty
                    ? ExtractedTopics(topics: [], source: .language)
                    : try await extractor.topics(for: text, known: known)
            } catch is TopicExtractorBusy {
                return tagged
            } catch {
                // Stopped halfway, as the app left the front: not a failure.
                if Task.isCancelled { break }
                if !failedBefore { tagger = retryName }
                found = try await fallback.topics(for: text, known: known)
            }
            try library.saveTopics(EpisodeTopics(
                episodeKey: episode.key, topics: found.topics,
                source: found.source, tagger: tagger, textHash: hash, taggedAt: now
            ))
            for topic in found.topics where knownKeys.insert(TopicNames.key(topic)).inserted { known.append(topic) }
            tagged += 1
            lastTook = ContinuousClock.now - started
        }
        return tagged
    }

    /// How far the tagging is. Reads and hashes every episode's text, so
    /// keep it off the main thread.
    public func progress(now: Date = Date()) throws -> TopicProgress {
        let episodes = try library.episodesToTag(now: now)
        let stored = try library.allEpisodeTopics()
        let played = try library.playedEpisodeKeys()
        var progress = TopicProgress(tagged: 0, total: episodes.count, playedAreTagged: true)
        for episode in episodes {
            if let topics = stored[episode.key], [extractor.name, retryName].contains(topics.tagger),
               topics.textHash == TopicText(episode: episode).hash {
                progress.tagged += 1
            } else if played.contains(episode.key) {
                progress.playedAreTagged = false
            }
        }
        return progress
    }

    /// Confirmed topics first, so other devices' names are used again, and
    /// the most common first among them: the model only sees the first ones.
    /// Those not in use here keep their order, after those that are.
    static func knownTopics(confirmed: [String], common: [String]) -> [String] {
        let rank = Dictionary(common.enumerated().map { (TopicNames.key($1), $0) }, uniquingKeysWith: { first, _ in first })
        let ranked = confirmed.enumerated().sorted {
            (rank[TopicNames.key($0.element)] ?? .max, $0.offset) < (rank[TopicNames.key($1.element)] ?? .max, $1.offset)
        }.map(\.element)
        var seen = Set<String>()
        return (ranked + common).filter { seen.insert(TopicNames.key($0)).inserted }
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

/// How far `TopicTagger` is.
public struct TopicProgress: Equatable, Sendable {
    /// Episodes that have been through the tagger in use.
    public var tagged: Int
    public var total: Int
    /// Whether that includes every episode you've played, so what recurs
    /// among them is known (`Library.updateConfirmedTopics`).
    public var playedAreTagged: Bool
}

/// How hard the tagging may work now. Apple Intelligence keeps the
/// device busy, and a big library takes a while.
public enum TaggingPace: Equatable, Sendable {
    public enum Reason: Sendable { case warm, lowPower }

    case full
    /// With rests, as the device is getting warm.
    case eased
    /// Not until that has passed.
    case waiting(Reason)

    public static var current: TaggingPace {
        let info = ProcessInfo.processInfo
        if info.isLowPowerModeEnabled { return .waiting(.lowPower) }
        return switch info.thermalState {
        case .nominal: .full
        case .fair: .eased
        default: .waiting(.warm)
        }
    }
}
