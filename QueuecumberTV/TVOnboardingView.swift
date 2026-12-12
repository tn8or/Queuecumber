// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// First launch on Apple TV: asks to turn on iCloud sync. tvOS only gives
/// apps storage it may clear, so without sync the library can disappear.
struct TVOnboardingView: View {
    static let shownKey = "tvOnboardingShown"

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @AppStorage(shownKey) private var shown = false

    var body: some View {
        VStack(spacing: 40) {
            Image(systemName: "icloud")
                .font(.system(size: 120))
                .foregroundStyle(.tint)
            Text("Sync with iCloud")
                .font(.title)
            Text("Your series, where you are in each episode and Up Next come from your other devices, through your own iCloud account, encrypted.")
                .multilineTextAlignment(.center)
            Text("Apple TV can clear an app's data when it needs space. With sync on, your library comes back by itself. Without it, you may have to add your series again.")
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            HStack(spacing: 40) {
                Button("Turn On iCloud Sync") {
                    // Up Next is shared by default on TV: it's the same
                    // listening, picked up on the big screen.
                    model.syncSettings = SyncSettings(enabled: true, shareQueue: true)
                    shown = true
                    dismiss()
                }
                Button("Not Now") {
                    shown = true
                    dismiss()
                }
            }
        }
        .frame(maxWidth: 1200)
        .padding(80)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // A full-screen cover on tvOS is see-through: dim and blur what's
        // behind, or the Up Next list shows through the text.
        .background {
            ZStack {
                Rectangle().fill(.ultraThinMaterial)
                Color.black.opacity(0.6)
            }
            .ignoresSafeArea()
        }
    }
}
