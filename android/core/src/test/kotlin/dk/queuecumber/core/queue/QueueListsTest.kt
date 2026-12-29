// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import dk.queuecumber.core.queue.ListeningSignal.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from QueuecumberKit/Tests/QueueTests/QueueListsTests.swift. */
class QueueListsTest {
    private val ranker = QueueRanker()

    private fun episode(key: String, show: String, daysOld: Double = 1.0, position: Double = 0.0) =
        QueueCandidate(key, show, daysBefore(daysOld), now, position)

    private fun signal(kind: Kind, show: String, episode: String, daysAgo: Double = 1.0) =
        ListeningSignal(episode, show, kind, daysBefore(daysAgo))

    @Test fun topicScoresCountOutcomesOfEpisodesWithTheTopic() {
        val history = listOf(
            signal(Kind.Finished, "a", "a1"), signal(Kind.Finished, "b", "b1"), signal(Kind.Skipped, "c", "c1"),
        )
        val topics = mapOf("a1" to listOf("Space"), "b1" to listOf("space", "Mars"), "c1" to listOf("Football"))
        val scores = ranker.topicScores(history, topics, now)
        val space = scores.getValue("space")
        assertEquals("Space", space.topic)
        assertEquals(2, space.shows)
        assertTrue(space.affinity > 0)
        assertTrue(scores.getValue("football").affinity < 0)
        assertEquals(1, scores.getValue("mars").shows)
    }

    @Test fun topicListHoldsEpisodesAboutLikedTopicsAcrossShows() {
        val history = listOf(
            signal(Kind.Finished, "a", "a1"), signal(Kind.Finished, "b", "b1"),
            signal(Kind.Skipped, "c", "c1"), signal(Kind.Skipped, "d", "d1"),
        )
        val topics = mapOf(
            "a1" to listOf("Space"), "b1" to listOf("Space"), "c1" to listOf("Football"), "d1" to listOf("Football"),
            "new-space" to listOf("Space"), "new-football" to listOf("Football"), "new-other" to listOf("Cooking"),
        )
        val list = ranker.topicList(
            listOf(episode("new-space", "x"), episode("new-football", "y"), episode("new-other", "z")), history, topics, now,
        )
        assertEquals(listOf("new-space"), list.map { it.episodeKey })
        assertEquals("Space", list.first().topic)
        assertEquals(ListPick.Kind.Topic, list.first().kind)
    }

    @Test fun aTopicFromOneShowOnlyIsNotLiked() {
        val history = listOf(signal(Kind.Finished, "a", "a1"), signal(Kind.Finished, "a", "a2"))
        val topics = mapOf("a1" to listOf("Space"), "a2" to listOf("Space"), "new" to listOf("Space"))
        assertTrue(ranker.topicList(listOf(episode("new", "b")), history, topics, now).isEmpty())
    }

    @Test fun topicListKeepsAtMostTwoPerShowAndLeavesOutStartedAndDone() {
        val history = listOf(
            signal(Kind.Finished, "a", "a1"), signal(Kind.Finished, "b", "b1"), signal(Kind.Skipped, "x", "x-done"),
        )
        val topics = mutableMapOf("a1" to listOf("Space"), "b1" to listOf("Space"))
        for (key in listOf("x1", "x2", "x3", "x-done", "x-started")) topics[key] = listOf("Space")
        val list = ranker.topicList(
            listOf(
                episode("x1", "x", 1.0), episode("x2", "x", 2.0), episode("x3", "x", 3.0),
                episode("x-done", "x"), episode("x-started", "x", position = 60.0),
            ),
            history, topics, now,
        )
        assertEquals(listOf("x1", "x2"), list.map { it.episodeKey })
    }

    @Test fun suggestionsAreShowsNotHeardLatelyNewestEpisodeEach() {
        val history = listOf(signal(Kind.Started, "a", "a1"))
        val list = ranker.suggestionList(
            listOf(episode("a2", "a"), episode("b-old", "b", 5.0), episode("b-new", "b", 1.0), episode("c1", "c")),
            history, now,
        )
        assertEquals(setOf("b-new", "c1"), list.map { it.episodeKey }.toSet())
        assertTrue(list.all { it.kind == ListPick.Kind.NewShow })
    }

    @Test fun suggestionsSayWhenAShowWasLastHeard() {
        val history = mutableListOf(signal(Kind.Finished, "old", "old1", 40.0))
        for (index in 0 until 10) history += signal(Kind.Started, "a", "a$index", (30 - index).toDouble())
        val list = ranker.suggestionList(listOf(episode("old2", "old")), history, now)
        assertEquals(ListPick.Kind.NotHeardLately, list.first().kind)
        assertEquals(daysBefore(40.0), list.first().lastHeard)
    }

    @Test fun suggestionsStayPutWithinADay() {
        val candidates = (0 until 8).map { episode("e$it", "s$it") }
        val first = ranker.suggestionList(candidates, emptyList(), now)
        val later = ranker.suggestionList(candidates, emptyList(), now.plusSeconds(3600))
        assertEquals(first.map { it.episodeKey }, later.map { it.episodeKey })
    }

    @Test fun replayChecksWhetherTheListsHeldWhatWasPicked() {
        val published = daysBefore(10.0)
        val episodes = mapOf("a" to "a1", "b" to "b1", "x" to "x1").map { (show, key) ->
            QueueReplay.Episode(key, show, published, published)
        }
        val history = listOf(
            ListeningSignal("a1", "a", Kind.Started, daysBefore(5.0), origin = ListeningSignal.Origin.Chosen),
            ListeningSignal("a1", "a", Kind.Finished, daysBefore(4.9)),
            ListeningSignal("b1", "b", Kind.Started, daysBefore(4.0), origin = ListeningSignal.Origin.Chosen),
            ListeningSignal("b1", "b", Kind.Finished, daysBefore(3.9)),
            ListeningSignal("x1", "x", Kind.Started, daysBefore(3.0), origin = ListeningSignal.Origin.Chosen),
        )
        val topics = mapOf("a1" to listOf("Space"), "b1" to listOf("Space"), "x1" to listOf("Space"))
        val result = QueueReplay(ranker).runLists(episodes, history, topics)
        assertEquals(3, result.plays)
        // Only x1: before it, Space was liked from two shows.
        assertEquals(1, result.inTopics)
        assertEquals(1, result.topicsShown)
    }
}
