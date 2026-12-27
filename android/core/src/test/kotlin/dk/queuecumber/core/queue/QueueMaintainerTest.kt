// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.QueueOrigin
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.queueEntry
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.removeFromQueue
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.setQueue
import dk.queuecumber.core.storage.updateQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Ported from QueuecumberKit/Tests/RefreshTests/QueueMaintainerTests.swift. */
class QueueMaintainerTest {
    /** A library with one show per entry, each with that many daily episodes, newest published yesterday. */
    private fun library(shows: Map<String, Int>): Pair<Library, Map<String, List<String>>> {
        val library = Library.inMemory()
        val keys = mutableMapOf<String, List<String>>()
        for ((name, count) in shows) {
            val show = library.subscribe("https://$name.example.com/feed", now)
            val feed = ParsedFeed(
                title = name, author = null, artworkUrl = null, podcastGuid = null,
                episodes = (0 until count).map { index ->
                    ParsedEpisode(
                        guid = "$name-$index", title = "$name $index",
                        publishedAt = now.epochSecond - (index + 1) * 86_400L, duration = 1800.0,
                        enclosure = Enclosure("https://cdn.example.com/$name/$index.mp3", null, "audio/mpeg"), summary = null,
                    )
                },
            )
            library.apply(FetchResult.Updated(feed, Validators(), null), show, now)
            keys[name] = library.episodes(show).map { it.key }
        }
        return library to keys
    }

    private fun Library.showOf(episodeKey: String) = episode(episodeKey)!!.podcastKey

    @Test fun fillsTheQueueWithTheNewestFewPerShow() {
        val (library, keys) = library(mapOf("a" to 10, "b" to 2))
        QueueMaintainer().rebuild(library, now)
        assertEquals((keys.getValue("a").take(3) + keys.getValue("b")).toSet(), library.queue().map { it.episodeKey }.toSet())
    }

    @Test fun leavesOutPlayedAndUnsubscribed() {
        val (library, keys) = library(mapOf("a" to 2, "b" to 2))
        library.markCompleted(keys.getValue("a")[0], now)
        library.unsubscribe(library.showOf(keys.getValue("b")[0]), now)
        QueueMaintainer().rebuild(library, now)
        assertEquals(listOf(keys.getValue("a")[1]), library.queue().map { it.episodeKey })
    }

    @Test fun startedEpisodesStayEvenWhenOld() {
        val (library, keys) = library(mapOf("a" to 6))
        library.savePosition(300.0, keys.getValue("a")[5], now)
        QueueMaintainer().rebuild(library, now)
        assertEquals(keys.getValue("a")[5], library.queue().first().episodeKey)
    }

    @Test fun manualPlacementsKeepTheirPlace() {
        val (library, keys) = library(mapOf("a" to 3, "b" to 1))
        library.setQueue(listOf(keys.getValue("a")[2], keys.getValue("b")[0]), QueueOrigin.Manual)
        QueueMaintainer().rebuild(library, now)
        val queue = library.queue()
        assertEquals(keys.getValue("a")[2], queue[0].episodeKey)
        assertEquals(keys.getValue("b")[0], queue[1].episodeKey)
        assertTrue(queue.take(2).all { it.origin == QueueOrigin.Manual })
        assertEquals(keys.getValue("a").take(2).toSet(), queue.drop(2).map { it.episodeKey }.toSet())
    }

    @Test fun queuedEpisodesOfALeftShowGoButManualOnesStay() {
        val (library, keys) = library(mapOf("a" to 2, "b" to 2))
        val b = keys.getValue("b")
        QueueMaintainer().rebuild(library, now)
        library.removeFromQueue(b[1])
        library.setQueue(listOf(b[1]) + library.queue().map { it.episodeKey }, QueueOrigin.Manual)
        library.savePosition(60.0, b[0], now)
        library.unsubscribe(library.showOf(b[0]), now)
        QueueMaintainer().rebuild(library, now)
        val queued = library.queue().map { it.episodeKey }
        assertFalse(b[0] in queued)
        assertTrue(b[1] in queued)
        assertTrue(queued.containsAll(keys.getValue("a")))
    }

