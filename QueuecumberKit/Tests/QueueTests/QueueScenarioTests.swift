// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
@testable import Queue
import Testing

/// Weeks of made-up listening, played through the ranking day by day: shows
/// that publish on their own schedules, and a listener who treats each show
/// one way (finishes it, skips it early, swipes it away, ...). Checks each
/// rule of the ranking on that history and the behaviour as a whole, without
/// real time in the car. Deterministic: the listener follows fixed rules and
/// the ranking's exploration draw is seeded by the day.
struct QueueScenarioTests {
    static let start = Date(timeIntervalSince1970: 1_796_191_200)
    static let day: TimeInterval = 86_400
    static let hour: TimeInterval = 3_600
    static let minute: TimeInterval = 60

    /// How the listener treats a show's episodes.
    enum Taste: Equatable {
        /// Plays them to the end.
        case finishes
        /// Starts them and skips in the first minutes.
        case skipsEarly
        /// Starts them and skips the last part (the outro).
        case skipsLate
        /// "Skip This Episode" in Up Next, without playing.
        case dismisses
        /// "Less From This Show" in Up Next.
        case lessFromShow
        /// Starts one, switches to something else, finishes it next time.
        case switches
    }

    struct Show {
        var key: String
        var everyDays: Double
        var taste: Taste
    }

    static let shows: [Show] = [
        Show(key: "daily-favourite", everyDays: 1, taste: .finishes),
        Show(key: "weekly-favourite", everyDays: 3, taste: .finishes),
        Show(key: "news-outro", everyDays: 1, taste: .skipsLate),
        Show(key: "serial", everyDays: 4, taste: .switches),
        Show(key: "rarely-out", everyDays: 12, taste: .finishes),
        Show(key: "boring", everyDays: 2, taste: .skipsEarly),
        Show(key: "swiped", everyDays: 2, taste: .dismisses),
        Show(key: "unwanted", everyDays: 4, taste: .lessFromShow),
    ]

    static func isRejected(_ taste: Taste) -> Bool {
        let rejected: [Taste] = [.skipsEarly, .dismisses, .lessFromShow]
        return rejected.contains(taste)
    }

    /// One ranking as the listener saw it.
    struct Snapshot {
        var at: Date
        var queue: [RankedEntry]
        /// How many of the history's signals had happened.
        var historyCount: Int
    }

    struct Simulation {
        var ranker: QueueRanker
        var days: Int
        var playsPerDay = 2
        /// On every this-many-th day the listener's first play is the
        /// exploration pick, from the 5th place in Up Next.
        var exploreEvery = 2
        /// On these days of the week the listener moves an episode by hand.
        var movesOn: Set<Int> = [1, 3, 5]
        var perShowLimit = 3
        var window: TimeInterval = 90 * 86_400

        var episodes: [QueueCandidate] = []
        var showOf: [String: String] = [:]
        var tasteOf: [String: Taste] = [:]
        var history: [ListeningSignal] = []
        var snapshots: [Snapshot] = []
        var finished = Set<String>()
        var started = Set<String>()
        /// Snapshot index right after each switch, with the episode left.
        var afterSwitch: [(snapshot: Int, episode: String)] = []
        /// Morning and evening exploration picks of the same day.
        var sameDayPicks: [(morning: String?, evening: String?)] = []
        /// Rejections (early skips, "Skip This Episode", "Less From This
        /// Show") per day.
        var rejectionsByDay: [Int] = []

        init(ranker: QueueRanker, days: Int) {
            self.ranker = ranker
            self.days = days
            // A day past the end, for a look at the queue the morning after.
            let end = QueueScenarioTests.start.addingTimeInterval(Double(days + 1) * QueueScenarioTests.day)
            for (index, show) in QueueScenarioTests.shows.enumerated() {
                tasteOf[show.key] = show.taste
                // A month of back catalogue, staggered through the day.
                var date = QueueScenarioTests.start.addingTimeInterval(-30 * QueueScenarioTests.day + Double(index) * QueueScenarioTests.hour)
                var number = 0
                while date < end {
                    let key = "\(show.key)#\(number)"
                    episodes.append(QueueCandidate(episodeKey: key, podcastKey: show.key, publishedAt: date, firstSeenAt: date))
                    showOf[key] = show.key
                    number += 1
                    date = date.addingTimeInterval(show.everyDays * QueueScenarioTests.day)
                }
            }
        }

