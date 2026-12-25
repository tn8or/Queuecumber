// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import GRDB

/// Episode topics (see "Episode topics" in ARCHITECTURE.md): derived on
/// this device from the feed's text, never synced.
extension Library {
    /// Every episode you've played: Your Topics reads these.
    public func playedEpisodeKeys() throws -> Set<String> {
        try db.read { db in
            try Set(String.fetchAll(
                db, sql: "SELECT DISTINCT episodeKey FROM listeningEvent WHERE kind IN ('started', 'finished') AND episodeKey IS NOT NULL"
            ))
        }
    }

    /// Episodes worth tagging, most useful first: what's in Up Next, then
    /// episodes heard lately (what learning and Your Topics read), then the
    /// newest unplayed ones of each current show. Those are the candidates
    /// for the lists (see `QueueMaintainer`), and nothing reads the topics of
    /// the rest: the model costs too much battery to run it on every episode.
    public func episodesToTag(
        now: Date = Date(),
        window: TimeInterval = 90 * 86_400,
        perShow: Int = 3,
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
                LEFT JOIN playState ON playState.episodeKey = episode.key
                WHERE podcast.unsubscribedAt IS NULL
                  AND playState.completedAt IS NULL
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
            var count: [String: Int] = [:]
            let newest = recent.filter {
                count[$0.podcastKey, default: 0] += 1
                return count[$0.podcastKey]! <= perShow
            }
            var seen = Set<String>()
            return (queued + heard + newest).filter { seen.insert($0.key).inserted }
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
    /// The parts of one episode count as one episode (`EpisodeParts`).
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
            let records = try EpisodeTopics.fetchAll(db, keys: Array(lastHeard.keys))
            // Parts of one episode share a name here.
            var whole: [String: String] = [:]
            for row in try Row.fetchAll(db, sql: "SELECT key, podcastKey, title FROM episode") {
                let key: String = row["key"]
                guard lastHeard[key] != nil else { continue }
                whole[key] = (row["podcastKey"] as String) + "\n" + EpisodeParts.title(row["title"])
            }
            var byName: [String: HeardTopic] = [:]
            var counted: [String: Set<String>] = [:]
            // Newest first, so the first spelling met is the latest one.
            let ordered = records.sorted { lastHeard[$0.episodeKey]! > lastHeard[$1.episodeKey]! }
            for record in ordered {
                let at = lastHeard[record.episodeKey]!
                var seen = Set<String>()
                for topic in record.topics.map(EpisodeParts.withoutPart) {
                    let name = Self.topicName(topic)
                    guard !name.isEmpty, !EpisodeParts.isMarker(name), seen.insert(name).inserted,
                          counted[name, default: []].insert(whole[record.episodeKey] ?? record.episodeKey).inserted
                    else { continue }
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
            // Confirmed on another device: known here by name only.
            for topic in try ConfirmedTopic.filter(Column("here") == false).fetchAll(db) {
                let name = Self.topicName(topic.name)
                guard !name.isEmpty, !EpisodeParts.isMarker(name) else { continue }
                byName[name, default: HeardTopic(topic: topic.name, lastHeard: nil, episodeCount: 0)].confirmedElsewhere = true
            }
            let sorted = byName.values.sorted {
                if $0.lastHeard != $1.lastHeard { return ($0.lastHeard ?? .distantPast) > ($1.lastHeard ?? .distantPast) }
                if $0.episodeCount != $1.episodeCount { return $0.episodeCount > $1.episodeCount }
                return $0.topic.localizedStandardCompare($1.topic) == .orderedAscending
            }
            return limit.map { Array(sorted.prefix($0)) } ?? sorted
        }
    }

    /// Set until iCloud's topics have been fetched once more, after the
    /// update that brought them in (see `Schema`).
    public static let missedTopicsKey = "missedTopics"

    /// The names of confirmed topics, this device's and the others', newest
    /// first, for the taggers to use again.
    public func confirmedTopicNames() throws -> [String] {
        try db.read { db in try ConfirmedTopic.order(Column("confirmedAt").desc, Column("id")).fetchAll(db).map(\.name) }
    }

    /// Brings the stored confirmed topics, which sync, in line with this
    /// device's history. Call it once every episode you've played has its
    /// topics: halfway through finding them again, topics would seem to be gone. A topic
    /// only another device confirmed is left alone.
    public func updateConfirmedTopics(now: Date = Date()) throws {
        let confirmed = try heardTopics().filter { $0.episodeCount >= HeardTopic.confirmingEpisodes }
        let byID = Dictionary(confirmed.map { (Keys.topicID($0.topic), $0) }, uniquingKeysWith: { first, _ in first })
        try db.write { db in
            var stored = Set<String>()
            for var row in try ConfirmedTopic.fetchAll(db) {
                stored.insert(row.id)
                let isHere = byID[row.id] != nil
                if row.here, !isHere {
                    try row.delete(db)
                } else if row.here != isHere {
                    row.here = isHere
                    try row.update(db)
                }
            }
            for (id, topic) in byID where !stored.contains(id) {
                try ConfirmedTopic(id: id, name: topic.topic, confirmedAt: topic.lastHeard ?? now, here: true).insert(db)
            }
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
    /// When you last played an episode with it; nil when only another
    /// device knows it.
    public var lastHeard: Date?
    /// How many episodes you've played with it, as far as this device knows.
    public var episodeCount: Int
    /// Confirmed on another of your devices, and synced from it.
    public var confirmedElsewhere = false
    /// True when it counts as confirmed: a subject you come back to
    /// rather than something one episode mentioned. The only place this is
    /// decided.
    public var isConfirmed: Bool { confirmedElsewhere || episodeCount >= Self.confirmingEpisodes }
    /// How many episodes you play with a topic before it is confirmed.
    public static let confirmingEpisodes = 2

    public init(topic: String, lastHeard: Date?, episodeCount: Int, confirmedElsewhere: Bool = false) {
        self.topic = topic
        self.lastHeard = lastHeard
        self.episodeCount = episodeCount
        self.confirmedElsewhere = confirmedElsewhere
    }
}
