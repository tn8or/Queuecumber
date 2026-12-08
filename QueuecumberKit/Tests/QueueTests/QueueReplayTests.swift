// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
@testable import Queue
import Testing

struct QueueReplayTests {
    private let start = Date(timeIntervalSince1970: 1_796_191_200)
    private let day: TimeInterval = 86_400

    private func episode(_ key: String, show: String, day number: Double) -> QueueReplay.Episode {
        let date = start.addingTimeInterval(number * day)
        return QueueReplay.Episode(key: key, podcastKey: show, publishedAt: date, firstSeenAt: date)
    }

    private func signal(
        _ kind: ListeningSignal.Kind, _ key: String, show: String, day number: Double,
        origin: ListeningSignal.Origin = .unknown, heard: Double? = nil
    ) -> ListeningSignal {
        ListeningSignal(
            episodeKey: key, podcastKey: show, kind: kind, at: start.addingTimeInterval(number * day),
            fractionHeard: heard, origin: origin
        )
    }

    @Test func findsWhereEachStartedEpisodeWasInTheQueue() {
        let episodes = [
            episode("a1", show: "a", day: 0),
            episode("b1", show: "b", day: 1),
            episode("c1", show: "c", day: 5),
        ]
        let history = [
            // Day 2: b1 is newest, so first; a1 second.
            signal(.started, "a1", show: "a", day: 2, origin: .chosen),
            signal(.finished, "a1", show: "a", day: 2.1),
            // Day 3: only b1 is left.
            signal(.started, "b1", show: "b", day: 3, origin: .queueTop),
            signal(.skipped, "b1", show: "b", day: 3.01, heard: 0.1),
            // Moved on by itself: not counted.
            signal(.started, "c1", show: "c", day: 6, origin: .automatic),
        ]
        let result = QueueReplay(ranker: QueueRanker()).run(episodes: episodes, history: history)
        #expect(result.plays == 2)
        #expect(result.first == 1)
        #expect(result.topFive == 2)
        #expect(result.missing == 0)
        #expect(abs(result.meanReciprocalRank - 0.75) < 1e-9)
        #expect(result.topSkips == 1)
    }

    @Test func episodesNotOutYetOrAlreadyFinishedAreNotCandidates() {
        let episodes = [episode("old", show: "a", day: 0), episode("later", show: "a", day: 10)]
        let history = [
            signal(.finished, "old", show: "a", day: 1),
            signal(.started, "old", show: "a", day: 5),
        ]
        let replay = QueueReplay(ranker: QueueRanker())
        #expect(replay.rebuild(episodes: episodes, history: Array(history.prefix(1)), at: start.addingTimeInterval(5 * day)).isEmpty)
        #expect(replay.run(episodes: episodes, history: history).missing == 1)
    }

    @Test func eachEpisodeCountsOnce() {
        let episodes = [episode("a1", show: "a", day: 0)]
        let history = [
            signal(.started, "a1", show: "a", day: 1),
            signal(.switched, "a1", show: "a", day: 1.1),
            signal(.started, "a1", show: "a", day: 2),
        ]
        #expect(QueueReplay(ranker: QueueRanker()).run(episodes: episodes, history: history).plays == 1)
    }
}