        /// The candidates `QueueMaintainer` would hand the ranking: the
        /// newest few unplayed episodes per show from the window, plus
        /// anything started.
        func candidates(at now: Date) -> [QueueCandidate] {
            var byShow: [String: [QueueCandidate]] = [:]
            for episode in episodes where episode.date <= now && !finished.contains(episode.episodeKey) {
                guard started.contains(episode.episodeKey) || now.timeIntervalSince(episode.date) <= window else { continue }
                byShow[episode.podcastKey, default: []].append(episode)
            }
            var result: [QueueCandidate] = []
            for (_, showEpisodes) in byShow {
                let newestFirst = showEpisodes.sorted { $0.date > $1.date }
                for (offset, episode) in newestFirst.enumerated()
                where offset < perShowLimit || started.contains(episode.episodeKey) {
                    var candidate = episode
                    candidate.position = started.contains(episode.episodeKey) ? 60 : 0
                    result.append(candidate)
                }
            }
            return result.sorted { $0.episodeKey < $1.episodeKey }
        }

        func publishedAt(_ key: String) -> Date? {
            episodes.first { $0.episodeKey == key }?.publishedAt
        }

        mutating func add(
            _ kind: ListeningSignal.Kind, _ key: String, at date: Date, heard: Double? = nil,
            explored: Bool = false, origin: ListeningSignal.Origin = .unknown
        ) {
            history.append(ListeningSignal(
                episodeKey: key, podcastKey: showOf[key]!, kind: kind, at: date,
                fractionHeard: heard, explored: explored, origin: origin,
                publishedAt: kind == .started ? publishedAt(key) : nil
            ))
        }

        mutating func rank(at now: Date) -> [RankedEntry] {
            let queue = ranker.rank(candidates: candidates(at: now), history: history, now: now)
            snapshots.append(Snapshot(at: now, queue: queue, historyCount: history.count))
            return queue
        }

        mutating func run() {
            for dayNumber in 0..<days {
                let morning = QueueScenarioTests.start.addingTimeInterval(Double(dayNumber) * QueueScenarioTests.day + 7 * QueueScenarioTests.hour)
                let todays = candidates(at: morning)
                let early = ranker.rank(candidates: todays, history: history, now: morning)
                // 21:00 UTC: still the same day for the exploration draw.
                let late = ranker.rank(candidates: todays, history: history, now: morning.addingTimeInterval(8 * QueueScenarioTests.hour))
                sameDayPicks.append((
                    early.first { $0.reason == .explore }?.episodeKey,
                    late.first { $0.reason == .explore }?.episodeKey
                ))

                var now = morning
                var plays = 0
                var rejections = 0
                var actions = 0
                while plays < playsPerDay, actions < 40 {
                    actions += 1
                    let queue = rank(at: now)
                    guard !queue.isEmpty else { break }
                    var index = 0
                    if plays == 0, dayNumber % exploreEvery == 0, let explore = queue.firstIndex(where: { $0.reason == .explore }) {
                        index = explore
                    } else if plays == 0, dayNumber % 3 == 1, let favourite = queue.indices.dropFirst().first(where: {
                        queue[$0].reason != .explore && tasteOf[showOf[queue[$0].episodeKey]!] == .finishes
                    }) {
                        // Picks a favourite from further down Up Next.
                        index = favourite
                    }
                    let entry = queue[index]
                    let key = entry.episodeKey
                    let explored = entry.reason == .explore
                    let origin: ListeningSignal.Origin = index == 0 ? .queueTop : .chosen
                    switch tasteOf[showOf[key]!]! {
                    case .finishes:
                        add(.started, key, at: now, explored: explored, origin: origin)
                        started.insert(key)
                        now += 40 * QueueScenarioTests.minute
                        add(.finished, key, at: now, heard: 1, explored: explored)
                        finished.insert(key)
                        plays += 1
                    case .skipsEarly:
                        add(.started, key, at: now, explored: explored, origin: origin)
                        started.insert(key)
                        now += 3 * QueueScenarioTests.minute
                        add(.skipped, key, at: now, heard: 0.1, explored: explored)
                        rejections += 1
                        plays += 1
                    case .skipsLate:
                        add(.started, key, at: now, explored: explored, origin: origin)
                        started.insert(key)
                        now += 25 * QueueScenarioTests.minute
                        add(.skipped, key, at: now, heard: 0.85, explored: explored)
                        plays += 1
                    case .dismisses:
                        add(.dismissed, key, at: now, explored: explored)
                        rejections += 1
                    case .lessFromShow:
                        add(.removedFromQueue, key, at: now, explored: explored)
                        rejections += 1
                    case .switches:
                        add(.started, key, at: now, explored: explored, origin: origin)
                        if started.contains(key) {
                            now += 30 * QueueScenarioTests.minute
                            add(.finished, key, at: now, heard: 1, explored: explored)
                            finished.insert(key)
                        } else {
                            started.insert(key)
                            now += 10 * QueueScenarioTests.minute
                            add(.switched, key, at: now, heard: 0.3, explored: explored)
                            afterSwitch.append((snapshots.count, key))
                        }
                        plays += 1
                    }
                    now += 5 * QueueScenarioTests.minute

                    // Now and then the listener moves something by hand:
                    // a favourite up, a boring one down.
                    if plays == 1, movesOn.contains(dayNumber % 7) {
                        let current = ranker.rank(candidates: candidates(at: now), history: history, now: now)
                        if let up = current.first(where: { tasteOf[showOf[$0.episodeKey]!] == .finishes }) {
                            add(.movedUp, up.episodeKey, at: now)
                        }
                        if let down = current.first(where: { showOf[$0.episodeKey] == "boring" }) {
                            add(.movedDown, down.episodeKey, at: now)
                        }
                    }
                }
                rejectionsByDay.append(rejections)
            }
        }

