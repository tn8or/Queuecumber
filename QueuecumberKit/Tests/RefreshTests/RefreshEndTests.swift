// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import Refresh
import Storage
import Testing

struct RefreshEndTests {
    private struct Cases: Decodable {
        struct Case: Decodable {
            var name: String
            var showing: String?
            var end: String
            var after: String?
        }
        var cases: [Case]
    }

    /// The cases the Android tests check too.
    @Test func sharedProblemCases() throws {
        let file = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // RefreshTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // QueuecumberKit
            .deletingLastPathComponent() // repository
            .appendingPathComponent("shared-tests/refresh/problem.json")
        let cases = try JSONDecoder().decode(Cases.self, from: Data(contentsOf: file)).cases
        #expect(!cases.isEmpty)
        for item in cases {
            let end = try #require(RefreshEnd(rawValue: item.end))
            #expect(end.problem(showing: item.showing, refreshFailed: "refresh") == item.after, "\(item.name)")
        }
    }

    @Test func onlyACancellationIsAnInterruption() {
        #expect(RefreshEnd(CancellationError()) == .interrupted)
        #expect(RefreshEnd(FeedFetchError.network(-1)) == .failed)
    }

    /// Fetches until its task is cancelled, then fails as URLSession does.
    private struct EndlessSource: FeedSource {
        let started: AsyncStream<Void>.Continuation

        func fetch(
            _ feedURL: URL,
            validators: Validators,
            upgradedFromHTTP: Bool,
            policy: NetworkPolicy
        ) async throws(FeedFetchError) -> FetchResult {
            started.yield()
            try? await Task.sleep(for: .seconds(60))
            throw .network(URLError.Code.cancelled.rawValue)
        }
    }

    @Test func anInterruptedRefreshIsNotHeldAgainstTheShow() async throws {
        let library = try Library.inMemory()
        let key = try library.subscribe(to: "https://a.example.com/feed")
        let (starts, started) = AsyncStream.makeStream(of: Void.self)
        let refresher = FeedRefresher(source: EndlessSource(started: started))
        let run = Task {
            try await refresher.refreshAll(library: library, policy: NetworkPolicy(wifiOnly: false))
        }
        for await _ in starts { break }
        run.cancel()

        await #expect(throws: CancellationError.self) { try await run.value }
        // Otherwise the show would wait 15 minutes before it's tried again.
        #expect(try library.podcast(key)?.lastNetworkFailureAt == nil)
    }
}
