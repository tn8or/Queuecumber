// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.refresh

import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FeedFetchError
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.net.NetworkFailure
import dk.queuecumber.core.storage.FeedStatus
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.Podcast
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers from a table of canned results and records what it was asked. */
private class StubSource(private val answers: Map<String, Result<FetchResult>> = emptyMap()) : FeedSource {
    data class Call(val url: String, val validators: Validators, val upgradedFromHttp: Boolean)

    val calls: MutableList<Call> = java.util.Collections.synchronizedList(mutableListOf())
    private val running = AtomicInteger()
    val maxRunning = AtomicInteger()

    override fun fetch(feedUrl: String, validators: Validators, upgradedFromHttp: Boolean): FetchResult {
        calls += Call(feedUrl, validators, upgradedFromHttp)
        maxRunning.accumulateAndGet(running.incrementAndGet(), ::maxOf)
        Thread.sleep(20)
        running.decrementAndGet()
        return (answers[feedUrl] ?: Result.success(FetchResult.NotModified)).getOrThrow()
    }
}

private val now: Instant = Instant.ofEpochSecond(1_796_191_200)

private fun feed(title: String, episodes: Int = 2, ageSeconds: Long = 0) = ParsedFeed(
    title = title,
    author = null,
    artworkUrl = null,
    podcastGuid = null,
    episodes = (0 until episodes).map { index ->
        ParsedEpisode(
            guid = "$title-$index",
            title = "$title $index",
            publishedAt = now.epochSecond - ageSeconds - index * 86_400L,
            duration = 1800.0,
            enclosure = Enclosure("https://cdn.example.com/$title/$index.mp3", null, "audio/mpeg"),
            summary = null,
        )
    },
)

private fun updated(feed: ParsedFeed, etag: String? = null): Result<FetchResult> =
    Result.success(FetchResult.Updated(feed, Validators(etag), null))

private fun failure(error: FeedFetchError): Result<FetchResult> = Result.failure(error)

/** Ported from QueuecumberKit/Tests/RefreshTests/FeedRefresherTests.swift. */
class FeedRefresherTest {
    @Test fun refreshesEverySubscriptionAndStoresResults() {
        val library = Library.inMemory()
        val a = library.subscribe("https://a.example.com/feed", now)
        val b = library.subscribe("https://b.example.com/feed", now)
        val c = library.subscribe("https://c.example.com/feed", now)
        val source = StubSource(
            mapOf(
                "https://a.example.com/feed" to updated(feed("Alpha"), "\"a1\""),
                "https://b.example.com/feed" to Result.success(FetchResult.NotModified),
                "https://c.example.com/feed" to failure(FeedFetchError.HttpStatus(404)),
            ),
        )
        val summary = FeedRefresher(source).refreshAll(library, now = { now })
        assertEquals(listOf(a), summary.updated)
        assertEquals(listOf(b), summary.notModified)
        assertEquals(mapOf(c to FeedFetchError.HttpStatus(404)), summary.failed)
        assertEquals("Alpha", library.podcast(a)?.title)
        assertEquals("\"a1\"", library.podcast(a)?.etag)
        assertEquals(2, library.episodes(a).size)
        assertEquals(now, library.podcast(b)?.lastRefreshAt)
        assertEquals(FeedStatus.Broken, library.podcast(c)?.status)
    }

    @Test fun sendsStoredValidatorsAndUpgradeFlag() {
        val library = Library.inMemory()
        val key = library.subscribe("http://old.example.com/feed", now)
        library.apply(
            FetchResult.Updated(feed("Old"), Validators("\"v1\"", "Tue, 01 Dec 2026 10:00:00 GMT"), null),
            key,
            now.minusSeconds(3600),
        )
        val source = StubSource()
        FeedRefresher(source).refreshAll(library, now = { now })
        val call = source.calls.first()
        assertEquals("https://old.example.com/feed", call.url)
        assertEquals(Validators("\"v1\"", "Tue, 01 Dec 2026 10:00:00 GMT"), call.validators)
        assertTrue(call.upgradedFromHttp)
    }

    @Test fun limitsConcurrency() {
        val library = Library.inMemory()
        repeat(10) { library.subscribe("https://feed$it.example.com/rss", now) }
        val source = StubSource()
        val summary = FeedRefresher(source, concurrency = 3).refreshAll(library, now = { now })
        assertEquals(10, source.calls.size)
        assertEquals(10, summary.notModified.size)
        assertTrue(source.maxRunning.get() <= 3)
    }

    @Test fun skipsShowsThatAreNotDueUnlessForced() {
        val library = Library.inMemory()
        val key = library.subscribe("https://a.example.com/feed", now)
        library.apply(FetchResult.Updated(feed("Alpha"), Validators(), null), key, now.minusSeconds(60))
        val source = StubSource()
        val refresher = FeedRefresher(source)

        val first = refresher.refreshAll(library, now = { now })
        assertEquals(listOf(key), first.skipped)
        assertTrue(source.calls.isEmpty())

        val forced = refresher.refreshAll(library, force = true, now = { now })
        assertEquals(listOf(key), forced.notModified)
        assertEquals(1, source.calls.size)
    }

