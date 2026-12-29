// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
@testable import Queue
import Testing

/// The shared Up Next cases (shared-tests/queue), which the Android tests
/// check too: both apps must build the same queue and lists from the same
/// history, and draw the same exploration numbers. The expected results
/// were produced by the Android port (SHARED_TESTS_WRITE=queue); these tests
/// hold it to what this ranking does.
struct SharedQueueTests {
    private static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent() // QueueTests
        .deletingLastPathComponent() // Tests
        .deletingLastPathComponent() // QueuecumberKit
        .deletingLastPathComponent() // repository
        .appendingPathComponent("shared-tests/queue")

    private func json(_ name: String) throws -> [String: Any] {
        let data = try Data(contentsOf: Self.directory.appendingPathComponent(name))
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    private func number(_ value: Any?) -> Double? { (value as? NSNumber)?.doubleValue }

    private func hoursBefore(_ now: Date, _ hours: Double) -> Date {
        // Whole milliseconds, as the Android side rounds them.
        now.addingTimeInterval(-(hours * 3_600_000).rounded() / 1000)
    }

    private func objects(_ value: Any?) -> [[String: Any]] { value as? [[String: Any]] ?? [] }

    private func candidates(_ item: [String: Any], now: Date) -> [QueueCandidate] {
        objects(item["candidates"]).map { c in
            QueueCandidate(
                episodeKey: c["key"] as? String ?? "",
                podcastKey: c["show"] as? String ?? "",
                publishedAt: number(c["publishedHoursAgo"]).map { hoursBefore(now, $0) },
                firstSeenAt: hoursBefore(now, number(c["firstSeenHoursAgo"]) ?? 0),
                position: number(c["position"]) ?? 0,
                completed: c["completed"] as? Bool ?? false
            )
        }
    }

    private func history(_ item: [String: Any], now: Date) -> [ListeningSignal] {
        objects(item["history"]).compactMap { s in
            guard let kind = ListeningSignal.Kind(rawValue: s["kind"] as? String ?? "") else { return nil }
            let origin: ListeningSignal.Origin = switch s["origin"] as? String {
            case "automatic": .automatic
            case "queueTop": .queueTop
            case "chosen": .chosen
            default: .unknown
            }
            return ListeningSignal(
                episodeKey: s["key"] as? String ?? "",
                podcastKey: s["show"] as? String ?? "",
                kind: kind,
                at: hoursBefore(now, number(s["hoursAgo"]) ?? 0),
                fractionHeard: number(s["heard"]),
                explored: s["explored"] as? Bool ?? false,
                origin: origin,
                publishedAt: number(s["publishedHoursAgo"]).map { hoursBefore(now, $0) }
            )
        }
    }

    @Test func ranksTheSharedCases() throws {
        let root = try json("ranking.json")
        let base = Date(timeIntervalSince1970: try #require(number(root["now"])))
        let cases = objects(root["cases"])
        #expect(!cases.isEmpty)
        for item in cases {
            let name = item["name"] as? String ?? ""
            let now = base.addingTimeInterval((number(item["laterHours"]) ?? 0) * 3600)
            var ranker = item["ranker"] as? String == "v1" ? QueueRanker.v1 : QueueRanker()
            if let maxLength = number(item["maxLength"]) { ranker.maxLength = Int(maxLength) }
            let manual = objects(item["manual"]).map {
                ManualPlacement(episodeKey: $0["key"] as? String ?? "", position: Int(number($0["position"]) ?? 0))
            }
            let queue = ranker.rank(
                candidates: candidates(item, now: base),
                history: history(item, now: base),
                manual: manual,
                pinnedShows: Set(item["pinned"] as? [String] ?? []),
                now: now
            )
            let actual = queue.map { "\($0.episodeKey) \($0.reason.rawValue)" }
            #expect(actual == item["expected"] as? [String], "\(name)")
        }
    }

    @Test func buildsTheSharedLists() throws {
        let root = try json("ranking.json")
        let now = Date(timeIntervalSince1970: try #require(number(root["now"])))
        let ranker = QueueRanker()
        for item in objects(root["lists"]) {
            let name = item["name"] as? String ?? ""
            let topics = item["topics"] as? [String: [String]] ?? [:]
            let pool = candidates(item, now: now)
            let signals = history(item, now: now)
            let topicList = ranker.topicList(candidates: pool, history: signals, topics: topics, now: now)
                .map { "\($0.episodeKey) \($0.topic ?? "")" }
            let suggestions = ranker.suggestionList(candidates: pool, history: signals, now: now)
                .map { "\($0.episodeKey) \($0.kind)" }
            #expect(topicList == item["expectedTopics"] as? [String], "\(name)")
            #expect(suggestions == item["expectedSuggestions"] as? [String], "\(name)")
        }
    }

    @Test func drawsTheSameRandomNumbers() throws {
        let root = try json("generator.json")
        for item in objects(root["seeds"]) {
            let seed = item["seed"] as? String ?? ""
            var generator = SeededGenerator(seed: seed)
            let bits = (0..<3).map { _ in String(generator.next()) }
            #expect(bits == item["next"] as? [String], "\(seed)")
            var unitGenerator = SeededGenerator(seed: seed)
            #expect(unitGenerator.nextUnit() == number(item["unit"]), "\(seed)")
            let pairs = item["beta"] as? [[Double]] ?? []
            let expected = (item["betaExpected"] as? [NSNumber] ?? []).map(\.doubleValue)
            #expect(pairs.count == expected.count, "\(seed)")
            for (pair, value) in zip(pairs, expected) {
                var betaGenerator = SeededGenerator(seed: seed)
                let draw = betaGenerator.nextBeta(alpha: pair[0], beta: pair[1])
                // The same numbers up to the last bits of log, cos and pow on each platform.
                #expect(abs(draw - value) < 1e-12, "\(seed) \(pair)")
            }
        }
    }
}
