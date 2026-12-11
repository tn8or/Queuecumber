// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
@testable import Queue
import Testing

struct QueueRankerTests {
    private let now = Date(timeIntervalSince1970: 1_796_191_200)
    private let day: TimeInterval = 86_400
    private let ranker = QueueRanker()

    private func episode(_ key: String, show: String, daysOld: Double, position: TimeInterval = 0, completed: Bool = false) -> QueueCandidate {
        QueueCandidate(
            episodeKey: key,
            podcastKey: show,
            publishedAt: now.addingTimeInterval(-daysOld * day),
            firstSeenAt: now,
            position: position,
            completed: completed
        )
    }

    private func signal(
        _ kind: ListeningSignal.Kind, show: String, episode: String = "old", daysAgo: Double = 1,
        heard: Double? = nil, explored: Bool = false
    ) -> ListeningSignal {
        ListeningSignal(
            episodeKey: episode, podcastKey: show, kind: kind, at: now.addingTimeInterval(-daysAgo * day),
            fractionHeard: heard, explored: explored
        )
    }

    private func keys(_ entries: [RankedEntry]) -> [String] { entries.map(\.episodeKey) }

    @Test func newerEpisodesRankHigherWithoutHistory() {
        let queue = ranker.rank(
            candidates: [episode("old", show: "a", daysOld: 10), episode("new", show: "b", daysOld: 1)],
            history: [],
            now: now
        )
        #expect(keys(queue) == ["new", "old"])
        #expect(queue.allSatisfy { $0.reason == .new })
    }

    @Test func showsYouFinishBeatShowsYouSkip() {
        var history: [ListeningSignal] = []
        for index in 0..<6 {
            history.append(signal(.finished, show: "liked", episode: "l\(index)"))
            history.append(signal(.skipped, show: "skipped", episode: "s\(index)"))
        }
        let queue = ranker.rank(
            candidates: [episode("fromSkipped", show: "skipped", daysOld: 0), episode("fromLiked", show: "liked", daysOld: 3)],
            history: history,
            now: now
        )
        #expect(keys(queue) == ["fromLiked", "fromSkipped"])
        #expect(queue.first?.reason == .favouriteShow)
    }

    @Test func skipThisEpisodeLeavesItOutAndHurtsTheShowALittle() {
        let history = (0..<5).map { signal(.dismissed, show: "a", episode: "a\($0)") }
        let queue = ranker.rank(
            candidates: [episode("a0", show: "a", daysOld: 1), episode("a9", show: "a", daysOld: 1)],
            history: history,
            now: now
        )
        #expect(keys(queue) == ["a9"])
        let dismissed = ranker.showAffinity(history, now: now)["a"] ?? 0
        let skipped = ranker.showAffinity((0..<5).map { signal(.skipped, show: "a", episode: "a\($0)") }, now: now)["a"] ?? 0
        #expect(dismissed < 0)
        #expect(skipped < dismissed)
    }

    @Test func skippingPastHalfwayIsNeutral() {
        let late = ranker.showAffinity([signal(.skipped, show: "a", heard: 0.6), signal(.dismissed, show: "b", heard: 0.8)], now: now)
        #expect(late["a"] == nil)
        #expect(late["b"] == nil)
        let early = ranker.showAffinity([signal(.skipped, show: "a", heard: 0.2)], now: now)
        #expect((early["a"] ?? 0) < 0)
    }

    @Test func switchingToAnotherEpisodeIsNeutral() {
        let history = [signal(.started, show: "a", episode: "a0"), signal(.switched, show: "a", episode: "a0", heard: 0.1)]
        #expect(ranker.showAffinity(history, now: now)["a"] == nil)
        // It stays in the queue.
        let queue = ranker.rank(candidates: [episode("a0", show: "a", daysOld: 1, position: 300)], history: history, now: now)
        #expect(keys(queue) == ["a0"])
    }

    @Test func skippingTheExplorationPickCountsHalf() {
        let normal = ranker.showAffinity([signal(.skipped, show: "a")], now: now)["a"] ?? 0
        let explored = ranker.showAffinity([signal(.skipped, show: "a", explored: true)], now: now)["a"] ?? 0
        #expect(explored < 0)
        #expect(explored > normal)
        let v1 = QueueRanker.v1.showAffinity([signal(.skipped, show: "a", explored: true)], now: now)["a"] ?? 0
        #expect(abs(v1 - tanh(-0.5 * pow(0.5, day / ranker.affinityHalfLife) / 3)) < 1e-9)
    }