        var end: Date {
            QueueScenarioTests.start.addingTimeInterval(Double(days) * QueueScenarioTests.day)
        }

        /// Shows of the last `lookback` distinct episodes started, as of
        /// `count` signals into the history.
        func recentShows(_ count: Int, lookback: Int) -> Set<String> {
            var shows = Set<String>()
            var seen = Set<String>()
            for signal in history.prefix(count).sorted(by: { $0.at > $1.at }) where signal.kind == .started {
                guard seen.count < lookback else { break }
                if seen.insert(signal.episodeKey).inserted { shows.insert(signal.podcastKey) }
            }
            return shows
        }
    }

    static func simulate(_ ranker: QueueRanker = QueueRanker(), weeks: Int = 8) -> Simulation {
        var simulation = Simulation(ranker: ranker, days: weeks * 7)
        simulation.run()
        return simulation
    }

    /// The approved weights, written out again on their own, so the
    /// ranking's sums can be checked against them.
    static func approvedWeight(_ signal: ListeningSignal) -> Double {
        let early = (signal.fractionHeard ?? 0) < 0.5
        var weight: Double
        switch signal.kind {
        case .finished: weight = 1
        case .skipped: weight = early ? -1 : 0
        case .dismissed: weight = early ? -0.3 : 0
        case .removedFromQueue, .abandoned: weight = -1
        case .movedUp: weight = 0.5
        case .movedDown: weight = -0.5
        case .started: weight = signal.origin == .chosen && !signal.explored ? 0.5 : 0
        case .switched: weight = 0
        }
        if signal.explored, signal.kind == .skipped || signal.kind == .dismissed { weight /= 2 }
        return weight
    }

    // MARK: Each rule

    @Test func everySignalCountsAsApproved() {
        let simulation = Self.simulate()
        let ranker = simulation.ranker
        let history = simulation.history
        let end = simulation.end

        // The history exercises every rule.
        func count(_ include: (ListeningSignal) -> Bool) -> Int { history.filter(include).count }
        #expect(count { $0.kind == .finished } > 20)
        #expect(count { $0.kind == .skipped && ($0.fractionHeard ?? 0) < 0.5 } > 0)
        #expect(count { $0.kind == .skipped && ($0.fractionHeard ?? 0) >= 0.5 } > 0)
        #expect(count { $0.kind == .switched } > 0)
        #expect(count { $0.kind == .dismissed } > 0)
        #expect(count { $0.kind == .removedFromQueue } > 0)
        #expect(count { $0.kind == .movedUp } > 0)
        #expect(count { $0.kind == .movedDown } > 0)
        #expect(count { $0.kind == .started && $0.origin == .chosen && !$0.explored } > 0)
        #expect(count { $0.kind == .started && $0.explored } > 0)
        #expect(count { ($0.kind == .skipped || $0.kind == .dismissed || $0.kind == .removedFromQueue) && $0.explored } > 0)

        var expected: [String: (positive: Double, negative: Double)] = [:]
        for signal in history {
            let weight = Self.approvedWeight(signal) * pow(0.5, end.timeIntervalSince(signal.at) / (60 * Self.day))
            if weight > 0 { expected[signal.podcastKey, default: (positive: 0, negative: 0)].positive += weight }
            if weight < 0 { expected[signal.podcastKey, default: (positive: 0, negative: 0)].negative -= weight }
        }
        let evidence = ranker.showEvidence(history, now: end)
        #expect(Set(evidence.keys) == Set(expected.keys))
        for (show, sums) in expected {
            let seen = evidence[show] ?? QueueRanker.ShowEvidence()
            #expect(abs(seen.positive - sums.positive) < 1e-9, "\(show) positive")
            #expect(abs(seen.negative - sums.negative) < 1e-9, "\(show) negative")
        }
    }

