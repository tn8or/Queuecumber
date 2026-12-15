// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import dk.queuecumber.core.storage.DownloadOrigin
import dk.queuecumber.core.storage.DownloadOrigin.Always
import dk.queuecumber.core.storage.DownloadOrigin.Auto
import dk.queuecumber.core.storage.DownloadOrigin.Manual
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.Podcast
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val now: Instant = Instant.ofEpochSecond(1_796_191_200)
private const val HOUR = 3600L
private const val DAY = 24 * HOUR
private const val MB = 1_000_000L

private fun ago(seconds: Long): Instant = now.minusSeconds(seconds)

internal fun show(key: String, policy: DownloadPolicy = DownloadPolicy.FollowQueue, max: Int = 3, unsubscribedAt: Instant? = null) =
    Podcast(
        key = key,
        feedUrl = "https://$key.example.com/feed",
        title = key,
        downloadPolicy = policy,
        alwaysMaxEpisodes = max,
        subscribedAt = ago(30 * DAY),
        unsubscribedAt = unsubscribedAt,
    )

internal fun ep(key: String, of: String, ageDays: Double = 0.0, bytes: Long? = 50 * MB, duration: Double? = null) = Episode(
    key = key,
    podcastKey = of,
    guid = key,
    title = key,
    publishedAt = ago((ageDays * DAY).toLong()),
    duration = duration,
    enclosureUrl = "https://cdn.example.com/$key.mp3",
    enclosureLength = bytes,
    firstSeenAt = now,
)

private fun dl(
    key: String,
    origin: DownloadOrigin,
    state: DownloadState = DownloadState.Done,
    finishedAgo: Long = HOUR,
    unwantedSince: Instant? = null,
) = DownloadRecord(
    episodeKey = key,
    state = state,
    localFile = if (state == DownloadState.Done) "$key.mp3" else null,
    bytes = 50 * MB,
    origin = origin,
    finishedAt = if (state == DownloadState.Done) ago(finishedAgo) else null,
    unwantedSince = unwantedSince,
)

private fun plan(
    shows: List<Podcast> = listOf(show("a")),
    episodes: List<Episode>,
    queue: List<String> = emptyList(),
    completed: Map<String, Instant> = emptyMap(),
    downloads: List<DownloadRecord> = emptyList(),
    settings: DownloadSettings = DownloadSettings(),
) = DownloadPlanner.plan(DownloadSnapshot(shows, episodes, queue, completed, downloads), settings, now)

private fun keys(plan: DownloadPlan) = plan.start.map { it.episodeKey }

/** Ported from QueuecumberKit/Tests/DownloadsTests/DownloadPlannerTests.swift. */
class DownloadPlannerTest {
    // Auto-download

    @Test fun downloadsTheTopFiveOfTheQueueInOrder() {
        val episodes = (1..7).map { ep("e$it", "a") }
        val result = plan(episodes = episodes, queue = episodes.map { it.key })
        assertEquals(listOf("e1", "e2", "e3", "e4", "e5"), keys(result))
        assertTrue(result.start.all { it.origin == Auto })
    }

    @Test fun skipsPlayedEpisodesAndNeverShows() {
        val shows = listOf(show("a"), show("n", DownloadPolicy.Never))
        val episodes = listOf(ep("a1", "a"), ep("n1", "n"), ep("a2", "a"), ep("a3", "a"))
        val result = plan(shows, episodes, listOf("a1", "n1", "a2", "a3"), mapOf("a1" to ago(HOUR)), settings = DownloadSettings(queueDepth = 2))
        assertEquals(listOf("a2", "a3"), keys(result))
    }

    @Test fun autoDownloadOffStartsNothingFromTheQueue() {
        val result = plan(episodes = listOf(ep("e1", "a")), queue = listOf("e1"), settings = DownloadSettings(autoDownload = false))
        assertTrue(result.start.isEmpty())
    }

    @Test fun doesNotRestartWhatIsAlreadyDownloadedOrQueued() {
        val episodes = (1..3).map { ep("e$it", "a") }
        val result = plan(
            episodes = episodes,
            queue = listOf("e1", "e2", "e3"),
            downloads = listOf(dl("e1", Auto), dl("e2", Auto, DownloadState.Queued)),
        )
        assertEquals(listOf("e3"), keys(result))
        assertTrue(result.remove.isEmpty())
    }

    // Always download

    @Test fun keepsTheNewestUnplayedEpisodes() {
        val shows = listOf(show("x", DownloadPolicy.Always, max = 2))
        val episodes = listOf(ep("x3", "x", 0.0), ep("x2", "x", 1.0), ep("x1", "x", 2.0))
        val result = plan(shows, episodes, completed = mapOf("x3" to ago(HOUR)))
        assertEquals(listOf("x2", "x1"), keys(result))
        assertTrue(result.start.all { it.origin == Always })
    }

