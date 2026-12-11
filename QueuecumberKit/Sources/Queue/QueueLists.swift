// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// An entry in one of the lists beside the queue: Topics and Suggestions
/// (see "Topics and Suggestions" in ARCHITECTURE.md). Unlike the queue,
/// these lists aren't stored and don't drive downloads or autoplay.
public struct ListPick: Equatable, Sendable {
    public enum Kind: Equatable, Sendable {
        /// About a topic you like (`topic`).
        case topic
        /// From a show you haven't heard lately (`lastHeard`).
        case notHeardLately
        /// From a show you haven't started an episode of yet.
        case newShow
    }

    public var episodeKey: String
    public var podcastKey: String
    public var kind: Kind
    public var score: Double
    /// For `.topic`: the liked topic that put it here.
    public var topic: String?
    /// For `.notHeardLately`: when the show was last heard.
    public var lastHeard: Date?
}

/// What listening says about one topic.
public struct TopicScore: Equatable, Sendable {
    /// The topic as first spelled.
    public var topic: String
    /// The share of good outcomes, smoothed like a show's, in -1..<1.
    public var affinity: Double
    /// Faded good and bad outcomes of episodes with the topic.
    public var positive: Double
    public var negative: Double
    /// Shows the outcomes came from.
    public var shows: Int
}

extension QueueRanker {
    /// Per topic (by `topicKey`): the outcomes of episodes that have it,
    /// counted like a show's (`fadedWeight`), and the smoothed share of good
    /// ones.
    public func topicScores(history: [ListeningSignal], topics: [String: [String]], now: Date) -> [String: TopicScore] {
        var positive: [String: Double] = [:]
        var negative: [String: Double] = [:]
        var shows: [String: Set<String>] = [:]
        var spelling: [String: String] = [:]
        for signal in history {
            guard let episodeTopics = topics[signal.episodeKey], !episodeTopics.isEmpty else { continue }
            let faded = fadedWeight(of: signal, now: now)
            guard faded != 0 else { continue }
            for topic in Set(episodeTopics.map(Self.topicKey)) {
                if faded > 0 { positive[topic, default: 0] += faded } else { negative[topic, default: 0] -= faded }
                shows[topic, default: []].insert(signal.podcastKey)
            }
            for topic in episodeTopics where spelling[Self.topicKey(topic)] == nil {
                spelling[Self.topicKey(topic)] = topic
            }
        }
        let prior = max(priorStrength, 0.000_1)
        var result: [String: TopicScore] = [:]
        for (key, showSet) in shows {
            let good = positive[key] ?? 0, bad = negative[key] ?? 0
            let rate = (good + prior / 2) / (good + bad + prior)
            result[key] = TopicScore(
                topic: spelling[key] ?? key, affinity: 2 * rate - 1,
                positive: good, negative: bad, shows: showSet.count
            )
        }
        return result
    }

