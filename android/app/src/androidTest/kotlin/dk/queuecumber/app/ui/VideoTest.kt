// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.playback.onMain
import dk.queuecumber.app.playback.waitUntil
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.setQueue
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * A video episode (PlaybackUITests.swift on iOS, the same 20-second clip):
 * scrubbing lands where it was let go, paused or playing, and turned
 * sideways the video fills a phone's screen while a tablet keeps the player.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class VideoTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val report = FailureReport(compose)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private val title = "Video Episode $run"
    private lateinit var key: String
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun seed() {
        val clip = File(context.cacheDir, "clip-video.mp4")
        instrumentation.context.assets.open("clip-video.mp4").use { input -> clip.outputStream().use { input.copyTo(it) } }
        val library = app.library
        val show = library.subscribe("https://example.com/video-$run.xml")
        val feed = ParsedFeed(
            title = "Video Show $run", author = "Tester", artworkUrl = null, podcastGuid = null,
            episodes = listOf(ParsedEpisode("video-$run", title, System.currentTimeMillis() / 1000, 20.0, Enclosure(Uri.fromFile(clip).toString(), null, "video/mp4"), null)),
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        key = library.episodes(show).single().key
        library.setQueue(listOf(key))
        onMain {
            app.graph.playback.pause()
            app.model.problemShown()
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun tearDown() {
        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        onMain {
            app.graph.playback.pause()
            app.model.problemShown()
        }
        scenario.close()
    }

    private fun openThePlayer() {
        compose.waitUntilAtLeastOneExists(hasText(title), 10_000)
        compose.onNode(hasTestTag("episode:" + key)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("miniPlayer"), 10_000)
        waitUntil(message = "playing") { app.graph.playback.isPlaying }
        compose.onNodeWithTag("miniPlayer").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
    }

    private fun scrub(fraction: Float) {
        compose.onNodeWithTag("scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(fraction) }
    }

    private fun elapsedIn(vararg seconds: Int) = SemanticsMatcher("elapsed in ${seconds.toList()}") { node ->
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
        text in seconds.map { Format.clock(it.toDouble()) }
    }

    @Test fun scrubbingLandsWhereReleased() {
        openThePlayer()
        // Paused, so the time only moves when we move it.
        compose.onNodeWithTag("playPause").performScrollTo().performClick()
        waitUntil(message = "paused") { !app.graph.playback.isPlaying }
        compose.waitUntilAtLeastOneExists(hasTestTag("playPause") and hasContentDescription(context.getString(R.string.play)), 5_000)

        // Three quarters into 20 seconds is 0:15.
        scrub(0.75f)
        compose.waitUntilAtLeastOneExists(hasTestTag("elapsed") and elapsedIn(14, 15, 16), 10_000)
        compose.waitUntilAtLeastOneExists(hasTestTag("remaining") and hasText("-0:05").or(hasText("-0:04")).or(hasText("-0:06")), 5_000)
        // It stays there once the seek has landed, rather than going back.
        Thread.sleep(2_000)
        compose.onNode(hasTestTag("elapsed") and elapsedIn(14, 15, 16)).assertExists()

        // Playing, a scrub back to 0:05 plays on from there.
        compose.onNodeWithTag("playPause").performScrollTo().performClick()
        waitUntil(message = "playing again") { app.graph.playback.isPlaying }
        scrub(0.25f)
        compose.waitUntilAtLeastOneExists(hasTestTag("elapsed") and elapsedIn(4, 5, 6, 7, 8), 10_000)
        assertTrue("still playing", app.graph.playback.isPlaying)
    }

    @Test fun turnedSidewaysTheVideoFillsAPhonesScreen() {
        openThePlayer()
        val tablet = context.resources.configuration.smallestScreenWidthDp >= 600
        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        if (tablet) {
            // A tablet keeps the whole player in landscape, video included, as an iPad does.
            waitUntil(message = "landscape") { context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE }
            compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
            compose.onNode(hasTestTag("nowPlaying.fullScreenVideo")).assertDoesNotExist()
        } else {
            compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.fullScreenVideo"), 10_000)
            compose.onNode(hasTestTag("nowPlaying.title")).assertDoesNotExist()
            val video = compose.onNodeWithTag("nowPlaying.fullScreenVideo").fetchSemanticsNode().size
            var screen = IntArray(2)
            scenario.onActivity { screen = intArrayOf(it.window.decorView.width, it.window.decorView.height) }
            assertTrue("the video should fill the screen: $video of ${screen.toList()}", video.width >= screen[0] * 0.9 && video.height >= screen[1] * 0.9)
            // A tap brings the controls over the video: pause, and scrub, without turning it upright.
            compose.onNode(hasTestTag("nowPlaying.videoControls")).assertDoesNotExist()
            compose.onNodeWithTag("nowPlaying.fullScreenVideo").performClick()
            compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.videoControls"), 5_000)
            compose.onNodeWithTag("playPause").performClick()
            waitUntil(message = "paused from the full-screen controls") { !app.graph.playback.isPlaying }
            compose.onNodeWithTag("scrubber").assertExists()
            compose.onNodeWithTag("playPause").performClick()
            waitUntil(message = "playing again") { app.graph.playback.isPlaying }
        }
        // Back upright, the whole player returns, still playing.
        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
        compose.onNode(hasTestTag("nowPlaying.fullScreenVideo")).assertDoesNotExist()
        assertTrue("still playing", app.graph.playback.isPlaying)
    }
}
