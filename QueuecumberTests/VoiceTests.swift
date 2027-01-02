// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Intents
import MediaIntents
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

    /// The new Siri (iOS 27) finds the same as the older one.
    @available(iOS 27.0, *)
    @Test func newSiriFindsUpNextOrTheSeries() throws {
        for criteria in [AudioSearch.Criteria.unspecified, .searchQuery("podcasts")] {
            let items = model.itemsForVoice(criteria)
            #expect(items.count == 1)
            guard case .podcastEpisode(let episode)? = items.first else {
                Issue.record("Up Next should give an episode")
                return
            }
            #expect(episode.id == model.episodeForVoice(nil)?.key)
            #expect(episode.title == "First Episode")
        }

        guard case .podcastShow(let show)? = model.itemsForVoice(.searchQuery("Test Show")).first else {
            Issue.record("A series' name should give the series")
            return
        }
        #expect(show.title == "Test Show")

        #expect(model.itemsForVoice(.searchQuery("Not Followed")).isEmpty)
        #expect(model.itemsForVoice(.url([])).isEmpty)
    }

    /// Asked for both ways, it plays once.
    @available(iOS 27.0, *)
    @Test func newSiriPlaysOnce() throws {
        let show = try #require(model.itemsForVoice(.searchQuery("Test Show")).first)
        #expect(model.playByVoice(show, at: nil))
        let playing = try #require(model.playback.current?.key)
        let started = try model.library.listeningEvents().count

        #expect(model.playByVoice(playing))
        #expect(model.playByVoice(show, at: nil))
        #expect(model.playback.current?.key == playing)
        #expect(try model.library.listeningEvents().count == started)
        model.pause()
    }

    @available(iOS 27.0, *)
    @Test func newSiriAddsToUpNext() throws {
        let show = try #require(model.itemsForVoice(.searchQuery("Test Show")).first)
        let key = try #require(model.episodeForVoice("Test Show")?.key)
        #expect(model.playByVoice(show, at: .tail))
        #expect(try model.library.queue().last?.episodeKey == key)
        #expect(model.playback.current == nil)
    }

    /// Siri only offers apps that declare both.
    @Test func tellsSiriItPlaysPodcasts() {
        let info = Bundle.main.infoDictionary ?? [:]
        #expect(info["INIntentsSupported"] as? [String] == ["INPlayMediaIntent"])
        #expect(info["INSupportedMediaCategories"] as? [String] == ["INMediaCategoryPodcasts"])
        #expect(info["NSSiriUsageDescription"] != nil)
    }

    /// How Siri says the app's name, spelled by sound in each language.
    @Test(arguments: [("en", "Cue cumber"), ("da", "Kjukamber")])
    func tellsSiriHowToSayTheName(language: String, spoken: String) throws {
        #expect(Bundle.main.infoDictionary?["CFBundleSpokenName"] as? String == "Cue cumber")
        let path = try #require(Bundle.main.path(forResource: language, ofType: "lproj"))
        let bundle = try #require(Bundle(path: path))
        #expect(bundle.localizedString(forKey: "CFBundleSpokenName", value: nil, table: "InfoPlist") == spoken)
    }
}
