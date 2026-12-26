// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import GRDB

/// What sync reads and writes. The sync itself (iCloud's or a group's) lives in `Sync`;
/// this side keeps track of what changed and applies what came in.
extension Library {
    // MARK: Sending

    /// Records waiting to be sent, oldest change first.
    public func pendingChanges(limit: Int = 400) throws -> [SyncChange] {
        try db.read { db in
            try SyncChange.order(Column("seq")).limit(limit).fetchAll(db)
        }
    }

    /// The change waiting to be sent for one record, if any.
    public func pendingChange(_ type: SyncRecordType, _ recordID: String) throws -> SyncChange? {
        try db.read { db in try Self.pending(db, type, recordID) }
    }

    /// Calls `onChange` after every transaction that queued or sent a
    /// change, until the returned token is released. `onChange` runs on a
    /// database queue: hand the work off rather than doing it there.
    public func observeSyncChanges(_ onChange: @escaping @Sendable () -> Void) -> SyncObservation {
        let observation = DatabaseRegionObservation(tracking: Table("syncChange"))
        let cancellable = observation.start(in: db, onError: { _ in }, onChange: { _ in onChange() })
        return SyncObservation(cancellable)
    }

    /// What to send for a change: the record as it is now, or nil when it has
    /// been deleted here.
    public func payload(for change: SyncChange) throws -> SyncPayload? {
        try db.read { db in try Self.payload(db, change.recordType, change.recordID) }
    }

    /// Forgets a change once it has been sent. A change made since `change`
    /// was read has a higher `seq` and stays, so it's sent too.
    public func markSent(_ change: SyncChange) throws {
        try db.write { db in
            try db.execute(
                sql: "DELETE FROM syncChange WHERE recordType = ? AND recordID = ? AND seq = ?",
                arguments: [change.recordType, change.recordID, change.seq]
            )
        }
    }

    /// Queues everything for sending, for the first sync or after the iCloud
    /// account changed. Each change is dated by when it actually happened
    /// where that's known, so newer data already in iCloud still wins.
    public func queueEverythingForSync() throws {
        try db.write { db in
            let origin = Date(timeIntervalSince1970: 0)
            for show in try Podcast.fetchAll(db) {
                try Self.note(db, .podcast, show.key, at: max(show.subscribedAt, show.unsubscribedAt ?? origin))
            }
            for state in try PlayState.fetchAll(db) {
                try Self.note(db, .playState, state.episodeKey, at: state.lastPlayedAt ?? state.completedAt ?? origin)
            }
            for row in try Row.fetchAll(db, sql: "SELECT id, at FROM listeningEvent") {
                try Self.note(db, .listeningEvent, row["id"], at: row["at"])
            }
            for row in try Row.fetchAll(db, sql: "SELECT id, confirmedAt FROM confirmedTopic") {
                try Self.note(db, .confirmedTopic, row["id"], at: row["confirmedAt"])
            }
            if try QueueEntry.fetchCount(db) > 0 {
                try Self.note(db, .sharedQueue, SyncRecordType.sharedQueueID, at: origin)
            }
            // Off is what a device without the setting has, so only on is offered.
            try SyncedSetting.filter(Column("isOn") == false).deleteAll(db)
            for id in try String.fetchAll(db, sql: "SELECT id FROM syncedSetting") {
                try Self.note(db, .setting, id, at: origin)
            }
        }
    }

    /// Queues the queue for sending as the shared one, dated long ago so a
    /// shared queue already in iCloud wins over it.
    public func queueSharedQueueForSync() throws {
        try db.write { db in
            try Self.note(db, .sharedQueue, SyncRecordType.sharedQueueID, at: Date(timeIntervalSince1970: 0))
        }
    }

    // MARK: Sharing Up Next

    /// Whether the user's devices share one Up Next: the same on all of them.
    public func sharesQueue() throws -> Bool {
        try db.read { db in try SyncedSetting.fetchOne(db, key: SyncedSetting.shareQueue)?.isOn ?? false }
    }

    /// Turns sharing Up Next on or off for all the devices. Turned on, this
    /// device's queue becomes the one they share.
    public func setSharesQueue(_ on: Bool) throws {
        try db.write { db in
            let now = Date()
            // First, so the others have the queue when they hear about the setting.
            if on, try QueueEntry.fetchCount(db) > 0 {
                try Self.note(db, .sharedQueue, SyncRecordType.sharedQueueID, at: now)
            }
            try SyncedSetting(id: SyncedSetting.shareQueue, isOn: on).save(db)
            try Self.note(db, .setting, SyncedSetting.shareQueue, at: now)
        }
    }

