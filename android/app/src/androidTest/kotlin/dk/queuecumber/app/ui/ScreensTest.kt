// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.playback.onMain
import dk.queuecumber.app.playback.waitUntil
import dk.queuecumber.app.playback.writeTone
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.setQueue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * The screens on a real Android: a seeded show (local audio, no network)
 * in Up Next, Latest and Library; play from a row, the mini player and Now
 * Playing; the row menu and the swipe.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private val showTitle = "Screens Show $run"
    private lateinit var keys: List<String>
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun seed() {
        val library = app.library
        val tone = Uri.fromFile(writeTone(File(context.cacheDir, "screens-tone.wav"), 120.0)).toString()
        val show = library.subscribe("https://example.com/screens-$run.xml")
        val now = System.currentTimeMillis() / 1000
        val feed = ParsedFeed(
            title = showTitle, author = "Tester", artworkUrl = null, podcastGuid = null,
            episodes = (0 until 3).map { i ->
                ParsedEpisode("screens-$run-$i", "Episode $i of $run", now - i * 3600, 120.0, Enclosure(tone, null, "audio/wav"), null)
            },
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        keys = library.episodes(show).sortedBy { it.title }.map { it.key }
        library.setQueue(keys)
        onMain {
            app.graph.playback.pause()
            // Earlier tests' feeds that can't load leave a problem, whose snackbar would sit over the mini player.
            app.model.problemShown()
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun tearDown() {
        onMain {
            app.graph.playback.pause()
            // A problem left from a test (a feed that can't load) would show again in the next one.
            app.model.problemShown()
        }
        scenario.close()
    }

    private fun title(i: Int) = "Episode $i of $run"

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)

    @Test fun playsFromUpNextAndOpensNowPlaying() {
        waitFor(title(0))
        compose.onNodeWithText(title(0)).performClick()

        compose.waitUntilAtLeastOneExists(hasTestTag("miniPlayer"), 10_000)
        waitUntil(message = "playing") { app.graph.playback.isPlaying }
        assertEquals(keys[0], onMain { app.graph.playback.current?.key })

        compose.onNodeWithTag("miniPlayer").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying"), 10_000)
        compose.onNodeWithTag("playPause").performClick()
        waitUntil(message = "paused") { !app.graph.playback.isPlaying }
        val play = context.getString(R.string.play)
        compose.waitUntilAtLeastOneExists(hasTestTag("playPause") and hasContentDescription(play), 5_000)
        compose.onNodeWithContentDescription(context.getString(R.string.close)).performClick()
        compose.waitUntilDoesNotExist(hasTestTag("nowPlaying"), 5_000)
    }

    @Test fun skipFromTheRowMenuLeavesUpNext() {
        waitFor(title(1))
        compose.onNode(hasTestTag("episode:" + keys[1])).assertIsDisplayed()
        // The row's ⋮ menu.
        compose.onNode(
            hasContentDescription(context.getString(R.string.more)) and hasAnyAncestor(hasTestTag("episode:" + keys[1])),
        ).performClick()
        compose.onNodeWithText(context.getString(R.string.skip_episode)).performClick()

        waitUntil(message = "out of the queue") { keys[1] !in app.library.queue().map { it.episodeKey } }
        compose.waitUntilDoesNotExist(hasTestTag("episode:" + keys[1]), 5_000)
    }

    @Test fun swipeRightPlaysNext() {
        compose.onNodeWithTag("tab:Latest").performClick()
        // Other tests' shows may be newer, so the row can be below the screen, where a lazy list hasn't made it yet.
        waitUntil(message = "in Latest") { app.model.snapshot.latest.any { it.key == keys[2] } }
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("episode:" + keys[2]))
        compose.onNodeWithTag("episode:" + keys[2]).performTouchInput { swipeRight() }
        // Play Next puts it right after the top of the queue.
        waitUntil(message = "moved up") { app.library.queue().map { it.episodeKey }.indexOf(keys[2]) == 1 }
    }

    @Test fun libraryOpensTheShowPage() {
        compose.onNodeWithTag("tab:Library").performClick()
        waitUntil(message = "in Library") { app.model.snapshot.subscriptions.any { it.title == showTitle } }
        compose.onNodeWithTag("list").performScrollToNode(hasText(showTitle))
        compose.onNodeWithText(showTitle).performClick()
        waitFor(title(0))
        compose.onNodeWithText(context.getString(R.string.unsubscribe)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
        waitFor(context.getString(R.string.library))
    }

    @Test fun goToSeriesFromNowPlayingOpensTheSeriesPage() = opensTheSeriesPage("nowPlaying.series")

    /** Tapping the series' name under the title does what the series button does. */
    @Test fun theSeriesNameInNowPlayingOpensTheSeriesPage() = opensTheSeriesPage("nowPlaying.seriesName")

    private fun opensTheSeriesPage(tag: String) {
        waitFor(title(0))
        compose.onNodeWithText(title(0)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("miniPlayer"), 10_000)
        // Tapped while the mini player still slides in, the tap can miss it.
        waitUntil(message = "playing") { app.graph.playback.isPlaying }
        compose.waitForIdle()
        compose.onNodeWithTag("miniPlayer").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying"), 10_000)
        compose.onNodeWithTag(tag).performClick()
        compose.waitUntilDoesNotExist(hasTestTag("nowPlaying"), 5_000)
        // The series' page, with its Unsubscribe button, under the mini player.
        compose.waitUntilAtLeastOneExists(hasText(context.getString(R.string.unsubscribe)), 10_000)
        compose.onNodeWithTag("miniPlayer").assertIsDisplayed()
    }
}
