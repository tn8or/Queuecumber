// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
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
import dk.queuecumber.core.search.PodcastSearching
import dk.queuecumber.core.search.SearchProvider
import dk.queuecumber.core.search.SearchResult
import dk.queuecumber.core.storage.setQueue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Flip phones and other foldables. The emulator's display is given the size
 * and density of a flip phone's cover screen and its main one (`adb shell wm`),
 * which reaches the app as folding does: a new window size and density. The
 * emulator's hinge can't be bent, so half folded is a pretend fold, reported
 * to the app in place of Android's own. Every size goes to the
 * log as a screenshot (FailureReport.logScreenshot).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FoldTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val report = FailureReport(compose)

    @get:Rule
    val fold = WindowLayoutInfoPublisherRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private val realSearcher = onMain { app.model.searcher }
    private lateinit var keys: List<String>
    private lateinit var scenario: ActivityScenario<MainActivity>

    /** A screen in pixels and its density. In dp: main 360 x 840, wide cover 349 x 316, small cover 338 x 352, a big foldable opened 841 x 701. */
    private enum class Display(val width: Int, val height: Int, val density: Int) {
        Main(1080, 2520, 480),
        WideCover(1048, 948, 480),
        SmallCover(720, 748, 340),

        /** Half a real one's pixels and density: Android 10 allows at most twice the emulator's own width. */
        Opened(1104, 920, 210),
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun show(display: Display) {
        shell("wm size ${display.width}x${display.height}")
        shell("wm density ${display.density}")
        // The activity may be made anew on the way: ask whichever one is there.
        waitUntil(message = "the window on $display") {
            var fits = false
            runCatching {
                scenario.onActivity {
                    val view = it.window.decorView
                    fits = view.width == display.width && view.height == display.height &&
                        it.resources.configuration.densityDpi == display.density
                }
            }
            fits
        }
        compose.waitForIdle()
    }

    private fun seed(name: String, asset: String?) {
        val file = if (asset == null) {
            writeTone(File(context.cacheDir, "fold-tone.wav"), 120.0)
        } else {
            File(context.cacheDir, asset).also { file ->
                instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
            }
        }
        val type = if (asset == null) "audio/wav" else "video/mp4"
        val seconds = if (asset == null) 120.0 else 20.0
        val library = app.library
        val show = library.subscribe("https://example.com/fold-$run.xml")
        val now = System.currentTimeMillis() / 1000
        val feed = ParsedFeed(
            title = "The Fold Show $run", author = "Tester", artworkUrl = null, podcastGuid = null,
            episodes = (0 until 3).map { i ->
                ParsedEpisode(
                    "fold-$run-$i", "$name $i, with a title long enough to need two lines", now - i * 3600, seconds,
                    Enclosure(Uri.fromFile(file).toString(), null, type), null,
                )
            },
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        keys = library.episodes(show).sortedBy { it.title }.map { it.key }
        library.setQueue(keys)
        onMain { app.model.reload() }
    }

    @Before fun launch() {
        onMain {
            app.graph.playback.pause()
            app.model.problemShown()
        }
        // Android's own "Viewing full screen" note would cover the app.
        shell("settings put secure immersive_mode_confirmations confirmed")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        show(Display.Main)
    }

    @After fun tearDown() {
        onMain {
            app.graph.playback.pause()
            app.model.problemShown()
            app.model.searcher = realSearcher
        }
        scenario.close()
        shell("wm size reset")
        shell("wm density reset")
    }

    private fun text(id: Int) = context.getString(id)

    private fun shoot(name: String) {
        compose.waitForIdle()
        Thread.sleep(1_500) // The emulator draws a new size a moment later.
        FailureReport.logScreenshot(name)
    }

    /** The screen around the video is there: on Android 10 it turned black after folding. */
    private fun assertDrawnAroundTheVideo() {
        val scrubber = compose.onNodeWithTag("scrubber").performScrollTo().fetchSemanticsNode().boundsInRoot
        compose.waitForIdle()
        Thread.sleep(500)
        val shot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val edge = shot.copy(Bitmap.Config.ARGB_8888, false).getPixel(4, scrubber.center.y.toInt())
        assertTrue("beside the scrubber: ${Integer.toHexString(edge)}", dark || Color.luminance(edge) > 0.5f)
    }

    private fun play() {
        compose.waitUntilAtLeastOneExists(hasTestTag("episode:" + keys[0]), 10_000)
        compose.onNodeWithTag("episode:" + keys[0]).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("miniPlayer"), 10_000)
        waitUntil(message = "playing") { app.graph.playback.isPlaying }
    }

    private fun openThePlayer() {
        compose.onNodeWithTag("miniPlayer").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
        // Slid all the way in.
        compose.waitForIdle()
    }

    /** All of it on screen, without scrolling. */
    private fun SemanticsNodeInteraction.assertWhollyVisible(what: String) {
        val node = fetchSemanticsNode()
        val shown = node.boundsInRoot
        assertTrue(
            "$what should be on screen whole: $shown of ${node.size}",
            shown.width >= node.size.width - 1 && shown.height >= node.size.height - 1 && node.size.height > 0,
        )
    }

    private fun assertThePlayerFits() {
        // From the top: the size before may have been scrolled to its last buttons.
        compose.onNodeWithTag("nowPlaying.title").performScrollTo()
        compose.onNodeWithTag("nowPlaying.title").assertWhollyVisible("the title")
        compose.onNodeWithTag("scrubber").assertWhollyVisible("the scrubber")
        compose.onNodeWithTag("playPause").assertWhollyVisible("play/pause")
    }

    private fun assertTheActionsFit() {
        for (label in listOf(R.string.go_to_series, R.string.next_episode)) {
            val button = compose.onNodeWithContentDescription(text(label)).performScrollTo()
            button.assertWhollyVisible(text(label))
            val size = button.fetchSemanticsNode().size
            assertTrue("${text(label)} is squeezed: $size", size.width >= size.height * 0.9)
        }
    }

    @Test fun nowPlayingFitsACoverScreen() {
        seed("Audio", null)
        play()
        openThePlayer()
        shoot("fold-main-player")
        assertTheActionsFit()
        for (cover in listOf(Display.WideCover, Display.SmallCover)) {
            show(cover)
            compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
            shoot("fold-$cover-player")
            assertThePlayerFits()
            assertTheActionsFit()
        }
        assertTrue("still playing", app.graph.playback.isPlaying)
    }

    @Test fun upNextHasRoomOnACoverScreen() {
        seed("Audio", null)
        play()
        for (cover in listOf(Display.WideCover, Display.SmallCover)) {
            show(cover)
            compose.waitUntilAtLeastOneExists(hasTestTag("list"), 10_000)
            shoot("fold-$cover-upnext")
            // Series, Topics and Suggestions are at the top of the list, and scroll away with the title.
            compose.onNodeWithText(text(R.string.mode_topics)).assertIsDisplayed()
            compose.onNodeWithTag("list").performTouchInput { swipeUp() }
            compose.waitForIdle()
            val list = compose.onNodeWithTag("list").fetchSemanticsNode().boundsInRoot
            val screen = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size
            assertTrue("the list gets $list of $screen", list.height >= screen.height * 0.4)
            shoot("fold-$cover-upnext-scrolled")
            compose.onNodeWithTag("list").performTouchInput { swipeDown() }
            compose.waitForIdle()
        }
        // The labels are gone, not the tabs.
        compose.onNodeWithTag("tab:Library").performClick()
        compose.waitUntilAtLeastOneExists(hasText("The Fold Show $run"), 10_000)
        shoot("fold-library")
    }

    @Test fun aVideoPlaysOnThroughFolding() {
        seed("Video", "clip-video.mp4")
        play()
        openThePlayer()
        show(Display.SmallCover)
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
        shoot("fold-SmallCover-video")
        assertDrawnAroundTheVideo()
        assertTrue("still playing on the cover screen", app.graph.playback.isPlaying)
        // Wider than high, it counts as sideways: the video alone.
        show(Display.WideCover)
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.fullScreenVideo"), 10_000)
        compose.onNodeWithTag("nowPlaying.fullScreenVideo.picture").assertWhollyVisible("the picture")
        shoot("fold-WideCover-video")
        show(Display.Main)
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 10_000)
        shoot("fold-main-video")
        assertDrawnAroundTheVideo()
        assertTrue("still playing unfolded", app.graph.playback.isPlaying)
        assertEquals(keys[0], onMain { app.graph.playback.current?.key })
    }

    @Test fun foldingKeepsASearch() {
        onMain {
            app.model.searcher = object : PodcastSearching {
                override fun supports(provider: SearchProvider) = true
                override fun search(term: String, provider: SearchProvider) =
                    listOf(SearchResult("Fold Search Result", "Tester", "https://fold-$run.invalid/feed.xml"))
            }
        }
        compose.onNodeWithContentDescription(text(R.string.add_series)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("searchField"), 5_000)
        compose.onNodeWithTag("searchField").performTextInput("fold")
        compose.onNodeWithTag("searchField").performImeAction()
        compose.waitUntilAtLeastOneExists(hasTestTag("result:Fold Search Result"), 10_000)

        for (display in listOf(Display.WideCover, Display.Main)) {
            show(display)
            compose.waitUntilAtLeastOneExists(hasTestTag("searchField"), 10_000)
            shoot("fold-$display-search")
            compose.waitUntilAtLeastOneExists(hasTestTag("result:Fold Search Result"), 5_000)
        }
    }

    /** Reports a fold through the middle of [display] and returns where it is, in pixels. */
    private fun bend(display: Display, state: FoldingFeature.State, orientation: FoldingFeature.Orientation): IntRange {
        val across = orientation == FoldingFeature.Orientation.HORIZONTAL
        val feature = FoldingFeature(
            windowBounds = Rect(0, 0, display.width, display.height),
            center = (if (across) display.height else display.width) / 2,
            size = 40,
            state = state,
            orientation = orientation,
        )
        fold.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(feature)))
        return if (across) feature.bounds.top..feature.bounds.bottom else feature.bounds.left..feature.bounds.right
    }

    private fun assertTheFoldIsClear(at: IntRange) {
        val picture = compose.onNodeWithTag("nowPlaying.picture")
        picture.assertWhollyVisible("the picture")
        val above = picture.fetchSemanticsNode().boundsInRoot
        assertTrue("the picture $above ends above the fold $at", above.bottom < at.first && above.height > 200)
        val below = listOf("nowPlaying.title", "scrubber", "playPause", "nowPlaying.series").associateWith { compose.onNodeWithTag(it) }
        for ((name, node) in below) {
            node.assertWhollyVisible(name)
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$name $bounds is below the fold $at", bounds.top > at.last)
        }
    }

    private fun halfFoldAndBack(name: String) {
        openThePlayer()
        for (display in listOf(Display.Main, Display.Opened)) {
            show(display)
            val at = bend(display, FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL)
            compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.halfFolded"), 10_000)
            shoot("fold-$display-half-$name")
            assertTheFoldIsClear(at)
            assertTrue("still playing half folded", app.graph.playback.isPlaying)

            // Flat again: the usual player.
            bend(display, FoldingFeature.State.FLAT, FoldingFeature.Orientation.HORIZONTAL)
            compose.waitUntilDoesNotExist(hasTestTag("nowPlaying.halfFolded"), 10_000)
            compose.onNodeWithTag("nowPlaying").assertIsDisplayed()
            assertTrue("still playing flat", app.graph.playback.isPlaying)
        }
        assertEquals(keys[0], onMain { app.graph.playback.current?.key })
    }

    @Test fun halfFoldedTheVideoIsAboveTheFoldAndTheButtonsBelow() {
        seed("Video", "clip-video.mp4")
        play()
        halfFoldAndBack("video")
    }

    @Test fun halfFoldedTheArtworkIsAboveTheFoldAndTheButtonsBelow() {
        seed("Audio", null)
        play()
        halfFoldAndBack("audio")
        // The buttons work there, and closing the phone brings the cover screen's player.
        show(Display.Main)
        bend(Display.Main, FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL)
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.halfFolded"), 10_000)
        compose.onNodeWithTag("playPause").performClick()
        waitUntil(message = "paused") { !app.graph.playback.isPlaying }
        compose.onNodeWithTag("playPause").performClick()
        waitUntil(message = "playing again") { app.graph.playback.isPlaying }
        fold.overrideWindowLayoutInfo(TestWindowLayoutInfo(emptyList()))
        show(Display.SmallCover)
        compose.waitUntilDoesNotExist(hasTestTag("nowPlaying.halfFolded"), 10_000)
        assertThePlayerFits()
        assertTrue("still playing closed", app.graph.playback.isPlaying)
    }

    @Test fun halfFoldedLikeABookKeepsTheUsualPlayer() {
        seed("Audio", null)
        play()
        openThePlayer()
        bend(Display.Main, FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL)
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.halfFolded"), 10_000)
        bend(Display.Main, FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.VERTICAL)
        compose.waitUntilDoesNotExist(hasTestTag("nowPlaying.halfFolded"), 10_000)
        compose.onNodeWithTag("nowPlaying").assertIsDisplayed()
    }
}
