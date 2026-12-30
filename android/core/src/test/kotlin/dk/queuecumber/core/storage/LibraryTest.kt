// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import dk.queuecumber.core.feeds.FeedFetchError
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.net.NetworkFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from QueuecumberKit/Tests/StorageTests/LibraryTests.swift. */
class LibraryTest {
    @Test fun subscribingNormalisesAndDeduplicates() {
        val library = Library.inMemory()
        val a = library.subscribe("http://Example.com/feed", now)
        val b = library.subscribe("https://example.com/feed", now)
        assertEquals(a, b)
        val podcasts = library.subscriptions()
        assertEquals(1, podcasts.size)
        assertEquals("https://example.com/feed", podcasts[0].feedUrl)
        assertTrue(podcasts[0].upgradedFromHttp)
        assertEquals(DownloadPolicy.FollowQueue, podcasts[0].downloadPolicy)
        assertEquals(3, podcasts[0].alwaysMaxEpisodes)
    }

    @Test fun applyingAFeedStoresDetailsAndEpisodes() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(listOf("Brine", "Slicing")), Validators(etag = "\"v1\"")), key, now)

        val podcast = library.podcast(key)!!
        assertEquals("Pickled Thoughts", podcast.title)
        assertEquals("\"v1\"", podcast.etag)
        assertEquals(FeedStatus.Ok, podcast.status)
        assertEquals(listOf("Brine", "Slicing"), library.episodes(key).map { it.title })
    }

    @Test fun episodeDetailsSurviveTheRoundTrip() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        val parsed = feed(listOf("Brine"))
        val episode = parsed.episodes[0].copy(
            showNotes = "<p>Salt</p>",
            keywords = listOf("pickles", "brine"),
            enclosure = parsed.episodes[0].enclosure.copy(length = 1234, mimeType = "video/mp4"),
        )
        library.apply(updated(parsed.copy(episodes = listOf(episode))), key, now)

        val stored = library.episodes(key).single()
        assertEquals(listOf("pickles", "brine"), stored.keywords)
        assertEquals("<p>Salt</p>", stored.showNotes)
        assertEquals(1234L, stored.enclosureLength)
        assertTrue(stored.isVideo)
        assertEquals(now, stored.publishedAt)
        assertEquals(1800.0, stored.duration!!, 0.0)
    }

    @Test fun episodeArtworkIsStored() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        val parsed = feed(listOf("Brine", "Slicing"))
        val episodes = listOf(parsed.episodes[0].copy(artworkUrl = "https://example.com/brine.jpg"), parsed.episodes[1])
        library.apply(updated(parsed.copy(episodes = episodes)), key, now)

        assertEquals(listOf("https://example.com/brine.jpg", null), library.episodes(key).map { it.artworkUrl })
    }

    @Test fun shareLinksAreStored() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        val parsed = feed(listOf("Brine", "Slicing"))
        val episodes = listOf(parsed.episodes[0].copy(link = "https://example.com/pickled/brine"), parsed.episodes[1])
        library.apply(updated(parsed.copy(websiteUrl = "https://example.com/pickled", episodes = episodes)), key, now)

        assertEquals("https://example.com/pickled", library.podcast(key)?.websiteUrl)
        assertEquals(listOf("https://example.com/pickled/brine", null), library.episodes(key).map { it.link })
    }

    @Test fun reapplyingKeepsFirstSeenAndUpdatesTitles() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(listOf("Brine"))), key, now)
        val later = now.plusSeconds(3600)
        library.apply(updated(feed(listOf("Brine (remastered)", "Pickling"))), key, later)

        val episodes = library.episodes(key)
        assertEquals(2, episodes.size)
        val first = episodes.first { it.guid == "ep-0" }
        assertEquals("Brine (remastered)", first.title)
        assertEquals(now, first.firstSeenAt)
        assertEquals(Keys.episodeKey(key, "ep-0"), first.key)
    }

    @Test fun permanentMoveUpdatesAddressButKeepsKey() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(emptyList()), movedTo = "https://new.example.com/feed"), key, now)
        assertEquals("https://new.example.com/feed", library.podcast(key)?.feedUrl)
    }

    @Test fun subscribingToAMovedShowsNewAddressReusesTheShow() {
        val library = Library.inMemory()
        val key = library.subscribe("https://old.example.com/feed", now)
        library.apply(updated(feed(listOf("Brine")), movedTo = "https://new.example.com/feed"), key, now)
        library.unsubscribe(key, now)

        val again = library.subscribe("https://new.example.com/feed", now)
        assertEquals(key, again)
        assertEquals(listOf(key), library.subscriptions().map { it.key })
    }

    @Test fun moveOntoAnAddressAlreadySubscribedKeepsTheOldAddress() {
        val library = Library.inMemory()
        val a = library.subscribe("https://a.example.com/feed", now)
        library.subscribe("https://b.example.com/feed", now)
        library.apply(updated(feed(emptyList()), movedTo = "https://b.example.com/feed"), a, now)
        assertEquals("https://a.example.com/feed", library.podcast(a)?.feedUrl)
    }

    @Test fun failuresSetStatusButNetworkErrorsDoNot() {
        val library = Library.inMemory()
        val key = library.subscribe("http://example.com/feed", now)

        library.recordFailure(FeedFetchError.Network(NetworkFailure.Offline), key, now)
        assertEquals(FeedStatus.Ok, library.podcast(key)?.status)
        assertNull(library.podcast(key)?.lastRefreshAt)
        assertEquals(now, library.podcast(key)?.lastNetworkFailureAt)

        library.recordFailure(FeedFetchError.InsecureOnly, key, now)
        assertEquals(FeedStatus.InsecureOnly, library.podcast(key)?.status)

        library.apply(FetchResult.NotModified, key, now)
        assertEquals(FeedStatus.Ok, library.podcast(key)?.status)

        library.recordFailure(FeedFetchError.HttpStatus(404), key, now)
        assertEquals(FeedStatus.Broken, library.podcast(key)?.status)
    }

    @Test fun unsubscribedShowsLeaveListsButCanReturn() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.apply(updated(feed(listOf("Brine"))), key, now)

        library.unsubscribe(key, now)
        assertTrue(library.subscriptions().isEmpty())
        assertTrue(library.latestEpisodes().isEmpty())

        library.subscribe("https://example.com/feed", now)
        assertEquals(1, library.subscriptions().size)
        assertEquals(listOf("Brine"), library.latestEpisodes().map { it.title })
    }

    @Test fun latestEpisodesMixesShowsNewestFirst() {
        val library = Library.inMemory()
        val a = library.subscribe("https://a.example.com/feed", now)
        val b = library.subscribe("https://b.example.com/feed", now)
        library.apply(updated(feed(listOf("A new", "A old"), title = "A")), a, now)
        library.apply(updated(feed(listOf("B new"), title = "B")), b, now)

        val latest = library.latestEpisodes()
        assertEquals(3, latest.size)
        assertEquals("A old", latest.last().title)
    }

    @Test fun subscriptionsAreSortedByTitle() {
        val library = Library.inMemory()
        val z = library.subscribe("https://z.example.com/feed", now)
        val a = library.subscribe("https://a.example.com/feed", now)
        library.apply(updated(feed(emptyList(), title = "zebra talk")), z, now)
        library.apply(updated(feed(emptyList(), title = "Apple pie")), a, now)
        assertEquals(listOf("Apple pie", "zebra talk"), library.subscriptions().map { it.title })
    }

    @Test fun downloadPolicyKeepsAtLeastOneEpisode() {
        val library = Library.inMemory()
        val key = library.subscribe("https://example.com/feed", now)
        library.setDownloadPolicy(DownloadPolicy.Always, maxEpisodes = 0, podcastKey = key)
        assertEquals(DownloadPolicy.Always, library.podcast(key)?.downloadPolicy)
        assertEquals(1, library.podcast(key)?.alwaysMaxEpisodes)
    }

    /**
     * Upgrading forgets each feed's validators, so the next refresh reads
     * the whole feed and fills in the new website and episode links.
     */
    @Test fun shareLinksUpgradeClearsValidators() {
        val database = Database.inMemory()
        Schema.migrate(database, upTo = "v8-episode-topics")
        database.write { db ->
            db.execute(
                """
                INSERT INTO podcast (key, feedURL, title, etag, lastModified, status, upgradedFromHTTP,
                    downloadPolicy, alwaysMaxEpisodes, playbackSpeed, subscribedAt)
                VALUES ('p', 'https://example.com/feed', 'Pickled', '"v1"', 'Wed, 02 Dec 2026 06:00:00 GMT',
                    'ok', 0, 'followQueue', 3, 1.0, ?)
                """,
                now,
            )
        }
        val library = Library(database)
        val podcast = library.podcast("p")!!
        assertNull(podcast.etag)
        assertNull(podcast.lastModified)
        assertNull(podcast.websiteUrl)
    }

    /** The versions before confirmed topics and synced settings skipped them but counted them as read, so the update reads again. */
    @Test fun upgradingReadsWhatWasSkippedAgain() {
        for (version in listOf("v9-share-links", "v10-confirmed-topics")) {
            val database = Database.inMemory()
            Schema.migrate(database, upTo = version)
            database.write { db ->
                for (key in listOf("group.read.other-device", "group.device")) {
                    db.execute("INSERT INTO syncState (key, value) VALUES (?, X'31')", key)
                }
            }
            Schema.migrate(database)
            assertEquals(version, listOf("group.device"), database.read { db -> db.query("SELECT key FROM syncState") { it.text(0) } })
        }
    }

    /** The model's topics from before v12 may be copied from other episodes; the word analysis' are fine. */
    @Test fun upgradingForgetsTheModelsCopiedTopics() {
        val database = Database.inMemory()
        Schema.migrate(database, upTo = "v11-synced-settings")
        val taggers = listOf("model-2", "model-2-retry", "model-2/nano-v3", "words-2")
        database.write { db ->
            for (tagger in taggers) {
                db.execute(
                    "INSERT INTO podcast (key, feedURL, title, status, upgradedFromHTTP, downloadPolicy, alwaysMaxEpisodes, playbackSpeed, subscribedAt) " +
                        "VALUES (?, ?, 'Pickled', 'ok', 0, 'followQueue', 3, 1.0, ?)",
                    tagger, "https://example.com/$tagger", now,
                )
                db.execute(
                    "INSERT INTO episode (key, podcastKey, guid, title, enclosureURL, firstSeenAt) VALUES (?, ?, ?, 'Brine', 'https://example.com/a.mp3', ?)",
                    tagger, tagger, tagger, now,
                )
                db.execute(
                    "INSERT INTO episodeTopics (episodeKey, topics, source, tagger, textHash, taggedAt) VALUES (?, '[]', 'model', ?, 'h', ?)",
                    tagger, tagger, now,
                )
            }
        }
        Schema.migrate(database)
        assertEquals(listOf("words-2"), database.read { db -> db.query("SELECT tagger FROM episodeTopics") { it.text(0) } })
    }

    @Test fun datesAreStoredAsGrdbDoes() {
        assertEquals("2026-12-02 06:00:00.000", DateColumn.format(now))
        assertEquals(now, DateColumn.parse("2026-12-02 06:00:00"))
        assertEquals(now.plusMillis(120), DateColumn.parse("2026-12-02T06:00:00.12Z"))
    }
}