    /// Brings over that sharing was on when each device had its own setting.
    /// Dated long ago, so any choice made since wins.
    public func keepSharingQueue() throws {
        try db.write { db in
            guard try SyncedSetting.fetchOne(db, key: SyncedSetting.shareQueue) == nil else { return }
            try SyncedSetting(id: SyncedSetting.shareQueue, isOn: true).insert(db)
            try Self.note(db, .setting, SyncedSetting.shareQueue, at: Date(timeIntervalSince1970: 0))
        }
    }

    /// Another device turned sharing on: forgets this one's changes to its
    /// own queue, as the shared one replaces it.
    public func forgetQueueChange() throws {
        try db.write { db in try Self.forget(db, .sharedQueue, SyncRecordType.sharedQueueID) }
    }

    /// Replaces this device's queue with the shared one, whatever it had
    /// before, for when sharing was turned on.
    public func joinSharedQueue(_ payload: SyncPayload, changedAt: Date) throws {
        try db.write { db in
            try Self.forget(db, .sharedQueue, SyncRecordType.sharedQueueID)
            _ = try Self.applyRemote(db, payload, changedAt: changedAt)
            try Self.setVersion(db, .sharedQueue, SyncRecordType.sharedQueueID, Self.version(changedAt))
        }
    }

    // MARK: Receiving

    /// Applies a record from another device. Returns false when this device
    /// has a later change to the same record still waiting to be sent; that
    /// one wins and goes out instead.
    @discardableResult
    public func applyRemote(_ payload: SyncPayload, changedAt: Date) throws -> Bool {
        try db.write { db in
            try Self.applyRemote(db, payload, changedAt: changedAt)
        }
    }

    /// Applies a deletion from another device. A change here that's still
    /// waiting to be sent wins, and puts the record back.
    @discardableResult
    public func applyRemoteDeletion(_ type: SyncRecordType, _ recordID: String) throws -> Bool {
        try db.write { db in
            try Self.applyRemoteDeletion(db, type, recordID)
        }
    }

    /// Applies a record a group's device sent (nil: it was deleted), if
    /// it's newer than the version of it this device last applied or sent:
    /// files read out of order can't undo a later change. iCloud keeps
    /// versions itself; a group's server can't read any. Returns whether it
    /// was applied.
    public func applyIfNewer(_ type: SyncRecordType, _ recordID: String, changedAt: Date, payload: SyncPayload?) throws -> Bool {
        try db.write { db in
            if let known = try Self.version(db, type, recordID), known >= Self.version(changedAt) { return false }
            let applied = if let payload {
                try Self.applyRemote(db, payload, changedAt: changedAt)
            } else {
                try Self.applyRemoteDeletion(db, type, recordID)
            }
            if applied { try Self.setVersion(db, type, recordID, Self.version(changedAt)) }
            return applied
        }
    }

    /// Forgets changes a group's file carried, and remembers their
    /// versions, so older copies from other devices are ignored.
    public func markSentToGroup(_ changes: [SyncChange]) throws {
        try db.write { db in
            for change in changes {
                try db.execute(
                    sql: "DELETE FROM syncChange WHERE recordType = ? AND recordID = ? AND seq = ?",
                    arguments: [change.recordType, change.recordID, change.seq]
                )
                let version = Self.version(change.changedAt)
                if let known = try Self.version(db, change.recordType, change.recordID), known >= version { continue }
                try Self.setVersion(db, change.recordType, change.recordID, version)
            }
        }
    }

