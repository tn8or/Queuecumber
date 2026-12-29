// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

internal val now: Instant = Instant.ofEpochSecond(1_796_191_200)
internal const val DAY_SECONDS = 86_400.0

internal fun daysBefore(days: Double): Instant = now.minusMillis((days * DAY_SECONDS * 1000).toLong())

/** Ported from QueuecumberKit/Tests/QueueTests/QueueRankerTests.swift. */
class QueueRankerTest {
    private val ranker = QueueRanker()

    private fun episode(key: String, show: String, daysOld: Double, position: Double = 0.0, completed: Boolean = false) =
        QueueCandidate(key, show, daysBefore(daysOld), now, position, completed)

    private fun signal(
        kind: ListeningSignal.Kind,
        show: String,
        episode: String = "old",
        daysAgo: Double = 1.0,
        heard: Double? = null,
        explored: Boolean = false,
    ) = ListeningSignal(episode, show, kind, daysBefore(daysAgo), fractionHeard = heard, explored = explored)

    private fun keys(entries: List<RankedEntry>) = entries.map { it.episodeKey }

    @Test fun newerEpisodesRankHigherWithoutHistory() {
        val queue = ranker.rank(listOf(episode("old", "a", 10.0), episode("new", "b", 1.0)), emptyList(), now = now)
        assertEquals(listOf("new", "old"), keys(queue))
        assertTrue(queue.all { it.reason == QueueReason.New })
    }

    @Test fun showsYouFinishBeatShowsYouSkip() {
        val history = (0 until 6).flatMap {
            listOf(signal(ListeningSignal.Kind.Finished, "liked", "l$it"), signal(ListeningSignal.Kind.Skipped, "skipped", "s$it"))
        }
        val queue = ranker.rank(
            listOf(episode("fromSkipped", "skipped", 0.0), episode("fromLiked", "liked", 3.0)), history, now = now,
        )
        assertEquals(listOf("fromLiked", "fromSkipped"), keys(queue))
        assertEquals(QueueReason.FavouriteShow, queue.first().reason)
    }

    @Test fun skipThisEpisodeLeavesItOutAndHurtsTheShowALittle() {
        val history = (0 until 5).map { signal(ListeningSignal.Kind.Dismissed, "a", "a$it") }
        val queue = ranker.rank(listOf(episode("a0", "a", 1.0), episode("a9", "a", 1.0)), history, now = now)
        assertEquals(listOf("a9"), keys(queue))
        val dismissed = ranker.showAffinity(history, now)["a"] ?: 0.0
        val skipped = ranker.showAffinity((0 until 5).map { signal(ListeningSignal.Kind.Skipped, "a", "a$it") }, now)["a"] ?: 0.0
        assertTrue(dismissed < 0)
        assertTrue(skipped < dismissed)
    }

    @Test fun skippingPastHalfwayIsNeutral() {
        val late = ranker.showAffinity(
            listOf(signal(ListeningSignal.Kind.Skipped, "a", heard = 0.6), signal(ListeningSignal.Kind.Dismissed, "b", heard = 0.8)), now,
        )
        assertNull(late["a"])
        assertNull(late["b"])
        val early = ranker.showAffinity(listOf(signal(ListeningSignal.Kind.Skipped, "a", heard = 0.2)), now)
        assertTrue((early["a"] ?: 0.0) < 0)
    }

    @Test fun switchingToAnotherEpisodeIsNeutral() {
        val history = listOf(
            signal(ListeningSignal.Kind.Started, "a", "a0"), signal(ListeningSignal.Kind.Switched, "a", "a0", heard = 0.1),
        )
        assertNull(ranker.showAffinity(history, now)["a"])
        val queue = ranker.rank(listOf(episode("a0", "a", 1.0, position = 300.0)), history, now = now)
        assertEquals(listOf("a0"), keys(queue))
    }

