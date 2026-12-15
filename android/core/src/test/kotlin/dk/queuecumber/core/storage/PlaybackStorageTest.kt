// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Ported from QueuecumberKit/Tests/StorageTests/PlaybackStorageTests.swift, plus lastPlayedEpisode. */
class PlaybackStorageTest {
    @Test fun savesAndReadsPosition() {
        val library = Library.inMemory()
        library.savePosition(123.0, "e1", now)
        assertEquals(PlayState("e1", position = 123.0, lastPlayedAt = now), library.playState("e1"))
        library.savePosition(-5.0, "e1", now)
        assertEquals(0.0, library.playState("e1")!!.position, 0.0)
    }

    @Test fun readsPlayStatesInBulk() {
        val library = Library.inMemory()
        library.savePosition(30.0, "e1", now)
        library.markCompleted("e2", now)
        val states = library.playStates(listOf("e1", "e2", "e3"))
        assertEquals(setOf("e1", "e2"), states.keys)
        assertEquals(30.0, states.getValue("e1").position, 0.0)
        assertEquals(now, states.getValue("e2").completedAt)
        assertEquals(emptyMap<String, PlayState>(), library.playStates(emptyList()))
    }

    @Test fun savingPositionKeepsAFinishedEpisodeFinished() {
        val library = Library.inMemory()
        library.markCompleted("e1", now)
        library.savePosition(60.0, "e1", now.plusSeconds(10))
        val state = library.playState("e1")!!
        assertEquals(now, state.completedAt)
        assertEquals(60.0, state.position, 0.0)
    }

    @Test fun completingResetsPositionAndUnplayedClearsIt() {
        val library = Library.inMemory()
        library.savePosition(1500.0, "e1", now)
        library.markCompleted("e1", now)
        assertEquals(0.0, library.playState("e1")!!.position, 0.0)
        library.markUnplayed("e1")
        assertNull(library.playState("e1")?.completedAt)
    }

    @Test fun recordsListeningEventsInOrder() {
        val library = Library.inMemory()
        library.record(ListeningEvent(episodeKey = "e2", podcastKey = "p", kind = ListeningEventKind.Finished, at = now))
        library.record(
            ListeningEvent(
                episodeKey = "e1", podcastKey = "p", kind = ListeningEventKind.Started,
                at = now.minusSeconds(60), position = 0.0, source = ListeningSource.Car, route = AudioRoute.Car,
                device = DeviceKind.Phone, timeZone = "Europe/Copenhagen",
            ),
        )
        val events = library.listeningEvents()
        assertEquals(listOf(ListeningEventKind.Started, ListeningEventKind.Finished), events.map { it.kind })
        assertEquals(ListeningSource.Car, events[0].source)
        assertEquals(AudioRoute.Car, events[0].route)
        assertEquals(listOf("e2"), library.listeningEvents(since = now).map { it.episodeKey })
    }

    @Test fun setQueueKeepsOriginAndPin() {
        val library = Library.inMemory()
        library.setQueue(listOf("a", "b"), QueueOrigin.Manual)
        library.setQueue(listOf("c", "b", "a", "c"))
        val queue = library.queue()
        assertEquals(listOf("c", "b", "a"), queue.map { it.episodeKey })
        assertEquals(listOf(0, 1, 2), queue.map { it.position })
        assertEquals(listOf(QueueOrigin.Auto, QueueOrigin.Manual, QueueOrigin.Manual), queue.map { it.origin })
    }

    @Test fun removeFromQueueClosesTheGap() {
        val library = Library.inMemory()
        library.setQueue(listOf("a", "b", "c"))
        library.removeFromQueue("b")
        assertEquals(listOf("a", "c"), library.queue().map { it.episodeKey })
        assertEquals(listOf(0, 1), library.queue().map { it.position })
    }

    @Test fun removeFromQueueKeepsOtherEntriesOriginAndIgnoresUnknownKeys() {
        val library = Library.inMemory()
        library.setQueue(listOf("a", "b"), QueueOrigin.Manual)
        library.setQueue(listOf("a", "b", "c"))
        library.removeFromQueue("a")
        library.removeFromQueue("zzz")
        val queue = library.queue()
        assertEquals(listOf("b", "c"), queue.map { it.episodeKey })
        assertEquals(listOf(QueueOrigin.Manual, QueueOrigin.Auto), queue.map { it.origin })
    }

    @Test fun lastPlayedEpisodeSkipsFinishedLeftAndSkippedOnes() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(listOf("A", "B", "C"))), key, now)
        val (a, b, c) = library.episodes(key).map { it.key }

        library.savePosition(100.0, a, now.minusSeconds(300))
        library.savePosition(100.0, b, now.minusSeconds(200))
        library.savePosition(100.0, c, now.minusSeconds(100))
        library.record(ListeningEvent(episodeKey = c, podcastKey = key, kind = ListeningEventKind.Skipped, at = now))
        library.markCompleted(b, now.minusSeconds(150))
        assertEquals(a, library.lastPlayedEpisode()?.episodeKey)

        library.unsubscribe(key, now)
        assertNull(library.lastPlayedEpisode())
    }

    @Test fun queueInputsTakeRecentUnplayedAndQueuedEpisodes() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(listOf("New", "Played", "Old"))), key, now)
        val (fresh, played, old) = library.episodes(key).map { it.key }
        library.markCompleted(played, now)
        library.setQueue(listOf(old))

        val inputs = library.queueInputs(historySince = now.minusSeconds(86_400), window = java.time.Duration.ofHours(12), now = now)
        assertEquals(setOf(fresh, old), inputs.candidates.map { it.key }.toSet())
        assertEquals(listOf(old), inputs.queue.map { it.episodeKey })

        library.updateQueue(historySince = now, now = now) { input ->
            input.candidates.sortedBy { it.title }.map { QueuePick(it.key, reason = "fresh") }
        }
        assertEquals(listOf(fresh, old), library.queue().map { it.episodeKey })
        assertEquals(listOf("fresh", "fresh"), library.queue().map { it.reason })
    }
}