    /// How topics are compared: case and surrounding space don't matter.
    public static func topicKey(_ topic: String) -> String {
        topic.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    /// The Topics list: episodes about topics you like, across shows. A
    /// topic counts as liked once its outcomes lean good, it has at least
    /// `topicMinimumEvidence` of them, and they come from at least
    /// `topicMinimumShows` shows (so it isn't just a favourite show by
    /// another name). Each episode scores by its best liked topic, with a
    /// little for being new; at most `perShow` episodes of one show.
    public func topicList(
        candidates: [QueueCandidate],
        history: [ListeningSignal],
        topics: [String: [String]],
        now: Date,
        limit: Int = 30,
        perShow: Int = 2
    ) -> [ListPick] {
        let scores = topicScores(history: history, topics: topics, now: now)
        let liked = scores.filter { _, score in
            score.affinity > 0
                && score.positive + score.negative >= topicMinimumEvidence
                && score.shows >= topicMinimumShows
        }
        guard !liked.isEmpty else { return [] }
        let excluded = doneWith(history)

        var picks: [ListPick] = []
        for candidate in candidates
        where !candidate.completed && candidate.position == 0 && !excluded.contains(candidate.episodeKey) {
            var best: TopicScore?
            for topic in topics[candidate.episodeKey] ?? [] {
                guard let score = liked[Self.topicKey(topic)] else { continue }
                if best == nil || score.affinity > best!.affinity { best = score }
            }
            guard let best else { continue }
            let age = max(0, now.timeIntervalSince(candidate.date))
            let freshness = pow(0.5, age / freshnessHalfLife)
            picks.append(ListPick(
                episodeKey: candidate.episodeKey, podcastKey: candidate.podcastKey, kind: .topic,
                score: best.affinity + 0.25 * freshness, topic: best.topic, lastHeard: nil
            ))
        }
        picks.sort { $0.score != $1.score ? $0.score > $1.score : $0.episodeKey < $1.episodeKey }
        var perShowCount: [String: Int] = [:]
        return Array(picks.filter { pick in
            perShowCount[pick.podcastKey, default: 0] += 1
            return perShowCount[pick.podcastKey]! <= max(1, perShow)
        }.prefix(limit))
    }

    /// The Suggestions list: the newest episode of each show you haven't
    /// started an episode of in your last `explorationLookback` plays,
    /// ordered as the exploration slot picks (`exploration`): shows with
    /// little history get a fair chance, shows you keep skipping fade out.
    /// Stays put within a day.
    public func suggestionList(
        candidates: [QueueCandidate],
        history: [ListeningSignal],
        now: Date,
        limit: Int = 20
    ) -> [ListPick] {
        let excluded = doneWith(history)
        var recentShows = Set<String>()
        var recentEpisodes = Set<String>()
        var lastHeard: [String: Date] = [:]
        for signal in history.sorted(by: { $0.at > $1.at }) where signal.kind == .started || signal.kind == .finished {
            if lastHeard[signal.podcastKey] == nil { lastHeard[signal.podcastKey] = signal.at }
            if signal.kind == .started, recentEpisodes.count < explorationLookback,
               recentEpisodes.insert(signal.episodeKey).inserted {
                recentShows.insert(signal.podcastKey)
            }
        }

        var newest: [String: QueueCandidate] = [:]
        for candidate in candidates
        where !candidate.completed && candidate.position == 0 && !excluded.contains(candidate.episodeKey)
            && !recentShows.contains(candidate.podcastKey) {
            if let known = newest[candidate.podcastKey], known.date >= candidate.date { continue }
            newest[candidate.podcastKey] = candidate
        }

        let evidence = showEvidence(history, now: now)
        let day = Int((now.timeIntervalSince1970 / 86_400).rounded(.down))
        var picks: [ListPick] = newest.values.map { candidate in
            let show = candidate.podcastKey
            let score: Double
            switch exploration {
            case .longestUnheard:
                score = -(lastHeard[show] ?? .distantPast).timeIntervalSinceReferenceDate
            case .sampled:
                let seen = evidence[show] ?? ShowEvidence()
                var generator = SeededGenerator(seed: "\(day)|\(show)")
                score = generator.nextBeta(
                    alpha: seen.positive + priorStrength / 2,
                    beta: seen.negative + priorStrength / 2
                )
            }
            return ListPick(
                episodeKey: candidate.episodeKey, podcastKey: show,
                kind: lastHeard[show] == nil ? .newShow : .notHeardLately,
                score: score, topic: nil, lastHeard: lastHeard[show]
            )
        }
        picks.sort { $0.score != $1.score ? $0.score > $1.score : $0.episodeKey < $1.episodeKey }
        return Array(picks.prefix(limit))
    }

    /// Episodes finished, skipped or taken out of the queue.
    func doneWith(_ history: [ListeningSignal]) -> Set<String> {
        var excluded = Set<String>()
        for signal in history where [.finished, .skipped, .removedFromQueue, .dismissed].contains(signal.kind) {
            excluded.insert(signal.episodeKey)
        }
        return excluded
    }
}
