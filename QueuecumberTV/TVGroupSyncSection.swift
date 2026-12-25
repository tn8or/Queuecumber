// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI
import Sync

/// Sync with the user's phones and tablets without iCloud, Android's too.
/// A TV only joins: a phone starts the group and scans the code shown here.
struct TVGroupSyncSection: View {
    @Environment(AppModel.self) private var model
    @State private var confirmingLeave = false

    var body: some View {
        @Bindable var model = model
        Section {
            GroupSyncStatus()
            if model.groupSync.enabled {
                Toggle("Share Up Next between devices", isOn: $model.syncSettings.shareQueue)
                Button("Turn Off Sync on This Device") { confirmingLeave = true }
                    .confirmationDialog("Turn off sync on this device?", isPresented: $confirmingLeave, titleVisibility: .visible) {
                        Button("Turn Off", role: .destructive) { Task { await model.leaveGroup() } }
                    } message: {
                        Text("Your library stays here, and the other devices go on syncing.")
                    }
            } else {
                NavigationLink("Connect to Your Phone") { TVConnectView() }
                    .disabled(model.syncSettings.enabled || model.groupSyncWorking)
                    .accessibilityIdentifier("tvSync.connect")
                if model.syncSettings.enabled {
                    Text("Turn off Sync with iCloud to use this instead.").foregroundStyle(.secondary)
                }
            }
        } header: {
            Text("Sync Between Devices")
        } footer: {
            Text("For when you also use Queuecumber on Android. Your series, what you've played and your listening history are encrypted on the device before they go to Queuecumber's sync server, which can't read them. No account is needed.")
        }
    }
}

/// Shows a code until a phone has scanned it, then joins that phone's group.
private struct TVConnectView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var device = WaitingDevice()
    @State private var problem: JoinProblem?

    var body: some View {
        HStack(spacing: 80) {
            QRCodeImage(text: device.qrText, label: "QR code for your phone to scan")
                .frame(width: 560)
            VStack(alignment: .leading, spacing: 30) {
                Text("Connect to Your Phone").font(.title2)
                Text("On your phone, open Queuecumber and go to Profile. Tap Connect Another Device, then Scan Code on Apple TV. If sync is off there, tap Start Sync first.")
                if model.groupSyncWorking {
                    Text("Connecting…").foregroundStyle(.secondary)
                } else if problem != nil {
                    Text("Couldn't turn on sync. Check the connection and scan the new code.")
                        .foregroundStyle(.red)
                } else {
                    Text("Waiting for your phone…").foregroundStyle(.secondary)
                }
            }
            .frame(maxWidth: 800, alignment: .leading)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Without something to focus, Menu on the remote leaves the app.
        .focusable()
        .task {
            // A new code when nobody scanned the last one in time, or joining failed.
            while !Task.isCancelled {
                if let secret = await model.invitation(for: device) {
                    problem = await model.joinGroup(secret.code)
                    if problem == nil { return dismiss() }
                }
                device = WaitingDevice()
            }
        }
    }
}