    @Test fun finishedManualEntriesLeave() {
        val (library, keys) = library(mapOf("a" to 3))
        library.setQueue(listOf(keys.getValue("a")[2]), QueueOrigin.Manual)
        library.markCompleted(keys.getValue("a")[2], now)
        QueueMaintainer().rebuild(library, now)
        assertFalse(keys.getValue("a")[2] in library.queue().map { it.episodeKey })
    }

    @Test fun skippedEpisodesStayOut() {
        val (library, keys) = library(mapOf("a" to 2))
        val key = keys.getValue("a")[0]
        library.record(ListeningEvent(episodeKey = key, podcastKey = library.showOf(key), kind = ListeningEventKind.Skipped, at = now))
        QueueMaintainer().rebuild(library, now)
        assertEquals(listOf(keys.getValue("a")[1]), library.queue().map { it.episodeKey })
    }

    @Test fun entriesRememberWhyTheyAreThere() {
        val (library, keys) = library(mapOf("a" to 2))
        QueueMaintainer().rebuild(library, now)
        assertEquals("new", library.queueEntry(keys.getValue("a")[0])?.reason)
    }

    @Test fun startsPickedOverTheQueueAreToldApart() {
        fun started(source: ListeningSource?, position: Int?) = ListeningEvent(
            episodeKey = "e", podcastKey = "p", kind = ListeningEventKind.Started, at = now, source = source, queuePosition = position,
        )
        assertEquals(ListeningSignal.Origin.QueueTop, QueueMaintainer.origin(started(ListeningSource.UpNext, 0)))
        assertEquals(ListeningSignal.Origin.Chosen, QueueMaintainer.origin(started(ListeningSource.UpNext, 3)))
        assertEquals(ListeningSignal.Origin.Chosen, QueueMaintainer.origin(started(ListeningSource.Latest, null)))
        assertEquals(ListeningSignal.Origin.Automatic, QueueMaintainer.origin(started(ListeningSource.Automatic, 0)))
        assertEquals(ListeningSignal.Origin.Automatic, QueueMaintainer.origin(started(ListeningSource.Remote, 1)))
        assertEquals(ListeningSignal.Origin.Unknown, QueueMaintainer.origin(started(null, 2)))
        val finished = ListeningEvent(
            episodeKey = "e", podcastKey = "p", kind = ListeningEventKind.Finished, at = now, source = ListeningSource.Latest,
        )
        assertEquals(ListeningSignal.Origin.Unknown, QueueMaintainer.origin(finished))
    }

    @Test fun aSkipOfTheExplorationPickCountsAsOneAfterARebuild() {
        val (library, keys) = library(mapOf("a" to 1))
        val key = keys.getValue("a")[0]
        val show = library.showOf(key)
        library.savePosition(120.0, key, now)
        QueueMaintainer().rebuild(library, now)
        assertEquals(QueueReason.InProgress.raw, library.queueEntry(key)?.reason)

        val events = listOf(
            ListeningEvent(
                episodeKey = key, podcastKey = show, kind = ListeningEventKind.Started, at = now,
                source = ListeningSource.UpNext, queuePosition = 4, queueReason = "explore",
            ),
            ListeningEvent(
                episodeKey = key, podcastKey = show, kind = ListeningEventKind.Skipped, at = now.plusSeconds(600),
                position = 120.0, duration = 1800.0, source = ListeningSource.Player, queuePosition = 0, queueReason = "inProgress",
            ),
            ListeningEvent(
                episodeKey = "other", podcastKey = show, kind = ListeningEventKind.Skipped, at = now.plusSeconds(900), queueReason = "new",
            ),
        )
        assertEquals(listOf(true, true, false), QueueMaintainer.signals(events).map { it.explored })
    }

    @Test fun historyKnowsWhenItsEpisodesCameOut() {
        val (library, keys) = library(mapOf("a" to 2))
        val episode = library.episode(keys.getValue("a")[1])!!
        library.record(
            ListeningEvent(episodeKey = episode.key, podcastKey = episode.podcastKey, kind = ListeningEventKind.Started, at = now),
        )
        var seen = emptyList<Instant>()
        library.updateQueue(historySince = now.minusSeconds(86_400), now = now) { inputs ->
            seen = QueueMaintainer.signals(inputs.history, inputs.publishedDates).mapNotNull { it.publishedAt }
            emptyList()
        }
        assertEquals(listOf(episode.publishedAt), seen)
    }
}
