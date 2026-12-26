// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import dk.queuecumber.core.feeds.FeedFetchError
import dk.queuecumber.core.net.NetworkFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The change-tracking part of QueuecumberKit/Tests/StorageTests/SyncStorageTests.swift. */
class SyncTrackingTest {
    private fun Library.sendAll() = pendingChanges().forEach { markSent(it) }

    private fun Library.pending() = pendingChanges().map { "${it.recordType.raw}:${it.recordId}" }

    @Test fun subscribingAndSettingsAreQueuedButRefreshDetailsAreNot() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        assertEquals(listOf("podcast:$key"), library.pending())
        library.sendAll()

        library.recordFailure(FeedFetchError.Network(NetworkFailure.Offline), key, now)
        library.recordFailure(FeedFetchError.HttpStatus(500), key, now)
        library.apply(updated(feed(listOf("Brine"))), key, now)
        assertTrue(library.pending().isEmpty())

        library.setPlaybackSpeed(1.5, key)
        assertEquals(listOf("podcast:$key"), library.pending())
    }

    @Test fun playStateAndHistoryAreQueued() {
        val library = Library.inMemory()
        library.savePosition(60.0, "e1", now)
        val event = ListeningEvent(episodeKey = "e1", podcastKey = "p", kind = ListeningEventKind.Started, at = now)
        library.record(event)
        assertEquals(setOf("playState:e1", "listeningEvent:${event.id}"), library.pending().toSet())
    }

    @Test fun aChangeMadeWhileSendingIsNotLost() {
        val library = Library.inMemory()
        library.savePosition(60.0, "e1", now)
        val sending = library.pendingChanges().first()
        library.savePosition(90.0, "e1", now.plusSeconds(30))
        library.markSent(sending)
        val still = library.pendingChanges().first()
        assertEquals("e1", still.recordId)
        assertTrue(still.seq > sending.seq)
    }

    @Test fun queueChangesAreQueuedAsOneRecord() {
        val library = Library.inMemory()
        library.setQueue(listOf("a", "b"))
        library.addToQueue("m", QueuePlacement.Last)
        assertEquals(listOf("sharedQueue:queue"), library.pending())
        library.sendAll()

        // Writing the same order again changes nothing.
        library.setQueue(listOf("a", "b", "m"))
        assertTrue(library.pending().isEmpty())

        library.setQueue(listOf("m", "b", "a"))
        assertEquals(listOf("sharedQueue:queue"), library.pending())
    }

    @Test fun derivedDataIsNotQueued() {
        val library = Library.inMemory()
        library.saveDownload(DownloadRecord("e1", DownloadState.Queued, origin = DownloadOrigin.Manual))
        assertTrue(library.pending().isEmpty())
    }
}
