// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
@testable import Storage
import Testing

/// The keyword history on the Profile tab: topics of episodes you've played.
struct HeardTopicsTests {
    private let now = Date(timeIntervalSince1970: 1_796_191_200)

    /// A library with one show of four episodes, ep-0 newest.
    private func library(titles: [String] = ["Brine basics", "Slicing", "Fermenting kimchi", "Jars"]) throws -> (Library, String, [String]) {
        let library = try Library.inMemory()
        let show = try library.subscribe(to: "https://example.com/feed", now: now)
        let feed = ParsedFeed(
            title: "Pickled Thoughts", author: nil, artworkURL: nil, podcastGUID: nil,
            episodes: titles.enumerated().map { index, title in
                ParsedEpisode(
                    guid: "ep-\(index)", title: title,
                    publishedAt: now.addingTimeInterval(TimeInterval(-index) * 86_400),
                    duration: 1800,
                    enclosure: Enclosure(url: URL(string: "https://cdn.example.com/\(index).mp3")!, length: nil, mimeType: "audio/mpeg"),
                    summary: nil
                )
            }
        )
        try library.apply(.updated(feed, Validators(), movedTo: nil), to: show, now: now)
        let keys = titles.indices.map { Keys.episodeKey(podcastKey: show, guid: "ep-\($0)") }
        return (library, show, keys)
    }

    private func tag(_ library: Library, _ key: String, _ topics: [String]) throws {
        try library.saveTopics(EpisodeTopics(
            episodeKey: key, topics: topics, source: .language, tagger: "test", textHash: "h", taggedAt: now
        ))
    }

    @Test func listsTopicsOfPlayedEpisodesNewestFirst() throws {
        let (library, show, keys) = try library()
        try tag(library, keys[0], ["Brine", "Salt"])
        try tag(library, keys[1], ["Knives", "salt"])
        try tag(library, keys[2], ["Kimchi"]) // Never played.
        try library.record(ListeningEvent(episodeKey: keys[1], podcastKey: show, kind: .started, at: now.addingTimeInterval(-600)))
        try library.record(ListeningEvent(episodeKey: keys[0], podcastKey: show, kind: .started, at: now.addingTimeInterval(-300)))
        try library.record(ListeningEvent(episodeKey: keys[0], podcastKey: show, kind: .finished, at: now))

        let heard = try library.heardTopics()
        #expect(heard.map(\.topic) == ["Salt", "Brine", "Knives"])
        #expect(heard.first?.episodeCount == 2)
        #expect(heard.first?.lastHeard == now)
        #expect(try library.heardTopics(limit: 1).map(\.topic) == ["Salt"])
    }

    /// The shared case (shared-tests/topics), which the Android tests check too.
    @Test func aTopicOfTwoPlayedEpisodesIsConfirmed() throws {
        struct Shared: Decodable {
            struct Played: Decodable {
                var playedMinutesAgo: Double?
                var topics: [String]
            }
            struct Heard: Decodable, Equatable {
                var topic: String
                var episodes: Int
                var confirmed: Bool
            }
            var episodes: [Played]
            var heard: [Heard]
        }
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
        let data = try Data(contentsOf: root.appendingPathComponent("shared-tests/topics/confirmed.json"))
        let shared = try JSONDecoder().decode(Shared.self, from: data)

        let (library, show, keys) = try library()
        for (key, episode) in zip(keys, shared.episodes) {
            try tag(library, key, episode.topics)
            guard let minutes = episode.playedMinutesAgo else { continue }
            try library.record(ListeningEvent(
                episodeKey: key, podcastKey: show, kind: .started, at: now.addingTimeInterval(-minutes * 60)
            ))
        }
        let heard = try library.heardTopics().map {
            Shared.Heard(topic: $0.topic, episodes: $0.episodeCount, confirmed: $0.isConfirmed)
        }
        #expect(heard == shared.heard)
    }

