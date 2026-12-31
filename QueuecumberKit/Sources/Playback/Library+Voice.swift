// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage

extension Library {
    /// What `query` asks for, among the series in this library.
    public func voiceRequest(_ query: String?) throws -> VoiceRequest {
        VoiceRequest(query, series: try subscriptions().map { VoiceRequest.Series(key: $0.key, title: $0.title) })
    }

    /// The key of the episode `query` asks for; nil when no series fits, or
    /// there's nothing to play.
    public func episodeForVoice(_ query: String?) throws -> String? {
        try episode(for: voiceRequest(query))
    }

    /// The key of the episode a request plays; nil when there's none.
    public func episode(for request: VoiceRequest) throws -> String? {
        let upNext = try queue().map(\.episodeKey)
        switch request {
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
