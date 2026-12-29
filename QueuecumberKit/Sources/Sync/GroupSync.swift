// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CryptoKit
import Foundation
import Storage

/// The folder a group's devices share: on the sync server (`ServerFolder`),
/// or in memory in tests. A file never changes once it's written, and
/// writing the same one again does nothing.
public protocol RemoteFolder: Sendable {
    /// The names of all files, oldest first; empty for a group that doesn't exist.
    func list() async throws -> [String]
    /// Throws `GroupSyncError.fileMissing` when it's gone.
    func read(_ name: String) async throws -> Data
    /// Throws `GroupSyncError.removed` when the group is gone; only a marker starts one.
    func create(_ name: String, _ data: Data) async throws
    /// Deletes a file, if it's there.
    func delete(_ name: String) async throws
    /// Deletes the group with everything in it, for every device.
    func deleteEverything() async throws
}

/// Why a sync with a group stopped.
public enum GroupSyncError: Error, Equatable {
    /// The group's data was deleted (from another device, or by the server
    /// after a long time unused), so this device stops rather than start it
    /// again on its own.
    case removed
    /// The server holds no more for this group.
    case full
    /// A file can't be opened with the group's key.
    case unreadable(String)
    /// A file that was in the list is gone: its device tidied up meanwhile.
    case fileMissing(String)
    /// The server answered with another error.
    case server(status: Int)
}

/// Sync with a group of devices through a shared folder with no sync engine
/// or push, on the iCloud sync's model: shows, play states, the history
/// (append-only) and the shared queue; the later change wins per record.
/// The counterpart of Android's `GroupSync`, which it shares files with.
///
/// Each device appends encrypted change files, named by its id and a
/// sequence number, and reads the other devices' files it hasn't read yet,
/// in order. When its own files pile up it writes one full copy (in parts if
/// it's big) and deletes the change files the copy covers; a device that
/// missed those reads the copy instead. Every record carries when it
/// changed, and each device remembers the version it has of each record, so
/// files read out of order never undo a later change.
///
/// The first device writes a marker file with a new id for the group's
/// data, and each device remembers the id it joined: one whose marker is
/// gone knows the data was deleted and stops.
///
/// Up Next is synced only while the devices share it (`Library.sharesQueue`,
/// a setting that syncs too). Meanwhile the newest shared queue from the
/// others is kept aside, so this device has it when it hears that sharing
/// was turned on.
///
/// One at a time per library: `GroupSyncer` sees to that.
public struct GroupSync: Sendable {
    public struct Result: Equatable, Sendable {
        public var received = 0
        public var sent = 0
    }

    private static let markerText = Data("queuecumber-sync".utf8)
    static let prefix = "group."
    private static let generationKey = "group.folder"
    private static let keptQueueKey = "group.keptQueue"
    private static let deviceKey = "group.device"
    private static let sequenceKey = "group.seq"
    private static let readKey = "group.read."
    private static let batch = 400

    let library: Library
    let folder: any RemoteFolder
    let crypto: SyncCrypto
    var compactAfter = 100
    /// What the server takes (sync-server/src/limits.ts).
    var maxFileBytes = 1024 * 1024

    public init(library: Library, folder: any RemoteFolder, crypto: SyncCrypto) {
        self.library = library
        self.folder = folder
        self.crypto = crypto
    }

    /// Reads what the other devices wrote, then sends what changed here.
    public func sync() async throws -> Result {
        do {
            return try await syncOnce()
        } catch GroupSyncError.fileMissing {
            // Another device replaced its files with a copy between the list and the read: look again.
            return try await syncOnce()
        }
    }

    /// Whether there is a group to join: some device has started it, and nobody deleted it.
    public func groupExists() async throws -> Bool {
        try await folder.list().contains { Marker($0) != nil }
    }

    private func syncOnce() async throws -> Result {
        let listing = try await folder.list()
        try await joinGroup(listing)
        let files = listing.compactMap(FileName.init)
        let me = try deviceID(files)
        var result = Result()
        for (device, theirs) in Dictionary(grouping: files, by: \.device) where device != me {
            result.received += try await read(theirs, from: device)
        }
        var own = files.filter { $0.device == me }
        result.sent = try await send(as: me, written: &own)
        try await compact(own, of: me)
        return result
    }

    // MARK: The group

