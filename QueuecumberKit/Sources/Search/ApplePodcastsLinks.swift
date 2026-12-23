// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// A series' page in Apple Podcasts. It opens the Podcasts app on an Apple
/// device, with a button to follow the series, and Apple's web page for
/// it anywhere else.
public struct ApplePodcastsShow: Equatable, Sendable {
    /// Apple's id for the series, used to look up its episodes.
    public var id: Int
    public var url: URL

    public init(id: Int, url: URL) {
        self.id = id
        self.url = url
    }
}

/// Finds a series or episode in Apple Podcasts, for the share button, with
/// the iTunes Search API. Only the series' title is sent, as a search, and
/// for an episode Apple's own id for the series; the answer is matched on
/// the feed address, so a different series with the same name is never
/// shared.
enum ApplePodcastsLinks {
    static let lookupEndpoint = URL(string: "https://itunes.apple.com/lookup")!
    /// Apple answers with at most this many of a series' newest episodes.
    static let maxEpisodes = 200

    static func showRequest(title: String) -> URLRequest {
        AppleSearchAPI.request(term: title)
    }

    static func episodesRequest(showID: Int) -> URLRequest {
        var components = URLComponents(url: lookupEndpoint, resolvingAgainstBaseURL: false)!
        components.queryItems = [
            URLQueryItem(name: "id", value: String(showID)),
            URLQueryItem(name: "media", value: "podcast"),
            URLQueryItem(name: "entity", value: "podcastEpisode"),
            URLQueryItem(name: "limit", value: String(maxEpisodes)),
        ]
        return URLRequest(url: components.url!)
    }

    private struct Response: Decodable {
        struct Item: Decodable {
            var wrapperType: String?
            var kind: String?
            var collectionId: Int?
            var collectionViewUrl: String?
            var feedUrl: String?
            var trackViewUrl: String?
            var episodeGuid: String?
            var episodeUrl: String?
        }
        var results: [Item]?
    }

    /// The series whose feed is `feed`, or nil when Apple doesn't have it.
    static func show(in data: Data, feed: URL) -> ApplePodcastsShow? {
        guard let response = try? JSONDecoder().decode(Response.self, from: data) else { return nil }
        let wanted = comparable(feed)
        for item in response.results ?? [] {
            guard let id = item.collectionId,
                  let feedURL = item.feedUrl.flatMap(URL.init(string:)), comparable(feedURL) == wanted,
                  let page = item.collectionViewUrl.flatMap(URL.init(string:)).flatMap(applePage)
            else { continue }
            return ApplePodcastsShow(id: id, url: page)
        }
        return nil
    }

    /// The episode's page, matched on its `<guid>` or else its media file,
    /// or nil when it isn't among the episodes Apple returned.
    static func episode(in data: Data, guid: String, enclosure: URL) -> URL? {
        guard let response = try? JSONDecoder().decode(Response.self, from: data) else { return nil }
        let episodes = (response.results ?? []).filter { $0.kind == "podcast-episode" || $0.wrapperType == "podcastEpisode" }
        let wantedMedia = comparable(enclosure)
        let match = episodes.first { $0.episodeGuid == guid }
            ?? episodes.first { $0.episodeUrl.flatMap(URL.init(string:)).map(comparable) == wantedMedia }
        return match?.trackViewUrl.flatMap(URL.init(string:)).flatMap(applePage)
    }

    /// An https page on Apple's own podcast site, without Apple's tracking
    /// parameter (`uo`).
    static func applePage(_ url: URL) -> URL? {
        guard var components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let host = components.host?.lowercased(),
              host == "podcasts.apple.com" || host == "itunes.apple.com"
        else { return nil }
        components.scheme = "https"
        let kept = (components.queryItems ?? []).filter { $0.name != "uo" }
        components.queryItems = kept.isEmpty ? nil : kept
        return components.url
    }

    /// A feed or media address reduced to what identifies it: host without
    /// `www.`, and path, case and trailing slash ignored; scheme, login and
    /// query left out.
    static func comparable(_ url: URL) -> String {
        var host = url.host()?.lowercased() ?? ""
        if host.hasPrefix("www.") { host.removeFirst(4) }
        var path = url.path().lowercased()
        while path.hasSuffix("/") { path.removeLast() }
        return host + path
    }
}

/// Looks up Apple Podcasts links for the share button. The app's own is
/// `PodcastSearch`; stubs answer nil.
public protocol ApplePodcastsLinking: Sendable {
    /// The series' Apple Podcasts page, or nil when Apple doesn't have it
    /// or can't be reached.
    func applePodcastsShow(title: String, feed: URL) async -> ApplePodcastsShow?
    /// The episode's Apple Podcasts page, or nil.
    func applePodcastsEpisode(showID: Int, guid: String, enclosure: URL) async -> URL?
}

extension PodcastSearch: ApplePodcastsLinking {
    public func applePodcastsShow(title: String, feed: URL) async -> ApplePodcastsShow? {
        let title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty, let data = await fetch(ApplePodcastsLinks.showRequest(title: title)) else { return nil }
        return ApplePodcastsLinks.show(in: data, feed: feed)
    }

    public func applePodcastsEpisode(showID: Int, guid: String, enclosure: URL) async -> URL? {
        guard let data = await fetch(ApplePodcastsLinks.episodesRequest(showID: showID)) else { return nil }
        return ApplePodcastsLinks.episode(in: data, guid: guid, enclosure: enclosure)
    }
}
