// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CloudKit
import Search
import SwiftUI

/// The TV's settings: iCloud, skip times and search, as sections of the
/// Profile tab's form. Saved on this device.
struct TVSettingsSections: View {
    @Environment(AppModel.self) private var model
    @State private var accountStatus: CKAccountStatus?

    static let skipChoices: [TimeInterval] = [10, 15, 30, 45, 60]

    var body: some View {
        @Bindable var model = model
        Section {
            Toggle("Sync with iCloud", isOn: $model.syncSettings.enabled)
                .disabled(model.groupSync.enabled || model.groupSyncWorking)
            if model.groupSync.enabled {
                Text("Off while this device uses Sync Between Devices.").foregroundStyle(.secondary)
            }
            if model.syncSettings.enabled {
                Toggle("Share Up Next between devices", isOn: $model.syncSettings.shareQueue)
                if let note = accountNote {
                    Text(note).foregroundStyle(.secondary)
                }
                if let error = model.cloudSync?.lastError {
                    Text(error).foregroundStyle(.secondary)
                }
            }
        } header: {
            Text("iCloud")
        } footer: {
            Text("Your series, what you've played and your listening history sync through your own iCloud account, encrypted. Apple TV can clear an app's data when it needs space; with sync on, it comes back by itself.")
        }
        .task(id: model.syncSettings.enabled) {
            accountStatus = await model.cloudSync?.accountStatus()
        }

        TVGroupSyncSection()

        Section("Playback") {
            Picker("Skip back", selection: $model.playbackSettings.skipBack) {
                ForEach(Self.skipChoices, id: \.self) { Text("\(Int($0)) seconds").tag($0) }
            }
            Picker("Skip forward", selection: $model.playbackSettings.skipForward) {
                ForEach(Self.skipChoices, id: \.self) { Text("\(Int($0)) seconds").tag($0) }
            }
            Toggle("Play next episode automatically", isOn: $model.playbackSettings.autoplay)
        }

        Section {
            Picker("Search with", selection: $model.searchProvider) {
                ForEach(SearchProvider.allCases, id: \.self) { provider in
                    Text(provider.name).tag(provider)
                }
            }
        } header: {
            Text("Search")
        } footer: {
            Text("When you search for a series, only your search words are sent, to \(model.searchProvider.name). It sees your IP address, as any website does.")
        }

        Section("About") {
            LabeledContent("Version", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")
            LabeledContent("Privacy policy", value: "queuecumber.dk/privacy")
        }
    }

    private var accountNote: String? {
        switch accountStatus {
        case .noAccount: String(localized: "Sign in to iCloud in the Settings app to sync.")
        case .restricted: String(localized: "iCloud is restricted on this device.")
        case .temporarilyUnavailable: String(localized: "iCloud is temporarily unavailable.")
        default: nil
        }
    }
}
