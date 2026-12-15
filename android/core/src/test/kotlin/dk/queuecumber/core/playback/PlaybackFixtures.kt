// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.setQueue
import java.time.Instant

/** A player that does nothing but remember what it was told. */
class FakeEngine : PlayerEngine {
    override var currentTime = 0.0
    override var duration: Double? = null
    override var onFinish: (() -> Unit)? = null

    var loaded: String? = null
        private set
    var loadedAt: Double? = null
        private set
    var rate: Float? = null
        private set
    var playing = false
        private set

    override fun load(url: String, startAt: Double) {
        loaded = url
        loadedAt = startAt
        currentTime = startAt
        playing = false
    }

    override fun play(rate: Float) {
        this.rate = rate
        playing = true
    }

    override fun pause() {
        playing = false
    }

    override fun seek(to: Double) {
        currentTime = to
    }

    override fun unload() {
        loaded = null
        playing = false
    }

    /** Plays to the end. */
    fun finish() {
        duration?.let { currentTime = it }
        playing = false
        onFinish?.invoke()
    }
}

/** The same moment as the Swift tests' Date(timeIntervalSince1970: 1_796_191_200). */
val start: Instant = Instant.ofEpochSecond(1_796_191_200)

/** A library with one show of three hour-long episodes, all queued oldest first, as in the Swift tests. */
class PlaybackFixture {
    val library = Library.inMemory()
    val engine = FakeEngine()
    val showKey = library.subscribe("https://example.com/feed", start)
    val keys: List<String>

    init {
        val feed = ParsedFeed(
            title = "Show",
            author = null,
            artworkUrl = null,
            podcastGuid = null,
            episodes = (0 until 3).map { index ->
                ParsedEpisode(
                    guid = "g$index",
                    title = "Episode $index",
                    publishedAt = 1_796_000_000L + index * 86_400L,
                    duration = 3600.0,
                    enclosure = Enclosure("https://cdn.example.com/$index.mp3", null, "audio/mpeg"),
                    summary = null,
                )
            },
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), showKey, start)
        keys = library.episodes(showKey).map { it.key }.reversed() // oldest first
        library.setQueue(keys)
    }
}
