// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Storage
import SwiftUI

/// Shares a series: a link to the share page on queuecumber.dk, which
/// offers it to the recipient's podcast app. A private feed shares its
/// website instead, and nothing when it has none. See `ShareLinks`.
struct ShareShowButton: View {
    let show: Podcast

    var body: some View {
        if let link = ShareLinks.link(for: show) {
            ShareLink(item: link, subject: Text(verbatim: show.title), message: Text(verbatim: show.title)) {
                Label("Share Series", systemImage: "square.and.arrow.up")
            }
            .accessibilityIdentifier("share.show")
        }
    }
}

/// Shares an episode the same way: the share page, with the episode named
/// and linked; or, for a private feed, the episode's own web page.
struct ShareEpisodeButton: View {
    @Environment(AppModel.self) private var model
    let episode: Episode

    var body: some View {
        if let show = model.podcast(episode.podcastKey), let link = ShareLinks.link(for: episode, of: show) {
            let text = "\(show.title): \(episode.title)"
            ShareLink(item: link, subject: Text(verbatim: text), message: Text(verbatim: text)) {
                Label("Share Episode", systemImage: "square.and.arrow.up")
            }
            .accessibilityIdentifier("share.episode")
        }
    }
}

extension ShareLinks {
    static func link(for show: Podcast) -> URL? {
        page(Shared(feed: show.feedURL, title: show.title))
            ?? self.show(website: show.websiteURL, feed: show.feedURL)
    }

    static func link(for episode: Episode, of show: Podcast) -> URL? {
        let own = self.episode(page: episode.link, enclosure: episode.enclosureURL, feed: show.feedURL)
        return page(Shared(feed: show.feedURL, title: show.title, episodeTitle: episode.title, episodeLink: own)) ?? own
    }
}