    @Test func showsEndUpWhereTheListenerPutsThem() {
        let simulation = Self.simulate()
        let affinity = simulation.ranker.showAffinity(simulation.history, now: simulation.end)
        func of(_ show: String) -> Double { affinity[show] ?? 0 }
        print("Scenario affinities: " + Self.shows.map { "\($0.key) \(String(format: "%+.2f", of($0.key)))" }.joined(separator: ", "))

        #expect(of("daily-favourite") > 0.8)
        #expect(of("weekly-favourite") > 0.5)
        #expect(of("serial") > 0.5)
        #expect(of("boring") < -0.3)
        #expect(of("swiped") < 0)
        #expect(of("unwanted") < 0)
        // Skipping the outro is no complaint.
        let evidence = simulation.ranker.showEvidence(simulation.history, now: simulation.end)
        #expect(simulation.history.contains { $0.podcastKey == "news-outro" && $0.kind == .skipped })
        #expect((evidence["news-outro"]?.negative ?? 0) == 0)
        #expect(of("news-outro") > of("boring"))
    }

    @Test func episodesThatAreDoneWithNeverComeBack() {
        let simulation = Self.simulate()
        var violations: [String] = []
        var done = Set<String>()
        var consumed = 0
        for snapshot in simulation.snapshots {
            while consumed < snapshot.historyCount {
                let signal = simulation.history[consumed]
                if [.finished, .skipped, .dismissed, .removedFromQueue].contains(signal.kind) { done.insert(signal.episodeKey) }
                consumed += 1
            }
            for entry in snapshot.queue where done.contains(entry.episodeKey) {
                violations.append("\(entry.episodeKey) back at \(snapshot.at)")
            }
        }
        #expect(violations.isEmpty, "\(violations.prefix(5))")
    }

    @Test func aSwitchedEpisodeStaysOnTop() {
        let simulation = Self.simulate()
        #expect(!simulation.afterSwitch.isEmpty)
        for (index, key) in simulation.afterSwitch where index < simulation.snapshots.count {
            let queue = simulation.snapshots[index].queue
            #expect(queue.first?.episodeKey == key)
            #expect(queue.first?.reason == .inProgress)
        }
    }

    @Test func fifthPlaceAlwaysHasSomethingDifferent() {
        let simulation = Self.simulate()
        let ranker = simulation.ranker
        let slot = ranker.explorationSlot
        var violations: [String] = []
        var explored = 0
        for snapshot in simulation.snapshots {
            let queue = snapshot.queue
            let recent = simulation.recentShows(snapshot.historyCount, lookback: ranker.explorationLookback)
            func isDifferent(_ entry: RankedEntry) -> Bool { !recent.contains(simulation.showOf[entry.episodeKey]!) }
            let explorations = queue.indices.filter { queue[$0].reason == .explore }
            if queue.count > slot + 1, queue.contains(where: isDifferent),
               !queue.prefix(slot + 1).contains(where: isDifferent) {
                violations.append("nothing different in the top 5 at \(snapshot.at)")
            }
            if explorations.count > 1 { violations.append("two exploration picks at \(snapshot.at)") }
            guard let index = explorations.first else { continue }
            explored += 1
            let entry = queue[index]
            if index != slot { violations.append("exploration at place \(index + 1) at \(snapshot.at)") }
            if !isDifferent(entry) { violations.append("\(entry.episodeKey) heard lately at \(snapshot.at)") }
            if queue.prefix(slot).contains(where: isDifferent) {
                violations.append("exploration although the top had something different at \(snapshot.at)")
            }
            // Its show's newest episode in the queue.
            let show = simulation.showOf[entry.episodeKey]!
            let dates = queue.filter { simulation.showOf[$0.episodeKey] == show }.compactMap { simulation.publishedAt($0.episodeKey) }
            if simulation.publishedAt(entry.episodeKey) != dates.max() {
                violations.append("\(entry.episodeKey) isn't its show's newest at \(snapshot.at)")
            }
        }
        #expect(explored > 10)
        #expect(violations.isEmpty, "\(violations.prefix(5))")
    }

