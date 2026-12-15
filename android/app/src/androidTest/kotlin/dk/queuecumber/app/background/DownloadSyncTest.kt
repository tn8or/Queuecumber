// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestWorkerBuilder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.DownloadOrigin
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.download
import dk.queuecumber.core.storage.saveDownload
import dk.queuecumber.core.storage.setQueue
import java.util.UUID
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The download sync on a real WorkManager: the rules' starts become
 * per-episode workers with the right network rule, and a download that
 * leaves the queue is cancelled and forgotten.
 */
@RunWith(AndroidJUnit4::class)
class DownloadSyncTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val work = WorkManager.getInstance(context)

    private fun runSync(): ListenableWorker.Result =
        TestWorkerBuilder<DownloadSyncWorker>(context, Executors.newSingleThreadExecutor()).build().doWork()

    private fun workFor(key: String): List<WorkInfo> = work.getWorkInfosForUniqueWork(DownloadSyncWorker.uniqueName(key)).get()

    @Test fun queuedEpisodesGetAWorkerAndLeaveWithTheQueue() {
        val library = app.library
        val show = library.subscribe("https://example.com/${UUID.randomUUID()}.xml")
        val feed = ParsedFeed(
            title = "Sync Test Show",
            author = null,
            artworkUrl = null,
            podcastGuid = null,
            episodes = listOf(
                ParsedEpisode(
                    guid = "sync-0",
                    title = "Sync episode",
                    publishedAt = System.currentTimeMillis() / 1000,
                    duration = 60.0,
                    // Not http(s): the worker, if it runs, fails at once without touching the network.
                    enclosure = Enclosure("ftp://example.com/sync-0.mp3", 1_000, "audio/mpeg"),
                    summary = null,
                ),
            ),
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        val key = library.episodes(show).single().key
        library.setQueue(listOf(key))

        assertEquals(ListenableWorker.Result.success(), runSync())
        val record = library.download(key)!!
        assertEquals(DownloadOrigin.Auto, record.origin)
        val info = workFor(key).single()
        assertTrue(info.tags.containsAll(listOf(DownloadWorker.TAG, DownloadSyncWorker.EPISODE + key, DownloadSyncWorker.WIFI)))

        // Out of the queue: the unfinished download is cancelled and forgotten.
        library.setQueue(emptyList())
        assertEquals(ListenableWorker.Result.success(), runSync())
        assertNull(library.download(key))
        val deadline = System.currentTimeMillis() + 10_000
        while (!workFor(key).all { it.state.isFinished } && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue(workFor(key).all { it.state.isFinished })
    }

    @Test fun aWorkerForAnUnknownDownloadDoesNothing() {
        val worker = TestWorkerBuilder<DownloadWorker>(context, Executors.newSingleThreadExecutor())
            .setInputData(androidx.work.workDataOf(DownloadWorker.EPISODE_KEY to "nope:${UUID.randomUUID()}"))
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
    }

    @Test fun aFailedTransferIsRecordedForTheRules() {
        val library = app.library
        val show = library.subscribe("https://example.com/${UUID.randomUUID()}.xml")
        val feed = ParsedFeed(
            title = "Fail Test Show", author = null, artworkUrl = null, podcastGuid = null,
            episodes = listOf(
                ParsedEpisode("fail-0", "Fail episode", System.currentTimeMillis() / 1000, 60.0, Enclosure("ftp://example.com/f.mp3", 1_000, "audio/mpeg"), null),
            ),
        )
        library.apply(FetchResult.Updated(feed, Validators(), null), show)
        val key = library.episodes(show).single().key
        library.saveDownload(dk.queuecumber.core.storage.DownloadRecord(key, DownloadState.Queued, origin = DownloadOrigin.Manual, requestedAt = java.time.Instant.now()))
        val worker = TestWorkerBuilder<DownloadWorker>(context, Executors.newSingleThreadExecutor())
            .setInputData(androidx.work.workDataOf(DownloadWorker.EPISODE_KEY to key))
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertEquals(DownloadState.Failed, library.download(key)?.state)
        assertEquals(1, library.download(key)?.attempts)
    }
}