    private func joinGroup(_ listing: [String]) async throws {
        let marker = listing.lazy.compactMap(Marker.init).first
        if let joined = try text(Self.generationKey) {
            guard marker?.id == joined else { throw GroupSyncError.removed }
            return
        }
        if let marker {
            guard try await open(marker.name) == Self.markerText else { throw GroupSyncError.unreadable(marker.name) }
            try setText(marker.id, Self.generationKey)
            return
        }
        let new = Marker(id: UUID().uuidString.lowercased())
        try await write(Self.markerText, to: new.name)
        try setText(new.id, Self.generationKey)
    }

    /// This device's id in the group; made once, kept in the library. A
    /// library restored from an older backup finds files under its id it
    /// doesn't know: it takes a new one and reads those like another device's.
    private func deviceID(_ files: [FileName]) throws -> String {
        if let known = try text(Self.deviceKey) {
            let last = try sequence()
            if !files.contains(where: { $0.device == known && $0.sequence > last }) { return known }
        }
        let new = UUID().uuidString.lowercased()
        try setText(new, Self.deviceKey)
        try setText("0", Self.sequenceKey)
        return new
    }

    // MARK: Reading

    private func read(_ files: [FileName], from device: String) async throws -> Int {
        var readUpTo = try text(Self.readKey + device).flatMap(Int64.init) ?? 0
        let changes = files.filter { $0.part == nil }.sorted { $0.sequence < $1.sequence }
        let copy = Self.copies(files).filter { Self.isWhole($0.value) }.max { $0.key < $1.key }
        var received = 0
        // Some change file up to the copy is gone (compacted, or a delete
        // that half-failed): read the copy. Reading it when nothing was
        // missing does no harm, since older versions never win.
        if let copy, copy.key > readUpTo {
            let present = Set(changes.map(\.sequence))
            if (readUpTo + 1...copy.key).contains(where: { !present.contains($0) }) {
                for part in copy.value { received += try await apply(part) }
                readUpTo = copy.key
                try setText(String(readUpTo), Self.readKey + device)
            }
        }
        for file in changes where file.sequence > readUpTo {
            received += try await apply(file)
            readUpTo = file.sequence
            try setText(String(readUpTo), Self.readKey + device)
        }
        return received
    }

    private static func copies(_ files: [FileName]) -> [Int64: [FileName]] {
        Dictionary(grouping: files.filter { $0.part != nil }, by: \.sequence)
    }

    /// Whether every part of a copy is there; one whose device lost its connection half-way isn't.
    private static func isWhole(_ parts: [FileName]) -> Bool {
        parts.count == parts.first?.part?.of
    }

    private func apply(_ file: FileName) async throws -> Int {
        var applied = 0
        for record in try SyncCodec.decode(try await open(file.name)) {
            let shared = try library.sharesQueue()
            if record.type == .sharedQueue, !shared {
                try keepQueue(record)
            } else if try library.applyIfNewer(record.type, record.id, changedAt: record.changedAt, payload: record.payload) {
                applied += 1
                if try !shared && library.sharesQueue() { try joinSharedQueue() }
            }
        }
        return applied
    }

    /// Another device turned sharing on: takes the queue it shares.
    private func joinSharedQueue() throws {
        let kept = try library.syncValue(Self.keptQueueKey).flatMap { try SyncCodec.decode($0).first }
        try library.setSyncValue(nil, for: Self.keptQueueKey)
        if let kept, let queue = kept.payload {
            try library.joinSharedQueue(queue, changedAt: kept.changedAt)
        } else {
            // It had nothing in its queue, so this one will do.
            try library.forgetQueueChange()
            try library.queueSharedQueueForSync()
        }
    }

    /// The newest shared queue from the others, kept for when this device starts sharing.
    private func keepQueue(_ record: VersionedRecord) throws {
        if let kept = try library.syncValue(Self.keptQueueKey).flatMap({ try SyncCodec.decode($0).first }), kept.changedAt >= record.changedAt { return }
        try library.setSyncValue(SyncCodec.encode([record]), for: Self.keptQueueKey)
    }

    // MARK: Writing

    private func send(as me: String, written: inout [FileName]) async throws -> Int {
        let shareQueue = try library.sharesQueue()
        var sent = 0
        while true {
            let pending = try library.pendingChanges(limit: Self.batch)
            let changes = pending.filter { $0.recordType != .sharedQueue || shareQueue }
            for change in pending where change.recordType == .sharedQueue && !shareQueue { try library.markSent(change) }
            if !changes.isEmpty {
                let files = try split(changes) { try SyncCodec.encode($0.map(record)) }
                for (some, data) in files {
                    // Taken before writing, so a file whose upload failed half-way
                    // never shares its number with the next one; readers skip gaps.
                    let file = FileName(device: me, sequence: try sequence() + 1)
                    try setText(String(file.sequence), Self.sequenceKey)
                    try await write(data, to: file.name)
                    written.append(file)
                    try library.markSentToGroup(some)
                    sent += some.count
                }
            }
            if pending.count < Self.batch { return sent }
        }
    }