    @Test func startingTheExplorationPickAndSkippingItCountsAgainstTheShow() {
        // From the 5th place in Up Next: "chosen" by position, but the queue
        // suggested it, so it mustn't cancel out the (half) skip.
        let started = ListeningSignal(
            episodeKey: "a0", podcastKey: "a", kind: .started, at: now.addingTimeInterval(-day),
            explored: true, origin: .chosen
        )
        let history = [started, signal(.skipped, show: "a", episode: "a0", heard: 0.1, explored: true)]
        #expect((ranker.showAffinity(history, now: now)["a"] ?? 0) < 0)
        #expect(ranker.showAffinity([started], now: now)["a"] == nil)
    }

    /// Six favourite-show episodes and one from a show not heard lately.
    private func explorationSetup() -> (candidates: [QueueCandidate], history: [ListeningSignal]) {
        var history: [ListeningSignal] = []
        for index in 0..<10 {
            history.append(signal(.started, show: "fav", episode: "f\(index)", daysAgo: 2))
            history.append(signal(.finished, show: "fav", episode: "f\(index)", daysAgo: 2))
        }
        var candidates = (0..<6).map { episode("fav\($0)", show: "fav", daysOld: Double($0)) }
        candidates.append(episode("other", show: "other", daysOld: 9))
        return (candidates, history)
    }

    @Test func fifthPlaceGoesToAShowNotHeardLately() {
        let (candidates, history) = explorationSetup()
        let queue = ranker.rank(candidates: candidates, history: history, now: now)
        #expect(keys(queue).prefix(5) == ["fav0", "fav1", "fav2", "fav3", "other"])
        #expect(queue[4].reason == .explore)
    }

    @Test func noExplorationNeededWhenTheTopAlreadyHasSomethingDifferent() {
        var (candidates, history) = explorationSetup()
        // Started, so it's near the top; its show wasn't heard lately.
        candidates.append(episode("fresh", show: "new", daysOld: 0, position: 300))
        history.append(signal(.finished, show: "new", episode: "n0", daysAgo: 200))
        let queue = ranker.rank(candidates: candidates, history: history, now: now)
        #expect(!queue.contains { $0.reason == .explore })
    }

    @Test func v1ExplorationPicksTheShowHeardLongestAgo() {
        var (candidates, history) = explorationSetup()
        candidates.append(episode("recentish", show: "b", daysOld: 9))
        history.append(signal(.started, show: "b", episode: "b0", daysAgo: 30))
        history.append(signal(.started, show: "other", episode: "o0", daysAgo: 60))
        let queue = QueueRanker.v1.rank(candidates: candidates, history: history, now: now)
        #expect(queue[4].episodeKey == "other")
    }

    @Test func sampledExplorationStaysPutWithinADay() {
        var (candidates, history) = explorationSetup()
        for show in ["b", "c", "d"] { candidates.append(episode("\(show)-new", show: show, daysOld: 9)) }
        history.append(signal(.started, show: "b", episode: "b0", daysAgo: 30))
        let morning = ranker.rank(candidates: candidates, history: history, now: now)
        let later = ranker.rank(candidates: candidates, history: history, now: now.addingTimeInterval(3600))
        #expect(morning[4].reason == .explore)
        #expect(morning[4].episodeKey == later[4].episodeKey)
    }

    @Test func sampledExplorationFavoursShowsYouLikeOverShowsYouSkip() {
        var (candidates, history) = explorationSetup()
        candidates.append(episode("liked-new", show: "liked", daysOld: 9))
        candidates.append(episode("skipped-new", show: "skipped", daysOld: 9))
        // Both last heard long ago, so not "heard lately".
        for index in 0..<8 {
            history.append(signal(.finished, show: "liked", episode: "l\(index)", daysAgo: 40))
            history.append(signal(.skipped, show: "skipped", episode: "s\(index)", daysAgo: 40))
        }
        var picks: [String: Int] = [:]
        for offset in 0..<40 {
            let queue = ranker.rank(candidates: candidates, history: history, now: now.addingTimeInterval(Double(offset) * day))
            if let pick = queue.first(where: { $0.reason == .explore }) { picks[pick.episodeKey, default: 0] += 1 }
        }
        // Some days "liked" makes the top 5 on its own and nothing is explored.
        let explored = picks.values.reduce(0, +)
        #expect(explored >= 20)
        #expect(picks["liked-new", default: 0] * 3 >= explored * 2)
        #expect(picks["skipped-new", default: 0] <= 4)
    }

