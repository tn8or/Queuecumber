// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Synchronization
import Testing
@testable import Search

/// Serves one canned response so searches never touch the network.
final class SearchStubProtocol: URLProtocol {
    static let reply = Mutex<(status: Int, body: Data)>((200, Data()))
    static let lastRequest = Mutex<URLRequest?>(nil)

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        Self.lastRequest.withLock { $0 = request }
        let (status, body) = Self.reply.withLock { $0 }
        let response = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1", headerFields: [:])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: body)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

@Suite(.serialized)
struct SearchTests {
    private let credentials = PodcastIndexCredentials(key: "KEY", secret: "SECRET")!

    private func search(podcastIndex: PodcastIndexCredentials? = PodcastIndexCredentials(key: "KEY", secret: "SECRET")) -> PodcastSearch {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [SearchStubProtocol.self]
        return PodcastSearch(appVersion: "1.2.3", podcastIndex: podcastIndex, configuration: configuration)
    }

    private func reply(_ json: String, status: Int = 200) {
        SearchStubProtocol.reply.withLock { $0 = (status, Data(json.utf8)) }
    }

    @Test func authorizationIsSHA1OfKeySecretAndDate() {
        let credentials = PodcastIndexCredentials(key: "a", secret: "b")!
        #expect(PodcastIndexAPI.authorization(credentials, date: "c") == "a9993e364706816aba3e25717850c26c9cd0d89d")
    }

    @Test func podcastIndexRequestIsSigned() throws {
        let request = PodcastIndexAPI.request(term: "c++ & more", credentials: credentials, now: Date(timeIntervalSince1970: 1_700_000_000))
        let url = try #require(request.url)
        #expect(url.host() == "api.podcastindex.org")
        #expect(url.path() == "/api/1.0/search/byterm")
        let query = try #require(url.query(percentEncoded: true))
        #expect(query.contains("q=c%2B%2B%20%26%20more"))
        #expect(request.value(forHTTPHeaderField: "X-Auth-Key") == "KEY")
        #expect(request.value(forHTTPHeaderField: "X-Auth-Date") == "1700000000")
        #expect(request.value(forHTTPHeaderField: "Authorization") == PodcastIndexAPI.authorization(credentials, date: "1700000000"))
    }

    @Test func missingOrUnfilledKeysTurnPodcastIndexOff() {
        #expect(PodcastIndexCredentials(key: nil, secret: "s") == nil)
        #expect(PodcastIndexCredentials(key: "k", secret: " ") == nil)
        #expect(PodcastIndexCredentials(key: "$(PODCASTINDEX_API_KEY)", secret: "s") == nil)
        #expect(search(podcastIndex: nil).supports(.podcastIndex) == false)
        #expect(search(podcastIndex: nil).supports(.apple))
    }

    @Test func searchesPodcastIndex() async throws {
        reply("""
        {"status":"true","feeds":[
          {"id":1,"title":" The Show ","author":"Someone","url":"https://example.com/feed.xml","image":"https://example.com/a.jpg","artwork":""},
          {"id":2,"title":"Same Feed Again","author":"","url":"https://example.com/feed.xml"},
          {"id":3,"title":"","url":"https://example.com/untitled.xml"},
          {"id":4,"title":"Not a feed address","url":"ftp://example.com/feed"},
          {"id":5,"title":"Plain http","url":"http://example.org/rss"}
        ],"count":5}
        """)
        let results = try await search().search("  the show ", with: .podcastIndex)
        #expect(results == [
            SearchResult(title: "The Show", author: "Someone", feedURL: URL(string: "https://example.com/feed.xml")!, artworkURL: URL(string: "https://example.com/a.jpg")),
            SearchResult(title: "Plain http", feedURL: URL(string: "http://example.org/rss")!),
        ])
        let request = try #require(SearchStubProtocol.lastRequest.withLock { $0 })
        #expect(request.value(forHTTPHeaderField: "User-Agent") == "Queuecumber/1.2.3")
        #expect(request.value(forHTTPHeaderField: "Cookie") == nil)
        #expect(request.url?.query(percentEncoded: false)?.contains("q=the show") == true)
    }

    @Test func searchesApple() async throws {
        reply("""
        {"resultCount":2,"results":[
          {"collectionName":"Apple Show","artistName":"Maker","feedUrl":"https://feeds.example.com/show","artworkUrl600":"https://img.example.com/600.jpg"},
          {"collectionName":"Apple-only Show"}
        ]}
        """)
        let results = try await search(podcastIndex: nil).search("apple", with: .apple)
        #expect(results == [
            SearchResult(title: "Apple Show", author: "Maker", feedURL: URL(string: "https://feeds.example.com/show")!, artworkURL: URL(string: "https://img.example.com/600.jpg")),
        ])
        let request = try #require(SearchStubProtocol.lastRequest.withLock { $0 })
        #expect(request.url?.host() == "itunes.apple.com")
        #expect(request.value(forHTTPHeaderField: "X-Auth-Key") == nil)
    }

    @Test func podcastIndexWithoutKeyIsNotConfigured() async {
        await #expect(throws: SearchError.notConfigured) {
            try await search(podcastIndex: nil).search("x", with: .podcastIndex)
        }
    }

    @Test func emptyTermSendsNothing() async throws {
        SearchStubProtocol.lastRequest.withLock { $0 = nil }
        let results = try await search().search("   ", with: .podcastIndex)
        #expect(results.isEmpty)
        #expect(SearchStubProtocol.lastRequest.withLock { $0 } == nil)
    }

    @Test func reportsHTTPErrorsAndBadJSON() async {
        reply("{}", status: 401)
        await #expect(throws: SearchError.httpStatus(401)) {
            try await search().search("x", with: .podcastIndex)
        }
        reply("not json")
        await #expect(throws: SearchError.badResponse) {
            try await search().search("x", with: .apple)
        }
    }
}
