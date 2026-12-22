// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CarPlay
import Playback
import StoreKit
import SwiftUI

extension View {
    /// Asks for an App Store rating, with the system's own prompt, at a
    /// quiet moment once someone has finished enough episodes
    /// (`ReviewPrompt`).
    func asksForReview() -> some View { modifier(ReviewRequest()) }
}

private struct ReviewRequest: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.requestReview) private var requestReview
    @AppStorage("reviewLastAsked") private var lastAsked: Double?

    func body(content: Content) -> some View {
        content.task(id: scenePhase) {
            guard scenePhase == .active, !UITestSeed.isActive, !ScreenshotSeed.isActive else { return }
            // Someone who opens the app to play something gets to do that.
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled, isQuiet else { return }
            let last = lastAsked.map(Date.init(timeIntervalSince1970:))
            guard (try? ReviewPrompt.isDue(in: model.library, lastAsked: last)) == true else { return }
            lastAsked = Date().timeIntervalSince1970
            requestReview()
        }
    }

    /// Nothing playing, no sheet open, no error showing, and not in a car.
    private var isQuiet: Bool {
        let scenes = UIApplication.shared.connectedScenes
        return !model.playback.isPlaying
            && model.problem == nil
            && AudioSession.currentRoute() != .carPlay
            && !scenes.contains { $0 is CPTemplateApplicationScene }
            && !scenes.compactMap { ($0 as? UIWindowScene)?.keyWindow?.rootViewController }
                .contains { $0.presentedViewController != nil }
    }
}
