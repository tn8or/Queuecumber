// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Testing
@testable import Search

/// The shared search test data (shared-tests/search), which the Android
/// tests check too.
struct SharedSearchTests {
    private static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent() // SearchTests
        .deletingLastPathComponent() // Tests
        .deletingLastPathComponent() // QueuecumberKit
        .deletingLastPathComponent() // repository
        .appendingPathComponent("shared-tests/search")

    private func data(_ name: String) throws -> Data {
        try Data(contentsOf: Self.directory.appendingPathComponent(name))
    }

    private func requests() throws -> [String: Any] {
        try #require(JSONSerialization.jsonObject(with: data("requests.json")) as? [String: Any])
    }

    @Test func signsPodcastIndexRequests() throws {
        let pi = try #require(requests()["podcastIndex"] as? [String: Any])
        let date = try #require(pi["date"] as? String)
        let credentials = try #require(PodcastIndexCredentials(key: pi["key"] as? String, secret: pi["secret"] as? String))
        #expect(PodcastIndexAPI.authorization(credentials, date: date) == pi["authorization"] as? String)
        for pair in try #require(pi["urls"] as? [[String]]) {
            let request = PodcastIndexAPI.request(
                term: pair[0], credentials: credentials, now: Date(timeIntervalSince1970: try #require(Double(date)))
            )
            #expect(request.url?.absoluteString == pair[1], "\(pair[0])")
            #expect(request.value(forHTTPHeaderField: "Authorization") == pi["authorization"] as? String)
            #expect(request.value(forHTTPHeaderField: "X-Auth-Date") == date)
            #expect(request.value(forHTTPHeaderField: "X-Auth-Key") == pi["key"] as? String)
        }
    }

    @Test func buildsAppleRequests() throws {
        for pair in try #require(requests()["apple"] as? [[String]]) {
            #expect(AppleSearchAPI.request(term: pair[0]).url?.absoluteString == pair[1], "\(pair[0])")
        }
    }

    @Test func acceptsOnlyRealKeys() throws {
        for item in try #require(requests()["credentials"] as? [[Any]]) {
            let valid = PodcastIndexCredentials(key: item[0] as? String, secret: item[1] as? String) != nil
            #expect(valid == item[2] as? Bool, "\(item)")
        }
    }

    @Test(arguments: ["podcastindex", "apple"])
    func readsResults(provider: String) throws {
        let response = try data("\(provider)-response.json")
        let parsed = try provider == "apple" ? AppleSearchAPI.parse(response) : PodcastIndexAPI.parse(response)
        let expected = try #require(JSONSerialization.jsonObject(with: data("\(provider)-expected.json")) as? [[String: Any]])
            .map { item in
                SearchResult(
                    title: item["title"] as? String ?? "",
                    author: item["author"] as? String,
                    feedURL: URL(string: item["feedUrl"] as? String ?? "")!,
                    artworkURL: (item["artworkUrl"] as? String).flatMap { URL(string: $0) }
                )
            }
        #expect(PodcastSearch.unique(parsed) == expected)
    }

    @Test func rejectsResponsesOfTheWrongShape() throws {
        let response = try data("bad-response.json")
        #expect(throws: SearchError.badResponse) { try PodcastIndexAPI.parse(response) }
    }
}
