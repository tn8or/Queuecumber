// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Which links the share button hands out for a show or an episode.
///
/// Only links that come from the publisher's own feed: nothing goes through
/// a server of ours and nothing is added to them. Tracking parameters
/// (`utm_*` and the like) are removed, and so is any login.
///
/// A private feed (a paid or members-only feed, with a login or a secret
/// token in its address) is never shared, nor are its media file links,
/// which often carry the same token. Its show and episode web pages are.
public enum ShareLinks {
    /// The link to share for a show: its website, or for a public feed
    /// without a website the feed itself. Nil when there's nothing safe to share.
    public static func show(website: URL?, feed: URL) -> URL? {
        if let website { return cleaned(website) }
        return isPrivate(feed) ? nil : FeedURL.withoutCredentials(feed)
    }

    /// The feed address to mention next to a show's website, so the
    /// recipient can follow it in any podcast app. Nil for a private feed,
    /// and when the feed is already the shared link.
    public static func feedToMention(website: URL?, feed: URL) -> URL? {
        guard website != nil, !isPrivate(feed) else { return nil }
        return FeedURL.withoutCredentials(feed)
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
        return segments.contains(where: looksLikeToken)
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