    @Test fun skippingTheExplorationPickCountsHalf() {
        val normal = ranker.showAffinity(listOf(signal(ListeningSignal.Kind.Skipped, "a")), now)["a"] ?: 0.0
        val explored = ranker.showAffinity(listOf(signal(ListeningSignal.Kind.Skipped, "a", explored = true)), now)["a"] ?: 0.0
        assertTrue(explored < 0)
        assertTrue(explored > normal)
        val v1 = QueueRanker.v1.showAffinity(listOf(signal(ListeningSignal.Kind.Skipped, "a", explored = true)), now)["a"] ?: 0.0
        assertTrue(abs(v1 - tanh(-0.5 * 0.5.pow(DAY_SECONDS / ranker.affinityHalfLife) / 3)) < 1e-9)
    }

    @Test fun startingTheExplorationPickAndSkippingItCountsAgainstTheShow() {
        val started = ListeningSignal(
            "a0", "a", ListeningSignal.Kind.Started, daysBefore(1.0), explored = true, origin = ListeningSignal.Origin.Chosen,
        )
        val history = listOf(started, signal(ListeningSignal.Kind.Skipped, "a", "a0", heard = 0.1, explored = true))
        assertTrue((ranker.showAffinity(history, now)["a"] ?: 0.0) < 0)
        assertNull(ranker.showAffinity(listOf(started), now)["a"])
    }

    /** Six favourite-show episodes and one from a show not heard lately. */
    private fun explorationSetup(): Pair<MutableList<QueueCandidate>, MutableList<ListeningSignal>> {
        val history = (0 until 10).flatMap {
            listOf(
                signal(ListeningSignal.Kind.Started, "fav", "f$it", daysAgo = 2.0),
                signal(ListeningSignal.Kind.Finished, "fav", "f$it", daysAgo = 2.0),
            )
        }.toMutableList()
        val candidates = (0 until 6).map { episode("fav$it", "fav", it.toDouble()) }.toMutableList()
        candidates += episode("other", "other", 9.0)
        return candidates to history
    }

    @Test fun fifthPlaceGoesToAShowNotHeardLately() {
        val (candidates, history) = explorationSetup()
        val queue = ranker.rank(candidates, history, now = now)
        assertEquals(listOf("fav0", "fav1", "fav2", "fav3", "other"), keys(queue).take(5))
        assertEquals(QueueReason.Explore, queue[4].reason)
    }

    @Test fun noExplorationNeededWhenTheTopAlreadyHasSomethingDifferent() {
        val (candidates, history) = explorationSetup()
        candidates += episode("fresh", "new", 0.0, position = 300.0)
        history += signal(ListeningSignal.Kind.Finished, "new", "n0", daysAgo = 200.0)
        val queue = ranker.rank(candidates, history, now = now)
        assertFalse(queue.any { it.reason == QueueReason.Explore })
    }

    @Test fun v1ExplorationPicksTheShowHeardLongestAgo() {
        val (candidates, history) = explorationSetup()
        candidates += episode("recentish", "b", 9.0)
        history += signal(ListeningSignal.Kind.Started, "b", "b0", daysAgo = 30.0)
        history += signal(ListeningSignal.Kind.Started, "other", "o0", daysAgo = 60.0)
        val queue = QueueRanker.v1.rank(candidates, history, now = now)
        assertEquals("other", queue[4].episodeKey)
    }

    @Test fun sampledExplorationStaysPutWithinADay() {
        val (candidates, history) = explorationSetup()
        for (show in listOf("b", "c", "d")) candidates += episode("$show-new", show, 9.0)
        history += signal(ListeningSignal.Kind.Started, "b", "b0", daysAgo = 30.0)
        val morning = ranker.rank(candidates, history, now = now)
        val later = ranker.rank(candidates, history, now = now.plusSeconds(3600))
        assertEquals(QueueReason.Explore, morning[4].reason)
        assertEquals(morning[4].episodeKey, later[4].episodeKey)
    }

