// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Where a search goes. One provider per search, never both (POD-9).
public enum SearchProvider: String, Codable, CaseIterable, Sendable {
    case podcastIndex
    case apple
}

/// A show found by a search.
public struct SearchResult: Equatable, Sendable, Identifiable {
    public var id: String { feedURL.absoluteString }
    public var title: String
    public var author: String?
    public var feedURL: URL
    public var artworkURL: URL?

    public init(title: String, author: String? = nil, feedURL: URL, artworkURL: URL? = nil) {
        self.title = title
        self.author = author
        self.feedURL = feedURL
        self.artworkURL = artworkURL
    }
}

public enum SearchError: Error, Equatable, Sendable {
    /// The provider needs an API key this build doesn't have.
    case notConfigured
    case httpStatus(Int)
    case badResponse
    /// A transport failure, as a `URLError.Code` raw value.
    case network(Int)
}

/// Searches for shows. The app's own is `PodcastSearch`; UI tests use a stub.
public protocol PodcastSearching: Sendable {
    /// Whether this build can search with `provider`.
    func supports(_ provider: SearchProvider) -> Bool
    func search(_ term: String, with provider: SearchProvider) async throws(SearchError) -> [SearchResult]
}

/// Sends the search words, and nothing else about the user, straight to the
/// chosen provider: an ephemeral session with no cookies, no cache and the
/// same minimal User-Agent as feeds.
public final class PodcastSearch: PodcastSearching {
    private let session: URLSession
    private let userAgent: String
    private let podcastIndex: PodcastIndexCredentials?

    /// - Parameters:
    ///   - podcastIndex: the app's Podcast Index key, if this build has one.
    ///   - configuration: override for tests; defaults to an ephemeral one.
    public init(
        appVersion: String,
        podcastIndex: PodcastIndexCredentials?,
        configuration: URLSessionConfiguration = .ephemeral
    ) {
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.urlCache = nil
        configuration.urlCredentialStorage = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.timeoutIntervalForRequest = 20
        session = URLSession(configuration: configuration)
        userAgent = "Queuecumber/\(appVersion)"
        self.podcastIndex = podcastIndex
    }

    public func supports(_ provider: SearchProvider) -> Bool {
        switch provider {
        case .podcastIndex: podcastIndex != nil
        case .apple: true
        }
    }

    public func search(_ term: String, with provider: SearchProvider) async throws(SearchError) -> [SearchResult] {
        let term = term.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return [] }
        var request: URLRequest
        switch provider {
        case .podcastIndex:
            guard let podcastIndex else { throw .notConfigured }
            request = PodcastIndexAPI.request(term: term, credentials: podcastIndex, now: Date())
        case .apple:
            request = AppleSearchAPI.request(term: term)
        }
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch let error as URLError {
            throw .network(error.code.rawValue)
        } catch {
            throw .network(URLError.Code.unknown.rawValue)
        }
        guard let http = response as? HTTPURLResponse else { throw .badResponse }
        guard (200..<300).contains(http.statusCode) else { throw .httpStatus(http.statusCode) }
        let results: [SearchResult]
        switch provider {
        case .podcastIndex: results = try PodcastIndexAPI.parse(data)
        case .apple: results = try AppleSearchAPI.parse(data)
        }
        return Self.unique(results)
    }

    /// The body of a successful answer, or nil on any failure. For lookups
    /// that only improve something (the share button's link), so a short
    /// timeout.
    func fetch(_ request: URLRequest) async -> Data? {
        var request = request
        request.timeoutInterval = 5
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode)
        else { return nil }
        return data
    }

    /// Drops repeats of the same feed, keeping the first (best ranked).
    static func unique(_ results: [SearchResult]) -> [SearchResult] {
        var seen = Set<String>()
        return results.filter { seen.insert($0.feedURL.absoluteString.lowercased()).inserted }
    }
}

extension SearchResult {
    /// A result from a provider's fields, or nil if it has no usable title
    /// or http(s) feed address.
    init?(title: String?, author: String?, feed: String?, artwork: String?) {
        let title = title?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !title.isEmpty,
              let feed = feed?.trimmingCharacters(in: .whitespacesAndNewlines),
              let feedURL = URL(string: feed),
              let scheme = feedURL.scheme?.lowercased(), scheme == "https" || scheme == "http",
              feedURL.host() != nil
        else { return nil }
        let author = author?.trimmingCharacters(in: .whitespacesAndNewlines)
        self.init(
            title: title,
            author: author?.isEmpty == false ? author : nil,
            feedURL: feedURL,
            artworkURL: artwork.flatMap { URL(string: $0) }
        )
    }
}
