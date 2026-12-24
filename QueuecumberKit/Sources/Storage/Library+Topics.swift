// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import GRDB

/// Episode topics (see "Episode topics" in ARCHITECTURE.md): derived on
/// this device from the feed's text, never synced.
extension Library {
    /// Episodes worth tagging, most useful first: what's in Up Next, then
    /// episodes heard lately (what learning and Your Topics read), then
    /// recent episodes of current shows (the queue's candidates).
    public func episodesToTag(
        now: Date = Date(),
        window: TimeInterval = 90 * 86_400,
        historyWindow: TimeInterval = 180 * 86_400
    ) throws -> [Episode] {
        try db.read { db in
            let queued = try Episode.fetchAll(
                db,
                sql: """
                SELECT episode.* FROM episode
                JOIN queueEntry ON queueEntry.episodeKey = episode.key
                ORDER BY queueEntry.position
                """
            )
            let recent = try Episode.fetchAll(
                db,
                sql: """
                SELECT episode.* FROM episode
                JOIN podcast ON podcast.key = episode.podcastKey
                WHERE podcast.unsubscribedAt IS NULL
                  AND COALESCE(episode.publishedAt, episode.firstSeenAt) >= ?
                ORDER BY COALESCE(episode.publishedAt, episode.firstSeenAt) DESC
                """,
                arguments: [now.addingTimeInterval(-window)]
            )
            let heard = try Episode.fetchAll(
                db,
                sql: """
                SELECT episode.* FROM episode
                WHERE episode.key IN (SELECT episodeKey FROM listeningEvent WHERE at >= ?)
                ORDER BY COALESCE(episode.publishedAt, episode.firstSeenAt) DESC
                """,
                arguments: [now.addingTimeInterval(-historyWindow)]
            )
            var seen = Set<String>()
            return (queued + heard + recent).filter { seen.insert($0.key).inserted }
        }
    }

    /// Stored topics, by episode key.
    public func episodeTopics(keys: some Collection<String>) throws -> [String: EpisodeTopics] {
        guard !keys.isEmpty else { return [:] }
        return try db.read { db in
            let records = try EpisodeTopics.fetchAll(db, keys: Array(keys))
            return Dictionary(records.map { ($0.episodeKey, $0) }, uniquingKeysWith: { first, _ in first })
        }
    }

    /// Every episode's stored topics, by episode key.
    public func allEpisodeTopics() throws -> [String: EpisodeTopics] {
        try db.read { db in
            let records = try EpisodeTopics.fetchAll(db)
            return Dictionary(records.map { ($0.episodeKey, $0) }, uniquingKeysWith: { first, _ in first })
        }
    }

    /// Stores an episode's topics, unless the episode is gone.
    public func saveTopics(_ topics: EpisodeTopics) throws {
        try db.write { db in
            guard try Episode.exists(db, key: topics.episodeKey) else { return }
            try topics.save(db)
        }
    }

    /// Forgets every episode's topics, so they're all found again.
    public func deleteAllTopics() throws {
        try db.write { db in _ = try EpisodeTopics.deleteAll(db) }
    }

    // MARK: Keywords you've heard

    /// The topics of episodes you've played, most recently heard first, for
    /// the Profile tab. Read from the listening history and the topics found
    /// on this device, so it's never stored or synced itself. Topics that
    /// differ only in case count as one, spelled as most recently heard.
    public func heardTopics(limit: Int? = nil) throws -> [HeardTopic] {
        try db.read { db in
            let heard = try Row.fetchAll(
                db,
                sql: """
                SELECT episodeKey, MAX(at) AS lastAt FROM listeningEvent
                WHERE kind IN ('started', 'finished')
                GROUP BY episodeKey
                """
            )
            var lastHeard: [String: Date] = [:]
            for row in heard {
                if let key: String = row["episodeKey"], let at: Date = row["lastAt"] { lastHeard[key] = at }
            }
            guard !lastHeard.isEmpty else { return [] }
            let records = try EpisodeTopics.fetchAll(db, keys: Array(lastHeard.keys))
            var byName: [String: HeardTopic] = [:]
            // Newest first, so the first spelling met is the latest one.
            let ordered = records.sorted { lastHeard[$0.episodeKey]! > lastHeard[$1.episodeKey]! }
            for record in ordered {
                let at = lastHeard[record.episodeKey]!
                var seen = Set<String>()
                for topic in record.topics {
                    let name = Self.topicName(topic)
                    guard !name.isEmpty, seen.insert(name).inserted else { continue }
                    if var known = byName[name] {
                        known.episodeCount += 1
                        byName[name] = known
                    } else {
                        byName[name] = HeardTopic(
                            topic: topic.trimmingCharacters(in: .whitespacesAndNewlines),
                            lastHeard: at,
                            episodeCount: 1
                        )
                    }
                }
            }
            let sorted = byName.values.sorted {
                if $0.lastHeard != $1.lastHeard { return $0.lastHeard > $1.lastHeard }
                if $0.episodeCount != $1.episodeCount { return $0.episodeCount > $1.episodeCount }
                return $0.topic.localizedStandardCompare($1.topic) == .orderedAscending
            }
            return limit.map { Array(sorted.prefix($0)) } ?? sorted
        }
    }

    /// Episodes of current shows with `topic` among their topics, or in their
    /// title, newest first. Searches only what's on this device.
    public func episodes(matchingTopic topic: String, limit: Int = 200) throws -> [Episode] {
        let name = Self.topicName(topic)
        guard !name.isEmpty else { return [] }
        return try db.read { db in
            let tagged = try Set(EpisodeTopics.fetchAll(db)
                .filter { $0.topics.contains { Self.topicName($0) == name } }
                .map(\.episodeKey))
            // Titles are matched here rather than with SQL's LIKE, which
            // folds case only for ASCII: "Ørsted" must find "ørsted" too.
            let episodes = try Episode.fetchAll(
                db,
                sql: """
                SELECT episode.* FROM episode
                JOIN podcast ON podcast.key = episode.podcastKey
                WHERE podcast.unsubscribedAt IS NULL
                ORDER BY COALESCE(episode.publishedAt, episode.firstSeenAt) DESC
                """
            )
            return Array(episodes.lazy.filter {
                tagged.contains($0.key) || $0.title.range(of: name, options: .caseInsensitive) != nil
            }.prefix(limit))
        }
    }

    /// A topic as compared: trimmed and in lower case, so "AI" and "ai" are one.
    static func topicName(_ topic: String) -> String {
        topic.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }
}

/// A topic of episodes you've played (see `Library.heardTopics`).
public struct HeardTopic: Equatable, Hashable, Sendable {
    /// As shown: the spelling of the most recently heard episode.
    public var topic: String
    /// When you last played an episode with it.
    public var lastHeard: Date
    /// How many episodes you've played with it.
    public var episodeCount: Int
    /// True when it counts as confirmed: a subject you come back to
    /// rather than something one episode mentioned. The only place this is
    /// decided.
    public var isConfirmed: Bool { episodeCount >= Self.confirmingEpisodes }
    /// How many episodes you play with a topic before it is confirmed.
    public static let confirmingEpisodes = 2

    public init(topic: String, lastHeard: Date, episodeCount: Int) {
        self.topic = topic
        self.lastHeard = lastHeard
        self.episodeCount = episodeCount
    }
}
