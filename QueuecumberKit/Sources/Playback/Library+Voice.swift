// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage

extension Library {
    /// The key of the episode `query` asks for; nil when no series fits, or
    /// there's nothing to play.
    public func episodeForVoice(_ query: String?) throws -> String? {
        let upNext = try queue().map(\.episodeKey)
        let series = try subscriptions().map { VoiceRequest.Series(key: $0.key, title: $0.title) }
        switch VoiceRequest(query, series: series) {
        case .upNext:
            return upNext.first
        case .series(let key):
            return VoiceRequest.episode(of: try episodes(of: key).map(\.key), upNext: upNext) {
                (try? playState($0))?.completedAt != nil
            }
        case .unknown:
            return nil
        }
    }
}
