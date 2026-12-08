// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Queue
import Refresh
import Storage
import Testing

private let replayDatabase = ProcessInfo.processInfo.environment["QUEUECUMBER_REPLAY_DB"]

/// Replays a real listening history against the first ranking and the
/// current one, and prints how each did. Off unless
/// `QUEUECUMBER_REPLAY_DB` names a copy of a library.sqlite (see "Measuring
/// the ranking" in docs/ARCHITECTURE.md). That file is private: never
/// commit it.
struct QueueReplayOnLibraryTests {
    @Test(.enabled(if: replayDatabase != nil, "Set QUEUECUMBER_REPLAY_DB to a copy of library.sqlite"))
    func replayRealHistory() throws {
        let library = try Library(path: try #require(replayDatabase))
        let episodes = try library.allEpisodes().map {
            QueueReplay.Episode(key: $0.key, podcastKey: $0.podcastKey, publishedAt: $0.publishedAt, firstSeenAt: $0.firstSeenAt)
        }
        var published: [String: Date] = [:]
        for episode in episodes { if let date = episode.publishedAt { published[episode.key] = date } }
        let history = QueueMaintainer.signals(from: try library.listeningEvents(), publishedDates: published)

        let v1 = QueueReplay(ranker: .v1).run(episodes: episodes, history: history)
        let current = QueueReplay(ranker: QueueRanker()).run(episodes: episodes, history: history)
        print("Queue replay, v1:      \(v1.summary)")
        print("Queue replay, current: \(current.summary)")
        #expect(v1.plays == current.plays)
    }
}
