// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// The Apple TV app. It runs the same `AppModel` as the iPhone app, without
/// downloads: tvOS only gives apps cache storage, so episodes stream.
@main
struct QueuecumberTVApp: App {
    @State private var model = ScreenshotSeed.isActive ? ScreenshotSeed.makeModel()
        : UITestSeed.isActive ? UITestSeed.makeModel() : AppModel(downloadsEnabled: false)
    @Environment(\.scenePhase) private var scenePhase
    /// First launch asks to turn on iCloud sync. UI tests ask for it with
    /// `-UITestOnboarding`, so it doesn't depend on what an earlier run saved.
    @State private var showingOnboarding = UITestSeed.isActive || ScreenshotSeed.isActive
        ? ProcessInfo.processInfo.arguments.contains("-UITestOnboarding")
        : !UserDefaults.standard.bool(forKey: TVOnboardingView.shownKey)

    var body: some Scene {
        WindowGroup {
            TVRootView()
                .environment(model)
                .fullScreenCover(isPresented: Binding(
                    get: { showingOnboarding && !model.syncSettings.enabled },
                    set: { showingOnboarding = $0 }
                )) {
                    TVOnboardingView()
                        .environment(model)
                }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active && !UITestSeed.isActive && !ScreenshotSeed.isActive {
                Task {
                    await model.syncNow()
                    await model.refresh()
                }
            } else if phase == .background {
                model.syncGroupBeforeSuspension()
            }
        }
    }
}
