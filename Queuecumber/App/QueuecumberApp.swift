// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import BackgroundTasks
import Combine
import SwiftUI

@main
struct QueuecumberApp: App {
    nonisolated static let refreshTaskIdentifier = "dk.queuecumber.refresh"

    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var model = ScreenshotSeed.isActive ? ScreenshotSeed.makeModel()
        : UITestSeed.isActive ? UITestSeed.makeModel() : AppModel()
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage(AccentChoice.storageKey) private var accent = AccentChoice.cucumber

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(accent.color)
                .onAppear { accent.applyToWindows() }
                .onChange(of: accent) { _, choice in choice.applyToWindows() }
                .onChange(of: model.playback.isPlaying) { _, playing in
                    if playing { SiriAccess.playbackStarted(series: model.subscriptions().count) }
                }
                // At launch too, when the scene phase turns active before
                // the app does.
                .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                    model.tagTopics()
                }
                // Goes on once the device has cooled down or Low Power Mode is off.
                .onReceive(
                    NotificationCenter.default.publisher(for: ProcessInfo.thermalStateDidChangeNotification)
                        .merge(with: NotificationCenter.default.publisher(for: .NSProcessInfoPowerStateDidChange))
                        .receive(on: DispatchQueue.main)
                ) { _ in model.tagTopics() }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background {
                Self.scheduleRefresh()
                BackgroundTopics.schedule(finished: model.topicsAreFound)
                model.stopTaggingTopics()
                model.syncGroupBeforeSuspension()
            }
            if phase == .active {
                Task { await model.syncNow() }
                model.tagTopics()
            }
        }
        // iOS wakes the app now and then to check for new episodes.
        .backgroundTask(.appRefresh(Self.refreshTaskIdentifier)) { [model] in
            Self.scheduleRefresh()
            await model.backgroundRefresh()
        }
        // Downloads finished while the app wasn't running: the model's
        // session (same identifier) receives the events as it starts.
        .backgroundTask(.urlSession(DownloadExecutor.sessionIdentifier)) {}
    }

    /// Asks for the next background refresh in about an hour. iOS decides
    /// when it actually runs, based on how the app is used.
    nonisolated static func scheduleRefresh() {
        guard !ProcessInfo.processInfo.arguments.contains("-UITestSeed") else { return }
        let request = BGAppRefreshTaskRequest(identifier: refreshTaskIdentifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 60 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }
}
