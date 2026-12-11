// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import GRDB

extension Library {
    // MARK: Episodes

    public func episode(_ key: String) throws -> Episode? {
        try db.read { db in try Episode.fetchOne(db, key: key) }
    }

    /// Every episode on this device, of shows followed or left; for
    /// measuring the queue ranking against the listening history.
    public func allEpisodes() throws -> [Episode] {
        try db.read { db in try Episode.fetchAll(db) }
    }

    public func setPlaybackSpeed(_ speed: Double, for podcastKey: String) throws {
        try db.write { db in
            try db.execute(sql: "UPDATE podcast SET playbackSpeed = ? WHERE key = ?", arguments: [speed, podcastKey])
        }
    }

    // MARK: Play state

    public func playState(_ episodeKey: String) throws -> PlayState? {
        try db.read { db in try PlayState.fetchOne(db, key: episodeKey) }
    }

    /// Saves where playback is. Doesn't change whether the episode counts as
    /// played: listening to a finished episode again leaves it finished.
    public func savePosition(_ position: TimeInterval, for episodeKey: String, at date: Date = Date()) throws {
        try db.write { db in
            try db.execute(
                sql: """
                INSERT INTO playState (episodeKey, position, lastPlayedAt) VALUES (?, ?, ?)
                ON CONFLICT(episodeKey) DO UPDATE SET position = excluded.position,
                                                      lastPlayedAt = excluded.lastPlayedAt
                """,
                arguments: [episodeKey, max(0, position), date]
            )
        }
    }

    /// The episode to put back in the player when the app starts, or when
    /// another device played something newer: the one played most
    /// recently that is started, not finished, of a show still followed,
    /// and wasn't left with a skip or taken out of Up Next. Nil when there's
    /// none.
    public func lastPlayedEpisode() throws -> PlayState? {
        try db.read { db in
            let candidates = try PlayState.fetchAll(db, sql: """
                SELECT playState.* FROM playState
                JOIN episode ON episode.key = playState.episodeKey
                JOIN podcast ON podcast.key = episode.podcastKey
                WHERE playState.completedAt IS NULL
                  AND playState.position > 0
                  AND playState.lastPlayedAt IS NOT NULL
                  AND podcast.unsubscribedAt IS NULL
                ORDER BY playState.lastPlayedAt DESC
                LIMIT 10
                """)
            let left: Set<ListeningEventKind> = [.skipped, .dismissed, .removedFromQueue, .abandoned]
            for state in candidates {
                let last = try ListeningEventKind.fetchOne(db, sql: """
                    SELECT kind FROM listeningEvent WHERE episodeKey = ? ORDER BY at DESC LIMIT 1
                    """, arguments: [state.episodeKey])
                if let last, left.contains(last) { continue }
                return state
            }
            return nil
        }
    }

    /// Marks an episode as not played, from the start.
    public func markUnplayed(_ episodeKey: String) throws {
        try db.write { db in
            try db.execute(
                sql: "UPDATE playState SET completedAt = NULL, position = 0 WHERE episodeKey = ?",
                arguments: [episodeKey]
            )
        }
    }

    // MARK: Listening history

    public func record(_ event: ListeningEvent) throws {
        try db.write { db in try event.insert(db) }
    }

    /// Listening events since `date`, oldest first.
    public func listeningEvents(since date: Date = .distantPast) throws -> [ListeningEvent] {
        try db.read { db in
            try ListeningEvent
                .filter(Column("at") >= date)
                .order(Column("at"))
                .fetchAll(db)
        }
    }

    // MARK: Queue

    /// The queue, in order.
    public func queue() throws -> [QueueEntry] {
        try db.read { db in try QueueEntry.order(Column("position")).fetchAll(db) }
    }

    /// The episode's place in the queue, if it's queued.
    public func queueEntry(_ episodeKey: String) throws -> QueueEntry? {
        try db.read { db in try QueueEntry.fetchOne(db, key: episodeKey) }
    }

    /// Replaces the whole queue with `episodeKeys` in that order, keeping
    /// each entry's origin and pin when it's already queued. New entries
    /// get `newOrigin`.
    public func setQueue(_ episodeKeys: [String], newOrigin: QueueOrigin = .auto) throws {
        try db.write { db in
            try Self.writeQueue(db, episodeKeys, existing: try QueueEntry.fetchAll(db), newOrigin: newOrigin)
        }
    }

    /// Writes the queue in `order`, touching only the rows that change, so
    /// entries that only moved aren't seen by sync as removed and re-added.
    /// `reasons` (episode key to `QueueReason` raw value) replaces the
    /// reasons of the entries it names; others keep theirs.
    static func writeQueue(
        _ db: Database, _ order: [String], existing: [QueueEntry], newOrigin: QueueOrigin, reasons: [String: String] = [:]
    ) throws {
        var wanted: [String] = []
        var seen = Set<String>()
        for key in order where seen.insert(key).inserted { wanted.append(key) }
        let byKey = Dictionary(existing.map { ($0.episodeKey, $0) }, uniquingKeysWith: { first, _ in first })
        for entry in existing where !seen.contains(entry.episodeKey) {
            try entry.delete(db)
        }
        for (position, key) in wanted.enumerated() {
            if var entry = byKey[key] {
                let reason = reasons[key] ?? entry.reason
                guard entry.position != position || entry.reason != reason else { continue }
                entry.position = position
                entry.reason = reason
                try entry.update(db)
            } else {
                try QueueEntry(episodeKey: key, position: position, origin: newOrigin, reason: reasons[key]).insert(db)
            }
        }
    }