    /// The shared rules for episodes in parts (shared-tests/topics).
    @Test func partsOfAnEpisode() throws {
        struct Shared: Decodable {
            struct Marker: Decodable {
                var topic: String
                var marker: Bool
            }
            struct Titles: Decodable {
                var titles: [String]
                var episodes: Int
            }
            struct Topic: Decodable {
                var topic: String
                var without: String
            }
            var markers: [Marker]
            var topics: [Topic]
            var titles: [Titles]
        }
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
        let data = try Data(contentsOf: root.appendingPathComponent("shared-tests/topics/parts.json"))
        let shared = try JSONDecoder().decode(Shared.self, from: data)
        for item in shared.markers { #expect(EpisodeParts.isMarker(item.topic) == item.marker, "\(item.topic)") }
        for item in shared.topics { #expect(EpisodeParts.withoutPart(item.topic) == item.without, "\(item.topic)") }
        for item in shared.titles {
            #expect(Set(item.titles.map(EpisodeParts.title)).count == item.episodes, "\(item.titles)")
            let (library, show, keys) = try library(titles: item.titles)
            for key in keys {
                try tag(library, key, ["Boats", "pt1", "Boats pt1"])
                try play(library, show, key)
            }
            #expect(try library.heardTopics().map(\.topic) == ["Boats"])
            #expect(try library.heardTopics().map(\.episodeCount) == [item.episodes], "\(item.titles)")
        }
    }

    private func play(_ library: Library, _ show: String, _ key: String) throws {
        try library.record(ListeningEvent(episodeKey: key, podcastKey: show, kind: .started, at: now))
    }

    private func pendingTopics(_ library: Library) throws -> [String] {
        try library.pendingChanges().filter { $0.recordType == .confirmedTopic }.map(\.recordID)
    }

    private func markAllSent(_ library: Library) throws {
        for change in try library.pendingChanges() { try library.markSent(change) }
    }

    @Test func confirmedTopicsAreStoredAndQueuedForSync() throws {
        let (library, show, keys) = try library()
        try tag(library, keys[0], ["Brine", "Salt"])
        try tag(library, keys[1], ["Brine"])
        try play(library, show, keys[0])
        try library.updateConfirmedTopics()
        #expect(try library.confirmedTopicNames().isEmpty)

        try play(library, show, keys[1])
        try library.updateConfirmedTopics()
        #expect(try library.confirmedTopicNames() == ["Brine"])
        #expect(try pendingTopics(library) == [Keys.topicID("brine")])

        // Nothing new: nothing to send.
        try markAllSent(library)
        try library.updateConfirmedTopics()
        #expect(try pendingTopics(library).isEmpty)

        // No longer confirmed here: gone, on the other devices too.
        try tag(library, keys[1], ["Knives"])
        try library.updateConfirmedTopics()
        #expect(try library.confirmedTopicNames().isEmpty)
        #expect(try pendingTopics(library) == [Keys.topicID("brine")])
    }

    @Test func anotherDevicesTopicIsShownAndLeftAlone() throws {
        let (library, show, keys) = try library()
        try tag(library, keys[0], ["Brine"])
        try play(library, show, keys[0])
        for name in ["Lighthouses", "brine"] {
            let topic = SyncedTopic(id: Keys.topicID(name), name: name)
            #expect(try library.applyRemote(.confirmedTopic(topic), changedAt: now))
        }
        try library.updateConfirmedTopics()
        #expect(try pendingTopics(library).isEmpty)

        let heard = try library.heardTopics()
        #expect(heard.map(\.topic) == ["Brine", "Lighthouses"])
        #expect(heard.map(\.episodeCount) == [1, 0])
        #expect(heard.map(\.isConfirmed) == [true, true])
        #expect(heard.last?.lastHeard == nil)

        #expect(try library.applyRemoteDeletion(.confirmedTopic, Keys.topicID("lighthouses")))
        #expect(try library.heardTopics().map(\.topic) == ["Brine"])
    }

    @Test func aTopicConfirmedHereComesBackAfterAnotherDeviceDropsIt() throws {
        let (library, show, keys) = try library()
        for key in keys.prefix(2) {
            try tag(library, key, ["Brine"])
            try play(library, show, key)
        }
        try library.updateConfirmedTopics()
        try markAllSent(library)
        #expect(try library.applyRemoteDeletion(.confirmedTopic, Keys.topicID("Brine")))
        try library.updateConfirmedTopics()
        #expect(try library.confirmedTopicNames() == ["Brine"])
        #expect(try pendingTopics(library) == [Keys.topicID("Brine")])
    }

    @Test func onlyTheNewestUnplayedOfAShowAreTagged() throws {
        let (library, show, keys) = try library(titles: ["A", "B", "C", "D", "E", "F"])
        #expect(try library.episodesToTag(now: now).map(\.key) == Array(keys[0...2]))
        // Played: still tagged, as heard, and the next one takes its place.
        try play(library, show, keys[1])
        _ = try library.applyRemote(
            .playState(PlayState(episodeKey: keys[1], position: 0, completedAt: now, lastPlayedAt: now)), changedAt: now
        )
        #expect(try Set(library.episodesToTag(now: now).map(\.key)) == Set(keys[0...3]))
        // Heard long ago in the list: tagged too.
        try play(library, show, keys[5])
        #expect(try Set(library.episodesToTag(now: now).map(\.key)) == Set(keys[0...3] + [keys[5]]))
    }

    @Test func skippingOrRemovingDoesNotCountAsHeard() throws {
        let (library, show, keys) = try library()
        try tag(library, keys[0], ["Brine"])
        try library.record(ListeningEvent(episodeKey: keys[0], podcastKey: show, kind: .removedFromQueue, at: now))
        #expect(try library.heardTopics().isEmpty)
    }

    @Test func titleMatchFoldsCaseBeyondASCII() throws {
        let (library, _, keys) = try library(titles: ["Ørsted og vinden", "Æbler", "Arbejde"])
        #expect(try library.episodes(matchingTopic: "ørsted").map(\.key) == [keys[0]])
        #expect(try library.episodes(matchingTopic: "ÆBLER").map(\.key) == [keys[1]])
        // Å isn't A: Danish letters aren't folded into others.
        #expect(try library.episodes(matchingTopic: "årbejde").isEmpty)
    }

    @Test func findsEpisodesByTopicOrTitle() throws {
        let (library, _, keys) = try library()
        try tag(library, keys[1], ["Brine"])
        try tag(library, keys[3], ["brine", "Glass"])
        // ep-0 has it in its title, ep-1 and ep-3 as a topic; newest first.
        #expect(try library.episodes(matchingTopic: "BRINE").map(\.key) == [keys[0], keys[1], keys[3]])
        #expect(try library.episodes(matchingTopic: "kimchi").map(\.key) == [keys[2]])
        #expect(try library.episodes(matchingTopic: "%").isEmpty)
        #expect(try library.episodes(matchingTopic: "_").isEmpty)
        #expect(try library.episodes(matchingTopic: "  ").isEmpty)
    }
}