    @Test fun olderEpisodesDropOutAfter24Hours() {
        val shows = listOf(show("x", DownloadPolicy.Always, max = 1))
        val episodes = listOf(ep("x2", "x", 0.0), ep("x1", "x", 1.0))
        val fresh = plan(shows, episodes, downloads = listOf(dl("x2", Always), dl("x1", Always)))
        assertEquals(mapOf("x1" to now), fresh.markUnwanted)
        assertTrue(fresh.remove.isEmpty())

        val later = plan(shows, episodes, downloads = listOf(dl("x2", Always), dl("x1", Always, unwantedSince = ago(25 * HOUR))))
        assertEquals(listOf("x1"), later.remove)
    }

    // Cleanup

    @Test fun autoDownloadLeavingTheTopStartsTheClock() {
        val episodes = (1..6).map { ep("e$it", "a") }
        // e6 was downloaded earlier but has been ranked out of the top 5.
        val result = plan(episodes = episodes, queue = episodes.map { it.key }, downloads = listOf(dl("e6", Auto)))
        assertEquals(mapOf("e6" to now), result.markUnwanted)
        assertTrue(result.remove.isEmpty())
    }

    @Test fun autoDownloadIsRemoved24HoursLater() {
        val result = plan(episodes = listOf(ep("e1", "a")), downloads = listOf(dl("e1", Auto, unwantedSince = ago(25 * HOUR))))
        assertEquals(listOf("e1"), result.remove)
    }

    @Test fun climbingBackWithin24HoursKeepsIt() {
        val result = plan(
            episodes = listOf(ep("e1", "a")),
            queue = listOf("e1"),
            downloads = listOf(dl("e1", Auto, unwantedSince = ago(5 * HOUR))),
        )
        assertEquals(listOf("e1"), result.clearUnwanted)
        assertTrue(result.remove.isEmpty())
        assertTrue(result.start.isEmpty())
    }

    @Test fun playedDownloadsGo24HoursAfterPlaying() {
        for (origin in listOf(Auto, Always, Manual)) {
            val recent = plan(episodes = listOf(ep("e1", "a")), completed = mapOf("e1" to ago(23 * HOUR)), downloads = listOf(dl("e1", origin)))
            assertTrue("$origin", recent.remove.isEmpty())
            assertEquals("$origin", mapOf("e1" to ago(23 * HOUR)), recent.markUnwanted)

            val old = plan(episodes = listOf(ep("e1", "a")), completed = mapOf("e1" to ago(25 * HOUR)), downloads = listOf(dl("e1", origin)))
            assertEquals("$origin", listOf("e1"), old.remove)
        }
    }

    @Test fun unplayedManualDownloadsStayWhenTheSwitchIsOff() {
        val result = plan(episodes = listOf(ep("e1", "a")), downloads = listOf(dl("e1", Manual, finishedAgo = 100 * DAY)))
        assertTrue(result.remove.isEmpty())
        assertTrue(result.markUnwanted.isEmpty())
    }

    @Test fun manualDownloadsExpireAfterXDaysWhenTheSwitchIsOn() {
        val result = plan(
            episodes = listOf(ep("old", "a"), ep("new", "a")),
            downloads = listOf(dl("old", Manual, finishedAgo = 8 * DAY), dl("new", Manual, finishedAgo = 6 * DAY)),
            settings = DownloadSettings(keepManualDays = 7),
        )
        assertEquals(listOf("old"), result.expire)
        assertTrue(result.remove.isEmpty())
    }

    @Test fun alwaysDownloadsFollowTheXDaysSwitchToo() {
        val result = plan(
            shows = listOf(show("x", DownloadPolicy.Always, max = 3)),
            episodes = listOf(ep("x1", "x")),
            downloads = listOf(dl("x1", Always, finishedAgo = 8 * DAY)),
            settings = DownloadSettings(keepManualDays = 7),
        )
        assertEquals(listOf("x1"), result.expire)
        assertTrue(result.start.isEmpty())
    }

    @Test fun expiredDownloadsAreNotDownloadedStraightBack() {
        val expired = DownloadRecord(episodeKey = "x1", state = DownloadState.Expired, origin = Always)
        val stillWanted = plan(
            shows = listOf(show("x", DownloadPolicy.Always, max = 3)),
            episodes = listOf(ep("x1", "x")),
            downloads = listOf(expired),
            settings = DownloadSettings(keepManualDays = 7),
        )
        assertTrue(stillWanted.start.isEmpty())
        assertTrue(stillWanted.remove.isEmpty())

        // Once the show no longer wants it, the marker is forgotten.
        val notWanted = plan(shows = listOf(show("x", DownloadPolicy.Never)), episodes = listOf(ep("x1", "x")), downloads = listOf(expired))
        assertEquals(listOf("x1"), notWanted.remove)
    }

    @Test fun unsubscribingRemovesDownloads24HoursLater() {
        val left = ago(2 * HOUR)
        val episodes = listOf(ep("e1", "a"), ep("e2", "a"))
        val soon = plan(listOf(show("a", unsubscribedAt = left)), episodes, listOf("e1", "e2"), downloads = listOf(dl("e1", Manual)))
        assertEquals(mapOf("e1" to left), soon.markUnwanted)
        assertTrue(soon.start.isEmpty())

        val gone = plan(listOf(show("a", unsubscribedAt = ago(25 * HOUR))), episodes, downloads = listOf(dl("e1", Manual)))
        assertEquals(listOf("e1"), gone.remove)
    }

