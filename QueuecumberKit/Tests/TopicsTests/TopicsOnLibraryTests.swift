// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Queue
import Refresh
import Storage
import Testing
@testable import Topics

private let replayDatabase = ProcessInfo.processInfo.environment["QUEUECUMBER_REPLAY_DB"]

/// On a copy of a real library.sqlite (see "Measuring the ranking" in
/// docs/ARCHITECTURE.md): how much text the feeds carry, what topics come
/// out of it, and whether the Topics and Suggestions lists would have held
/// the episodes picked over the queue. Off unless `QUEUECUMBER_REPLAY_DB`
/// is set. The file and the output are private: never commit them.
struct TopicsOnLibraryTests {
    @Test(.enabled(if: replayDatabase != nil, "Set QUEUECUMBER_REPLAY_DB to a copy of library.sqlite"))
    func reportTopicsOnRealLibrary() async throws {
        let library = try Library(path: try #require(replayDatabase))
        let episodes = try library.allEpisodes()
        let shows = Dictionary(try library.subscriptions().map { ($0.key, $0.title) }, uniquingKeysWith: { first, _ in first })

        // How much text the feeds carry, per show.
        print("Feed text per show (average characters per episode):")
        print("show | episodes | description | show notes | cleaned | with keywords")
        for (show, showEpisodes) in Dictionary(grouping: episodes, by: \.podcastKey).sorted(by: { $0.key < $1.key }) {
            let count = Double(showEpisodes.count)
            func average(_ value: (Episode) -> Int) -> Int { Int(Double(showEpisodes.map(value).reduce(0, +)) / count) }
            let description = average { $0.summary?.count ?? 0 }
            let notes = average { $0.showNotes?.count ?? 0 }
            let cleaned = average { TopicText(episode: $0).body.count }
            let withKeywords = showEpisodes.filter { !$0.keywords.isEmpty }.count
            print("\(shows[show] ?? show) | \(showEpisodes.count) | \(description) | \(notes) | \(cleaned) | \(withKeywords)")
        }

        // Topics: what the device stored, else found here with language analysis.
        let stored = try library.allEpisodeTopics()
        let extractor = LanguageTopicExtractor()
        var topics: [String: [String]] = [:]
        var known: [String] = TopicTagger.commonTopics(stored.values)
        for episode in episodes {
            if let record = stored[episode.key] {
                topics[episode.key] = record.topics
            } else {
                let found = extractor.extract(TopicText(episode: episode), known: known)
                topics[episode.key] = found.topics
                known += found.topics.filter { !known.contains($0) }
            }
        }
        print("Topics: \(stored.count) stored on the device, \(episodes.count - stored.count) found here")
        for episode in episodes.sorted(by: { ($0.publishedAt ?? $0.firstSeenAt) > ($1.publishedAt ?? $1.firstSeenAt) }).prefix(20) {
            print("- \(episode.title): \((topics[episode.key] ?? []).joined(separator: ", "))")
        }

        // Would the lists have held what was picked over the queue?
        let replayEpisodes = episodes.map {
            QueueReplay.Episode(key: $0.key, podcastKey: $0.podcastKey, publishedAt: $0.publishedAt, firstSeenAt: $0.firstSeenAt)
        }
        var published: [String: Date] = [:]
        for episode in episodes { if let date = episode.publishedAt { published[episode.key] = date } }
        let history = QueueMaintainer.signals(from: try library.listeningEvents(), publishedDates: published)
        let lists = QueueReplay(ranker: QueueRanker()).runLists(episodes: replayEpisodes, history: history, topics: topics)
        print("Lists replay: \(lists.summary)")

        let scores = QueueRanker().topicScores(history: history, topics: topics, now: Date())
        print("Topics you like most:")
        for score in scores.values.sorted(by: { $0.affinity > $1.affinity }).prefix(15) {
            print("- \(score.topic): \(String(format: "%+.2f", score.affinity)) from \(score.shows) shows")
        }
        #expect(lists.plays >= 0)
    }
}
