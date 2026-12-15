// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.DownloadOrigin
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.download
import dk.queuecumber.core.storage.downloadedFile
import dk.queuecumber.core.storage.downloads
import dk.queuecumber.core.storage.failDownload
import dk.queuecumber.core.storage.finishDownload
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.markDownloading
import dk.queuecumber.core.storage.saveDownload
import dk.queuecumber.core.storage.updateDownloads
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from DownloadCoordinatorTests.swift and DownloadExecutionTests.swift. */
class DownloadCoordinatorTest {
    private val now: Instant = Instant.ofEpochSecond(1_796_191_200)

    private class Fixture(val library: Library, val show: String, val keys: List<String>)

    private fun library(count: Int, length: Long? = 30_000_000): Fixture {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        val feed = ParsedFeed(
            title = "Pickled Thoughts",
            author = null,
            artworkUrl = null,
            podcastGuid = null,
            episodes = (0 until count).map { index ->
                ParsedEpisode(
                    guid = "ep-$index",
                    title = "Episode $index",
                    publishedAt = now.epochSecond - index * 86_400L,
                    duration = 1800.0,
                    enclosure = Enclosure("https://cdn.example.com/$index.mp3", length, "audio/mpeg"),
                    summary = null,
                )
            },
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), key, now)
        return Fixture(library, key, (0 until count).map { Keys.episodeKey(key, "ep-$it") })
    }

    @Test fun recordsStartsSoTheyAreNotStartedTwice() {
        val f = library(3)
        val first = DownloadCoordinator.run(f.library, f.keys, DownloadSettings(), now)
        assertEquals(f.keys, first.start.map { it.episodeKey })
        assertTrue(f.library.downloads().all { it.state == DownloadState.Queued && it.origin == DownloadOrigin.Auto })

        val second = DownloadCoordinator.run(f.library, f.keys, DownloadSettings(), now)
        assertTrue(second.start.isEmpty())
    }

    @Test fun retriesKeepTheirAttemptCount() {
        val f = library(1)
        f.library.saveDownload(
            DownloadRecord(
                episodeKey = f.keys[0], state = DownloadState.Failed, origin = DownloadOrigin.Auto,
                requestedAt = now.minusSeconds(86_400), attempts = 1, failedAt = now.minusSeconds(3600),
            ),
        )
        val plan = DownloadCoordinator.run(f.library, f.keys, DownloadSettings(), now)
        assertEquals(f.keys, plan.retry)
        val record = f.library.download(f.keys[0])!!
        assertEquals(DownloadState.Queued, record.state)
        assertEquals(1, record.attempts)
        assertEquals(now.minusSeconds(86_400), record.requestedAt)
    }

    @Test fun overlappingRunsStartEachEpisodeOnce() {
        val f = library(3)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val plans = pool.invokeAll((0 until 8).map { Callable { DownloadCoordinator.run(f.library, f.keys, DownloadSettings(), now) } })
                .map { it.get() }
            assertEquals(f.keys.sorted(), plans.flatMap { plan -> plan.start.map { it.episodeKey } }.sorted())
        } finally {
            pool.shutdown()
        }
    }

    @Test fun playedDownloadsAreCleanedUpADayLater() {
        val f = library(1)
        f.library.saveDownload(
            DownloadRecord(f.keys[0], DownloadState.Done, "a.mp3", 30_000_000, DownloadOrigin.Auto, finishedAt = now),
        )
        f.library.markCompleted(f.keys[0], now)

        val sameDay = DownloadCoordinator.run(f.library, emptyList(), DownloadSettings(), now.plusSeconds(3600))
        assertTrue(sameDay.remove.isEmpty())
        assertEquals(now, f.library.download(f.keys[0])?.unwantedSince)

        val nextDay = DownloadCoordinator.run(f.library, emptyList(), DownloadSettings(), now.plusSeconds(25 * 3600))
        assertEquals(listOf(f.keys[0]), nextDay.remove)
        assertEquals(listOf("a.mp3"), nextDay.filesToDelete)
        assertTrue(f.library.downloads().isEmpty())
    }

    @Test fun alwaysShowsAreFilledWithoutAQueue() {
        val f = library(5)
        f.library.setDownloadPolicy(DownloadPolicy.Always, 2, f.show)
        val plan = DownloadCoordinator.run(f.library, emptyList(), DownloadSettings(), now)
        assertEquals(f.keys.take(2), plan.start.map { it.episodeKey })
        assertTrue(plan.start.all { it.origin == DownloadOrigin.Always })
    }

    @Test fun expiredDownloadsKeepTheirMarker() {
        val f = library(1)
        f.library.setDownloadPolicy(DownloadPolicy.Always, 3, f.show)
        f.library.saveDownload(
            DownloadRecord(f.keys[0], DownloadState.Done, "a.mp3", 30_000_000, DownloadOrigin.Always, finishedAt = now),
        )
        val later = now.plusSeconds(8 * 86_400)
        val plan = DownloadCoordinator.run(f.library, emptyList(), DownloadSettings(keepManualDays = 7), later)
        assertEquals(listOf(f.keys[0]), plan.expire)
        assertEquals(listOf("a.mp3"), plan.filesToDelete)
        assertEquals(DownloadState.Expired, f.library.download(f.keys[0])?.state)
        assertNull(f.library.download(f.keys[0])?.localFile)

        val again = DownloadCoordinator.run(f.library, emptyList(), DownloadSettings(keepManualDays = 7), later)
        assertTrue(again.start.isEmpty())
        assertTrue(again.filesToDelete.isEmpty())
    }

    // Execution

    private fun record(key: String, state: DownloadState, requested: Long = 0) =
        DownloadRecord(episodeKey = key, state = state, origin = DownloadOrigin.Auto, requestedAt = now.plusSeconds(requested))

    @Test fun startsQueuedRecordsWithoutATransferAndCancelsTheRest() {
        val records = listOf(
            record("b", DownloadState.Queued, 10),
            record("a", DownloadState.Queued, 0),
            record("c", DownloadState.Downloading),
            record("d", DownloadState.Done),
            record("e", DownloadState.Failed),
        )
        val actions = DownloadReconciler.reconcile(records, setOf("c", "gone"))
        assertEquals(listOf("a", "b"), actions.start)
        assertEquals(listOf("gone"), actions.cancel)
    }

    @Test fun aDownloadingRecordWhoseTransferVanishedIsStartedAgain() {
        assertEquals(listOf("a"), DownloadReconciler.reconcile(listOf(record("a", DownloadState.Downloading)), emptySet()).start)
    }

    @Test fun fileNamesKeepAPlayableExtension() {
        val cases = listOf(
            Triple("https://cdn.example.com/ep.MP3?token=x", "audio/mpeg", "mp3"),
            Triple("https://cdn.example.com/ep", "audio/x-m4a", "m4a"),
            Triple("https://cdn.example.com/download", "video/mp4", "mp4"),
            Triple("https://cdn.example.com/ep.php", null, "mp3"),
        )
        for ((url, mime, expected) in cases) assertEquals(url, expected, DownloadReconciler.fileExtension(url, mime))
    }

    @Test fun fileNamesAreTheSameAsOnIos() {
        // SHA-256 of the key, as DownloadReconciler.fileName in Swift.
        val episode = ep("show:abc", "show")
        assertEquals(
            "${java.security.MessageDigest.getInstance("SHA-256").digest("show:abc".toByteArray()).joinToString("") { "%02x".format(it) }}.mp3",
            DownloadReconciler.fileName(episode),
        )
    }

    @Test fun finishingAndFailingOnlyApplyWhileInFlight() {
        val f = library(3, length = null)
        for (key in f.keys) f.library.saveDownload(record(key, DownloadState.Queued))

        f.library.markDownloading(f.keys[0])
        assertEquals(DownloadState.Downloading, f.library.download(f.keys[0])?.state)
        assertTrue(f.library.finishDownload(f.keys[0], "a.mp3", 1000, now))
        assertEquals("a.mp3", f.library.downloadedFile(f.keys[0]))

        f.library.failDownload(f.keys[1], now)
        f.library.failDownload(f.keys[1], now) // already failed: no second count
        assertEquals(DownloadState.Failed, f.library.download(f.keys[1])?.state)
        assertEquals(1, f.library.download(f.keys[1])?.attempts)
        assertNull(f.library.downloadedFile(f.keys[1]))

        // Removed by the rules while downloading: the result is dropped.
        f.library.updateDownloads(remove = listOf(f.keys[2]))
        assertFalse(f.library.finishDownload(f.keys[2], "c.mp3", 1000, now))
        assertNull(f.library.download(f.keys[2]))
    }
}