    @Test fun sampledExplorationFavoursShowsYouLikeOverShowsYouSkip() {
        val (candidates, history) = explorationSetup()
        candidates += episode("liked-new", "liked", 9.0)
        candidates += episode("skipped-new", "skipped", 9.0)
        for (index in 0 until 8) {
            history += signal(ListeningSignal.Kind.Finished, "liked", "l$index", daysAgo = 40.0)
            history += signal(ListeningSignal.Kind.Skipped, "skipped", "s$index", daysAgo = 40.0)
        }
        val picks = mutableMapOf<String, Int>()
        for (offset in 0 until 40) {
            val queue = ranker.rank(candidates, history, now = now.plusSeconds(offset * 86_400L))
            queue.firstOrNull { it.reason == QueueReason.Explore }?.let { picks[it.episodeKey] = (picks[it.episodeKey] ?: 0) + 1 }
        }
        val explored = picks.values.sum()
        assertTrue(explored >= 20)
        assertTrue((picks["liked-new"] ?: 0) * 3 >= explored * 2)
        assertTrue((picks["skipped-new"] ?: 0) <= 4)
    }

    @Test fun aShortTrackRecordIsJudgedGently() {
        val history = (0 until 3).map { signal(ListeningSignal.Kind.Finished, "few", "f$it") }.toMutableList()
        for (index in 0 until 12) {
            history += signal(ListeningSignal.Kind.Finished, "mixed", "m$index")
            history += signal(ListeningSignal.Kind.Skipped, "mixed", "s$index")
        }
        val affinity = ranker.showAffinity(history, now)
        assertTrue(affinity["few"]!! > affinity["mixed"]!!)
        assertTrue(affinity["few"]!! > 0 && affinity["few"]!! < 0.7)
        assertTrue(abs(affinity["mixed"]!!) < 1e-9)
    }

    @Test fun pickingAnEpisodeOverTheQueueCountsForTheShow() {
        val chosen = ListeningSignal("a0", "a", ListeningSignal.Kind.Started, daysBefore(1.0), origin = ListeningSignal.Origin.Chosen)
        val fromTop = ListeningSignal("b0", "b", ListeningSignal.Kind.Started, daysBefore(1.0), origin = ListeningSignal.Origin.QueueTop)
        val affinity = ranker.showAffinity(listOf(chosen, fromTop), now)
        assertTrue((affinity["a"] ?: 0.0) > 0)
        assertNull(affinity["b"])
        assertNull(QueueRanker.v1.showAffinity(listOf(chosen), now)["a"])
    }

    private fun start(show: String, episode: String, daysAfterRelease: Double, released: Double) = ListeningSignal(
        episode, show, ListeningSignal.Kind.Started, daysBefore(released - daysAfterRelease), publishedAt = daysBefore(released),
    )

    @Test fun listenLagTellsNewsFromBackCatalogue() {
        val history = mutableListOf<ListeningSignal>()
        for (index in 0 until 4) {
            history += start("news", "n$index", 0.2, (10 + index).toDouble())
            history += start("archive", "a$index", 40.0, (60 + index).toDouble())
        }
        history += start("few", "f0", 0.1, 5.0)
        val lag = ranker.listenLag(history)
        assertNull(lag["few"])
        assertEquals(ranker.dailyFreshnessHalfLife, ranker.freshnessHalfLife("news", emptySet(), lag), 0.0)
        assertEquals(ranker.archiveFreshnessHalfLife, ranker.freshnessHalfLife("archive", setOf("archive"), lag), 0.0)
        assertEquals(ranker.freshnessHalfLife, ranker.freshnessHalfLife("few", emptySet(), lag), 0.0)
    }

    @Test fun explorationComesAfterPinnedShows() {
        val (candidates, history) = explorationSetup()
        val pinned = candidates + (0 until 6).map { episode("p$it", "pin", 20.0) }
        val queue = ranker.rank(pinned, history, pinnedShows = setOf("pin"), now = now)
        assertTrue(keys(queue).take(6).all { it.startsWith("p") })
        assertEquals(QueueReason.Explore, queue[6].reason)
    }

