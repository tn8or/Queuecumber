// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import dk.queuecumber.core.queue.ListeningSignal.Kind
import dk.queuecumber.core.queue.ListeningSignal.Origin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

/** Ported from QueuecumberKit/Tests/QueueTests/QueueReplayTests.swift. */
class QueueReplayTest {
    private fun dayAt(number: Double): Instant = now.plusMillis((number * DAY_SECONDS * 1000).toLong())

    private fun episode(key: String, show: String, day: Double) = QueueReplay.Episode(key, show, dayAt(day), dayAt(day))

    private fun signal(kind: Kind, key: String, show: String, day: Double, origin: Origin = Origin.Unknown, heard: Double? = null) =
        ListeningSignal(key, show, kind, dayAt(day), fractionHeard = heard, origin = origin)

    @Test fun findsWhereEachStartedEpisodeWasInTheQueue() {
        val episodes = listOf(episode("a1", "a", 0.0), episode("b1", "b", 1.0), episode("c1", "c", 5.0))
        val history = listOf(
            signal(Kind.Started, "a1", "a", 2.0, Origin.Chosen),
            signal(Kind.Finished, "a1", "a", 2.1),
            signal(Kind.Started, "b1", "b", 3.0, Origin.QueueTop),
            signal(Kind.Skipped, "b1", "b", 3.01, heard = 0.1),
            signal(Kind.Started, "c1", "c", 6.0, Origin.Automatic),
        )
        val result = QueueReplay(QueueRanker()).run(episodes, history)
        assertEquals(2, result.plays)
        assertEquals(1, result.first)
        assertEquals(2, result.topFive)
        assertEquals(0, result.missing)
        assertTrue(abs(result.meanReciprocalRank - 0.75) < 1e-9)
        assertEquals(1, result.topSkips)
        assertEquals("2 plays: first 50 %, top 5 100 %, MRR 0.75, not queued 0, top skipped 1", result.summary)
    }

    @Test fun episodesNotOutYetOrAlreadyFinishedAreNotCandidates() {
        val episodes = listOf(episode("old", "a", 0.0), episode("later", "a", 10.0))
        val history = listOf(signal(Kind.Finished, "old", "a", 1.0), signal(Kind.Started, "old", "a", 5.0))
        val replay = QueueReplay(QueueRanker())
        assertTrue(replay.rebuild(episodes, history.take(1), dayAt(5.0)).isEmpty())
        assertEquals(1, replay.run(episodes, history).missing)
    }

    @Test fun eachEpisodeCountsOnce() {
        val episodes = listOf(episode("a1", "a", 0.0))
        val history = listOf(
            signal(Kind.Started, "a1", "a", 1.0), signal(Kind.Switched, "a1", "a", 1.1), signal(Kind.Started, "a1", "a", 2.0),
        )
        assertEquals(1, QueueReplay(QueueRanker()).run(episodes, history).plays)
    }
}
