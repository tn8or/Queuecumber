// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Testing
@testable import Feeds

struct ShareLinksTests {
    private func url(_ string: String) -> URL { URL(string: string)! }

    @Test func showSharesItsWebsite() {
        let website = url("https://example.com/pickled")
        let feed = url("https://feeds.example.com/pickled.rss")
        #expect(ShareLinks.show(website: website, feed: feed) == website)
    }

    @Test func showWithoutWebsiteSharesAPublicFeed() {
        let feed = url("https://feeds.example.com/pickled.rss")
        #expect(ShareLinks.show(website: nil, feed: feed) == feed)
    }

    @Test(arguments: [
        "https://me:s3cret@feeds.example.com/feed",
        "https://feeds.example.com/feed?auth=xyz",
        "https://www.patreon.com/rss/pickled",
        "https://pickled.supercast.com/feeds/abc",
        "https://api.example.com/feed/podcast/123/private/abc.rss",
        "https://feeds.example.com/subscription/a1b2c3d4e5f6a7b8c9d0e1f2a3b4.rss",
    ])
    func privateFeedIsNeverShared(address: String) {
        let feed = url(address)
        #expect(ShareLinks.isPrivate(feed))
        #expect(ShareLinks.show(website: nil, feed: feed) == nil)
        #expect(ShareLinks.episode(page: nil, enclosure: url("https://cdn.example.com/ep.mp3"), feed: feed) == nil)
    }

    @Test(arguments: [
        "https://feeds.example.com/pickled.rss",
        "https://feeds.simplecast.com/54nAGcIl",
        "https://feeds.megaphone.fm/GLT1412515089",
        "https://feeds.acast.com/public/shows/5e7b1b5e8c9a4b0f7c1a2b3c",
        "https://anchor.fm/s/1a2b3c4d/podcast/rss",
        "https://example.squarespace.com/podcast?format=rss",
    ])
    func publicFeedIsShared(address: String) {
        #expect(!ShareLinks.isPrivate(url(address)))
    }

    @Test func privateFeedStillSharesItsWebsite() {
        let feed = url("https://me:s3cret@feeds.example.com/feed")
        let website = url("https://example.com/pickled")
        #expect(ShareLinks.show(website: website, feed: feed) == website)
    }

    @Test func episodeSharesItsPage() {
        let page = url("https://example.com/pickled/brine")
        let feed = url("https://me:s3cret@feeds.example.com/feed")
        #expect(ShareLinks.episode(page: page, enclosure: url("https://cdn.example.com/ep.mp3"), feed: feed) == page)
    }

    @Test func episodeWithoutPageSharesTheMediaFileOfAPublicFeed() {
        let enclosure = url("https://cdn.example.com/ep.mp3")
        #expect(ShareLinks.episode(page: nil, enclosure: enclosure, feed: url("https://feeds.example.com/f.rss")) == enclosure)
    }

    @Test func episodeWithASignedMediaFileIsNotShared() {
        let enclosure = url("https://cdn.example.com/ep.mp3?token=abc")
        #expect(ShareLinks.episode(page: nil, enclosure: enclosure, feed: url("https://feeds.example.com/f.rss")) == nil)
    }

    @Test func removesTrackingAndLogin() {
        let page = url("https://me:pw@example.com/ep?id=7&utm_source=rss&fbclid=x")
        #expect(ShareLinks.episode(page: page, enclosure: url("https://cdn.example.com/a.mp3"), feed: url("https://example.com/f"))
            == url("https://example.com/ep?id=7"))
        #expect(ShareLinks.cleaned(url("https://example.com/?utm_medium=x")) == url("https://example.com/"))
    }
}

struct SharePageTests {
    private func url(_ string: String) -> URL { URL(string: string)! }

    @Test func seriesRoundTripsThroughTheFragment() throws {
        let shared = ShareLinks.Shared(feed: url("https://feeds.example.com/show?format=rss"), title: "Adfærd & co + #1")
        let link = try #require(ShareLinks.page(shared))
        #expect(link.absoluteString.hasPrefix("https://queuecumber.dk/share/#f="))
        #expect(link.query() == nil, "nothing for the server to see")
        #expect(ShareLinks.shared(from: link) == shared)
    }

    @Test func episodeRoundTrips() throws {
        let shared = ShareLinks.Shared(
            feed: url("https://feeds.example.com/show.rss"), title: "Pickled",
            episodeTitle: "Brine: part 2", episodeLink: url("https://example.com/ep?id=7")
        )
        let link = try #require(ShareLinks.page(shared))
        #expect(ShareLinks.shared(from: link) == shared)
    }

    @Test func privateFeedHasNoSharePage() {
        #expect(ShareLinks.page(ShareLinks.Shared(feed: url("https://me:pw@example.com/feed"), title: "Paid")) == nil)
        #expect(ShareLinks.page(ShareLinks.Shared(feed: url("https://www.patreon.com/rss/x"), title: "Paid")) == nil)
    }

    @Test func trackingIsTakenOffTheEpisodeLink() throws {
        let shared = ShareLinks.Shared(
            feed: url("https://feeds.example.com/show.rss"), title: "Pickled",
            episodeTitle: "Brine", episodeLink: url("https://example.com/ep?utm_source=rss")
        )
        let parsed = try #require(ShareLinks.page(shared).flatMap(ShareLinks.shared(from:)))
        #expect(parsed.episodeLink == url("https://example.com/ep"))
    }

    @Test(arguments: [
        "https://queuecumber.dk/share/",
        "https://queuecumber.dk/share/#t=No%20feed",
        "https://queuecumber.dk/share/#f=javascript:alert(1)&t=x",
        "https://example.com/share/#f=https://feeds.example.com/a&t=x",
        "https://queuecumber.dk/guide.html#f=https://feeds.example.com/a&t=x",
    ])
    func ignoresOtherLinks(address: String) {
        #expect(ShareLinks.shared(from: url(address)) == nil)
    }
}
