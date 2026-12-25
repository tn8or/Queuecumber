// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI
import Sync

/// How sync with the user's other devices is going, on Profile; nothing when it's off.
struct GroupSyncStatus: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let status {
            status
                .foregroundStyle(isSerious ? AnyShapeStyle(.red) : AnyShapeStyle(.secondary))
                .accessibilityIdentifier("groupSync.status")
        }
    }

    private var status: Text? {
        if model.groupSyncWorking { return Text("Connecting…") }
        switch model.groupSync.problem {
        case .disconnected:
            return Text("This device was restored from a backup, which doesn't bring the connection along. Connect it to another of your devices again.")
        case .removed:
            return Text("Sync is off because the synced data was deleted. Your library on this device is unchanged.")
        case .full: return Text("The sync server has no more room for your devices.")
        case .offline: return Text("Couldn't reach the sync server. It tries again by itself.")
        case .failed: return Text("Sync ran into a problem. It tries again by itself.")
        case nil:
            guard model.groupSync.enabled else { return nil }
            guard let last = model.groupSync.lastSync else { return Text("Not synced yet") }
            return Text("Synced \(last, format: .relative(presentation: .named))")
        }
    }

    private var isSerious: Bool {
        guard !model.groupSyncWorking, let problem = model.groupSync.problem else { return false }
        return problem != .offline
    }
}