    @Test func explorationStaysPutWithinADay() {
        let simulation = Self.simulate()
        var compared = 0
        for (index, picks) in simulation.sameDayPicks.enumerated() {
            // Freshness moves during the day, so the top 5 itself may change
            // whether a pick is needed; when both need one, it's the same.
            guard let morning = picks.morning, let evening = picks.evening else { continue }
            compared += 1
            #expect(morning == evening, "day \(index)")
        }
        #expect(compared > 10)
    }

    @Test func pinnedShowsAndHandPlacedEpisodesStillComeFirst() {
        let simulation = Self.simulate()
        let ranker = simulation.ranker
        let now = simulation.end.addingTimeInterval(7 * Self.hour)
        let pinnedShow = "news-outro"
        let queue = ranker.rank(
            candidates: simulation.candidates(at: now), history: simulation.history,
            manual: [ManualPlacement(episodeKey: "by-hand", position: 1)],
            pinnedShows: [pinnedShow], now: now
        )
        // The hand-placed one keeps its place.
        #expect(queue.map(\.episodeKey).firstIndex(of: "by-hand") == 1)
        #expect(queue[1].reason == .manual)
        // Around it: the pinned show first, then the rest, with the
        // exploration pick after the pinned show.
        let ranked = queue.filter { $0.reason != .manual }
        let pinned = ranked.prefix { $0.reason == .pinnedShow }.count
        #expect(pinned > 0)
        #expect(ranked.prefix(pinned).allSatisfy { simulation.showOf[$0.episodeKey] == pinnedShow })
        #expect(!ranked.dropFirst(pinned).contains { simulation.showOf[$0.episodeKey] == pinnedShow })
        if let explore = ranked.firstIndex(where: { $0.reason == .explore }) {
            #expect(explore == max(ranker.explorationSlot, pinned))
        }
    }

    // MARK: As a whole

    /// The same listener with a ranking that learns nothing (every show
    /// stays at 50 %) runs into far more episodes they don't want.
    @Test func learningSparesTheListenerRejections() {
        let learning = Self.simulate()
        var blind = QueueRanker()
        blind.priorStrength = 1e12
        blind.learnsListenLag = false
        let baseline = Self.simulate(blind)
        let v1 = Self.simulate(.v1)

        // After the first two weeks.
        func later(_ simulation: Simulation) -> Int { simulation.rejectionsByDay.dropFirst(14).reduce(0, +) }
        print("Scenario rejections after week 2: current \(later(learning)), v1 \(later(v1)), no learning \(later(baseline))")
        #expect(later(learning) * 2 <= later(baseline))

        // Rejected shows only reach the top of Up Next rarely, once known.
        var topRejected = 0
        var tops = 0
        for snapshot in learning.snapshots where snapshot.at >= Self.start.addingTimeInterval(14 * Self.day) {
            guard let top = snapshot.queue.first else { continue }
            tops += 1
            if Self.isRejected(learning.tasteOf[learning.showOf[top.episodeKey]!]!) { topRejected += 1 }
        }
        print("Scenario: rejected show first in Up Next \(topRejected) of \(tops) times after week 2")
        #expect(topRejected * 5 <= tops)
    }

    /// The replay measure on the synthetic history: prints how the current
    /// ranking and v1 would have done, and checks they replay the same
    /// plays.
    @Test func replayOfTheSyntheticHistory() {
        let simulation = Self.simulate()
        let episodes = simulation.episodes.map {
            QueueReplay.Episode(key: $0.episodeKey, podcastKey: $0.podcastKey, publishedAt: $0.publishedAt, firstSeenAt: $0.firstSeenAt)
        }
        let current = QueueReplay(ranker: QueueRanker()).run(episodes: episodes, history: simulation.history)
        let v1 = QueueReplay(ranker: .v1).run(episodes: episodes, history: simulation.history)
        print("Scenario replay, v1:      \(v1.summary)")
        print("Scenario replay, current: \(current.summary)")
        #expect(current.plays == v1.plays)
        #expect(current.plays > 50)
        #expect(current.topFiveRate > 0.8)
    }
}
