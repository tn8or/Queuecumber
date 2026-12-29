// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Which links the share button hands out for a show or an episode.
///
/// A public series is shared as a link to the share page on queuecumber.dk
/// (`page(...)`), which offers it to the recipient's podcast app. The
/// series' title and feed address, and the episode's, are in the link's
/// fragment (after `#`), which browsers never send to any server: the page
/// is static, and reads them on the recipient's device.
///
/// A private feed (a paid or members-only feed, with a login or a secret
/// token in its address) is never shared, nor are its media file links,
/// which often carry the same token. Only its website or episode page is
/// (`show(website:feed:)`, `episode(page:enclosure:feed:)`), without a login
/// or tracking parameters (`utm_*` and the like).
public enum ShareLinks {
    /// The share page. Its path is also the app's universal link.
    public static let pageBase = URL(string: "https://queuecumber.dk/share/")!

    /// A series or episode, as carried by a share page link.
    public struct Shared: Equatable, Sendable {
        public var feed: URL
        public var title: String
        public var episodeTitle: String?
        /// The episode's web page, or its media file when it has none.
        public var episodeLink: URL?

        public init(feed: URL, title: String, episodeTitle: String? = nil, episodeLink: URL? = nil) {
            self.feed = feed
            self.title = title
            self.episodeTitle = episodeTitle
            self.episodeLink = episodeLink
        }
    }

    /// The share page link for a public series, or one of its episodes.
    /// Nil for a private feed.
    public static func page(_ shared: Shared) -> URL? {
        guard !isPrivate(shared.feed) else { return nil }
        var fragment = URLComponents()
        var items = [
            URLQueryItem(name: "f", value: FeedURL.withoutCredentials(shared.feed).absoluteString),
            URLQueryItem(name: "t", value: shared.title),
        ]
        if let episodeTitle = shared.episodeTitle {
            items.append(URLQueryItem(name: "e", value: episodeTitle))
        }
        // Already checked by `episode(page:enclosure:feed:)`: a page as the
        // feed gives it, or a media file without a token.
        if let link = shared.episodeLink {
            items.append(URLQueryItem(name: "l", value: cleaned(link).absoluteString))
        }
        fragment.queryItems = items
        var components = URLComponents(url: pageBase, resolvingAgainstBaseURL: false)!
        // `&`, `=`, `#` and `+` inside values must stay encoded in a fragment.
        components.percentEncodedFragment = fragment.percentEncodedQuery?
            .replacingOccurrences(of: "+", with: "%2B")
        return components.url
    }

    /// What a share page link carries, or nil when the URL isn't one, or
    /// its feed isn't an http(s) address.
    public static func shared(from url: URL) -> Shared? {
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              components.scheme?.lowercased() == "https",
              components.host?.lowercased() == pageBase.host(),
              components.path.hasPrefix(pageBase.path()),
              let fragment = components.percentEncodedFragment
        else { return nil }
        var query = URLComponents()
        query.percentEncodedQuery = fragment
        let items = query.queryItems ?? []
        func value(_ name: String) -> String? {
            items.first { $0.name == name }?.value?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
        }
        guard let feed = value("f").flatMap(webURL) else { return nil }
        return Shared(
            feed: feed,
            title: value("t") ?? feed.host() ?? "",
            episodeTitle: value("e"),
            episodeLink: value("l").flatMap(webURL)
        )
    }

    private static func webURL(_ string: String) -> URL? {
        guard let url = URL(string: string),
              let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http",
              url.host() != nil
        else { return nil }
        return url
    }

    /// The link to share for a show: its website, or for a public feed
    /// without a website the feed itself. Nil when there's nothing safe to share.
    public static func show(website: URL?, feed: URL) -> URL? {
        if let website { return cleaned(website) }
        return isPrivate(feed) ? nil : FeedURL.withoutCredentials(feed)
    }