    @Test fun refreshesOnlyTheGivenShows() {
        val library = Library.inMemory()
        val a = library.subscribe("https://a.example.com/feed", now)
        val b = library.subscribe("https://b.example.com/feed", now)
        val source = StubSource(
            mapOf(
                "https://a.example.com/feed" to updated(feed("Alpha")),
                "https://b.example.com/feed" to failure(FeedFetchError.HttpStatus(404)),
            ),
        )
        val summary = FeedRefresher(source).refreshAll(library, only = setOf(b), now = { now })
        assertEquals(mapOf(b to FeedFetchError.HttpStatus(404)), summary.failed)
        assertTrue(summary.updated.isEmpty())
        assertEquals(1, source.calls.size)
        assertNull(library.podcast(a)?.lastRefreshAt)
    }

    @Test fun insecureOnlyFeedIsMarked() {
        val library = Library.inMemory()
        val key = library.subscribe("http://plain.example.com/feed", now)
        val source = StubSource(mapOf("https://plain.example.com/feed" to failure(FeedFetchError.InsecureOnly)))
        val result = FeedRefresher(source).refresh(key, library) { now }
        assertEquals(FeedFetchError.InsecureOnly, result?.exceptionOrNull())
        assertEquals(FeedStatus.InsecureOnly, library.podcast(key)?.status)
    }

    @Test fun networkErrorKeepsPreviousStatus() {
        val library = Library.inMemory()
        val key = library.subscribe("https://a.example.com/feed", now)
        val source = StubSource(mapOf("https://a.example.com/feed" to failure(FeedFetchError.Network(NetworkFailure.Offline))))
        FeedRefresher(source).refresh(key, library) { now }
        assertEquals(FeedStatus.Ok, library.podcast(key)?.status)
    }

    @Test fun unreachableShowIsRetriedAfterFifteenMinutes() {
        val library = Library.inMemory()
        val key = library.subscribe("https://a.example.com/feed", now)
        // A quiet show: its newest episode is 60 days old, so a successful refresh would make it wait a day.
        library.apply(FetchResult.Updated(feed("Quiet", 1, 60 * 86_400L), Validators(), null), key, now.minusSeconds(2 * 86_400))

        val offline = StubSource(mapOf("https://a.example.com/feed" to failure(FeedFetchError.Network(NetworkFailure.Offline))))
        val first = FeedRefresher(offline).refreshAll(library, now = { now })
        assertEquals(mapOf(key to FeedFetchError.Network(NetworkFailure.Offline)), first.failed)
        assertEquals(now, library.podcast(key)?.lastNetworkFailureAt)

        // Not hammered on every refresh...
        val online = StubSource()
        val second = FeedRefresher(online).refreshAll(library, now = { now.plusSeconds(60) })
        assertEquals(listOf(key), second.skipped)

        // ...but not made to wait a day either.
        val third = FeedRefresher(online).refreshAll(library, now = { now.plusSeconds(16 * 60) })
        assertEquals(listOf(key), third.notModified)
        assertNull(library.podcast(key)?.lastNetworkFailureAt)
    }

    @Test fun unknownShowReturnsNull() {
        assertNull(FeedRefresher(StubSource()).refresh("nope", Library.inMemory()))
    }
}

class RefreshScheduleTest {
    private val schedule = RefreshSchedule()

    private fun podcast(lastRefresh: Long?, status: FeedStatus = FeedStatus.Ok): Podcast {
        val library = Library.inMemory()
        val key = library.subscribe("https://a.example.com/feed", now)
        return library.podcast(key)!!.copy(lastRefreshAt = lastRefresh?.let { now.minusSeconds(it) }, status = status)
    }

    @Test fun neverRefreshedIsDue() = assertTrue(schedule.isDue(podcast(null), null, now))

    @Test fun activeShowWaitsFifteenMinutes() {
        val recent = now.minusSeconds(86_400)
        assertFalse(schedule.isDue(podcast(10 * 60), recent, now))
        assertTrue(schedule.isDue(podcast(16 * 60), recent, now))
    }

    @Test fun quietShowWaitsADay() {
        val old = now.minusSeconds(60 * 86_400)
        assertFalse(schedule.isDue(podcast(3600), old, now))
        assertTrue(schedule.isDue(podcast(25 * 3600), old, now))
    }

    @Test fun networkFailureWaitsFifteenMinutes() {
        val failing = podcast(3600)
        assertFalse(schedule.isDue(failing.copy(lastNetworkFailureAt = now.minusSeconds(5 * 60)), now, now))
        assertTrue(schedule.isDue(failing.copy(lastNetworkFailureAt = now.minusSeconds(16 * 60)), now.minusSeconds(90 * 86_400), now))
    }

    @Test fun networkFailureDoesNotShortenTheBrokenFeedWait() {
        val broken = podcast(7 * 3600, FeedStatus.Broken)
        assertFalse(schedule.isDue(broken.copy(lastNetworkFailureAt = now.minusSeconds(20 * 60)), null, now))
        assertTrue(schedule.isDue(broken.copy(lastNetworkFailureAt = now.minusSeconds(7 * 3600)), null, now))
    }

    @Test fun failedFeedRetriesEverySixHours() {
        assertFalse(schedule.isDue(podcast(3600, FeedStatus.Broken), null, now))
        assertTrue(schedule.isDue(podcast(7 * 3600, FeedStatus.InsecureOnly), null, now))
    }
}
