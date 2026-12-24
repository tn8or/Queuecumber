// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// Why sync with a group isn't working, for Profile.
public enum GroupSyncProblem: String, Codable, Sendable {
    /// This device hasn't got the group's secret (it was restored from a backup); sync is off.
    case disconnected
    /// The group's data was deleted, from another device or because nobody used it; sync is off.
    case removed
    /// The server holds no more for this group.
    case full
    /// No connection, or the server didn't answer. Tried again later by itself.
    case offline
    /// Something else went wrong, such as a damaged file. Tried again later by itself.
    case failed

    /// Whether the device is out of the group.
    public var endsSync: Bool { self == .disconnected || self == .removed }
}

/// Why this device didn't join a group.
public enum JoinProblem: Error, Sendable {
    /// Not a whole, correct code.
    case badCode
    /// Nothing is synced with that code.
    case noGroup
    case failed
}

/// This device's side of a group: starting one, joining one, leaving it,
/// and each sync. One at a time, in the order asked for.
public actor GroupSyncer {
    public enum Outcome: Equatable, Sendable {
        case synced(received: Int)
        case problem(GroupSyncProblem)
    }

    private let library: Library
    private let secrets: any SecretStore
    private let pairings: any PairingServer
    private let folder: @Sendable (SyncSecret) -> any RemoteFolder
    private var last: Task<Void, Never>?

    public init(
        library: Library, secrets: any SecretStore, pairings: any PairingServer = SyncServerPairings(),
        folder: @escaping @Sendable (SyncSecret) -> any RemoteFolder
    ) {
        self.library = library
        self.secrets = secrets
        self.pairings = pairings
        self.folder = folder
    }

    /// Syncs through the sync server.
    public init(library: Library) {
        self.init(library: library, secrets: KeychainSecretStore()) { ServerFolder(secret: $0, library: library) }
    }

    /// What another device needs to join.
    public func secret() -> SyncSecret? { try? secrets.load() }

    /// Starts a group with this device in it. It only counts once the
    /// server has the group, so the code never points at nothing.
    public func start(shareQueue: Bool) async throws {
        try await inOrder { [self] in
            let secret = SyncSecret.random()
            do {
                try library.resetSync()
                try secrets.save(secret)
                _ = try await engine(secret, shareQueue).sync()
            } catch {
                forgetGroup()
                throw error
            }
        }
    }

    /// Joins the group in a code from another device, scanned or typed.
    /// Follow it with `sync`.
    public func join(_ code: String) async throws(JoinProblem) {
        guard let secret = SyncSecret(code: code) else { throw .badCode }
        do {
            try await inOrder { [self] in
                guard try await engine(secret, false).groupExists() else { throw JoinProblem.noGroup }
                // Everything here is sent, dated by when it happened, so newer
                // data from the other devices still wins.
                try library.resetSync()
                try secrets.save(secret)
            }
        } catch {
            throw error as? JoinProblem ?? .failed
        }
    }

    /// Lets a device that shows a code (Apple TV) into this device's group.
    public func invite(_ device: DeviceInvitation) async throws {
        guard let secret = try secrets.load() else { throw GroupSyncError.removed }
        try await pairings.leave(device.seal(secret), for: device.id)
    }

    /// The group a phone has let `device`, this one, into; nil until then.
    /// `join` takes its code.
    public func invitation(for device: WaitingDevice) async throws -> SyncSecret? {
        try await pairings.message(for: device.id).flatMap(device.open)
    }

    /// One sync with the group.
    public func sync(shareQueue: Bool) async -> Outcome {
        let outcome = try? await inOrder { [self] () -> Outcome in
            do {
                guard let secret = try secrets.load() else { return .problem(.disconnected) }
                return .synced(received: try await engine(secret, shareQueue).sync().received)
            } catch GroupSyncError.removed {
                forgetGroup()
                return .problem(.removed)
            } catch GroupSyncError.full {
                return .problem(.full)
            } catch is URLError {
                return .problem(.offline)
            } catch GroupSyncError.server {
                return .problem(.offline)
            } catch {
                return .problem(.failed)
            }
        }
        return outcome ?? .problem(.failed)
    }

    /// Up Next sharing was turned on: joins the queue the others share.
    /// Returns whether there was one.
    public func joinSharedQueue() async -> Bool {
        let joined = try? await inOrder { [self] in
            guard let secret = try secrets.load() else { return false }
            return try engine(secret, true).joinSharedQueue()
        }
        return joined ?? false
    }

    /// Takes this device out of the group. The others go on, and what's on this one stays.
    public func leave() async {
        try? await inOrder { [self] in forgetGroup() }
    }

    /// Deletes the group's data on the server and leaves; the other devices
    /// stop at their next sync. What's on each device stays.
    public func removeEverything() async throws {
        try await inOrder { [self] in
            if let secret = try secrets.load() { try await folder(secret).deleteEverything() }
            forgetGroup()
        }
    }

    private nonisolated func engine(_ secret: SyncSecret, _ shareQueue: Bool) -> GroupSync {
        GroupSync(library: library, folder: folder(secret), crypto: SyncCrypto(key: secret.encryptionKey), shareQueue: shareQueue)
    }

    /// This device gets a new id in its next group, so the server can't tell that two had the same device.
    private nonisolated func forgetGroup() {
        try? secrets.delete()
        try? library.resetSync()
    }

    /// An actor lets others in while it waits, so each piece of work waits for the one before it.
    private func inOrder<T: Sendable>(_ work: @escaping @Sendable () async throws -> T) async throws -> T {
        let previous = last
        let task = Task {
            await previous?.value
            return try await work()
        }
        last = Task { _ = try? await task.value }
        return try await task.value
    }
}