    /// The link to share for an episode: its web page, or for a public feed
    /// without one the media file. Nil when there's nothing safe to share.
    public static func episode(page: URL?, enclosure: URL, feed: URL) -> URL? {
        if let page { return cleaned(page) }
        guard !isPrivate(feed), !isPrivate(enclosure),
              let scheme = enclosure.scheme?.lowercased(), scheme == "https" || scheme == "http"
        else { return nil }
        return cleaned(enclosure)
    }

    // MARK: Private feeds

    /// Query items a public feed address may have.
    private static let harmlessQueryItems: Set<String> = ["format", "fmt", "feed", "type", "podcast", "output"]
    /// Hosts that only serve paid or members-only feeds.
    private static let privateHosts = ["patreon.com", "supercast.com", "supercast.tech", "supportingcast.fm", "memberful.com"]
    /// Path segments that mark a members-only feed.
    private static let privateSegments: Set<String> = ["private", "premium", "subscriber", "subscribers", "members", "supporters"]

    /// Whether an address looks like it carries access to a private feed.
    /// Errs on the side of private: a public feed taken for private only
    /// loses its share button when the show has no website.
    public static func isPrivate(_ url: URL) -> Bool {
        if FeedURL.credentials(of: url) != nil { return true }
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return true }
        if let host = components.host?.lowercased(),
           privateHosts.contains(where: { host == $0 || host.hasSuffix(".\($0)") }) {
            return true
        }
        if let items = components.queryItems,
           items.contains(where: { !harmlessQueryItems.contains($0.name.lowercased()) }) {
            return true
        }
        let segments = components.path.split(separator: "/").map { $0.lowercased() }
        if segments.contains(where: { privateSegments.contains($0) }) { return true }
        // Acast and others put long ids in public feed addresses and say so.
        if segments.contains("public") { return false }
        if isOmnyPlaylist(host: components.host, segments: segments, query: components.query) { return false }
        return segments.contains(where: looksLikeToken)
    }

    /// Omny Studio's public feed: three ids (network, program, playlist) and
    /// podcast.rss, nothing more. Its members-only addresses add an access
    /// token to that, so anything else on Omny stays private.
    private static func isOmnyPlaylist(host: String?, segments: [String], query: String?) -> Bool {
        guard let host = host?.lowercased(), host == "omnycontent.com" || host.hasSuffix(".omnycontent.com"),
              query == nil, segments.count == 6,
              segments[0] == "d", segments[1] == "playlist", segments[5] == "podcast.rss"
        else { return false }
        return segments[2..<5].allSatisfy(isUUID)
    }

    /// 8-4-4-4-12 hex digits.
    private static func isUUID(_ segment: String) -> Bool {
        let groups = segment.split(separator: "-", omittingEmptySubsequences: false)
        return groups.map(\.count) == [8, 4, 4, 4, 12]
            && groups.allSatisfy { $0.allSatisfy { "0123456789abcdef".contains($0) } }
    }

    /// A long run of letters and digits, as in a secret feed token. Show
    /// ids in public addresses are usually shorter, or only digits.
    private static func looksLikeToken(_ segment: String) -> Bool {
        let name = segment.split(separator: ".").first.map(String.init) ?? segment
        guard name.count >= 24 else { return false }
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_"))
        guard name.unicodeScalars.allSatisfy(allowed.contains) else { return false }
        return name.contains(where: \.isLetter) && name.contains(where: \.isNumber)
    }

    // MARK: Cleaning

    /// Query items that only track who clicked.
    private static func isTracking(_ name: String) -> Bool {
        let name = name.lowercased()
        return name.hasPrefix("utm_")
            || ["fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid", "igshid", "ref_src"].contains(name)
    }

    /// The address without a login or tracking parameters.
    static func cleaned(_ url: URL) -> URL {
        guard var components = URLComponents(url: FeedURL.withoutCredentials(url), resolvingAgainstBaseURL: false) else {
            return url
        }
        if let items = components.queryItems {
            let kept = items.filter { !isTracking($0.name) }
            components.queryItems = kept.isEmpty ? nil : kept
        }
        return components.url ?? url
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}
