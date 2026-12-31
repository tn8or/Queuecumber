// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Playback
import Storage

/// Playing by voice, from Siri or a shortcut.
extension AppModel {
    /// The app's model. Siri may have just started the app in the
    /// background, before it was made: waits a few seconds for it.
    static func whenReady() async -> AppModel? {
        for _ in 0..<100 {
            if let current { return current }
            try? await Task.sleep(for: .milliseconds(50))
        }
        return current
    }

    /// The episode a voice request asks for (`VoiceRequest`): the first in
    /// Up Next, or one of the series it names. With Up Next empty, the
    /// episode in the player. Nil when no series fits the name.
    func episodeForVoice(_ query: String?) -> Episode? {
        if let key = try? library.episodeForVoice(query) {
            return try? library.episode(key)
        }
        let asksForUpNext = VoiceRequest(query, series: []) == .upNext
        return asksForUpNext ? playback.current : nil
    }

    /// Starts an episode found by voice.
    /// - Returns: whether it plays.
    func playByVoice(_ episodeKey: String) -> Bool {
        play(episodeKey, from: AudioSession.currentRoute() == .carPlay ? .carPlay : .remote)
        return playback.current?.key == episodeKey && playback.isPlaying
    }
}
