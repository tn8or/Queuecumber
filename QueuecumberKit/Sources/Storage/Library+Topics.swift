// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import GRDB

/// Episode topics (see "Episode topics" in ARCHITECTURE.md): derived on
/// this device from the feed's text, never synced.
extension Library {
    /// Episodes worth tagging, most useful first: what's in Up Next, then
    /// recent episodes of current shows (the queue's candidates), then
    /// episodes heard lately (what learning reads).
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
            return (queued + recent + heard).filter { seen.insert($0.key).inserted }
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
}