    @Test fun oldHistoryFades() {
        val fresh = ranker.showAffinity(listOf(signal(ListeningSignal.Kind.Finished, "a", daysAgo = 1.0)), now)["a"] ?: 0.0
        val stale = ranker.showAffinity(listOf(signal(ListeningSignal.Kind.Finished, "a", daysAgo = 120.0)), now)["a"] ?: 0.0
        assertTrue(stale < fresh / 2)
    }

    @Test fun startedEpisodesComeFirst() {
        val queue = ranker.rank(listOf(episode("new", "a", 0.0), episode("halfway", "b", 20.0, position = 600.0)), emptyList(), now = now)
        assertEquals(listOf("halfway", "new"), keys(queue))
        assertEquals(QueueReason.InProgress, queue.first().reason)
    }

    @Test fun playedSkippedAndRemovedEpisodesAreLeftOut() {
        val queue = ranker.rank(
            listOf(
                episode("done", "a", 0.0, completed = true), episode("skipped", "a", 0.0),
                episode("removed", "a", 0.0), episode("kept", "a", 0.0),
            ),
            listOf(signal(ListeningSignal.Kind.Skipped, "a", "skipped"), signal(ListeningSignal.Kind.RemovedFromQueue, "a", "removed")),
            now = now,
        )
        assertEquals(listOf("kept"), keys(queue))
    }

    @Test fun pinnedShowsGoFirst() {
        val queue = ranker.rank(
            listOf(episode("started", "a", 0.0, position = 60.0), episode("pinned", "p", 30.0)), emptyList(),
            pinnedShows = setOf("p"), now = now,
        )
        assertEquals(listOf("pinned", "started"), keys(queue))
        assertEquals(QueueReason.PinnedShow, queue.first().reason)
    }

    @Test fun manualPlacementsStayPut() {
        val queue = ranker.rank(
            listOf(episode("one", "a", 0.0), episode("two", "a", 1.0), episode("three", "a", 2.0), episode("mine", "b", 100.0)),
            listOf(signal(ListeningSignal.Kind.RemovedFromQueue, "b", "mine")),
            manual = listOf(ManualPlacement("mine", 1)),
            now = now,
        )
        assertEquals(listOf("one", "mine", "two", "three"), keys(queue))
        assertEquals(QueueReason.Manual, queue[1].reason)
    }

    @Test fun manualPlacementBeyondTheEndIsAppended() {
        val queue = ranker.rank(listOf(episode("one", "a", 0.0)), emptyList(), manual = listOf(ManualPlacement("mine", 40)), now = now)
        assertEquals(listOf("one", "mine"), keys(queue))
    }

    @Test fun dailyShowsFadeFaster() {
        val daily = (0 until 5).map { episode("news$it", "news", it + 3.0) }
        val weekly = listOf(episode("weekly", "mag", 3.0))
        assertEquals(setOf("news"), ranker.dailyShows(daily + weekly))
        assertEquals("weekly", ranker.rank(daily + weekly, emptyList(), now = now).first().episodeKey)
    }

    @Test fun queueIsCapped() {
        val capped = QueueRanker(maxLength = 3)
        val candidates = (0 until 10).map { episode("e$it", "a", it.toDouble()) }
        val queue = capped.rank(candidates, emptyList(), manual = listOf(ManualPlacement("mine", 1)), now = now)
        assertEquals(listOf("e0", "mine", "e1"), keys(queue))
    }

    @Test fun cappingNeverMovesAManualEntry() {
        val capped = QueueRanker(maxLength = 3)
        val candidates = (0 until 10).map { episode("e$it", "a", it.toDouble()) }
        val queue = capped.rank(
            candidates, emptyList(), manual = listOf(ManualPlacement("mine", 5), ManualPlacement("also", 2)), now = now,
        )
        assertEquals(listOf("e0", "e1", "also", "e2", "e3", "mine"), keys(queue))
    }

    @Test fun undatedEpisodesUseFirstSeen() {
        val undated = QueueCandidate("undated", "a", null, now)
        val queue = ranker.rank(listOf(episode("old", "b", 5.0), undated), emptyList(), now = now)
        assertEquals(listOf("undated", "old"), keys(queue))
    }
}
