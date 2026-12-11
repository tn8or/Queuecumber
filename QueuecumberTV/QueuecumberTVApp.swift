// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// The Apple TV app. It runs the same `AppModel` as the iPhone app, without
/// downloads: tvOS only gives apps cache storage, so episodes stream.
@main
struct QueuecumberTVApp: App {
    @State private var model = AppModel(downloadsEnabled: false)
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage(TVOnboardingView.shownKey) private var onboardingShown = false

    var body: some Scene {
        WindowGroup {
            TVRootView()
                .environment(model)
                .fullScreenCover(isPresented: Binding(
                    get: { !onboardingShown && !model.syncSettings.enabled },
                    set: { if !$0 { onboardingShown = true } }
                )) {
                    TVOnboardingView()
                        .environment(model)
                }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                Task {
                    await model.syncNow()
                    await model.refresh()
                }
            }
        }
    }
}
