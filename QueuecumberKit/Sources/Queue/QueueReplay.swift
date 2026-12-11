// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Measures a ranking against real listening history: for every episode the
/// user started, rebuild the queue as the ranking would have built it just
/// before, from what was out and what had been heard by then, and see where
/// the episode was. Used to check that a change to the ranking is better
/// than what it replaces, before it ships.
///
/// It can't know what was placed by hand or which shows were pinned back
/// then, so it leaves both out; that's the same for every ranking compared.
public struct QueueReplay: Sendable {
    /// An episode, as the replay needs it.
    public struct Episode: Equatable, Sendable {
        public var key: String
        public var podcastKey: String
        public var publishedAt: Date?
        public var firstSeenAt: Date

        public init(key: String, podcastKey: String, publishedAt: Date?, firstSeenAt: Date) {
            self.key = key
            self.podcastKey = podcastKey
            self.publishedAt = publishedAt
            self.firstSeenAt = firstSeenAt
        }

        var date: Date { publishedAt ?? firstSeenAt }
    }

    public struct Result: Equatable, Sendable {
        /// Episodes started (each counted once, at its first start) other
        /// than by the player moving on by itself.
        public var plays = 0
        /// The started episode was first in the rebuilt queue.
        public var first = 0
        /// It was in the first five.
        public var topFive = 0
        /// It wasn't in the rebuilt queue at all.
        public var missing = 0
        /// Sum of 1 / place (1 for first, 1/2 for second, 0 if missing).
        public var reciprocalRankSum = 0.0
        /// Starts of the first entry in Up Next that were then skipped or
        /// dismissed before most of it was heard.
        public var topSkips = 0

        public var firstRate: Double { plays == 0 ? 0 : Double(first) / Double(plays) }
        public var topFiveRate: Double { plays == 0 ? 0 : Double(topFive) / Double(plays) }
        public var meanReciprocalRank: Double { plays == 0 ? 0 : reciprocalRankSum / Double(plays) }

        public var summary: String {
            func percent(_ value: Double) -> String { String(format: "%.0f %%", value * 100) }
            return "\(plays) plays: first \(percent(firstRate)), top 5 \(percent(topFiveRate)), "
                + "MRR \(String(format: "%.2f", meanReciprocalRank)), not queued \(missing), top skipped \(topSkips)"
        }
    }

    public var ranker: QueueRanker
    /// The same limits as `QueueMaintainer`: newest episodes per show,
    /// how old a candidate may be, and how far back history counts.
    public var perShowLimit: Int
    public var window: TimeInterval
    public var historyWindow: TimeInterval

    public init(
        ranker: QueueRanker, perShowLimit: Int = 3,
        window: TimeInterval = 90 * 86_400, historyWindow: TimeInterval = 180 * 86_400
    ) {
        self.ranker = ranker
        self.perShowLimit = max(1, perShowLimit)
        self.window = window
        self.historyWindow = historyWindow
    }

    /// - Parameter history: every listening signal, in any order.
    public func run(episodes: [Episode], history: [ListeningSignal]) -> Result {
        let history = history.sorted { $0.at < $1.at }
        var result = Result()
        var counted = Set<String>()

        for (index, play) in history.enumerated() where play.kind == .started && play.origin != .automatic {
            guard counted.insert(play.episodeKey).inserted else { continue }
            let before = history[..<index].filter { play.at.timeIntervalSince($0.at) <= historyWindow }
            let queue = rebuild(episodes: episodes, history: Array(before), at: play.at)
            result.plays += 1
            guard let place = queue.firstIndex(of: play.episodeKey) else {
                result.missing += 1
                continue
            }
            if place == 0 { result.first += 1 }
            if place < 5 { result.topFive += 1 }
            result.reciprocalRankSum += 1 / Double(place + 1)
        }

        // How often the queue's first suggestion was a miss: started from
        // the top of Up Next, then skipped early.
        var startedFromTop = Set<String>()
        for signal in history {
            switch signal.kind {
            case .started where signal.origin == .queueTop:
                startedFromTop.insert(signal.episodeKey)
            case .skipped, .dismissed:
                if startedFromTop.remove(signal.episodeKey) != nil, (signal.fractionHeard ?? 0) < ranker.mostlyHeard {
                    result.topSkips += 1
                }
            default:
                break
            }
        }
        return result
    }

