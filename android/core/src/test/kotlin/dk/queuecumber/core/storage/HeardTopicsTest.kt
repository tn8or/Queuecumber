// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.bool
import dk.queuecumber.core.doubleOrNull
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import dk.queuecumber.core.strOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from QueuecumberKit/Tests/StorageTests/HeardTopicsTests.swift. */
class HeardTopicsTest {
    private class Fixture(val library: Library, val show: String, val keys: List<String>)

    /** A library with one show of four episodes, ep-0 newest. */
    private fun fixture(titles: List<String> = listOf("Brine basics", "Slicing", "Fermenting kimchi", "Jars")): Fixture {
        val library = Library.inMemory()
        val show = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(titles, author = null).copy(artworkUrl = null)), show, now)
        return Fixture(library, show, titles.indices.map { Keys.episodeKey(show, "ep-$it") })
    }

    private fun Fixture.tag(key: String, topics: List<String>) = library.saveTopics(
        EpisodeTopics(key, topics, source = EpisodeTopics.Source.Language, tagger = "test", textHash = "h", taggedAt = now),
    )

    private fun Fixture.played(key: String, kind: ListeningEventKind, secondsAgo: Long = 0) =
        library.record(ListeningEvent(episodeKey = key, podcastKey = show, kind = kind, at = now.minusSeconds(secondsAgo)))

    @Test fun listsTopicsOfPlayedEpisodesNewestFirst() {
        val f = fixture()
        f.tag(f.keys[0], listOf("Brine", "Salt"))
        f.tag(f.keys[1], listOf("Knives", "salt"))
        f.tag(f.keys[2], listOf("Kimchi")) // Never played.
        f.played(f.keys[1], ListeningEventKind.Started, 600)
        f.played(f.keys[0], ListeningEventKind.Started, 300)
        f.played(f.keys[0], ListeningEventKind.Finished)

        val heard = f.library.heardTopics()
        assertEquals(listOf("Salt", "Brine", "Knives"), heard.map { it.topic })
        assertEquals(2, heard.first().episodeCount)
        assertEquals(now, heard.first().lastHeard)
        assertEquals(listOf("Salt"), f.library.heardTopics(limit = 1).map { it.topic })
    }

    /** The shared case (shared-tests/topics/confirmed.json), which the iOS tests check too. */
    @Test fun aTopicOfTwoPlayedEpisodesIsConfirmed() {
        val shared = Shared.json("topics/confirmed.json").obj
        val f = fixture()
        for ((key, episode) in f.keys.zip(shared.getValue("episodes").arr.map { it.obj })) {
            f.tag(key, episode.getValue("topics").arr.map { it.strOrNull()!! })
            val minutes = episode.getValue("playedMinutesAgo").doubleOrNull() ?: continue
            f.played(key, ListeningEventKind.Started, (minutes * 60).toLong())
        }
        val expected = shared.getValue("heard").arr.map {
            Triple(it.obj.str("topic"), it.obj.getValue("episodes").doubleOrNull()!!.toInt(), it.obj.bool("confirmed"))
        }
        assertEquals(expected, f.library.heardTopics().map { Triple(it.topic, it.episodeCount, it.isConfirmed) })
    }

    private fun Fixture.pendingTopics() =
        library.pendingChanges().filter { it.recordType == SyncRecordType.ConfirmedTopic }.map { it.recordId }

    private fun Fixture.markAllSent() {
        for (change in library.pendingChanges()) library.markSent(change)
    }

    @Test fun confirmedTopicsAreStoredAndQueuedForSync() {
        val f = fixture()
        f.tag(f.keys[0], listOf("Brine", "Salt"))
        f.tag(f.keys[1], listOf("Brine"))
        f.played(f.keys[0], ListeningEventKind.Started)
        f.library.updateConfirmedTopics()
        assertTrue(f.library.confirmedTopicNames().isEmpty())

        f.played(f.keys[1], ListeningEventKind.Started)
        f.library.updateConfirmedTopics()
        assertEquals(listOf("Brine"), f.library.confirmedTopicNames())
        assertEquals(listOf(Keys.topicId("brine")), f.pendingTopics())

        // Nothing new: nothing to send.
        f.markAllSent()
        f.library.updateConfirmedTopics()
        assertTrue(f.pendingTopics().isEmpty())

        // No longer confirmed here: gone, on the other devices too.
        f.tag(f.keys[1], listOf("Knives"))
        f.library.updateConfirmedTopics()
        assertTrue(f.library.confirmedTopicNames().isEmpty())
        assertEquals(listOf(Keys.topicId("brine")), f.pendingTopics())
    }

    @Test fun anotherDevicesTopicIsShownAndLeftAlone() {
        val f = fixture()
        f.tag(f.keys[0], listOf("Brine"))
        f.played(f.keys[0], ListeningEventKind.Started)
        for (name in listOf("Lighthouses", "brine")) {
            assertTrue(f.library.applyRemote(SyncPayload.Topic(SyncedTopic(Keys.topicId(name), name)), now))
        }
        f.library.updateConfirmedTopics()
        assertTrue(f.pendingTopics().isEmpty())

        val heard = f.library.heardTopics()
        assertEquals(listOf("Brine", "Lighthouses"), heard.map { it.topic })
        assertEquals(listOf(1, 0), heard.map { it.episodeCount })
        assertEquals(listOf(true, true), heard.map { it.isConfirmed })
        assertNull(heard.last().lastHeard)

        assertTrue(f.library.applyRemoteDeletion(SyncRecordType.ConfirmedTopic, Keys.topicId("lighthouses")))
        assertEquals(listOf("Brine"), f.library.heardTopics().map { it.topic })
    }

    @Test fun aTopicConfirmedHereComesBackAfterAnotherDeviceDropsIt() {
        val f = fixture()
        for (key in f.keys.take(2)) {
            f.tag(key, listOf("Brine"))
            f.played(key, ListeningEventKind.Started)
        }
        f.library.updateConfirmedTopics()
        f.markAllSent()
        assertTrue(f.library.applyRemoteDeletion(SyncRecordType.ConfirmedTopic, Keys.topicId("Brine")))
        f.library.updateConfirmedTopics()
        assertEquals(listOf("Brine"), f.library.confirmedTopicNames())
        assertEquals(listOf(Keys.topicId("Brine")), f.pendingTopics())
    }

    /** The shared rules for episodes in parts (shared-tests/topics/parts.json). */
    @Test fun partsOfAnEpisode() {
        val shared = Shared.json("topics/parts.json").obj
        for (item in shared.getValue("markers").arr.map { it.obj }) {
            assertEquals(item.str("topic"), item.bool("marker"), EpisodeParts.isMarker(item.str("topic")!!))
        }
        for (item in shared.getValue("topics").arr.map { it.obj }) {
            assertEquals(item.str("topic"), item.str("without"), EpisodeParts.withoutPart(item.str("topic")!!))
        }
        for (item in shared.getValue("titles").arr.map { it.obj }) {
            val titles = item.getValue("titles").arr.map { it.strOrNull()!! }
            val episodes = item.getValue("episodes").doubleOrNull()!!.toInt()
            assertEquals(titles.toString(), episodes, titles.map(EpisodeParts::title).toSet().size)
            val f = fixture(titles)
            for (key in f.keys) {
                f.tag(key, listOf("Boats", "pt1", "Boats pt1"))
                f.played(key, ListeningEventKind.Started)
            }
            assertEquals(listOf("Boats"), f.library.heardTopics().map { it.topic })
            assertEquals(titles.toString(), listOf(episodes), f.library.heardTopics().map { it.episodeCount })
        }
    }

    @Test fun onlyTheNewestUnplayedOfAShowAreTagged() {
        val f = fixture(listOf("A", "B", "C", "D", "E", "F"))
        assertEquals(f.keys.subList(0, 3), f.library.episodesToTag(now).map { it.key })
        // Played: still tagged, as heard, and the next one takes its place.
        f.played(f.keys[1], ListeningEventKind.Started)
        assertTrue(f.library.applyRemote(SyncPayload.Played(PlayState(f.keys[1], 0.0, now, now)), now))
        assertEquals(f.keys.subList(0, 4).toSet(), f.library.episodesToTag(now).map { it.key }.toSet())
        // Heard long ago in the list: tagged too.
        f.played(f.keys[5], ListeningEventKind.Started)
        assertEquals((f.keys.subList(0, 4) + f.keys[5]).toSet(), f.library.episodesToTag(now).map { it.key }.toSet())
    }

    @Test fun skippingOrRemovingDoesNotCountAsHeard() {
        val f = fixture()
        f.tag(f.keys[0], listOf("Brine"))
        f.played(f.keys[0], ListeningEventKind.RemovedFromQueue)
        assertTrue(f.library.heardTopics().isEmpty())
    }

    @Test fun titleMatchFoldsCaseBeyondAscii() {
        val f = fixture(listOf("Ørsted og vinden", "Æbler", "Arbejde"))
        assertEquals(listOf(f.keys[0]), f.library.episodes(matchingTopic = "ørsted").map { it.key })
        assertEquals(listOf(f.keys[1]), f.library.episodes(matchingTopic = "ÆBLER").map { it.key })
        // Å isn't A: Danish letters aren't folded into others.
        assertTrue(f.library.episodes(matchingTopic = "årbejde").isEmpty())
    }

    @Test fun findsEpisodesByTopicOrTitle() {
        val f = fixture()
        f.tag(f.keys[1], listOf("Brine"))
        f.tag(f.keys[3], listOf("brine", "Glass"))
        // ep-0 has it in its title, ep-1 and ep-3 as a topic; newest first.
        assertEquals(listOf(f.keys[0], f.keys[1], f.keys[3]), f.library.episodes(matchingTopic = "BRINE").map { it.key })
        assertEquals(listOf(f.keys[2]), f.library.episodes(matchingTopic = "kimchi").map { it.key })
        assertTrue(f.library.episodes(matchingTopic = "%").isEmpty())
        assertTrue(f.library.episodes(matchingTopic = "_").isEmpty())
        assertTrue(f.library.episodes(matchingTopic = "  ").isEmpty())
    }

    @Test fun topicsOfAnEpisodeThatIsGoneAreNotStored() {
        val f = fixture()
        f.tag("missing", listOf("Brine"))
        f.tag(f.keys[0], listOf("Brine"))
        assertEquals(setOf(f.keys[0]), f.library.allEpisodeTopics().keys)
        assertEquals(listOf("Brine"), f.library.episodeTopics(listOf(f.keys[0], "missing"))[f.keys[0]]?.topics)
        f.library.deleteAllTopics()
        assertTrue(f.library.allEpisodeTopics().isEmpty())
    }

    @Test fun episodesToTagPutTheQueueFirst() {
        val f = fixture()
        f.library.setQueue(listOf(f.keys[2]))
        // Then the show's three newest.
        assertEquals(listOf(f.keys[2], f.keys[0], f.keys[1]), f.library.episodesToTag(now).map { it.key })
    }
}
