// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.content.ComponentName
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.listeningEvents
import dk.queuecumber.core.storage.setQueue
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The browse tree as Android Auto sees it, through a Media3 browser on the
 * app's own service: folders, Up Next in queue order, shows and their
 * episodes, and playing an episode picked in the car.
 */
@RunWith(AndroidJUnit4::class)
class CarLibraryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph = onMain { (context.applicationContext as QueuecumberApplication).graph }
    private lateinit var browser: MediaBrowser
    private lateinit var show: String
    private lateinit var keys: List<String>

    @Before fun setUp() {
        val tone = Uri.fromFile(writeTone(File(context.cacheDir, "tone-120s.wav"), 120.0)).toString()
        onMain {
            graph.playback.pause()
            show = graph.library.subscribe("https://example.com/${UUID.randomUUID()}.xml")
            val feed = ParsedFeed(
                title = "Car Test Show",
                author = null,
                artworkUrl = null,
                podcastGuid = null,
                episodes = (0 until 2).map { index ->
                    ParsedEpisode(
                        guid = "car-$index",
                        title = "Car episode $index",
                        publishedAt = 1_796_000_000L + index,
                        duration = 120.0,
                        enclosure = Enclosure(tone, null, "audio/wav"),
                        summary = null,
                    )
                },
            )
            graph.library.apply(FetchResult.Updated(feed, Validators(), null), show)
            keys = graph.library.episodes(show).map { it.key }.reversed()
            graph.library.setQueue(keys)
        }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = onMain { MediaBrowser.Builder(context, token).buildAsync() }
        browser = future.get(10, TimeUnit.SECONDS)
    }

    @After fun tearDown() = onMain {
        graph.playback.pause()
        browser.release()
    }

    private fun children(parentId: String): List<MediaItem> {
        val result: LibraryResult<*> = onMain { browser.getChildren(parentId, 0, 100, null) }.get(10, TimeUnit.SECONDS)
        assertEquals("children of $parentId", LibraryResult.RESULT_SUCCESS, result.resultCode)
        @Suppress("UNCHECKED_CAST")
        return (result.value as List<MediaItem>)
    }

    @Test fun rootHasTheFourFolders() {
        val root = onMain { browser.getLibraryRoot(null) }.get(10, TimeUnit.SECONDS)
        assertEquals("root", root.value?.mediaId)
        val folders = children("root")
        assertEquals(listOf("upNext", "topics", "latest", "library"), folders.map { it.mediaId })
        assertTrue(folders.all { it.mediaMetadata.isBrowsable == true })
    }

    @Test fun upNextIsTheQueueInOrder() {
        val items = children("upNext")
        assertEquals(keys.map { "episode:$it" }, items.map { it.mediaId })
        assertEquals("Car episode 0", items.first().mediaMetadata.title.toString())
        assertTrue(items.all { it.mediaMetadata.isPlayable == true })
    }

    @Test fun libraryHasTheShowAndItsEpisodes() {
        val shows = children("library")
        val item = shows.single { it.mediaId == "show:$show" }
        assertEquals("Car Test Show", item.mediaMetadata.title.toString())
        val episodes = children(item.mediaId)
        assertEquals(keys.map { "episode:$it" }.toSet(), episodes.map { it.mediaId }.toSet())
        // The series, then how old the episode is, as in CarPlay.
        assertTrue(episodes.all { it.mediaMetadata.subtitle.toString().startsWith("Car Test Show · ") })
    }

    @Test fun latestShowsTheEpisodesAge() {
        // Other tests' shows may come first in Latest: any dated episode will do.
        val latest = children("latest")
        assertTrue(latest.any { Regex(".+ · \\S.*").matches(it.mediaMetadata.subtitle.toString()) })
    }

    @Test fun unknownFolderIsAnError() {
        val result = onMain { browser.getChildren("nothing", 0, 100, null) }.get(10, TimeUnit.SECONDS)
        assertTrue(result.resultCode != LibraryResult.RESULT_SUCCESS)
    }

    @Test fun pickingAnEpisodePlaysItFromTheCar() {
        onMain {
            browser.setMediaItem(MediaItem.Builder().setMediaId("episode:${keys[1]}").build())
            browser.prepare()
            browser.play()
        }
        waitUntil(message = "picked episode playing") { graph.playback.current?.key == keys[1] && graph.playback.isPlaying }
        waitUntil(message = "listened from the car") {
            graph.library.listeningEvents().any { it.episodeKey == keys[1] && it.source == ListeningSource.Car }
        }
    }
}
