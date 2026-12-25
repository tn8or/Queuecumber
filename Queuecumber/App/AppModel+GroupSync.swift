// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage
import Sync
import UIKit

/// This device's place in a group of devices, as Profile shows it. Kept
/// apart from `SyncSettings`, which older versions of the app saved.
struct GroupSyncState: Codable, Equatable {
    var enabled = false
    var lastSync: Date?
    /// Why the last sync didn't work, or why this device is out of the group.
    var problem: GroupSyncProblem?
}

/// Sync between devices without an account, Android's too: `GroupSyncer`
/// does the work, this decides when. There's no push, so it syncs when the
/// app comes to the front or leaves it, shortly after changes, and with the
/// background refresh. A device uses either this or iCloud.
extension AppModel {
    /// How long to wait for more changes before a sync.
    private static let settleTime = Duration.seconds(3)
    /// While something plays its position changes all the time; pausing sends it at once.
    private static let settleTimePlaying = Duration.seconds(120)

    // MARK: On Profile

    /// Starts a group of devices with this one in it.
    func startGroupSync() async {
        guard !syncSettings.enabled, !groupSyncWorking else { return }
        groupSyncWorking = true
        defer { groupSyncWorking = false }
        do {
            try await groupSyncer.start(shareQueue: syncSettings.shareQueue)
            groupSyncStarted(lastSync: Date())
        } catch {
            problem = String(localized: "Couldn't turn on sync. Check the connection and try again.")
        }
    }

    /// Joins the group in a code from another device, scanned or typed.
    /// Returns what was wrong, or nil when this device is in.
    func joinGroup(_ code: String) async -> JoinProblem? {
        guard !syncSettings.enabled, !groupSyncWorking else { return .failed }
        groupSyncWorking = true
        defer { groupSyncWorking = false }
        do {
            try await groupSyncer.join(code)
        } catch {
            return error
        }
        groupSyncStarted(lastSync: nil)
        // The first sync can take a while; it goes on while Profile shows "Not synced yet".
        Task { await syncGroup() }
        return nil
    }

    /// Lets the Apple TV whose code was scanned into this device's group.
    /// Returns whether that worked.
    func letIn(_ code: String) async -> Bool {
        guard let device = DeviceInvitation(code: code) else { return false }
        return (try? await groupSyncer.invite(device)) != nil
    }

    /// Waits for a phone to scan the code this device shows; nil when nobody
    /// did in the time the server keeps an answer, or the wait was cancelled.
    func invitation(for device: WaitingDevice) async -> SyncSecret? {
        let end = ContinuousClock.now + .seconds(600)
        while ContinuousClock.now < end {
            // Without a connection it just asks again.
            if let secret = try? await groupSyncer.invitation(for: device) { return secret }
            guard (try? await Task.sleep(for: .seconds(3))) != nil else { return nil }
        }
        return nil
    }

    /// Takes this device out of the group. The others go on, and what's here stays.
    func leaveGroup() async {
        groupSyncEnded(nil)
        await groupSyncer.leave()
    }

    /// Deletes the group's data on the server, which stops every device.
    func deleteGroupData() async {
        do {
            try await groupSyncer.removeEverything()
            groupSyncEnded(nil)
        } catch {
            problem = String(localized: "Couldn't delete the synced data. Check the connection and try again.")
        }
    }

    /// "Share Up Next between devices" was switched: on, this device joins
    /// the queue the others share.
    func groupQueueSharingChanged() async {
        if syncSettings.shareQueue, await groupSyncer.joinSharedQueue() { remoteChangesArrived() }
        await syncGroup()
    }

    // MARK: Syncing

    /// One sync with the group, if this device is in one.
    func syncGroup() async {
        guard groupSync.enabled else { return }
        let outcome = await groupSyncer.sync(shareQueue: syncSettings.shareQueue)
        // Left the group meanwhile.
        guard groupSync.enabled else { return }
        switch outcome {
        case let .synced(received):
            groupSync = GroupSyncState(enabled: true, lastSync: Date())
            if received > 0 { remoteChangesArrived() }
        case let .problem(problem) where problem.endsSync:
            groupSyncEnded(problem)
        case let .problem(problem):
            groupSync.problem = problem
            // Some of it may have come in before that.
            reloadQueue()
        }
    }

    /// Sends what changed as the app leaves the front, before iOS suspends it.
    func syncGroupBeforeSuspension() {
        guard hasChangesForGroup, groupBackgroundTask == .invalid else { return }
        groupBackgroundTask = UIApplication.shared.beginBackgroundTask { [weak self] in
            self?.endGroupBackgroundTask()
        }
        Task {
            await syncGroup()
            endGroupBackgroundTask()
        }
    }

    private func endGroupBackgroundTask() {
        guard groupBackgroundTask != .invalid else { return }
        UIApplication.shared.endBackgroundTask(groupBackgroundTask)
        groupBackgroundTask = .invalid
    }

    /// Follows the library's changes while this device is in a group.
    func watchForGroupChanges() {
        guard groupSync.enabled, groupObservation == nil else { return }
        groupObservation = library.observeSyncChanges { [weak self] in
            Task { @MainActor in self?.syncGroupSoon() }
        }
    }

    /// Syncs shortly, once for a burst of changes.
    private func syncGroupSoon() {
        guard groupSync.enabled else { return }
        let wait = playback.isPlaying ? Self.settleTimePlaying : Self.settleTime
        let at = ContinuousClock.now + wait
        if let soon = groupSyncSoon {
            if soon.at <= at { return }
            soon.task.cancel()
        }
        let task = Task { [weak self] in
            guard (try? await Task.sleep(for: wait)) != nil, let self else { return }
            self.groupSyncSoon = nil
            // A sync that sent the changes meanwhile is a change to the list of them too.
            if self.hasChangesForGroup { await self.syncGroup() }
        }
        groupSyncSoon = (task, at)
    }

    private var hasChangesForGroup: Bool {
        groupSync.enabled && (try? library.pendingChanges(limit: 1).isEmpty) == false
    }

    private func groupSyncStarted(lastSync: Date?) {
        groupSync = GroupSyncState(enabled: true, lastSync: lastSync)
        watchForGroupChanges()
    }

    private func groupSyncEnded(_ problem: GroupSyncProblem?) {
        groupSync = GroupSyncState(enabled: false, problem: problem)
        groupObservation?.cancel()
        groupObservation = nil
        groupSyncSoon?.task.cancel()
        groupSyncSoon = nil
    }
}
