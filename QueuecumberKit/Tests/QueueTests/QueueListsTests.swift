// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
@testable import Queue
import Testing

struct QueueListsTests {
    private let now = Date(timeIntervalSince1970: 1_796_191_200)
    private let day: TimeInterval = 86_400
    private let ranker = QueueRanker()

    private func episode(_ key: String, show: String, daysOld: Double = 1, position: TimeInterval = 0) -> QueueCandidate {
        QueueCandidate(
            episodeKey: key, podcastKey: show,
            publishedAt: now.addingTimeInterval(-daysOld * day), firstSeenAt: now, position: position
        )
    }

    private func signal(_ kind: ListeningSignal.Kind, show: String, episode: String, daysAgo: Double = 1) -> ListeningSignal {
        ListeningSignal(episodeKey: episode, podcastKey: show, kind: kind, at: now.addingTimeInterval(-daysAgo * day))
    }

    @Test func topicScoresCountOutcomesOfEpisodesWithTheTopic() {
        let history = [
            signal(.finished, show: "a", episode: "a1"),
            signal(.finished, show: "b", episode: "b1"),
            signal(.skipped, show: "c", episode: "c1"),
        ]
        let topics = ["a1": ["Space"], "b1": ["space", "Mars"], "c1": ["Football"]]
        let scores = ranker.topicScores(history: history, topics: topics, now: now)
        let space = try? #require(scores["space"])
        #expect(space?.topic == "Space")
        #expect(space?.shows == 2)
        #expect((space?.affinity ?? 0) > 0)
        #expect((scores["football"]?.affinity ?? 0) < 0)
        #expect(scores["mars"]?.shows == 1)
    }

    @Test func topicListHoldsEpisodesAboutLikedTopicsAcrossShows() {
        let history = [
            signal(.finished, show: "a", episode: "a1"),
            signal(.finished, show: "b", episode: "b1"),
            signal(.skipped, show: "c", episode: "c1"),
            signal(.skipped, show: "d", episode: "d1"),
        ]
        let topics = [
            "a1": ["Space"], "b1": ["Space"], "c1": ["Football"], "d1": ["Football"],
            "new-space": ["Space"], "new-football": ["Football"], "new-other": ["Cooking"],
        ]
        let list = ranker.topicList(
            candidates: [
                episode("new-space", show: "x"), episode("new-football", show: "y"), episode("new-other", show: "z"),
            ],
            history: history, topics: topics, now: now
        )
        #expect(list.map(\.episodeKey) == ["new-space"])
        #expect(list.first?.topic == "Space")
        #expect(list.first?.kind == .topic)
    }

    @Test func aTopicFromOneShowOnlyIsNotLiked() {
        // Just a favourite show by another name.
        let history = [
            signal(.finished, show: "a", episode: "a1"),
            signal(.finished, show: "a", episode: "a2"),
        ]
        let topics = ["a1": ["Space"], "a2": ["Space"], "new": ["Space"]]
        let list = ranker.topicList(candidates: [episode("new", show: "b")], history: history, topics: topics, now: now)
        #expect(list.isEmpty)
    }

    @Test func topicListKeepsAtMostTwoPerShowAndLeavesOutStartedAndDone() {
        let history = [
            signal(.finished, show: "a", episode: "a1"),
            signal(.finished, show: "b", episode: "b1"),
            signal(.skipped, show: "x", episode: "x-done"),
        ]
        var topics = ["a1": ["Space"], "b1": ["Space"]]
        for key in ["x1", "x2", "x3", "x-done", "x-started"] { topics[key] = ["Space"] }
        let list = ranker.topicList(
            candidates: [
                episode("x1", show: "x", daysOld: 1), episode("x2", show: "x", daysOld: 2),
                episode("x3", show: "x", daysOld: 3), episode("x-done", show: "x"),
                episode("x-started", show: "x", position: 60),
            ],
            history: history, topics: topics, now: now
        )
        #expect(list.map(\.episodeKey) == ["x1", "x2"])
    }

    @Test func suggestionsAreShowsNotHeardLatelyNewestEpisodeEach() {
        let history = [signal(.started, show: "a", episode: "a1", daysAgo: 1)]
        let list = ranker.suggestionList(
            candidates: [
                episode("a2", show: "a"),
                episode("b-old", show: "b", daysOld: 5), episode("b-new", show: "b", daysOld: 1),
                episode("c1", show: "c"),
            ],
            history: history, now: now
        )
        #expect(Set(list.map(\.episodeKey)) == ["b-new", "c1"])
        #expect(list.allSatisfy { $0.kind == .newShow })
    }

    @Test func suggestionsSayWhenAShowWasLastHeard() {
        var history = [signal(.finished, show: "old", episode: "old1", daysAgo: 40)]
        // Ten later plays of another show push "old" out of the lookback.
        for index in 0..<10 { history.append(signal(.started, show: "a", episode: "a\(index)", daysAgo: Double(30 - index))) }
        let list = ranker.suggestionList(candidates: [episode("old2", show: "old")], history: history, now: now)
        #expect(list.first?.kind == .notHeardLately)
        #expect(list.first?.lastHeard == now.addingTimeInterval(-40 * day))
    }

    @Test func suggestionsStayPutWithinADay() {
        let candidates = (0..<8).map { episode("e\($0)", show: "s\($0)") }
        let first = ranker.suggestionList(candidates: candidates, history: [], now: now)
        let later = ranker.suggestionList(candidates: candidates, history: [], now: now.addingTimeInterval(3600))
        #expect(first.map(\.episodeKey) == later.map(\.episodeKey))
    }

    @Test func replayChecksWhetherTheListsHeldWhatWasPicked() {
        let published = now.addingTimeInterval(-10 * day)
        let episodes = ["a": "a1", "b": "b1", "x": "x1"].map { show, key in
            QueueReplay.Episode(key: key, podcastKey: show, publishedAt: published, firstSeenAt: published)
        }
        func at(_ daysAgo: Double) -> Date { now.addingTimeInterval(-daysAgo * day) }
        let history = [
            ListeningSignal(episodeKey: "a1", podcastKey: "a", kind: .started, at: at(5), origin: .chosen),
            ListeningSignal(episodeKey: "a1", podcastKey: "a", kind: .finished, at: at(4.9)),
            ListeningSignal(episodeKey: "b1", podcastKey: "b", kind: .started, at: at(4), origin: .chosen),
            ListeningSignal(episodeKey: "b1", podcastKey: "b", kind: .finished, at: at(3.9)),
            ListeningSignal(episodeKey: "x1", podcastKey: "x", kind: .started, at: at(3), origin: .chosen),
        ]
        let topics = ["a1": ["Space"], "b1": ["Space"], "x1": ["Space"]]
        let result = QueueReplay(ranker: ranker).runLists(episodes: episodes, history: history, topics: topics)
        #expect(result.plays == 3)
        // Only x1: before it, Space was liked from two shows.
        #expect(result.inTopics == 1)
        #expect(result.topicsShown == 1)
    }
}
