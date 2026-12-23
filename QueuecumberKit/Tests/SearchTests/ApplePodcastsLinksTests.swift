// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Testing
@testable import Search

struct ApplePodcastsLinksTests {
    private func data(_ json: String) -> Data { Data(json.utf8) }

    @Test func findsTheSeriesWithTheSameFeed() {
        let json = """
        {"resultCount":2,"results":[
          {"wrapperType":"track","kind":"podcast","collectionId":1,"collectionName":"Adfærd","feedUrl":"https://other.example.com/feed",
           "collectionViewUrl":"https://podcasts.apple.com/dk/podcast/other/id1?uo=4"},
          {"wrapperType":"track","kind":"podcast","collectionId":2,"collectionName":"Adfærd","feedUrl":"https://www.spreaker.com/show/123/episodes/feed",
           "collectionViewUrl":"https://podcasts.apple.com/dk/podcast/adf%C3%A6rd/id2?uo=4"}
        ]}
        """
        let show = ApplePodcastsLinks.show(in: data(json), feed: URL(string: "http://spreaker.com/show/123/episodes/feed/")!)
        #expect(show == ApplePodcastsShow(id: 2, url: URL(string: "https://podcasts.apple.com/dk/podcast/adf%C3%A6rd/id2")!))
    }

    @Test func noSeriesWhenNoFeedMatches() {
        let json = """
        {"results":[{"collectionId":1,"feedUrl":"https://other.example.com/feed","collectionViewUrl":"https://podcasts.apple.com/podcast/id1"}]}
        """
        #expect(ApplePodcastsLinks.show(in: data(json), feed: URL(string: "https://example.com/feed")!) == nil)
        #expect(ApplePodcastsLinks.show(in: data("not json"), feed: URL(string: "https://example.com/feed")!) == nil)
    }

    @Test func onlyApplePagesAreShared() {
        let json = """
        {"results":[{"collectionId":1,"feedUrl":"https://example.com/feed","collectionViewUrl":"https://tracker.example.net/id1"}]}
        """
        #expect(ApplePodcastsLinks.show(in: data(json), feed: URL(string: "https://example.com/feed")!) == nil)
    }

    @Test func findsTheEpisodeByGuidOrMediaFile() {
        let json = """
        {"results":[
          {"wrapperType":"track","kind":"podcast","collectionId":2},
          {"wrapperType":"podcastEpisode","kind":"podcast-episode","episodeGuid":"ep-1","episodeUrl":"https://cdn.example.com/1.mp3",
           "trackViewUrl":"https://podcasts.apple.com/dk/podcast/x/id2?i=1001&uo=4"},
          {"wrapperType":"podcastEpisode","kind":"podcast-episode","episodeGuid":"apple-made-up","episodeUrl":"https://cdn.example.com/2.mp3?ref=x",
           "trackViewUrl":"https://podcasts.apple.com/dk/podcast/x/id2?i=1002&uo=4"}
        ]}
        """
        #expect(ApplePodcastsLinks.episode(in: data(json), guid: "ep-1", enclosure: URL(string: "https://cdn.example.com/other.mp3")!)
            == URL(string: "https://podcasts.apple.com/dk/podcast/x/id2?i=1001"))
        #expect(ApplePodcastsLinks.episode(in: data(json), guid: "ep-2", enclosure: URL(string: "https://cdn.example.com/2.mp3")!)
            == URL(string: "https://podcasts.apple.com/dk/podcast/x/id2?i=1002"))
        #expect(ApplePodcastsLinks.episode(in: data(json), guid: "ep-3", enclosure: URL(string: "https://cdn.example.com/3.mp3")!) == nil)
    }

    @Test func episodeLookupSendsOnlyTheSeriesID() throws {
        let url = try #require(ApplePodcastsLinks.episodesRequest(showID: 42).url)
        #expect(url.host() == "itunes.apple.com")
        #expect(url.path() == "/lookup")
        #expect(url.query()?.contains("id=42") == true)
        #expect(url.query()?.contains("entity=podcastEpisode") == true)
    }
}