    private func record(_ change: SyncChange) throws -> VersionedRecord {
        VersionedRecord(type: change.recordType, id: change.recordID, changedAt: change.changedAt, payload: try library.payload(for: change))
    }

    /// `items` in as few files as the server's size limit allows, each with its contents.
    private func split<T>(_ items: [T], encode: ([T]) throws -> Data) throws -> [([T], Data)] {
        let data = try encode(items)
        if data.count + SyncCrypto.overhead <= maxFileBytes || items.count < 2 { return [(items, data)] }
        let half = items.count / 2
        return try split(Array(items[..<half]), encode: encode) + split(Array(items[half...]), encode: encode)
    }

    /// One full copy instead of many change files, so the folder doesn't grow forever.
    private func compact(_ own: [FileName], of me: String) async throws {
        guard own.count(where: { $0.part == nil }) > compactAfter else { return }
        let sequence = try sequence()
        // The last try may have got as far as writing this copy, or half of it.
        let existing = Self.copies(own)[sequence] ?? []
        if existing.isEmpty || !Self.isWhole(existing) {
            for part in existing { try await folder.delete(part.name) }
            let shareQueue = try library.sharesQueue()
            let everything = try library.everythingForGroup().filter { $0.type != .sharedQueue || shareQueue }
            let parts = try split(everything, encode: SyncCodec.encode)
            for (index, part) in parts.enumerated() {
                try await write(part.1, to: FileName(device: me, sequence: sequence, part: .init(number: index + 1, of: parts.count)).name)
            }
        }
        // Oldest first, stopping at a failure, so what's left is always a run up to the copy.
        let covered = own.filter { $0.part == nil ? $0.sequence <= sequence : $0.sequence < sequence }.sorted { $0.sequence < $1.sequence }
        for file in covered {
            do { try await folder.delete(file.name) } catch { break }
        }
    }

    private func write(_ data: Data, to name: String) async throws {
        try await folder.create(name, crypto.seal(data, name: name))
    }

    private func open(_ name: String) async throws -> Data {
        let sealed = try await folder.read(name)
        do { return try crypto.open(sealed, name: name) } catch { throw GroupSyncError.unreadable(name) }
    }

    // MARK: Bookkeeping

    private func sequence() throws -> Int64 {
        try text(Self.sequenceKey).flatMap(Int64.init) ?? 0
    }

    private func text(_ key: String) throws -> String? {
        try library.syncValue(key).map { String(decoding: $0, as: UTF8.self) }
    }

    private func setText(_ value: String, _ key: String) throws {
        try library.setSyncValue(Data(value.utf8), for: key)
    }
}

/// The marker of a group's data: `k-<id>.qcsync`.
private struct Marker {
    var id: String
    var name: String { "k-\(id).qcsync" }

    init(id: String) { self.id = id }

    init?(_ name: String) {
        guard let match = name.wholeMatch(of: /k-([0-9a-f-]{36})\.qcsync/) else { return nil }
        id = String(match.1)
    }
}

/// A change file, `c-<device>-<sequence>.qcsync`, or part of a full copy,
/// `s-<device>-<sequence>-<part>-<parts>.qcsync`.
private struct FileName {
    struct Part {
        /// Counted from 1.
        var number: Int
        var of: Int
    }

    var device: String
    var sequence: Int64
    var part: Part?

    var name: String {
        let digits = String(sequence)
        let number = String(repeating: "0", count: max(0, 12 - digits.count)) + digits
        return if let part { "s-\(device)-\(number)-\(part.number)-\(part.of).qcsync" } else { "c-\(device)-\(number).qcsync" }
    }

    init(device: String, sequence: Int64, part: Part? = nil) {
        self.device = device
        self.sequence = sequence
        self.part = part
    }

    init?(_ name: String) {
        if let match = name.wholeMatch(of: /c-([0-9a-f-]{36})-([0-9]{12})\.qcsync/), let sequence = Int64(match.2) {
            self.init(device: String(match.1), sequence: sequence)
        } else if let match = name.wholeMatch(of: /s-([0-9a-f-]{36})-([0-9]{12})-([0-9]{1,4})-([0-9]{1,4})\.qcsync/),
                  let sequence = Int64(match.2), let number = Int(match.3), let of = Int(match.4) {
            self.init(device: String(match.1), sequence: sequence, part: Part(number: number, of: of))
        } else {
            return nil
        }
    }
}
