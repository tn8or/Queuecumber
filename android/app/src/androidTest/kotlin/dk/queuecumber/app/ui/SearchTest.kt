// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.search.PodcastSearching
import dk.queuecumber.core.search.SearchProvider
import dk.queuecumber.core.search.SearchResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * Searching for a series (SearchUITests.swift on iOS): the term goes to the
 * provider (a stand-in here), the result shows with its + button, and
 * tapping it shows more, read from its feed (a stand-in too).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SearchTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val report = FailureReport(compose)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private val feed = "https://search-$run.invalid/feed.xml"
    private val asked = mutableListOf<String>()
    private val realSearcher = app.model.searcher
    private val realPreviews = app.model.previewFeeds
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun launch() {
        app.model.searcher = object : PodcastSearching {
            override fun supports(provider: SearchProvider) = true
            override fun search(term: String, provider: SearchProvider): List<SearchResult> {
                asked += term
                return listOf(SearchResult("Test Search Result", "Tester", feed))
            }
        }
        app.model.previewFeeds = { address ->
            check(address == feed) { "previewed $address" }
            ParsedFeed(
                title = "Test Search Result", author = "Tester", artworkUrl = null, podcastGuid = null,
                episodes = listOf(
                    ParsedEpisode("p-0", "Test Preview Episode", 1_796_000_000L, 1800.0, Enclosure("https://search-$run.invalid/0.mp3", null, "audio/mpeg"), null),
                ),
                description = "A series found in a test.",
            )
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun close() {
        app.model.searcher = realSearcher
        app.model.previewFeeds = realPreviews
        scenario.close()
    }

    @Test fun searchingForASeries() {
        compose.onNodeWithContentDescription(context.getString(R.string.add_series)).performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("searchField"), 5_000)
        compose.onNodeWithTag("searchField").performTextInput("test")
        compose.onNodeWithTag("searchField").performImeAction()

        compose.waitUntilAtLeastOneExists(hasTestTag("result:Test Search Result"), 10_000)
        assertEquals(listOf("test"), asked)
        compose.waitUntilAtLeastOneExists(hasContentDescription(context.getString(R.string.subscribe_to, "Test Search Result")), 5_000)

        // Tapping the result shows more about it, with a Subscribe button.
        compose.onNodeWithTag("result:Test Search Result").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("seriesPreview"), 10_000)
        compose.waitUntilAtLeastOneExists(hasText("A series found in a test."), 10_000)
        compose.waitUntilAtLeastOneExists(hasTestTag("preview.subscribe"), 5_000)
        // Below the description, which on a short screen can be below the fold.
        compose.onNode(hasTestTag("seriesPreview.list")).performScrollToNode(hasText("Test Preview Episode"))
    }
}
