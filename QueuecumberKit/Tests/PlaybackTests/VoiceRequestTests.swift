// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Playback
import Testing

/// The cases the Android tests check too.
struct VoiceRequestTests {
    private struct Cases: Decodable {
        struct Series: Decodable {
            var key: String
            var title: String
        }
        struct Request: Decodable {
            var name: String
            var query: String?
            var plays: String?
        }
        struct Pick: Decodable {
            var name: String
            var upNext: [String]
            var newestFirst: [String]
            var finished: Set<String>
            var plays: String?
        }
        var series: [Series]
        var requests: [Request]
        var episodes: [Pick]
    }

    private let cases: Cases

    init() throws {
        let file = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // PlaybackTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // QueuecumberKit
            .deletingLastPathComponent() // repository
            .appendingPathComponent("shared-tests/voice/requests.json")
        cases = try JSONDecoder().decode(Cases.self, from: Data(contentsOf: file))
    }

    @Test func whatIsAskedFor() {
        let series = cases.series.map { VoiceRequest.Series(key: $0.key, title: $0.title) }
        #expect(!cases.requests.isEmpty)
        for item in cases.requests {
            let expected: VoiceRequest = switch item.plays {
            case nil: .unknown
            case "upNext": .upNext
            case let key?: .series(key)
            }
            #expect(VoiceRequest(item.query, series: series) == expected, "\(item.name)")
        }
    }

    @Test func whichEpisodeOfASeries() {
        #expect(!cases.episodes.isEmpty)
        for item in cases.episodes {
            let picked = VoiceRequest.episode(of: item.newestFirst, upNext: item.upNext) { item.finished.contains($0) }
            #expect(picked == item.plays, "\(item.name)")
        }
    }
}