    @Test func aShortTrackRecordIsJudgedGently() {
        // 3 out of 3 finished against 12 finished and 12 skipped.
        var history = (0..<3).map { signal(.finished, show: "few", episode: "f\($0)") }
        for index in 0..<12 {
            history.append(signal(.finished, show: "mixed", episode: "m\(index)"))
            history.append(signal(.skipped, show: "mixed", episode: "s\(index)"))
        }
        let affinity = ranker.showAffinity(history, now: now)
        #expect(affinity["few"]! > affinity["mixed"]!)
        #expect(affinity["few"]! > 0 && affinity["few"]! < 0.7)
        #expect(abs(affinity["mixed"]!) < 1e-9)
    }

    @Test func pickingAnEpisodeOverTheQueueCountsForTheShow() {
        let chosen = ListeningSignal(
            episodeKey: "a0", podcastKey: "a", kind: .started, at: now.addingTimeInterval(-day), origin: .chosen
        )
        let fromTop = ListeningSignal(
            episodeKey: "b0", podcastKey: "b", kind: .started, at: now.addingTimeInterval(-day), origin: .queueTop
        )
        let affinity = ranker.showAffinity([chosen, fromTop], now: now)
        #expect((affinity["a"] ?? 0) > 0)
        #expect(affinity["b"] == nil)
        #expect(QueueRanker.v1.showAffinity([chosen], now: now)["a"] == nil)
    }

    private func start(_ show: String, episode: String, daysAfterRelease: Double, released: Double) -> ListeningSignal {
        ListeningSignal(
            episodeKey: episode, podcastKey: show, kind: .started,
            at: now.addingTimeInterval(-(released - daysAfterRelease) * day),
            publishedAt: now.addingTimeInterval(-released * day)
        )
    }

    @Test func listenLagTellsNewsFromBackCatalogue() {
        var history: [ListeningSignal] = []
        for index in 0..<4 {
            history.append(start("news", episode: "n\(index)", daysAfterRelease: 0.2, released: Double(10 + index)))
            history.append(start("archive", episode: "a\(index)", daysAfterRelease: 40, released: Double(60 + index)))
        }
        history.append(start("few", episode: "f0", daysAfterRelease: 0.1, released: 5))
        let lag = ranker.listenLag(history)
        #expect(lag["few"] == nil)
        #expect(ranker.freshnessHalfLife(for: "news", daily: [], lag: lag) == ranker.dailyFreshnessHalfLife)
        #expect(ranker.freshnessHalfLife(for: "archive", daily: ["archive"], lag: lag) == ranker.archiveFreshnessHalfLife)
        #expect(ranker.freshnessHalfLife(for: "few", daily: [], lag: lag) == ranker.freshnessHalfLife)
    }

    @Test func explorationComesAfterPinnedShows() {
        let (candidates, history) = explorationSetup()
        let pinned = candidates + (0..<6).map { episode("p\($0)", show: "pin", daysOld: 20) }
        let queue = ranker.rank(candidates: pinned, history: history, pinnedShows: ["pin"], now: now)
        #expect(keys(queue).prefix(6).allSatisfy { $0.hasPrefix("p") })
        #expect(queue[6].reason == .explore)
    }

    @Test func oldHistoryFades() {
        let fresh = ranker.showAffinity([signal(.finished, show: "a", daysAgo: 1)], now: now)["a"] ?? 0
        let stale = ranker.showAffinity([signal(.finished, show: "a", daysAgo: 120)], now: now)["a"] ?? 0
        #expect(stale < fresh / 2)
    }

