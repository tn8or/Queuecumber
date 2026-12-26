// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI
import Sync

/// Sync with the user's other devices without an account, on Profile:
/// starting it, connecting devices, and turning it off.
struct GroupSyncSection: View {
    @Environment(AppModel.self) private var model
    @State private var connecting = false
    @State private var joining = false
    @State private var confirmingLeave = false
    @State private var confirmingRemoval = false

    var body: some View {
        @Bindable var model = model
        Section {
            GroupSyncStatus()
            if model.groupSync.enabled {
                Toggle("Share Up Next between devices", isOn: $model.syncSettings.shareQueue)
                Button("Connect Another Device") { connecting = true }
                    .accessibilityIdentifier("groupSync.connect")
                    .sheet(isPresented: $connecting) { ConnectDeviceView() }
                Button("Turn Off Sync on This Device") { confirmingLeave = true }
                    .accessibilityIdentifier("groupSync.leave")
                    .confirmationDialog("Turn off sync on this device?", isPresented: $confirmingLeave, titleVisibility: .visible) {
                        Button("Turn Off", role: .destructive) { Task { await model.leaveGroup() } }
                    } message: {
                        Text("Your library stays here, and the other devices go on syncing. To connect again you need the code from one of them. If this is the only device, nobody can open the synced data afterwards.")
                    }
                Button("Delete Synced Data", role: .destructive) { confirmingRemoval = true }
                    .accessibilityIdentifier("groupSync.remove")
                    .confirmationDialog("Delete the synced data?", isPresented: $confirmingRemoval, titleVisibility: .visible) {
                        Button("Delete Synced Data", role: .destructive) { Task { await model.deleteGroupData() } }
                    } message: {
                        Text("Sync turns off on all your devices. What's on each device stays.")
                    }
            } else {
                Button("Start Sync") { Task { await model.startGroupSync() } }
                    .accessibilityIdentifier("groupSync.start")
                    .disabled(model.syncSettings.enabled || model.groupSyncWorking)
                Button("Connect to Another Device") { joining = true }
                    .accessibilityIdentifier("groupSync.join")
                    .disabled(model.syncSettings.enabled || model.groupSyncWorking)
                    .sheet(isPresented: $joining) { JoinDeviceView() }
                if model.syncSettings.enabled {
                    Text("Turn off Sync with iCloud to use this instead.").foregroundStyle(.secondary)
                }
            }
        } header: {
            Text("Sync Between Devices")
        } footer: {
            Text("Keeps your series, what you've played and your listening history the same on your devices, Android too, with no account. Everything is encrypted on the device before it goes to Queuecumber's sync server, which can't read it. Downloads stay on each device. With Up Next shared, every device that shares it plays from the same list.")
        }
    }
}

/// Shows this group's secret, for another device to scan or type.
private struct ConnectDeviceView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var secret: SyncSecret?
    @State private var scanning = false
    @State private var noCamera = false
    /// Whether the last Apple TV scanned was let in; nil before one is.
    @State private var tvConnected: Bool?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 20) {
                    Text("On the other device, open Profile, tap Connect to Another Device and scan this, or type the code. Anyone who has it can read your synced data, so keep it to yourself.")
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if let secret {
                        QRCodeImage(text: secret.qrText, label: "QR code for connecting another device")
                            .frame(maxWidth: 320)
                        Text(verbatim: secret.code)
                            .font(.title3.monospaced())
                            .textSelection(.enabled)
                            .accessibilityIdentifier("groupSync.code")
                    }
                    Divider()
                    appleTV.frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding()
            }
            .navigationTitle("Connect Another Device")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .task { secret = await model.groupSyncer.secret() }
        .fullScreenCover(isPresented: $scanning) {
            CodeScanner(accepts: { DeviceInvitation(code: $0) != nil }) { scanned in
                scanning = false
                Task { tvConnected = await model.letIn(scanned) }
            }
        }
    }

    /// The other way round, as an Apple TV has no camera.
    private var appleTV: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("An Apple TV shows a code for you to scan instead: open Profile there and choose Connect to Your Phone.")
            if noCamera {
                Text("Queuecumber can't use the camera. Allow it in the Settings app to connect an Apple TV.")
                    .foregroundStyle(.secondary)
            } else {
                Button("Scan Code on Apple TV", systemImage: "qrcode.viewfinder") {
                    tvConnected = nil
                    Task {
                        if await CodeScanner.cameraIsAvailable() { scanning = true } else { noCamera = true }
                    }
                }
                .accessibilityIdentifier("groupSync.scanTV")
            }
            switch tvConnected {
            case true?: Text("The Apple TV connects in a moment.").foregroundStyle(.secondary)
            case false?:
                Text("Couldn't connect the Apple TV. Choose Connect to Your Phone on it again, and scan the new code.")
                    .foregroundStyle(.red)
            case nil: EmptyView()
            }
        }
    }
}

/// Asks for the code shown on another device: scanned with the camera, or typed.
private struct JoinDeviceView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var code = ""
    @State private var selection: TextSelection?
    @State private var problem: JoinProblem?
    @State private var scanning = false
    @State private var noCamera = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("On a device that already syncs, open Profile and tap Connect Another Device. Then scan its QR code, or type the code under it here.")
                    if noCamera {
                        Text("Queuecumber can't use the camera. Type the code instead.")
                            .foregroundStyle(.secondary)
                    } else {
                        Button("Scan QR Code", systemImage: "qrcode.viewfinder") {
                            Task {
                                if await CodeScanner.cameraIsAvailable() { scanning = true } else { noCamera = true }
                            }
                        }
                        .accessibilityIdentifier("groupSync.scan")
                    }
                }
                Section {
                    TextField("Code", text: $code, selection: $selection, axis: .vertical)
                        .font(.body.monospaced())
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .onChange(of: code) { groupCode() }
                        .accessibilityIdentifier("groupSync.codeField")
                } footer: {
                    if let message {
                        message.foregroundStyle(.red).accessibilityIdentifier("groupSync.codeProblem")
                    }
                }
            }
            .navigationTitle("Connect to Another Device")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if model.groupSyncWorking {
                        ProgressView()
                    } else {
                        Button("Connect") { join(code) }
                            .disabled(code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                            .accessibilityIdentifier("groupSync.useCode")
                    }
                }
            }
        }
        .fullScreenCover(isPresented: $scanning) {
            CodeScanner(accepts: { SyncSecret(code: $0) != nil }) { scanned in
                scanning = false
                join(scanned)
            }
        }
    }

    /// Puts the dashes in as the code is typed, with the cursor still after
    /// the same character.
    private func groupCode() {
        let grouped = SyncSecret.grouped(code)
        guard grouped != code else { return }
        var cursor = grouped.count
        if case let .selection(range) = selection?.indices, range.upperBound <= code.endIndex {
            cursor = SyncSecret.grouped(String(code[..<range.upperBound])).count
        }
        code = grouped
        selection = TextSelection(insertionPoint: grouped.index(grouped.startIndex, offsetBy: cursor))
    }

    private var message: Text? {
        switch problem {
        case .badCode: Text("That isn't a whole code. Check for typos.")
        case .noGroup: Text("Nothing is synced with that code any more. Get a new one from the other device.")
        case .failed: Text("Couldn't turn on sync. Check the connection and try again.")
        case nil: nil
        }
    }

    private func join(_ code: String) {
        problem = nil
        Task {
            problem = await model.joinGroup(code)
            if problem == nil { dismiss() }
        }
    }
}
