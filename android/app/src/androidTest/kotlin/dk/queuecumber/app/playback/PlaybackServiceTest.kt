// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.listeningEvents
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.queue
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
 * The media session as the notification, headphones and the car see it:
 * their buttons reach the PlaybackController, and what it plays shows up
 * in the session with its title. Uses the app's own graph and service.
 */
@RunWith(AndroidJUnit4::class)
class PlaybackServiceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph = onMain { (context.applicationContext as QueuecumberApplication).graph }
    private lateinit var controller: MediaController
    private lateinit var show: String
    private lateinit var keys: List<String>

    @Before fun setUp() {
        val tone = Uri.fromFile(writeTone(File(context.cacheDir, "tone-120s.wav"), 120.0)).toString()
        onMain {
            graph.playback.pause()
            show = graph.library.subscribe("https://example.com/${UUID.randomUUID()}.xml")
            val feed = ParsedFeed(
                title = "Service Test Show",
                author = null,
                artworkUrl = null,
                podcastGuid = null,
                episodes = (0 until 2).map { index ->
                    ParsedEpisode(
                        guid = "service-$index",
                        title = "Service episode $index",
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
        val future = onMain { MediaController.Builder(context, token).buildAsync() }
        controller = future.get(10, TimeUnit.SECONDS)
    }

    @After fun tearDown() = onMain {
        graph.playback.pause()
        controller.release()
    }

    @Test fun showsWhatTheControllerPlays() {
        onMain { graph.playback.play(keys[0], ListeningSource.UpNext) }
        waitUntil(message = "session playing") { controller.isPlaying }
        onMain { assertEquals("Service episode 0", controller.mediaMetadata.title.toString()) }
    }

    /** The car makes the series' name a link to the series' page in [CarLibrary]. */
    @Test fun theSeriesNameLinksToTheSeriesInTheCar() {
        onMain { graph.playback.play(keys[0], ListeningSource.UpNext) }
        waitUntil(message = "session playing") { controller.isPlaying }
        onMain {
            val playing = controller.mediaMetadata
            assertEquals(graph.library.podcast(show)?.title, playing.subtitle.toString())
            assertEquals("show:$show", playing.extras?.getString("androidx.car.app.mediaextensions.KEY_SUBTITLE_LINK_MEDIA_ID"))
        }
    }

    @Test fun pauseFromTheSessionReachesTheController() {
        onMain { graph.playback.play(keys[0]) }
        waitUntil(message = "session playing") { controller.isPlaying }
        onMain { controller.pause() }
        waitUntil(message = "controller paused") { !graph.playback.isPlaying }
        waitUntil(message = "session paused") { !controller.isPlaying }
        onMain { controller.play() }
        waitUntil(message = "controller playing again") { graph.playback.isPlaying }
    }

    @Test fun nextSkipsTimeAndIsSavedLikeATapInTheApp() {
        onMain {
            graph.playback.settings = graph.playback.settings.copy(buttonsSkipEpisodes = false)
            graph.playback.play(keys[0])
        }
        waitUntil(message = "session playing") { controller.isPlaying }
        onMain {
            assertTrue(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
            controller.seekToNext()
        }
        waitUntil(message = "skipped 30 s") { graph.playback.position >= 29.0 }
        waitUntil(message = "position saved") { (graph.library.playState(keys[0])?.position ?: 0.0) >= 29.0 }
    }

    @Test fun nextMovesToTheNextEpisodeWhenSet() {
        onMain {
            graph.playback.settings = graph.playback.settings.copy(buttonsSkipEpisodes = true)
            graph.playback.play(keys[0])
        }
        waitUntil(message = "session playing") { controller.isPlaying }
        onMain { controller.seekToNext() }
        waitUntil(message = "next episode") { graph.playback.current?.key == keys[1] }
        onMain {
            val kinds = graph.library.listeningEvents().filter { it.episodeKey == keys[0] }.map { it.kind }
            assertTrue(ListeningEventKind.Skipped in kinds)
            graph.playback.settings = graph.playback.settings.copy(buttonsSkipEpisodes = false)
        }
        waitUntil(message = "title of the next episode") { controller.mediaMetadata.title.toString() == "Service episode 1" }
    }

    /** What Android Auto's assistant sends for "Play podcasts": a request with no media id. */
    @Test fun aVoiceRequestWithoutANamePlaysUpNext() {
        onMain { controller.setMediaItem(voiceRequest("")) }
        waitUntil(message = "first of Up Next") { graph.playback.current?.key == keys[0] && graph.playback.isPlaying }
    }

    @Test fun aVoiceRequestForASeriesPlaysThatSeries() {
        onMain {
            // Up Next starts with another series.
            val other = graph.library.subscribe("https://example.com/${UUID.randomUUID()}.xml")
            val tone = Uri.fromFile(File(context.cacheDir, "tone-120s.wav")).toString()
            val episode = ParsedEpisode("other", "Other episode", 1_796_000_000L, 120.0, Enclosure(tone, null, "audio/wav"), null)
            graph.library.apply(FetchResult.Updated(ParsedFeed("Voice Other", null, null, null, listOf(episode)), Validators(), null), other)
            graph.library.setQueue(listOf(keys[0]) + graph.library.episodes(other).map { it.key })
            controller.setMediaItem(voiceRequest("Voice Other"))
        }
        waitUntil(message = "the series asked for") { graph.playback.current?.title == "Other episode" }
    }

    private fun voiceRequest(query: String) = MediaItem.Builder()
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build())
        .build()

    @Test fun skipThisEpisodeButtonMovesOnWithoutHoldingItAgainstTheSeries() {
        onMain { graph.playback.play(keys[0]) }
        waitUntil(message = "session playing") { controller.isPlaying }
        onMain {
            assertTrue(controller.mediaButtonPreferences.any { it.sessionCommand?.customAction == PlaybackService.SKIP_EPISODE.customAction })
            controller.sendCustomCommand(PlaybackService.SKIP_EPISODE, Bundle.EMPTY)
        }
        waitUntil(message = "next episode") { graph.playback.current?.key == keys[1] }
        onMain {
            val kinds = graph.library.listeningEvents().filter { it.episodeKey == keys[0] }.map { it.kind }
            assertTrue(ListeningEventKind.Dismissed in kinds)
            assertTrue(ListeningEventKind.Skipped !in kinds)
            assertTrue(graph.library.queue().none { it.episodeKey == keys[0] })
        }
    }
}
