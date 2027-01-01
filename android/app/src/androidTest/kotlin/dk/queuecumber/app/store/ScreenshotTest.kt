// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.store

import android.app.LocaleManager
import android.graphics.Bitmap
import android.os.LocaleList
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.playback.onMain
import dk.queuecumber.app.playback.waitUntil
import dk.queuecumber.app.ui.TestScreen
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The Google Play screenshots, the same scenes as the App Store's
 * (ScreenshotTests.swift), from the made-up library ([ScreenshotSeed]).
 * Runs only from the screenshot workflow (android-screenshots.yml), on a
 * fresh emulator, with `-e screenshots 1` and `-e language en|da`; each
 * screen is saved full size in the app's files/screenshots for the
 * workflow to collect.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val arguments = InstrumentationRegistry.getArguments()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val danish = arguments.getString("language") == "da"
    private val folder = File(context.filesDir, "screenshots")

    @Before fun only() {
        assumeTrue("Google Play screenshots are made by the screenshot workflow.", arguments.getString("screenshots") == "1")
    }

    /** The whole screen, status bar included, at full resolution. */
    private fun shoot(name: String) {
        compose.waitForIdle()
        Thread.sleep(1_000) // Let animations and artwork settle.
        onMain { app.model.problemShown() }
        compose.waitForIdle()
        val screen = TestScreen.take() ?: error("no screenshot")
        folder.mkdirs()
        File(folder, "$name.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 30_000)

    @Test fun googlePlayScreenshots() {
        onMain {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(if (danish) "da" else "en")
        }
        // The app's player must be made on the main thread (Media3).
        onMain { app.model }
        val seed = ScreenshotSeed(instrumentation.context, danish)
        seed.put(app)
        onMain { app.model.searcher = seed.search }
        app.settings.downloads = app.settings.downloads.copy(autoDownload = false)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        onMain { app.model.reload() }

        // 1. Up Next, ranked from the made-up listening.
        compose.waitUntilAtLeastOneExists(hasTestTag("list"), 30_000)
        waitUntil(timeoutMillis = 30_000, message = "Up Next") { app.model.snapshot.queue.isNotEmpty() }
        shoot("01-up-next")

        // 2. Topics found on the device from the episodes' keywords.
        compose.onNodeWithText(context.getString(R.string.mode_topics)).performClick()
        Thread.sleep(3_000)
        shoot("02-topics")
        compose.onNodeWithText(context.getString(R.string.mode_series)).performClick()

        // 3. The player, partway into an episode, paused.
        val first = app.model.snapshot.queue.first()
        compose.onNode(hasTestTag("episode:" + first.key)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("miniPlayer"), 30_000)
        compose.onNodeWithTag("miniPlayer").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("nowPlaying.title"), 30_000)
        waitUntil(timeoutMillis = 30_000, message = "playing") { app.graph.playback.isPlaying }
        compose.onNodeWithTag("playPause").performClick()
        waitUntil(message = "paused") { !app.graph.playback.isPlaying }
        // The scrubber's value is the share of the episode heard.
        compose.onNodeWithTag("scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(0.37f) }
        shoot("03-now-playing")
        compose.onNode(hasContentDescription(context.getString(R.string.close))).performClick()
        compose.waitUntilDoesNotExist(hasTestTag("nowPlaying"), 10_000)

        // 4. Latest episodes from every series.
        compose.onNodeWithTag("tab:Latest").performClick()
        shoot("04-latest")

        // 5. Library, then one series.
        compose.onNodeWithTag("tab:Library").performClick()
        val quiet = seed.showTitle("engine")
        compose.waitUntilAtLeastOneExists(hasTestTag("list"), 10_000)
        shoot("05-library")
        compose.onNodeWithTag("list").performScrollToNode(hasText(quiet))
        compose.onNodeWithText(quiet).performClick()
        // Its episodes load after the page opens: wait for them, not a fixed time.
        waitFor(seed.firstEpisodeTitle("engine"))
        Thread.sleep(1_000) // And for the cover, read from disk.
        shoot("06-series")
        compose.onNodeWithTag("tab:UpNext").performClick()

        // 6. Searching for a series.
        compose.onNode(hasContentDescription(context.getString(R.string.add_series))).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("searchField"), 10_000)
        compose.onNodeWithTag("searchField").performTextInput(if (danish) "have" else "gardening")
        compose.onNodeWithTag("searchField").performImeAction()
        waitFor(if (danish) "Haven efter mørke" else "Gardening After Dark")
        shoot("07-search")
        compose.onNode(hasContentDescription(context.getString(R.string.cancel))).performClick()

        // 7. Settings: sync and the search provider.
        compose.onNodeWithTag("tab:Profile").performClick()
        compose.onNodeWithTag("list").performScrollToNode(hasText(context.getString(R.string.search_with)))
        shoot("08-settings")
        scenario.close()
    }
}
