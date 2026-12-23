// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Search
import Storage

/// The share button's links (see "Sharing" in docs/privacy.md). A public
/// series or episode is shared as its Apple Podcasts page when Apple has
/// it: that opens the Podcasts app, with a follow button, on an Apple
/// device, and Apple's web page for it anywhere else.
/// Otherwise, and always for a private feed, the links from the feed itself
/// (`ShareLinks`). Apple is only asked when the share button is tapped.
extension AppModel {
    /// Whether a series has anything that can be shared.
    func canShare(_ show: Podcast) -> Bool {
        ShareLinks.show(website: show.websiteURL, feed: show.feedURL) != nil
    }

    /// Whether an episode has anything that can be shared.
    func canShare(_ episode: Episode) -> Bool {
        guard let show = podcast(episode.podcastKey) else { return false }
        return ShareLinks.episode(page: episode.link, enclosure: episode.enclosureURL, feed: show.feedURL) != nil
    }

    func shareLink(for show: Podcast) async -> URL? {
        if let apple = await appleShow(for: show) { return apple.url }
        return ShareLinks.show(website: show.websiteURL, feed: show.feedURL)
    }

    func shareLink(for episode: Episode) async -> URL? {
        guard let show = podcast(episode.podcastKey) else { return nil }
        if let apple = await appleEpisode(episode, of: show) { return apple }
        return ShareLinks.episode(page: episode.link, enclosure: episode.enclosureURL, feed: show.feedURL)
    }

    private var appleLinks: (any ApplePodcastsLinking)? { search as? any ApplePodcastsLinking }

    private func appleShow(for show: Podcast) async -> ApplePodcastsShow? {
        // A private feed's series isn't in Apple's directory, and its
        // address is never sent anywhere.
        guard !ShareLinks.isPrivate(show.feedURL), let appleLinks else { return nil }
        if let known = appleShows[show.key] { return known }
        // Only a find is kept: a series Apple doesn't have, or a lookup
        // that failed, is asked about again next time.
        guard let found = await appleLinks.applePodcastsShow(title: show.title, feed: show.feedURL) else { return nil }
        appleShows[show.key] = found
        return found
    }

    private func appleEpisode(_ episode: Episode, of show: Podcast) async -> URL? {
        guard let appleLinks, let appleShow = await appleShow(for: show) else { return nil }
        if let known = appleEpisodes[episode.key] { return known }
        guard let found = await appleLinks.applePodcastsEpisode(showID: appleShow.id, guid: episode.guid, enclosure: episode.enclosureURL)
        else { return nil }
        appleEpisodes[episode.key] = found
        return found
    }
}