    /// Every record as it is here with its version, and what was deleted
    /// (without a payload), for a full copy to a group.
    public func everythingForGroup() throws -> [VersionedRecord] {
        try db.read { db in
            var versions: [SyncRecordType: [String: Date]] = [:]
            for row in try Row.fetchAll(db, sql: "SELECT * FROM syncRecord") {
                guard let type = SyncRecordType(rawValue: row["recordType"]), let version = Self.version(row["systemFields"] as Data) else { continue }
                versions[type, default: [:]][row["recordID"]] = Date(timeIntervalSince1970: Double(version) / 1000)
            }
            var payloads: [SyncPayload] = try Podcast.fetchAll(db).map { .podcast(SyncedShow($0)) }
            payloads += try PlayState.fetchAll(db).map { .playState($0) }
            payloads += try ListeningEvent.order(Column("at")).fetchAll(db).map { .listeningEvent($0) }
            payloads += try ConfirmedTopic.fetchAll(db).map { .confirmedTopic(SyncedTopic(id: $0.id, name: $0.name)) }
            payloads += try SyncedSetting.fetchAll(db).map { .setting($0) }
            if try QueueEntry.fetchCount(db) > 0, let queue = try Self.payload(db, .sharedQueue, SyncRecordType.sharedQueueID) {
                payloads.append(queue)
            }
            let records = payloads.map { payload in
                VersionedRecord(
                    type: payload.recordType, id: payload.recordID,
                    changedAt: versions[payload.recordType]?.removeValue(forKey: payload.recordID) ?? Date(timeIntervalSince1970: 0),
                    payload: payload
                )
            }
            return records + versions.flatMap { type, ids in
                ids.map { VersionedRecord(type: type, id: $0.key, changedAt: $0.value, payload: nil) }
            }
        }
    }

    // MARK: Sync bookkeeping

    /// Set until iCloud's records have been fetched once more, after an
    /// update that brought in a kind the version before skipped (see `Schema`).
    public static let missedRecordsKey = "missedTopics"

    /// CloudKit's saved fields for a record (its change tag).
    public func systemFields(_ type: SyncRecordType, _ recordID: String) throws -> Data? {
        try db.read { db in
            try Data.fetchOne(
                db,
                sql: "SELECT systemFields FROM syncRecord WHERE recordType = ? AND recordID = ?",
                arguments: [type, recordID]
            )
        }
    }

    public func setSystemFields(_ data: Data?, _ type: SyncRecordType, _ recordID: String) throws {
        try db.write { db in
            if let data {
                try db.execute(
                    sql: """
                    INSERT INTO syncRecord (recordType, recordID, systemFields) VALUES (?, ?, ?)
                    ON CONFLICT (recordType, recordID) DO UPDATE SET systemFields = excluded.systemFields
                    """,
                    arguments: [type, recordID, data]
                )
            } else {
                try db.execute(
                    sql: "DELETE FROM syncRecord WHERE recordType = ? AND recordID = ?",
                    arguments: [type, recordID]
                )
            }
        }
    }

    /// A value the sync engine keeps between launches.
    public func syncValue(_ key: String) throws -> Data? {
        try db.read { db in
            try Data.fetchOne(db, sql: "SELECT value FROM syncState WHERE key = ?", arguments: [key])
        }
    }

    public func setSyncValue(_ value: Data?, for key: String) throws {
        try db.write { db in
            if let value {
                try db.execute(
                    sql: "INSERT INTO syncState (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value",
                    arguments: [key, value]
                )
            } else {
                try db.execute(sql: "DELETE FROM syncState WHERE key = ?", arguments: [key])
            }
        }
    }

    /// Forgets everything sync told this device, for when the iCloud account
    /// or the group changes or its data was deleted. What's on the device stays,
    /// and is queued to be sent again.
    public func resetSync() throws {
        try db.write { db in
            try db.execute(sql: "DELETE FROM syncRecord")
            try db.execute(sql: "DELETE FROM syncState")
        }
        try queueEverythingForSync()
    }

    /// `resetSync` for joining a group, whose settings this device takes
    /// over rather than bring its own.
    public func resetSyncToJoin() throws {
        try db.write { db in
            _ = try SyncedSetting.deleteAll(db)
            try db.execute(sql: "DELETE FROM syncChange WHERE recordType = ?", arguments: [SyncRecordType.setting])
        }
        try resetSync()
    }
}

// MARK: Helpers

extension Library {
    static func applyRemote(_ db: Database, _ payload: SyncPayload, changedAt: Date) throws -> Bool {
        let pending = try pending(db, payload.recordType, payload.recordID)
        if let pending, pending.changedAt > changedAt {
            return false
        }
        var mergedLocalEdits = false
        try asRemote(db) {
            switch payload {
            case let .podcast(show): try apply(db, show)
            case let .playState(state): try state.save(db)
            case let .listeningEvent(event): try event.insert(db, onConflict: .ignore)
            case let .sharedQueue(entries):
                mergedLocalEdits = try apply(db, entries, keepingLocalManual: pending != nil)
            case let .confirmedTopic(topic):
                var row = try ConfirmedTopic.fetchOne(db, key: topic.id)
                    ?? ConfirmedTopic(id: topic.id, name: topic.name, confirmedAt: changedAt, here: false)
                row.name = topic.name
                try row.save(db)
            case let .setting(setting): try setting.save(db)
            }
        }
        if mergedLocalEdits {
            // The merged queue differs from what came in, so it goes back out.
            try note(db, .sharedQueue, SyncRecordType.sharedQueueID, at: Date())
        } else {
            try forget(db, payload.recordType, payload.recordID)
        }
        return true
    }

