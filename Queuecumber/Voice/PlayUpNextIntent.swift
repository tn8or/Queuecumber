// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AppIntents

/// The Shortcuts action "Play Up Next", without opening the app. Siri also
/// runs it for the phrases in `QueuecumberShortcuts`, with nothing to set up.
struct PlayUpNextIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play Up Next"
    static let description = IntentDescription("Plays the first episode in Up Next.")

    @MainActor
    func perform() async throws -> some IntentResult {
        guard let model = await AppModel.whenReady(),
              let episode = model.episodeForVoice(nil),
              model.playByVoice(episode.key)
        else { throw PlayUpNextError.nothingToPlay }
        return .result()
    }
}

enum PlayUpNextError: Error, CustomLocalizedStringResourceConvertible {
    case nothingToPlay

    var localizedStringResource: LocalizedStringResource {
        "There's nothing to play in Up Next."
    }
}

/// What Siri knows from the moment the app is installed. Apple requires the
/// app's name in every phrase. "Play podcasts" without it goes through
/// `PlayMediaHandler`, if Siri picks Queuecumber. The Danish phrases are in
/// AppShortcuts.xcstrings.
struct QueuecumberShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: PlayUpNextIntent(),
            phrases: [
                "Play \(.applicationName)",
                "Start \(.applicationName)",
                "Play podcasts in \(.applicationName)",
                "Play my podcasts in \(.applicationName)",
                "Play Up Next in \(.applicationName)",
            ],
            shortTitle: "Play Up Next",
            systemImageName: "play.fill"
        )
    }
}
