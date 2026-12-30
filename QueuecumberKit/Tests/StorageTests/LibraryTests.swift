// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import GRDB
import Testing
@testable import Storage

struct LibraryTests {
    private let now = Date(timeIntervalSince1970: 1_796_191_200)

    private func feed(titles: [String], title: String = "Pickled Thoughts") -> ParsedFeed {
        ParsedFeed(
            title: title,
            author: "Example Studio",
            artworkURL: URL(string: "https://example.com/art.jpg"),
            podcastGUID: nil,
            episodes: titles.enumerated().map { index, episodeTitle in
                ParsedEpisode(
                    guid: "ep-\(index)",
                    title: episodeTitle,
                    publishedAt: now.addingTimeInterval(TimeInterval(-index) * 86_400),
                    duration: 1800,
                    enclosure: Enclosure(url: URL(string: "https://cdn.example.com/\(index).mp3")!, length: nil, mimeType: "audio/mpeg"),
                    summary: nil
                )
            }
        )
    }

    @Test func subscribingNormalisesAndDeduplicates() throws {
        let library = try Library.inMemory()
        let a = try library.subscribe(to: "http://Example.com/feed", now: now)
        let b = try library.subscribe(to: "https://example.com/feed", now: now)
        #expect(a == b)
        let podcasts = try library.subscriptions()
        #expect(podcasts.count == 1)
        #expect(podcasts.first?.feedURL.absoluteString == "https://example.com/feed")
        #expect(podcasts.first?.upgradedFromHTTP == true)
        #expect(podcasts.first?.downloadPolicy == .followQueue)
        #expect(podcasts.first?.alwaysMaxEpisodes == 3)
    }

    @Test func applyingAFeedStoresDetailsAndEpisodes() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://example.com/feed", now: now)
        try library.apply(.updated(feed(titles: ["Brine", "Slicing"]), Validators(etag: "\"v1\""), movedTo: nil), to: key, now: now)

        let podcast = try #require(try library.podcast(key))
        #expect(podcast.title == "Pickled Thoughts")
        #expect(podcast.etag == "\"v1\"")
        #expect(podcast.status == .ok)
        #expect(try library.episodes(of: key).map(\.title) == ["Brine", "Slicing"])
    }

    @Test func episodeArtworkIsStored() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://example.com/feed", now: now)
        var parsed = feed(titles: ["Brine", "Slicing"])
        parsed.episodes[0].artworkURL = URL(string: "https://example.com/brine.jpg")
        try library.apply(.updated(parsed, Validators(), movedTo: nil), to: key, now: now)

        let episodes = try library.episodes(of: key)
        #expect(episodes.map(\.artworkURL) == [URL(string: "https://example.com/brine.jpg"), nil])
    }

    @Test func shareLinksAreStored() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://example.com/feed", now: now)
        var parsed = feed(titles: ["Brine", "Slicing"])
        parsed.websiteURL = URL(string: "https://example.com/pickled")
        parsed.episodes[0].link = URL(string: "https://example.com/pickled/brine")
        try library.apply(.updated(parsed, Validators(), movedTo: nil), to: key, now: now)

        #expect(try library.podcast(key)?.websiteURL == URL(string: "https://example.com/pickled"))
        let episodes = try library.episodes(of: key)
        #expect(episodes.map(\.link) == [URL(string: "https://example.com/pickled/brine"), nil])
    }

    @Test func reapplyingKeepsFirstSeenAndUpdatesTitles() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://example.com/feed", now: now)
        try library.apply(.updated(feed(titles: ["Brine"]), Validators(), movedTo: nil), to: key, now: now)
        let later = now.addingTimeInterval(3600)
        try library.apply(.updated(feed(titles: ["Brine (remastered)", "Pickling"]), Validators(), movedTo: nil), to: key, now: later)

        let episodes = try library.episodes(of: key)
        #expect(episodes.count == 2)
        let first = try #require(episodes.first { $0.guid == "ep-0" })
        #expect(first.title == "Brine (remastered)")
        #expect(first.firstSeenAt == now)
        #expect(first.key == Keys.episodeKey(podcastKey: key, guid: "ep-0"))
    }

    @Test func permanentMoveUpdatesAddressButKeepsKey() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://example.com/feed", now: now)
        let moved = URL(string: "https://new.example.com/feed")!
        try library.apply(.updated(feed(titles: []), Validators(), movedTo: moved), to: key, now: now)
        #expect(try library.podcast(key)?.feedURL == moved)
    }

    @Test func subscribingToAMovedShowsNewAddressReusesTheShow() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://old.example.com/feed", now: now)
        try library.apply(.updated(feed(titles: ["Brine"]), Validators(), movedTo: URL(string: "https://new.example.com/feed")!), to: key, now: now)
        try library.unsubscribe(key, now: now)

        let again = try library.subscribe(to: "https://new.example.com/feed", now: now)
        #expect(again == key)
        #expect(try library.subscriptions().map(\.key) == [key])
    }

    @Test func moveOntoAnAddressAlreadySubscribedKeepsTheOldAddress() throws {
        let library = try Library.inMemory()
        let a = try library.subscribe(to: "https://a.example.com/feed", now: now)
        try library.subscribe(to: "https://b.example.com/feed", now: now)
        try library.apply(.updated(feed(titles: []), Validators(), movedTo: URL(string: "https://b.example.com/feed")!), to: a, now: now)
        #expect(try library.podcast(a)?.feedURL.absoluteString == "https://a.example.com/feed")
    }

    @Test func failuresSetStatusButNetworkErrorsDoNot() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "http://example.com/feed", now: now)

        try library.recordFailure(.network(-1009), for: key, now: now)
        #expect(try library.podcast(key)?.status == .ok)
        #expect(try library.podcast(key)?.lastRefreshAt == nil)
        #expect(try library.podcast(key)?.lastNetworkFailureAt == now)

        try library.recordFailure(.insecureOnly, for: key, now: now)
        #expect(try library.podcast(key)?.status == .insecureOnly)

        try library.apply(.notModified, to: key, now: now)
        #expect(try library.podcast(key)?.status == .ok)

        try library.recordFailure(.httpStatus(404), for: key, now: now)
        #expect(try library.podcast(key)?.status == .broken)
    }

    @Test func unsubscribedShowsLeaveListsButCanReturn() throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://example.com/feed", now: now)
        try library.apply(.updated(feed(titles: ["Brine"]), Validators(), movedTo: nil), to: key, now: now)

        try library.unsubscribe(key, now: now)
        #expect(try library.subscriptions().isEmpty)
        #expect(try library.latestEpisodes().isEmpty)

        try library.subscribe(to: "https://example.com/feed", now: now)
        #expect(try library.subscriptions().count == 1)
        #expect(try library.latestEpisodes().map(\.title) == ["Brine"])
    }

    @Test func latestEpisodesMixesShowsNewestFirst() throws {
        let library = try Library.inMemory()
        let a = try library.subscribe(to: "https://a.example.com/feed", now: now)
        let b = try library.subscribe(to: "https://b.example.com/feed", now: now)
        try library.apply(.updated(feed(titles: ["A new", "A old"], title: "A"), Validators(), movedTo: nil), to: a, now: now)
        try library.apply(.updated(feed(titles: ["B new"], title: "B"), Validators(), movedTo: nil), to: b, now: now)

        let latest = try library.latestEpisodes()
        #expect(latest.count == 3)
        #expect(latest.last?.title == "A old")
    }

    @Test func subscriptionsAreSortedByTitle() throws {
        let library = try Library.inMemory()
        let z = try library.subscribe(to: "https://z.example.com/feed", now: now)
        let a = try library.subscribe(to: "https://a.example.com/feed", now: now)
        try library.apply(.updated(feed(titles: [], title: "zebra talk"), Validators(), movedTo: nil), to: z, now: now)
        try library.apply(.updated(feed(titles: [], title: "Apple pie"), Validators(), movedTo: nil), to: a, now: now)
        #expect(try library.subscriptions().map(\.title) == ["Apple pie", "zebra talk"])
    }
}

