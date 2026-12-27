// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.playback.onMain
import dk.queuecumber.app.playback.waitUntil
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FeedListImport
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.ShareLinks
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Add Series: pasting several addresses adds them all; the OPML export lists every series. No network needed. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AddShowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private val realPreviews = app.model.previewFeeds

    @After fun close() {
        app.model.previewFeeds = realPreviews
        onMain { app.model.sharedSeriesClosed() }
        scenario.close()
    }

    @Test fun pastingSeveralAddressesAddsThemAll() {
        compose.onNodeWithContentDescription(context.getString(R.string.add_series)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("addShow"), 5_000)
        // .invalid never resolves, so the fetch fails at once: the shows are added and tried again later.
        val addresses = listOf("https://a-$run.invalid/feed.xml", "https://b-$run.invalid/feed.xml")
        compose.onNodeWithTag("feedAddress").performTextInput(addresses.joinToString("\n"))
        compose.onNodeWithText(context.getString(R.string.add_count, 2)).performClick()

        waitUntil(timeoutMillis = 30_000, message = "both added") {
            app.library.subscriptions().count { it.feedUrl.contains(run) } == 2
        }
        compose.waitUntilAtLeastOneExists(hasText(context.getString(R.string.added_some, 2, 2)), 30_000)
    }

    @Test fun exportListsEverySeries() {
        app.library.subscribe("https://example.com/export-$run.xml")
        val opml = runBlocking { app.model.exportOpml() }
        val listed = FeedListImport.addresses(opml)
        assertTrue(listed.any { it.contains("export-$run") })
        assertTrue(listed.size >= app.library.subscriptions().size)
    }

    @Test fun aSharePageLinkOpensTheSeriesReadyToFollow() {
        val feed = "https://share-$run.invalid/feed.xml"
        app.model.previewFeeds = { address ->
            check(address == feed) { "previewed $address" }
            ParsedFeed(
                title = "Shared Series $run", author = "Sharer", artworkUrl = null, podcastGuid = null,
                episodes = (0 until 7).map { i ->
                    ParsedEpisode("s-$i", "Shared episode $i", 1_796_000_000L + i * 86_400, 1800.0, Enclosure("https://share-$run.invalid/$i.mp3", null, "audio/mpeg"), null)
                },
                description = "All about sharing.",
            )
        }
        val link = ShareLinks.page(ShareLinks.Shared(feed, "Shared Series $run"))!!
        // The app opened by the link, as the browser would (the scenario's own activity, so it closes after).
        scenario.close()
        scenario = ActivityScenario.launch(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClass(context, MainActivity::class.java))

        compose.waitUntilAtLeastOneExists(hasTestTag("seriesPreview"), 10_000)
        compose.waitUntilAtLeastOneExists(hasText("All about sharing."), 10_000)
        // The newest five, newest first.
        compose.waitUntilAtLeastOneExists(hasText("Shared episode 6"), 5_000)
        compose.waitUntilDoesNotExist(hasText("Shared episode 1"), 5_000)
        compose.onNodeWithTag("preview.subscribe").performClick()
        waitUntil(timeoutMillis = 30_000, message = "subscribed") { app.library.subscriptions().any { it.feedUrl == feed } }
        compose.waitUntilAtLeastOneExists(hasTestTag("preview.subscribed"), 10_000)
    }
}