    @Test func startedEpisodesComeFirst() {
        let queue = ranker.rank(
            candidates: [episode("new", show: "a", daysOld: 0), episode("halfway", show: "b", daysOld: 20, position: 600)],
            history: [],
            now: now
        )
        #expect(keys(queue) == ["halfway", "new"])
        #expect(queue.first?.reason == .inProgress)
    }

    @Test func playedSkippedAndRemovedEpisodesAreLeftOut() {
        let queue = ranker.rank(
            candidates: [
                episode("done", show: "a", daysOld: 0, completed: true),
                episode("skipped", show: "a", daysOld: 0),
                episode("removed", show: "a", daysOld: 0),
                episode("kept", show: "a", daysOld: 0),
            ],
            history: [
                signal(.skipped, show: "a", episode: "skipped"),
                signal(.removedFromQueue, show: "a", episode: "removed"),
            ],
            now: now
        )
        #expect(keys(queue) == ["kept"])
    }

    @Test func pinnedShowsGoFirst() {
        let queue = ranker.rank(
            candidates: [episode("started", show: "a", daysOld: 0, position: 60), episode("pinned", show: "p", daysOld: 30)],
            history: [],
            pinnedShows: ["p"],
            now: now
        )
        #expect(keys(queue) == ["pinned", "started"])
        #expect(queue.first?.reason == .pinnedShow)
    }

    @Test func manualPlacementsStayPut() {
        let queue = ranker.rank(
            candidates: [
                episode("one", show: "a", daysOld: 0),
                episode("two", show: "a", daysOld: 1),
                episode("three", show: "a", daysOld: 2),
                episode("mine", show: "b", daysOld: 100),
            ],
            history: [signal(.removedFromQueue, show: "b", episode: "mine")],
            manual: [ManualPlacement(episodeKey: "mine", position: 1)],
            now: now
        )
        #expect(keys(queue) == ["one", "mine", "two", "three"])
        #expect(queue[1].reason == .manual)
    }

    @Test func manualPlacementBeyondTheEndIsAppended() {
        let queue = ranker.rank(
            candidates: [episode("one", show: "a", daysOld: 0)],
            history: [],
            manual: [ManualPlacement(episodeKey: "mine", position: 40)],
            now: now
        )
        #expect(keys(queue) == ["one", "mine"])
    }

    @Test func dailyShowsFadeFaster() {
        let daily = (0..<5).map { episode("news\($0)", show: "news", daysOld: Double($0) + 3) }
        let weekly = [episode("weekly", show: "mag", daysOld: 3)]
        #expect(ranker.dailyShows(daily + weekly) == ["news"])
        let queue = ranker.rank(candidates: daily + weekly, history: [], now: now)
        #expect(queue.first?.episodeKey == "weekly")
    }

    @Test func queueIsCapped() {
        var settings = QueueRanker()
        settings.maxLength = 3
        let candidates = (0..<10).map { episode("e\($0)", show: "a", daysOld: Double($0)) }
        let queue = settings.rank(
            candidates: candidates,
            history: [],
            manual: [ManualPlacement(episodeKey: "mine", position: 1)],
            now: now
        )
        #expect(keys(queue) == ["e0", "mine", "e1"])
    }

    @Test func cappingNeverMovesAManualEntry() {
        var settings = QueueRanker()
        settings.maxLength = 3
        let candidates = (0..<10).map { episode("e\($0)", show: "a", daysOld: Double($0)) }
        let queue = settings.rank(
            candidates: candidates,
            history: [],
            manual: [ManualPlacement(episodeKey: "mine", position: 5), ManualPlacement(episodeKey: "also", position: 2)],
            now: now
        )
        #expect(keys(queue) == ["e0", "e1", "also", "e2", "e3", "mine"])
        #expect(queue.firstIndex { $0.episodeKey == "mine" } == 5)
        #expect(queue.firstIndex { $0.episodeKey == "also" } == 2)
    }

    @Test func undatedEpisodesUseFirstSeen() {
        let undated = QueueCandidate(episodeKey: "undated", podcastKey: "a", publishedAt: nil, firstSeenAt: now)
        let queue = ranker.rank(candidates: [episode("old", show: "b", daysOld: 5), undated], history: [], now: now)
        #expect(keys(queue) == ["undated", "old"])
    }
}
