// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
import dk.queuecumber.core.storage.EpisodeTopics
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.saveTopics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

/** The Profile tab: settings are kept and reach the player; a heard topic opens its episodes. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProfileTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private val topic = "topic$run"
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var saved: Pair<dk.queuecumber.core.playback.PlaybackSettings, dk.queuecumber.core.downloads.DownloadSettings>

    @Before fun seed() {
        saved = app.settings.playback to app.settings.downloads
        val library = app.library
        val show = library.subscribe("https://example.com/profile-$run.xml")
        val feed = ParsedFeed(
            title = "Profile Show $run", author = null, artworkUrl = null, podcastGuid = null,
            episodes = listOf(
                ParsedEpisode("profile-$run", "Topic episode $run", System.currentTimeMillis() / 1000, 60.0, Enclosure("https://example.com/p.mp3", null, "audio/mpeg"), null),
            ),
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        val episode = library.episodes(show).single()
        val now = Instant.now()
        library.saveTopics(EpisodeTopics(episode.key, listOf(topic), null, EpisodeTopics.Source.Language, "test", "hash", now))
        library.record(ListeningEvent(episodeKey = episode.key, podcastKey = show, kind = ListeningEventKind.Finished, at = now))
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun restore() {
        scenario.close()
        onMain {
            app.model.updatePlayback { saved.first }
            app.model.updateDownloads { saved.second }
        }
    }

    @Test fun settingsAreKeptAndReachThePlayer() {
        compose.onNodeWithTag("tab:Profile").performClick()
        val before = app.settings.playback.autoplay
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("setting:autoplay"))
        compose.onNodeWithTag("setting:autoplay").performClick()
        waitUntil(message = "autoplay saved") { app.settings.playback.autoplay != before }
        assertEquals(!before, onMain { app.graph.playback.settings.autoplay })

        // Skip back: pick 45 seconds from the menu.
        compose.onNodeWithTag("list").performScrollToNode(hasText(context.getString(R.string.skip_back_setting)))
        compose.onNodeWithText(context.getString(R.string.skip_back_setting)).performClick()
        compose.onNodeWithText(context.resources.getQuantityString(R.plurals.seconds, 45, 45)).performClick()
        waitUntil(message = "skip back saved") { app.settings.playback.skipBack == 45.0 }
        assertEquals(45.0, onMain { app.graph.playback.settings.skipBack }, 0.0)

        val wifi = app.settings.downloads.wifiOnly
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("setting:wifiOnly"))
        compose.onNodeWithTag("setting:wifiOnly").performClick()
        waitUntil(message = "Wi-Fi only saved") { app.settings.downloads.wifiOnly != wifi }
    }

    @Test fun aHeardTopicOpensItsEpisodes() {
        compose.onNodeWithTag("tab:Profile").performClick()
        waitUntil(message = "topic heard") { app.model.snapshot.heardTopics.any { it.topic == topic } }
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("topic:$topic"))
        compose.onNodeWithTag("topic:$topic").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Topic episode $run"), 10_000)
    }
}
