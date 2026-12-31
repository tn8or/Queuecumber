// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Intents
import Testing
@testable import Queuecumber

/// Siri's requests reach the right episode. Which words mean what is tested
/// with shared-tests/voice (VoiceRequestTests).
@MainActor
struct VoiceTests {
    private let model = UITestSeed.makeModel()

    private func intent(_ name: String?) -> INPlayMediaIntent {
        let search = INMediaSearch(
            mediaType: .podcastShow, sortOrder: .unknown, mediaName: name, artistName: nil, albumName: nil,
            genreNames: nil, moodNames: nil, releaseDate: nil, reference: .unknown, mediaIdentifier: nil
        )
        return INPlayMediaIntent(
            mediaItems: nil, mediaContainer: nil, playShuffled: nil, playbackRepeatMode: .unknown,
            resumePlayback: nil, playbackQueueLocation: .unknown, playbackSpeed: nil, mediaSearch: search
        )
    }

    @Test func readsTheNameThatWasSaid() {
        #expect(PlayMediaHandler.query(in: intent(nil)) == nil)
        #expect(PlayMediaHandler.query(in: intent("Test Show")) == "Test Show")
    }

    @Test func findsUpNextOrTheSeries() {
        #expect(model.episodeForVoice(nil)?.title == "First Episode")
        #expect(model.episodeForVoice("podcasts")?.title == "First Episode")
        #expect(model.episodeForVoice("Test Show")?.title == "First Episode")
        #expect(model.episodeForVoice("Not Followed") == nil)
    }

    @Test func playsWhatWasFound() throws {
        let episode = try #require(model.episodeForVoice(nil))
        #expect(model.playByVoice(episode.key))
        #expect(model.playback.current?.key == episode.key)
        model.pause()
    }

    /// Siri only offers apps that declare both.
    @Test func tellsSiriItPlaysPodcasts() {
        let info = Bundle.main.infoDictionary ?? [:]
        #expect(info["INIntentsSupported"] as? [String] == ["INPlayMediaIntent"])
        #expect(info["INSupportedMediaCategories"] as? [String] == ["INMediaCategoryPodcasts"])
        #expect(info["NSSiriUsageDescription"] != nil)
    }
}
