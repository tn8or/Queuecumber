// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CoreImage.CIFilterBuiltins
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
            if let status {
                status
                    .foregroundStyle(isSerious ? AnyShapeStyle(.red) : AnyShapeStyle(.secondary))
                    .accessibilityIdentifier("groupSync.status")
            }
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

/// Shows this group's secret, for another device to scan or type.
private struct ConnectDeviceView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var secret: SyncSecret?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 20) {
                    Text("On the other device, open Profile, tap Connect to Another Device and scan this, or type the code. Anyone who has it can read your synced data, so keep it to yourself.")
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if let secret {
                        QRCodeImage(text: secret.qrText)
                            .frame(maxWidth: 320)
                        Text(verbatim: secret.code)
                            .font(.title3.monospaced())
                            .textSelection(.enabled)
                            .accessibilityIdentifier("groupSync.code")
                    }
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
    }
}

/// Black on white in dark mode too: not every reader takes it the other way round.
private struct QRCodeImage: View {
    let text: String

    var body: some View {
        if let image = Self.draw(text) {
            Image(uiImage: image)
                .interpolation(.none)
                .resizable()
                .scaledToFit()
                // The light edge a QR code needs.
                .padding(16)
                .background(.white)
                .accessibilityLabel("QR code for connecting another device")
        }
    }

    /// One pixel per module; the view scales it up.
    private static func draw(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage,
              let image = CIContext().createCGImage(output, from: output.extent) else { return nil }
        return UIImage(cgImage: image)
    }
}

/// Asks for the code shown on another device: scanned with the camera, or typed.
private struct JoinDeviceView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var code = ""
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
                    TextField("Code", text: $code, axis: .vertical)
                        .font(.body.monospaced())
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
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
            CodeScanner { scanned in
                scanning = false
                join(scanned)
            }
        }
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
