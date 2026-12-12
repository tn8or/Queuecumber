// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Storage
import SwiftUI

/// Shares a show: its website, with the feed address for podcast apps, or
/// the feed itself. Hidden when there's nothing safe to share (a private
/// feed without a website). See `ShareLinks`.
struct ShareShowButton: View {
    let show: Podcast

    var body: some View {
        if let link = ShareLinks.show(website: show.websiteURL, feed: show.feedURL) {
            ShareLink(item: link, subject: Text(verbatim: show.title), message: message) {
                Label("Share Series", systemImage: "square.and.arrow.up")
            }
            .accessibilityIdentifier("share.show")
        }
    }

    private var message: Text {
        if let feed = ShareLinks.feedToMention(website: show.websiteURL, feed: show.feedURL) {
            Text("\(show.title)\nRSS feed: \(feed.absoluteString)")
        } else {
            Text(verbatim: show.title)
        }
    }
}

/// Shares an episode: its web page, or for a public feed the media file.
/// Hidden when there's nothing safe to share.
struct ShareEpisodeButton: View {
    @Environment(AppModel.self) private var model
    let episode: Episode

    var body: some View {
        if let feed = model.podcast(episode.podcastKey)?.feedURL,
           let link = ShareLinks.episode(page: episode.link, enclosure: episode.enclosureURL, feed: feed) {
            ShareLink(
                item: link,
                subject: Text(verbatim: episode.title),
                message: Text(verbatim: "\(model.showTitle(episode.podcastKey)): \(episode.title)")
            ) {
                Label("Share Episode", systemImage: "square.and.arrow.up")
            }
            .accessibilityIdentifier("share.episode")
        }
    }
}