    @Test fun unfinishedDownloadsThatAreNoLongerWantedAreCancelled() {
        val result = plan(episodes = listOf(ep("e1", "a")), downloads = listOf(dl("e1", Auto, DownloadState.Downloading)))
        assertEquals(listOf("e1"), result.remove)
        assertTrue(result.filesToDelete.isEmpty()) // nothing on disk yet
    }

    @Test fun failedDownloadsAreRetriedIfStillWanted() {
        val result = plan(episodes = listOf(ep("e1", "a")), queue = listOf("e1"), downloads = listOf(dl("e1", Auto, DownloadState.Failed)))
        assertTrue(result.remove.isEmpty())
        assertEquals(listOf("e1"), result.retry)
        assertEquals(listOf("e1"), keys(result))
    }

    @Test fun failedRetriesBackOff() {
        val failed = dl("e1", Auto, DownloadState.Failed).copy(attempts = 2, failedAt = ago(20 * 60)) // second retry waits 30 min
        val waiting = plan(episodes = listOf(ep("e1", "a")), queue = listOf("e1"), downloads = listOf(failed))
        assertTrue(waiting.start.isEmpty())
        assertTrue(waiting.remove.isEmpty())

        val due = plan(episodes = listOf(ep("e1", "a")), queue = listOf("e1"), downloads = listOf(failed.copy(failedAt = ago(31 * 60))))
        assertEquals(listOf("e1"), keys(due))
    }

    @Test fun failedDownloadsGiveUpAfterFiveAttempts() {
        val failed = dl("e1", Auto, DownloadState.Failed).copy(attempts = DownloadPlanner.MAX_ATTEMPTS, failedAt = ago(7 * DAY))
        val result = plan(episodes = listOf(ep("e1", "a")), queue = listOf("e1"), downloads = listOf(failed))
        assertTrue(result.start.isEmpty())
        assertTrue(result.remove.isEmpty()) // kept, so the UI can show the failure
    }

    @Test fun failedDownloadsAreForgottenOnceUnwanted() {
        val result = plan(episodes = listOf(ep("e1", "a")), downloads = listOf(dl("e1", Auto, DownloadState.Failed)))
        assertEquals(listOf("e1"), result.remove)
        assertTrue(result.start.isEmpty())
    }

    @Test fun failedManualDownloadInTheQueueStaysManual() {
        val result = plan(episodes = listOf(ep("e1", "a")), queue = listOf("e1"), downloads = listOf(dl("e1", Manual, DownloadState.Failed)))
        assertEquals(listOf(DownloadPlan.Start("e1", Manual)), result.start)
    }

    @Test fun failedManualDownloadsAreRetriedToo() {
        val result = plan(episodes = listOf(ep("e1", "a")), downloads = listOf(dl("e1", Manual, DownloadState.Failed)))
        assertEquals(listOf(DownloadPlan.Start("e1", Manual)), result.start)
    }

    @Test fun episodePlayedBeforeItWasDownloadedAgainIsKept() {
        val again = dl("e1", Manual).copy(requestedAt = ago(2 * HOUR))
        val result = plan(episodes = listOf(ep("e1", "a")), completed = mapOf("e1" to ago(21 * DAY)), downloads = listOf(again))
        assertTrue(result.remove.isEmpty())
        assertTrue(result.markUnwanted.isEmpty())

        // Once it's played again, the usual 24 h rule applies.
        val replayed = plan(episodes = listOf(ep("e1", "a")), completed = mapOf("e1" to ago(HOUR)), downloads = listOf(again))
        assertEquals(mapOf("e1" to ago(HOUR)), replayed.markUnwanted)
    }

    // Storage cap

    @Test fun stopsAtTheCapWithoutDeletingAnything() {
        val episodes = (1..5).map { ep("e$it", "a") }
        val result = plan(
            episodes = episodes,
            queue = episodes.map { it.key },
            downloads = listOf(dl("e1", Manual)),
            settings = DownloadSettings(capBytes = 160 * MB),
        )
        // 50 MB already used by e1, so two more 50 MB episodes fit under 160 MB.
        assertEquals(listOf("e2", "e3"), keys(result))
        assertTrue(result.remove.isEmpty())
    }

    @Test fun smallerEpisodesFurtherDownStillFit() {
        val episodes = listOf(ep("big", "a", bytes = 200 * MB), ep("small", "a", bytes = 20 * MB))
        val result = plan(episodes = episodes, queue = listOf("big", "small"), settings = DownloadSettings(capBytes = 100 * MB))
        assertEquals(listOf("small"), keys(result))
    }

    @Test fun estimatesUnknownSizes() {
        assertEquals(57_600_000L, DownloadPlanner.estimatedBytes(ep("e", "a", bytes = null, duration = 3600.0)))
        assertEquals(60_000_000L, DownloadPlanner.estimatedBytes(ep("e", "a", bytes = null)))
        assertEquals(60_000_000L, DownloadPlanner.estimatedBytes(ep("e", "a", bytes = 0, duration = null)))
    }
}
