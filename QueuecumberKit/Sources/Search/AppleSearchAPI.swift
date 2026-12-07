// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Apple's iTunes Search API, podcasts only. Needs no key. Only the search
/// words are sent: no country or language, so Apple's default store answers.
enum AppleSearchAPI {
    static let endpoint = URL(string: "https://itunes.apple.com/search")!
    static let maxResults = 30

    static func request(term: String) -> URLRequest {
        var components = URLComponents(url: endpoint, resolvingAgainstBaseURL: false)!
        components.queryItems = [
            URLQueryItem(name: "term", value: term),
            URLQueryItem(name: "media", value: "podcast"),
            URLQueryItem(name: "entity", value: "podcast"),
            URLQueryItem(name: "limit", value: String(maxResults)),
        ]
        components.percentEncodedQuery = components.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        return URLRequest(url: components.url!)
    }

    private struct Response: Decodable {
        struct Item: Decodable {
            var collectionName: String?
            var artistName: String?
            var feedUrl: String?
            var artworkUrl600: String?
        }
        var results: [Item]?
    }

    static func parse(_ data: Data) throws(SearchError) -> [SearchResult] {
        guard let response = try? JSONDecoder().decode(Response.self, from: data) else { throw .badResponse }
        // Some results (shows only in Apple's own app) have no feed: skipped.
        return (response.results ?? []).compactMap { item in
            SearchResult(title: item.collectionName, author: item.artistName, feed: item.feedUrl, artwork: item.artworkUrl600)
        }
    }
}
