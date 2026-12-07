// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CryptoKit
import Foundation

/// The app's Podcast Index API key. Official builds get it at build time;
/// the repository holds none (see docs/developers.md).
public struct PodcastIndexCredentials: Equatable, Sendable {
    public let key: String
    public let secret: String

    /// Nil when either part is missing or empty, or is a build setting that
    /// was never filled in (`$(…)`), so search with Podcast Index is off.
    public init?(key: String?, secret: String?) {
        let key = key?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let secret = secret?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !key.isEmpty, !secret.isEmpty, !key.hasPrefix("$("), !secret.hasPrefix("$(") else { return nil }
        self.key = key
        self.secret = secret
    }
}

/// Podcast Index `search/byterm`: https://podcastindex-org.github.io/docs-api/
enum PodcastIndexAPI {
    static let endpoint = URL(string: "https://api.podcastindex.org/api/1.0/search/byterm")!
    static let maxResults = 30

    static func request(term: String, credentials: PodcastIndexCredentials, now: Date) -> URLRequest {
        var components = URLComponents(url: endpoint, resolvingAgainstBaseURL: false)!
        components.queryItems = [
            URLQueryItem(name: "q", value: term),
            URLQueryItem(name: "max", value: String(maxResults)),
        ]
        // URLComponents leaves "+" as is, which servers read as a space.
        components.percentEncodedQuery = components.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        var request = URLRequest(url: components.url!)
        let date = String(Int(now.timeIntervalSince1970))
        request.setValue(credentials.key, forHTTPHeaderField: "X-Auth-Key")
        request.setValue(date, forHTTPHeaderField: "X-Auth-Date")
        request.setValue(authorization(credentials, date: date), forHTTPHeaderField: "Authorization")
        return request
    }

    /// SHA-1 of key + secret + date, as lowercase hex.
    static func authorization(_ credentials: PodcastIndexCredentials, date: String) -> String {
        Insecure.SHA1.hash(data: Data((credentials.key + credentials.secret + date).utf8))
            .map { String(format: "%02x", $0) }
            .joined()
    }

    private struct Response: Decodable {
        struct Feed: Decodable {
            var title: String?
            var author: String?
            var url: String?
            var image: String?
            var artwork: String?
        }
        var feeds: [Feed]?
    }

    static func parse(_ data: Data) throws(SearchError) -> [SearchResult] {
        guard let response = try? JSONDecoder().decode(Response.self, from: data) else { throw .badResponse }
        return (response.feeds ?? []).compactMap { feed in
            SearchResult(
                title: feed.title,
                author: feed.author,
                feed: feed.url,
                artwork: [feed.artwork, feed.image].compactMap { $0 }.first { !$0.isEmpty }
            )
        }
    }
}
