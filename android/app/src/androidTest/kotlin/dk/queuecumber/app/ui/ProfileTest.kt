// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.GenerativeModel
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
import dk.queuecumber.core.storage.episodeTopics
import dk.queuecumber.core.topics.TopicModel
import dk.queuecumber.core.topics.TopicText
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.UUID

/** The Profile tab: settings are kept and reach the player; a heard topic opens its episodes. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProfileTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val report = FailureReport(compose)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val run = UUID.randomUUID().toString().take(8)
    private val topic = "topic$run"
    private val onceTopic = "once$run"
    private lateinit var sourdough: String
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
                ParsedEpisode("again-$run", "More on it $run", System.currentTimeMillis() / 1000 - 30, 60.0, Enclosure("https://example.com/a.mp3", null, "audio/mpeg"), null),
                ParsedEpisode("once-$run", "Only once $run", System.currentTimeMillis() / 1000 - 90, 60.0, Enclosure("https://example.com/o.mp3", null, "audio/mpeg"), null),
                ParsedEpisode(
                    "words-$run", "Sourdough $run", System.currentTimeMillis() / 1000 - 60, 60.0,
                    Enclosure("https://example.com/w.mp3", null, "audio/mpeg"),
                    "We bake with a starter. The starter needs flour, the starter needs water, and the starter needs time.",
                ),
            ),
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        val episodes = library.episodes(show)
        sourdough = episodes.single { it.guid == "words-$run" }.key
        val now = Instant.now()
        // Stored as the tagger would, so it isn't tagged again while the test runs:
        // the topic of two played episodes, which Profile shows, and one of only one.
        val tagger = app.topicExtractor().name
        for ((guid, topics) in listOf("profile-$run" to listOf(topic), "again-$run" to listOf(topic), "once-$run" to listOf(onceTopic))) {
            val episode = episodes.single { it.guid == guid }
            val text = TopicText.of(episode, feed.title)
            library.saveTopics(EpisodeTopics(episode.key, topics, null, EpisodeTopics.Source.Language, tagger, text.hash, now))
            library.record(ListeningEvent(episodeKey = episode.key, podcastKey = show, kind = ListeningEventKind.Finished, at = now))
        }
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
        // The topic rows above the settings first, so they can't move a row as it's tapped.
        waitUntil(message = "topics heard") { app.model.snapshot.heardTopics.any { it.topic == onceTopic } }
        compose.waitForIdle()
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
        // Its section is one list item, so scrolling to it can leave this row
        // under the tab bar: click it through its semantics rather than a tap.
        compose.onNodeWithTag("setting:wifiOnly").performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(message = "Wi-Fi only saved") { app.settings.downloads.wifiOnly != wifi }
    }

    @Test fun aHeardTopicOpensItsEpisodes() {
        compose.onNodeWithTag("tab:Profile").performClick()
        waitUntil(message = "topic heard") { app.model.snapshot.heardTopics.any { it.topic == topic } }
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("topic:$topic"))
        compose.onNodeWithTag("topic:$topic").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Topic episode $run"), 10_000)
    }

    @Test fun aTopicOfOneEpisodeIsOnlyInAllTopics() {
        compose.onNodeWithTag("tab:Profile").performClick()
        waitUntil(message = "topics heard") { app.model.snapshot.heardTopics.any { it.topic == onceTopic } }
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("topic:$topic"))
        assertEquals(0, compose.onAllNodesWithTag("topic:$onceTopic").fetchSemanticsNodes().size)
        compose.onNodeWithTag("list").performScrollToNode(hasText(context.getString(R.string.all_topics)))
        compose.onNodeWithText(context.getString(R.string.all_topics)).performClick()
        compose.onNodeWithTag("allTopics").performScrollToNode(hasText(context.getString(R.string.in_one_episode)))
        compose.onNodeWithTag("allTopics").performScrollToNode(hasTestTag("topic:$onceTopic"))
        compose.onNodeWithTag("topic:$onceTopic").assertExists()
    }

    @Test fun profileSaysWhenGeminiNanoIsOnItsWay() {
        val before = app.nano.model
        try {
            app.nano.model = { modelBeingDownloaded() }
            onMain { app.model.retagTopics() }
            waitUntil(timeoutMillis = 20_000, message = "Nano on its way") { app.model.topicModel == TopicModel.OnItsWay }
            compose.onNodeWithTag("tab:Profile").performClick()
            compose.onNodeWithTag("list").performScrollToNode(hasText(context.getString(R.string.topics_model_on_its_way)))
            compose.onNodeWithText(context.getString(R.string.topics_words)).assertExists()
        } finally {
            app.nano.model = before
        }
        // This phone's own answer again: the emulator has no Nano.
        onMain { app.model.retagTopics() }
        waitUntil(timeoutMillis = 20_000, message = "no Nano") { app.model.topicModel == TopicModel.Unavailable }
        compose.waitUntilDoesNotExist(hasTestTag("topicModelOnItsWay"), 10_000)
    }

    /** Stands in for ML Kit's model while the phone is fetching it. */
    private fun modelBeingDownloaded(): GenerativeModel = Proxy.newProxyInstance(
        GenerativeModel::class.java.classLoader, arrayOf(GenerativeModel::class.java),
    ) { _, method, _ ->
        if (method.name == "checkStatus") FeatureStatus.DOWNLOADING else throw UnsupportedOperationException(method.name)
    } as GenerativeModel

    @Test fun topicsAreFoundWhileTheAppIsOpenAndAgainOnRequest() {
        waitUntil(timeoutMillis = 20_000, message = "topics found") {
            app.library.episodeTopics(listOf(sourdough))[sourdough]?.topics?.any { it.equals("starter", ignoreCase = true) } == true
        }
        val first = app.library.episodeTopics(listOf(sourdough)).getValue(sourdough).taggedAt
        compose.onNodeWithTag("tab:Profile").performClick()
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("findTopicsAgain"))
        compose.onNodeWithTag("findTopicsAgain").performClick()
        waitUntil(timeoutMillis = 20_000, message = "topics found again") {
            app.library.episodeTopics(listOf(sourdough))[sourdough]?.taggedAt?.isAfter(first) == true
        }
    }
}
