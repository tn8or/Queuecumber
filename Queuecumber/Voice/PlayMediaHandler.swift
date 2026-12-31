// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Intents

/// Siri's own "Play …" requests: "Play podcasts", "Play Genstart in
/// Queuecumber". Without this, Siri doesn't count Queuecumber among the apps
/// that can play podcasts and never offers it. Siri asks the app itself, in
/// the background (AppDelegate), so there's no extension.
final class PlayMediaHandler: NSObject, INPlayMediaIntentHandling {
    func resolveMediaItems(for intent: INPlayMediaIntent) async -> [INPlayMediaMediaItemResolutionResult] {
        guard let found = await Self.find(Self.query(in: intent)) else {
            return [INPlayMediaMediaItemResolutionResult.unsupported()]
        }
        let item = INMediaItem(
            identifier: found.key, title: found.title, type: .podcastEpisode, artwork: nil, artist: found.show
        )
        return INPlayMediaMediaItemResolutionResult.successes(with: [item])
    }

    func handle(intent: INPlayMediaIntent) async -> INPlayMediaIntentResponse {
        let plays = await Self.play(key: intent.mediaItems?.first?.identifier, query: Self.query(in: intent))
        return INPlayMediaIntentResponse(code: plays ? .success : .failure, userActivity: nil)
    }

    /// The name that was said, or nil for just "podcasts".
    static func query(in intent: INPlayMediaIntent) -> String? {
        guard let search = intent.mediaSearch else { return nil }
        return [search.mediaName, search.albumName, search.artistName]
            .compactMap(\.self)
            .first { !$0.isEmpty }
    }

    private struct Found: Sendable {
        var key: String
        var title: String
        var show: String
    }

    @MainActor
    private static func find(_ query: String?) async -> Found? {
        guard let model = await AppModel.whenReady(), let episode = model.episodeForVoice(query) else { return nil }
        return Found(key: episode.key, title: episode.title, show: model.showTitle(episode.podcastKey))
    }

    @MainActor
    private static func play(key: String?, query: String?) async -> Bool {
        guard let model = await AppModel.whenReady(),
              let key = key ?? model.episodeForVoice(query)?.key
        else { return false }
        return model.playByVoice(key)
    }
}