    /// The queue as the ranking would have built it at `date`.
    func rebuild(episodes: [Episode], history: [ListeningSignal], at date: Date) -> [String] {
        ranker.rank(candidates: candidates(episodes: episodes, history: history, at: date), history: history, now: date)
            .map(\.episodeKey)
    }

    /// The candidates the queue would have been built from at `date`.
    func candidates(episodes: [Episode], history: [ListeningSignal], at date: Date) -> [QueueCandidate] {
        var finished = Set<String>()
        var started = Set<String>()
        for signal in history {
            if signal.kind == .finished { finished.insert(signal.episodeKey) }
            if signal.kind == .started { started.insert(signal.episodeKey) }
        }
        var byShow: [String: [Episode]] = [:]
        for episode in episodes where episode.date <= date && !finished.contains(episode.key) {
            guard started.contains(episode.key) || date.timeIntervalSince(episode.date) <= window else { continue }
            byShow[episode.podcastKey, default: []].append(episode)
        }
        var candidates: [QueueCandidate] = []
        for (_, showEpisodes) in byShow {
            let newestFirst = showEpisodes.sorted { $0.date > $1.date }
            for (offset, episode) in newestFirst.enumerated() where offset < perShowLimit || started.contains(episode.key) {
                candidates.append(QueueCandidate(
                    episodeKey: episode.key,
                    podcastKey: episode.podcastKey,
                    publishedAt: episode.publishedAt,
                    firstSeenAt: min(episode.firstSeenAt, episode.date),
                    // Only whether it was started matters to the ranking.
                    position: started.contains(episode.key) ? 1 : 0
                ))
            }
        }
        candidates.sort { $0.episodeKey < $1.episodeKey }
        return candidates
    }

    /// How the lists beside the queue would have done.
    public struct ListResult: Equatable, Sendable {
        /// Episodes started from anywhere but the top of Up Next or the
        /// player moving on: the ones the queue's first suggestion missed.
        public var plays = 0
        /// Of those, how many were in the first `depth` of the Topics list.
        public var inTopics = 0
        /// ...and of the Suggestions list.
        public var inSuggestions = 0
        /// Times the Topics list had anything in it.
        public var topicsShown = 0

        public var summary: String {
            "\(plays) picks off the top: in Topics \(inTopics), in Suggestions \(inSuggestions); "
                + "Topics list had entries at \(topicsShown) of them"
        }
    }

    /// For each episode the user picked other than from the top of Up Next,
    /// rebuilds the Topics and Suggestions lists as they would have been
    /// just before, and checks whether it was in the first `depth`.
    public func runLists(
        episodes: [Episode], history: [ListeningSignal], topics: [String: [String]], depth: Int = 10
    ) -> ListResult {
        let history = history.sorted { $0.at < $1.at }
        var result = ListResult()
        var counted = Set<String>()
        for (index, play) in history.enumerated() where play.kind == .started && play.origin == .chosen {
            guard counted.insert(play.episodeKey).inserted else { continue }
            let before = Array(history[..<index].filter { play.at.timeIntervalSince($0.at) <= historyWindow })
            let pool = self.candidates(episodes: episodes, history: before, at: play.at)
            let topicList = ranker.topicList(candidates: pool, history: before, topics: topics, now: play.at)
            let suggestions = ranker.suggestionList(candidates: pool, history: before, now: play.at)
            result.plays += 1
            if !topicList.isEmpty { result.topicsShown += 1 }
            if topicList.prefix(depth).contains(where: { $0.episodeKey == play.episodeKey }) { result.inTopics += 1 }
            if suggestions.prefix(depth).contains(where: { $0.episodeKey == play.episodeKey }) { result.inSuggestions += 1 }
        }
        return result
    }
}
