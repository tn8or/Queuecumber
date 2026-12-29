// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import java.time.Instant

/** The same moment as the Swift tests' Date(timeIntervalSince1970: 1_796_191_200). */
val now: Instant = Instant.ofEpochSecond(1_796_191_200)

/** A feed with one episode per title, ep-0 newest, a day apart. */
fun feed(titles: List<String>, title: String = "Pickled Thoughts", author: String? = "Example Studio") = ParsedFeed(
    title = title,
    author = author,
    artworkUrl = "https://example.com/art.jpg",
    podcastGuid = null,
    episodes = titles.mapIndexed { index, episodeTitle ->
        ParsedEpisode(
            guid = "ep-$index",
            title = episodeTitle,
            publishedAt = now.epochSecond - index * 86_400L,
            duration = 1800.0,
            enclosure = Enclosure("https://cdn.example.com/$index.mp3", null, "audio/mpeg"),
            summary = null,
        )
    },
)

fun updated(feed: ParsedFeed, validators: Validators = Validators(), movedTo: String? = null) =
    FetchResult.Updated(feed, validators, movedTo)