    static func applyRemoteDeletion(_ db: Database, _ type: SyncRecordType, _ recordID: String) throws -> Bool {
        if try pending(db, type, recordID) != nil { return false }
        try asRemote(db) {
            switch type {
            case .podcast:
                // Shows are never deleted, only left; do the same here so
                // the downloads are cleaned up by the usual rules.
                try db.execute(
                    sql: "UPDATE podcast SET unsubscribedAt = COALESCE(unsubscribedAt, ?) WHERE key = ?",
                    arguments: [Date(), recordID]
                )
            case .playState:
                _ = try PlayState.deleteOne(db, key: recordID)
            case .listeningEvent:
                _ = try ListeningEvent.deleteOne(db, key: recordID)
            case .sharedQueue:
                // Another device stopped sharing; this one keeps its queue.
                break
            case .confirmedTopic:
                // If this device's history confirms it too, the next
                // `updateConfirmedTopics` puts it back.
                _ = try ConfirmedTopic.deleteOne(db, key: recordID)
            case .setting:
                _ = try SyncedSetting.deleteOne(db, key: recordID)
            }
        }
        try db.execute(
            sql: "DELETE FROM syncRecord WHERE recordType = ? AND recordID = ?",
            arguments: [type, recordID]
        )
        return true
    }

    // In a group, `syncRecord.systemFields` holds a record's version: when
    // it was changed, in milliseconds since 1970, as text. Joining a group
    // starts from an empty table, so CloudKit's fields are never read as one.