struct ShareLinksMigrationTests {
    /// Upgrading forgets each feed's validators, so the next refresh reads
    /// the whole feed and fills in the new website and episode links.
    @Test func upgradeClearsValidators() throws {
        let db = try DatabaseQueue()
        try Schema.migrator.migrate(db, upTo: "v8-episode-topics")
        try db.write { db in
            try db.execute(
                sql: """
                    INSERT INTO podcast (key, feedURL, title, etag, lastModified, status, upgradedFromHTTP,
                        downloadPolicy, alwaysMaxEpisodes, playbackSpeed, subscribedAt)
                    VALUES ('p', 'https://example.com/feed', 'Pickled', '"v1"', 'Wed, 02 Dec 2026 06:00:00 GMT',
                        'ok', 0, 'followQueue', 3, 1.0, ?)
                    """,
                arguments: [Date()]
            )
        }
        try Schema.migrator.migrate(db)
        let podcast = try #require(try db.read { try Podcast.fetchOne($0, key: "p") })
        #expect(podcast.etag == nil)
        #expect(podcast.lastModified == nil)
        #expect(podcast.websiteURL == nil)
    }
}

struct CopiedTopicsMigrationTests {
    /// The model's topics from before v12 may be copied from other
    /// episodes; those of the language analysis are fine.
    @Test func upgradeForgetsTheModelsTopics() throws {
        let db = try DatabaseQueue()
        try Schema.migrator.migrate(db, upTo: "v11-synced-settings")
        try db.write { db in
            for tagger in ["model-2", "model-2-retry", "language-2"] {
                try db.execute(
                    sql: """
                        INSERT INTO podcast (key, feedURL, title, subscribedAt)
                        VALUES (:key, 'https://example.com/' || :key, 'Pickled', :now);
                        INSERT INTO episode (key, podcastKey, guid, title, enclosureURL, firstSeenAt)
                        VALUES (:key, :key, :key, 'Brine', 'https://example.com/a.mp3', :now);
                        INSERT INTO episodeTopics (episodeKey, topics, source, tagger, textHash, taggedAt)
                        VALUES (:key, '[]', 'model', :key, 'h', :now);
                        """,
                    arguments: ["key": tagger, "now": Date()]
                )
            }
        }
        try Schema.migrator.migrate(db)
        #expect(try db.read { try String.fetchAll($0, sql: "SELECT tagger FROM episodeTopics") } == ["language-2"])
    }
}
