// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Intents
import SwiftUI

/// Whether Siri may use Queuecumber for "Play podcasts", which iOS asks the
/// user about once. The phrases with the app's name work without it.
@MainActor
enum SiriAccess {
    /// UI tests run unsigned, and asking Siri then crashes the app.
    private static var isStandIn: Bool { UITestSeed.isActive || ScreenshotSeed.isActive }

    static var status: INSiriAuthorizationStatus {
        isStandIn ? .notDetermined : INPreferences.siriAuthorizationStatus()
    }

    static func request() async -> INSiriAuthorizationStatus {
        guard !isStandIn else { return .notDetermined }
        return await withCheckedContinuation { answer in
            INPreferences.requestSiriAuthorization { @Sendable status in
                answer.resume(returning: status)
            }
        }
    }

    /// Helps Siri pick Queuecumber when no app is named: how many series
    /// there are, and that Up Next was played. Not which series or
    /// episode. Nothing at all unless the user allowed Siri.
    static func playbackStarted(series: Int) {
        guard status == .authorized else { return }
        let context = INMediaUserContext()
        context.numberOfLibraryItems = series
        context.becomeCurrent()

        let upNext = INMediaItem(
            identifier: "upNext", title: String(localized: "Up Next"), type: .podcastPlaylist, artwork: nil
        )
        let intent = INPlayMediaIntent(
            mediaItems: nil, mediaContainer: upNext, playShuffled: nil, playbackRepeatMode: .none,
            resumePlayback: nil, playbackQueueLocation: .now, playbackSpeed: nil, mediaSearch: nil
        )
        INInteraction(intent: intent, response: nil).donate(completion: nil)
    }
}

/// Profile: lets Siri use the app, and says what to say.
struct SiriSection: View {
    @State private var status = SiriAccess.status
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Section {
            switch status {
            case .authorized:
                Label("Siri can play Queuecumber", systemImage: "checkmark")
            case .denied, .restricted:
                Text("Siri is off for Queuecumber. Turn it on in the Settings app, under Queuecumber.")
                    .foregroundStyle(.secondary)
            default:
                Button("Let Siri Play Queuecumber") {
                    Task { status = await SiriAccess.request() }
                }
                .accessibilityIdentifier("settings.siri")
            }
        } header: {
            Text("Siri")
        } footer: {
            Text("First let Siri use Queuecumber, then say “Play podcasts”. The first time, Siri may ask which app: choose Queuecumber, and Siri usually goes straight to it from then on. You can also name one of your series: “Play … in Queuecumber”. Siri gets the title of what it plays for you, and how many series you have.")
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { status = SiriAccess.status }
        }
    }
}