    static func version(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1000).rounded())
    }

    private static func version(_ data: Data) -> Int64? {
        Int64(String(decoding: data, as: UTF8.self))
    }

    private static func version(_ db: Database, _ type: SyncRecordType, _ recordID: String) throws -> Int64? {
        try Data.fetchOne(
            db, sql: "SELECT systemFields FROM syncRecord WHERE recordType = ? AND recordID = ?", arguments: [type, recordID]
        ).flatMap(version)
    }

    private static func setVersion(_ db: Database, _ type: SyncRecordType, _ recordID: String, _ version: Int64) throws {
        try db.execute(
            sql: """
            INSERT INTO syncRecord (recordType, recordID, systemFields) VALUES (?, ?, ?)
            ON CONFLICT (recordType, recordID) DO UPDATE SET systemFields = excluded.systemFields
            """,
            arguments: [type, recordID, Data(String(version).utf8)]
        )
    }

    static func pending(_ db: Database, _ type: SyncRecordType, _ recordID: String) throws -> SyncChange? {
        try SyncChange.fetchOne(db, key: ["recordType": type.rawValue, "recordID": recordID])
    }

    static func forget(_ db: Database, _ type: SyncRecordType, _ recordID: String) throws {
        try db.execute(
            sql: "DELETE FROM syncChange WHERE recordType = ? AND recordID = ?",
            arguments: [type, recordID]
        )
    }

    /// Queues a record for sending, keeping the later date if it's already queued.
    static func note(_ db: Database, _ type: SyncRecordType, _ recordID: String, at date: Date) throws {
        try db.execute(sql: "UPDATE syncControl SET changeCounter = changeCounter + 1")
        try db.execute(
            sql: """
            INSERT INTO syncChange (recordType, recordID, seq, changedAt)
            VALUES (?, ?, (SELECT changeCounter FROM syncControl), ?)
            ON CONFLICT (recordType, recordID) DO UPDATE SET seq = excluded.seq,
                changedAt = MAX(syncChange.changedAt, excluded.changedAt)
            """,
            arguments: [type, recordID, date]
        )
    }

    /// Runs `body` with change tracking off, so what came from iCloud isn't
    /// sent straight back.
    static func asRemote(_ db: Database, _ body: () throws -> Void) throws {
        try db.execute(sql: "UPDATE syncControl SET applyingRemote = 1")
        try body()
        try db.execute(sql: "UPDATE syncControl SET applyingRemote = 0")
    }

    static func payload(_ db: Database, _ type: SyncRecordType, _ recordID: String) throws -> SyncPayload? {
        switch type {
        case .podcast:
            return try Podcast.fetchOne(db, key: recordID).map { .podcast(SyncedShow($0)) }
        case .playState:
            return try PlayState.fetchOne(db, key: recordID).map { .playState($0) }
        case .listeningEvent:
            return try ListeningEvent.fetchOne(db, key: recordID).map { .listeningEvent($0) }
        case .sharedQueue:
            let entries = try QueueEntry.order(Column("position")).fetchAll(db)
            return .sharedQueue(entries.map { SyncedQueueEntry(episodeKey: $0.episodeKey, origin: $0.origin, pinned: $0.pinned) })
        case .confirmedTopic:
            return try ConfirmedTopic.fetchOne(db, key: recordID).map { .confirmedTopic(SyncedTopic(id: $0.id, name: $0.name)) }
        case .setting:
            return try SyncedSetting.fetchOne(db, key: recordID).map { .setting($0) }
        }
    }

    static func apply(_ db: Database, _ show: SyncedShow) throws {
        // A show this device knows under another key (it moved before this
        // device subscribed) is matched by its address instead.
        let existing = try Podcast.fetchOne(db, key: show.key)
            ?? Podcast.filter(Column("feedURL") == show.feedURL).fetchOne(db)
        guard var podcast = existing else {
            try Podcast(
                key: show.key,
                feedURL: show.feedURL,
                title: show.title,
                downloadPolicy: show.downloadPolicy,
                alwaysMaxEpisodes: show.alwaysMaxEpisodes,
                playbackSpeed: show.playbackSpeed,
                subscribedAt: show.subscribedAt,
                unsubscribedAt: show.unsubscribedAt
            ).insert(db)
            return
        }
        if podcast.feedURL != show.feedURL,
           try Podcast.filter(Column("feedURL") == show.feedURL && Column("key") != podcast.key).fetchCount(db) == 0 {
            podcast.feedURL = show.feedURL
        }
        podcast.subscribedAt = show.subscribedAt
        podcast.unsubscribedAt = show.unsubscribedAt
        podcast.downloadPolicy = show.downloadPolicy
        podcast.alwaysMaxEpisodes = show.alwaysMaxEpisodes
        podcast.playbackSpeed = show.playbackSpeed
        try podcast.update(db)
    }

    /// Replaces the queue with the shared one. When this device edited its
    /// queue since it last sent it (and lost, being older), its places
    /// picked by hand that the shared queue lacks are kept, so a manual
    /// change is never silently dropped. Returns whether any were kept.
    static func apply(_ db: Database, _ shared: [SyncedQueueEntry], keepingLocalManual: Bool) throws -> Bool {
        let local = try QueueEntry.order(Column("position")).fetchAll(db)
        var order: [SyncedQueueEntry] = []
        var seen = Set<String>()
        for entry in shared where seen.insert(entry.episodeKey).inserted { order.append(entry) }

        var kept = false
        if keepingLocalManual {
            for entry in local where entry.origin == .manual && !seen.contains(entry.episodeKey) {
                order.insert(
                    SyncedQueueEntry(episodeKey: entry.episodeKey, origin: .manual, pinned: entry.pinned),
                    at: min(entry.position, order.count)
                )
                seen.insert(entry.episodeKey)
                kept = true
            }
        }

        let byKey = Dictionary(local.map { ($0.episodeKey, $0) }, uniquingKeysWith: { first, _ in first })
        for entry in local where !seen.contains(entry.episodeKey) {
            try entry.delete(db)
        }
        for (position, synced) in order.enumerated() {
            // The reason is device-local: keep this device's, if it had one.
            let entry = QueueEntry(
                episodeKey: synced.episodeKey, position: position, origin: synced.origin, pinned: synced.pinned,
                reason: byKey[synced.episodeKey]?.reason
            )
            if let existing = byKey[synced.episodeKey] {
                if existing != entry { try entry.update(db) }
            } else {
                try entry.insert(db)
            }
        }
        return kept
    }
}

/// Keeps an observation of pending changes running until released.
public final class SyncObservation: @unchecked Sendable {
    private let cancellable: AnyDatabaseCancellable

    init(_ cancellable: AnyDatabaseCancellable) {
        self.cancellable = cancellable
    }

    public func cancel() {
        cancellable.cancel()
    }
}
