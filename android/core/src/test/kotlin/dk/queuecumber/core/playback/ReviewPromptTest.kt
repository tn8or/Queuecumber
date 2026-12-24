// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.record
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a happy listener is asked to rate the app (ReviewPromptTests.swift). */
class ReviewPromptTest {
    private val now = Instant.ofEpochSecond(1_796_191_200)
    private val zone = ZoneId.of("Europe/Copenhagen")

    private fun event(episode: Int, kind: ListeningEventKind = ListeningEventKind.Finished, daysAgo: Double) = ListeningEvent(
        episodeKey = "e$episode", podcastKey = "p", kind = kind,
        at = now.minusSeconds((daysAgo * 86_400).toLong()),
    )

    private fun isDue(history: List<ListeningEvent>, lastAsked: Instant? = null) = ReviewPrompt.isDue(history, lastAsked, now, zone)

    /** Five episodes finished over three days. */
    private val happy get() = listOf(event(1, daysAgo = 3.0), event(2, daysAgo = 3.0), event(3, daysAgo = 2.0), event(4, daysAgo = 1.0), event(5, daysAgo = 1.0))

    @Test fun asksAfterFiveEpisodesOverThreeDays() = assertTrue(isDue(happy))

    @Test fun waitsForTheFifthEpisode() = assertFalse(isDue(happy.dropLast(1)))

    @Test fun aBingeOnTwoDaysIsNotEnough() = assertFalse(isDue((1..8).map { event(it, daysAgo = if (it <= 4) 2.0 else 1.0) }))

    @Test fun theSameEpisodeCountsOnce() = assertFalse(isDue((1..6).map { event(1, daysAgo = it.toDouble()) }))

    @Test fun onlyFinishedEpisodesCount() {
        assertFalse(isDue((1..6).map { event(it, ListeningEventKind.Started, daysAgo = it.toDouble()) }))
        assertFalse(isDue((1..6).map { event(it, ListeningEventKind.Skipped, daysAgo = it.toDouble()) }))
    }

    @Test fun oldListeningDoesNotCount() = assertFalse(isDue((1..6).map { event(it, daysAgo = 30.0 + it) }))

    @Test fun asksAgainOnlyAfterFourMonths() {
        assertFalse(isDue(happy, lastAsked = now.minus(Duration.ofDays(119))))
        assertTrue(isDue(happy, lastAsked = now.minus(Duration.ofDays(120))))
    }

    @Test fun readsTheLibrary() {
        val library = Library.inMemory()
        assertFalse(ReviewPrompt.isDue(library, lastAsked = null, now = now))
        for (event in happy) library.record(event)
        assertTrue(ReviewPrompt.isDue(library, lastAsked = null, now = now))
    }
}
