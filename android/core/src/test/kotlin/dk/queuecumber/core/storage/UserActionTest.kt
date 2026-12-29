// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from QueuecumberKit/Tests/StorageTests/UserActionTests.swift, plus the download executor's steps. */
class UserActionTest {
    @Test fun playNextGoesSecondAndPlayLastAtTheEnd() {
        val library = Library.inMemory()
        library.setQueue(listOf("a", "b", "c"))
        library.addToQueue("x", QueuePlacement.Next)
        library.addToQueue("y", QueuePlacement.Last)
        val queue = library.queue()
        assertEquals(listOf("a", "x", "b", "c", "y"), queue.map { it.episodeKey })
        assertEquals(listOf(0, 1, 2, 3, 4), queue.map { it.position })
        assertEquals(listOf("x", "y"), queue.filter { it.origin == QueueOrigin.Manual }.map { it.episodeKey })
    }

    @Test fun addingAQueuedEpisodeMovesItAndMakesItManual() {
        val library = Library.inMemory()
        library.setQueue(listOf("a", "b", "c", "d"))
        library.addToQueue("d", QueuePlacement.Next)
        library.addToQueue("b", QueuePlacement.Last)
        val queue = library.queue()
        assertEquals(listOf("a", "d", "c", "b"), queue.map { it.episodeKey })
        assertEquals(listOf(0, 1, 2, 3), queue.map { it.position })
        assertEquals(QueueOrigin.Manual, queue.first { it.episodeKey == "d" }.origin)
    }

    @Test fun playNextIntoAnEmptyQueue() {
        val library = Library.inMemory()
        library.addToQueue("x", QueuePlacement.Next)
        assertEquals(listOf("x"), library.queue().map { it.episodeKey })
    }

    @Test fun manualDownloadsStartOverAfterAFailure() {
        val library = Library.inMemory()
        library.saveDownload(
            DownloadRecord("a", DownloadState.Failed, origin = DownloadOrigin.Auto, requestedAt = now, attempts = 5, failedAt = now),
        )
        library.requestDownload("a", now.plusSeconds(60))
        val record = library.download("a")!!
        assertEquals(DownloadState.Queued, record.state)
        assertEquals(DownloadOrigin.Manual, record.origin)
        assertEquals(0, record.attempts)

        library.saveDownload(DownloadRecord("b", DownloadState.Done, localFile = "b.mp3", origin = DownloadOrigin.Auto))
        library.requestDownload("b", now)
        assertEquals(DownloadOrigin.Auto, library.download("b")?.origin)
    }

    @Test fun deletingADownloadKeepsAnExpiredMarker() {
        val library = Library.inMemory()
        library.saveDownload(DownloadRecord("a", DownloadState.Done, localFile = "a.mp3", bytes = 10, origin = DownloadOrigin.Auto))
        assertEquals("a.mp3", library.deleteDownload("a"))
        val record = library.download("a")!!
        assertEquals(DownloadState.Expired, record.state)
        assertNull(record.localFile)
        assertNull(library.deleteDownload("a"))
        assertEquals(listOf("a"), library.downloadStates(listOf("a", "b")).keys.sorted())
    }

    @Test fun aTransferOnlyLandsWhileTheDownloadIsStillWanted() {
        val library = Library.inMemory()
        library.requestDownload("a", now)
        library.markDownloading("a")
        assertEquals(DownloadState.Downloading, library.download("a")?.state)
        assertTrue(library.finishDownload("a", "a.mp3", 42, now))
        assertEquals("a.mp3", library.downloadedFile("a"))

        library.requestDownload("b", now)
        library.updateDownloads(expire = listOf("b"))
        assertFalse(library.finishDownload("b", "b.mp3", 42, now))
        assertNull(library.downloadedFile("b"))

        library.requestDownload("c", now)
        library.failDownload("c", now)
        library.failDownload("c", now)
        assertEquals(1, library.download("c")?.attempts)
        assertEquals(DownloadState.Failed, library.download("c")?.state)

        library.updateDownloads(remove = listOf("a", "c"))
        assertEquals(listOf("b"), library.downloads().map { it.episodeKey })
    }
}