    /// Takes an episode out of the queue and closes the gap, in one
    /// transaction so a concurrent queue change isn't overwritten.
    public func removeFromQueue(_ episodeKey: String) throws {
        try db.write { db in
            guard let entry = try QueueEntry.fetchOne(db, key: episodeKey) else { return }
            try entry.delete(db)
            try db.execute(
                sql: "UPDATE queueEntry SET position = position - 1 WHERE position > ?",
                arguments: [entry.position]
            )
        }
    }
}

// MARK: Rebuilding the queue

/// What the queue ranking needs, read in the same transaction that writes
/// the new queue.
public struct QueueInputs: Sendable {
    /// Episodes that could be in the queue: unplayed ones from subscribed
    /// shows published within the window, plus anything started or already
    /// queued.
    public var candidates: [Episode]
    public var playStates: [String: PlayState]
    public var history: [ListeningEvent]
    public var queue: [QueueEntry]
    /// When the episodes in `history` came out, where known.
    public var publishedDates: [String: Date] = [:]
}

/// One place in a rebuilt queue, and why the ranking put it there.
public struct QueuePick: Equatable, Sendable {
    public var episodeKey: String
    /// A `QueueReason` raw value.
    public var reason: String?

    public init(episodeKey: String, reason: String? = nil) {
        self.episodeKey = episodeKey
        self.reason = reason
    }
}

extension Library {
    /// Rebuilds the queue in one transaction: reads the inputs, lets `build`
    /// order them, and writes the result (keeping each entry's origin and
    /// pin). A concurrent queue change can't be overwritten by a stale read.
    public func updateQueue(
        window: TimeInterval = 90 * 86_400,
        historySince: Date,
        now: Date = Date(),
        _ build: (QueueInputs) throws -> [QueuePick]
    ) throws {
        try db.write { db in
            let inputs = try Self.queueInputs(db, window: window, historySince: historySince, now: now)
            let picks = try build(inputs)
            let queue = inputs.queue
            var reasons: [String: String] = [:]
            for pick in picks { if let reason = pick.reason { reasons[pick.episodeKey] = reason } }

            try Self.writeQueue(db, picks.map(\.episodeKey), existing: queue, newOrigin: .auto, reasons: reasons)
        }
    }

    /// What the ranking reads, without changing anything: for lists other
    /// than the queue (Topics, Suggestions).
    public func queueInputs(
        window: TimeInterval = 90 * 86_400,
        historySince: Date,
        now: Date = Date()
    ) throws -> QueueInputs {
        try db.read { db in try Self.queueInputs(db, window: window, historySince: historySince, now: now) }
    }

    static func queueInputs(_ db: Database, window: TimeInterval, historySince: Date, now: Date) throws -> QueueInputs {
        let queue = try QueueEntry.order(Column("position")).fetchAll(db)
        let states = Dictionary(
            try PlayState.fetchAll(db).map { ($0.episodeKey, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        let started = states.values.filter { $0.completedAt == nil && $0.position > 0 }.map(\.episodeKey)
        let cutoff = now.addingTimeInterval(-window)
        let recent = try Episode.fetchAll(db, sql: """
            SELECT episode.* FROM episode
            JOIN podcast ON podcast.key = episode.podcastKey
            LEFT JOIN playState ON playState.episodeKey = episode.key
            WHERE podcast.unsubscribedAt IS NULL
              AND playState.completedAt IS NULL
              AND COALESCE(episode.publishedAt, episode.firstSeenAt) >= ?
            """, arguments: [cutoff])
        let extraKeys = Set(queue.map(\.episodeKey) + started).subtracting(recent.map(\.key))
        // Queued or started episodes of a show the user has left go too;
        // only ones placed by hand stay.
        let manualKeys = Set(queue.filter { $0.origin == .manual }.map(\.episodeKey))
        let leftShows = Set(try String.fetchAll(db, sql: "SELECT key FROM podcast WHERE unsubscribedAt IS NOT NULL"))
        let extra = (extraKeys.isEmpty ? [] : try Episode.fetchAll(db, keys: Array(extraKeys)))
            .filter { !leftShows.contains($0.podcastKey) || manualKeys.contains($0.key) }
        let history = try ListeningEvent.filter(Column("at") >= historySince).order(Column("at")).fetchAll(db)
        let published = try Row.fetchAll(db, sql: """
            SELECT DISTINCT episode.key, episode.publishedAt FROM episode
            JOIN listeningEvent ON listeningEvent.episodeKey = episode.key
            WHERE listeningEvent.at >= ? AND episode.publishedAt IS NOT NULL
            """, arguments: [historySince])
        var publishedDates: [String: Date] = [:]
        for row in published {
            let key: String = row["key"]
            let date: Date? = row["publishedAt"]
            if let date { publishedDates[key] = date }
        }

        return QueueInputs(
            candidates: recent + extra, playStates: states, history: history, queue: queue,
            publishedDates: publishedDates
        )
    }
}
