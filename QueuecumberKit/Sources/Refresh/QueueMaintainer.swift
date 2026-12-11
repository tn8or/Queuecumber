// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Queue
import Storage

/// Rebuilds the queue from the library with `QueueRanker`: after a refresh,
/// and when the listening history changes. Manual placements stay put.
public struct QueueMaintainer: Sendable {
    public var ranker: QueueRanker
    /// Only the newest this many unplayed episodes of a show are candidates,
    /// so subscribing to a show with a long back catalogue doesn't flood the
    /// queue. Started and manually placed episodes always are.
    public var perShowLimit: Int
    /// How far back the listening history counts (it fades anyway).
    public var historyWindow: TimeInterval

    public init(ranker: QueueRanker = QueueRanker(), perShowLimit: Int = 3, historyWindow: TimeInterval = 180 * 86_400) {
        self.ranker = ranker
        self.perShowLimit = max(1, perShowLimit)
        self.historyWindow = historyWindow
    }

    public func rebuild(library: Library, now: Date = Date()) throws {
        try library.updateQueue(historySince: now.addingTimeInterval(-historyWindow), now: now) { inputs in
            order(inputs, now: now)
        }
    }

    /// The ranking itself, separate from the database so it can be tested.
    func order(_ inputs: QueueInputs, now: Date) -> [QueuePick] {
        let candidates = self.candidates(inputs)
        let history = Self.signals(from: inputs.history, publishedDates: inputs.publishedDates)
        // A finished episode leaves the queue even if it was placed by hand.
        let manual = inputs.queue
            .filter { $0.origin == .manual && inputs.playStates[$0.episodeKey]?.completedAt == nil }
            .map { ManualPlacement(episodeKey: $0.episodeKey, position: $0.position) }

        return ranker.rank(candidates: candidates, history: history, manual: manual, now: now)
            .map { QueuePick(episodeKey: $0.episodeKey, reason: $0.reason.rawValue) }
    }

    /// Newest `perShowLimit` per show, plus anything started; not what was
    /// placed by hand.
    func candidates(_ inputs: QueueInputs) -> [QueueCandidate] {
        let manualKeys = Set(inputs.queue.filter { $0.origin == .manual }.map(\.episodeKey))
        let startedKeys = Set(inputs.playStates.values.filter { $0.completedAt == nil && $0.position > 0 }.map(\.episodeKey))

        var byShow: [String: [Episode]] = [:]
        for episode in inputs.candidates where !manualKeys.contains(episode.key) {
            byShow[episode.podcastKey, default: []].append(episode)
        }
        var chosen: [Episode] = []
        for (_, episodes) in byShow {
            let sorted = episodes.sorted { ($0.publishedAt ?? $0.firstSeenAt) > ($1.publishedAt ?? $1.firstSeenAt) }
            chosen += sorted.enumerated()
                .filter { $0.offset < perShowLimit || startedKeys.contains($0.element.key) }
                .map(\.element)
        }

        return chosen.map { episode in
            QueueCandidate(
                episodeKey: episode.key,
                podcastKey: episode.podcastKey,
                publishedAt: episode.publishedAt,
                firstSeenAt: episode.firstSeenAt,
                position: inputs.playStates[episode.key]?.position ?? 0,
                completed: inputs.playStates[episode.key]?.completedAt != nil
            )
        }
    }

    /// The lists beside the queue (see "Topics and Suggestions" in
    /// ARCHITECTURE.md), from the same candidates and history as the queue.
    /// Read-only: nothing is stored.
    public func lists(library: Library, now: Date = Date()) throws -> (topics: [ListPick], suggestions: [ListPick]) {
        let inputs = try library.queueInputs(historySince: now.addingTimeInterval(-historyWindow), now: now)
        let candidates = self.candidates(inputs)
        let history = Self.signals(from: inputs.history, publishedDates: inputs.publishedDates)
        let keys = Set(candidates.map(\.episodeKey)).union(history.map(\.episodeKey))
        let topics = try library.episodeTopics(keys: keys).mapValues(\.topics)
        return (
            ranker.topicList(candidates: candidates, history: history, topics: topics, now: now),
            ranker.suggestionList(candidates: candidates, history: history, now: now)
        )
    }

    /// Listening events as the ranking reads them.
    public static func signals(from events: [ListeningEvent], publishedDates: [String: Date] = [:]) -> [ListeningSignal] {
        // An episode started as the exploration pick stays one: once it has
        // been started, a rebuild gives its queue entry the reason "in
        // progress", so a later skip no longer says "explore" by itself.
        let exploreReason = QueueReason.explore.rawValue
        var firstExploredStart: [String: Date] = [:]
        for event in events where event.kind == .started && event.queueReason == exploreReason {
            firstExploredStart[event.episodeKey] = min(firstExploredStart[event.episodeKey] ?? event.at, event.at)
        }
        return events.compactMap { event -> ListeningSignal? in
            guard let kind = ListeningSignal.Kind(rawValue: event.kind.rawValue) else { return nil }
            var explored = event.queueReason == exploreReason
            if !explored, let since = firstExploredStart[event.episodeKey], event.at >= since {
                explored = true
            }
            return ListeningSignal(
                episodeKey: event.episodeKey, podcastKey: event.podcastKey, kind: kind, at: event.at,
                fractionHeard: event.fractionHeard, explored: explored,
                origin: origin(of: event), publishedAt: publishedDates[event.episodeKey]
            )
        }
    }

    /// How a started episode came to be started. Picking an episode the
    /// queue didn't put first (further down Up Next, from Latest or a
    /// show's page) is a clear "yes" to the show.
    static func origin(of event: ListeningEvent) -> ListeningSignal.Origin {
        guard event.kind == .started, let source = event.source else { return .unknown }
        switch source {
        case .automatic, .remote: return .automatic
        case .other: return .unknown
        case .upNext, .latest, .show, .player, .carPlay:
            return event.queuePosition == 0 ? .queueTop : .chosen
        }
    }
}
