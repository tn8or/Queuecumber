// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.refresh

import dk.queuecumber.core.feeds.FeedFetchError
import dk.queuecumber.core.feeds.FeedFetcher
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.FeedStatus
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.Podcast
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Anything that can fetch a feed: [FeedFetcher] in the app, a stub in
 * tests. Blocking. Unlike iOS there is no network policy here: on Android
 * the WorkManager constraints decide when the network may be used.
 */
fun interface FeedSource {
    @Throws(FeedFetchError::class)
    fun fetch(feedUrl: String, validators: Validators, upgradedFromHttp: Boolean): FetchResult
}

fun FeedFetcher.asSource() = FeedSource { url, validators, upgraded -> fetch(url, validators, upgraded) }

/** When a show is due for another refresh. Same intervals as iOS. */
data class RefreshSchedule(
    /** No show is refreshed more often than this, unless forced. */
    val minimumInterval: Duration = Duration.ofMinutes(15),
    /** Shows whose newest episode is older than [quietAfter] are refreshed at most this often. */
    val quietInterval: Duration = Duration.ofHours(24),
    val quietAfter: Duration = Duration.ofDays(30),
    /** Broken and insecure-only feeds are retried at most this often. */
    val failedInterval: Duration = Duration.ofHours(6),
) {
    /** Whether [podcast] should be fetched now. [newestEpisode] is the publish date of its newest known episode. */
    fun isDue(podcast: Podcast, newestEpisode: Instant?, now: Instant): Boolean {
        // A broken or insecure-only feed waits failedInterval after its last
        // attempt of any kind, so network errors don't make it retry sooner.
        if (podcast.status != FeedStatus.Ok) {
            val latest = listOfNotNull(podcast.lastRefreshAt, podcast.lastNetworkFailureAt).maxOrNull() ?: return true
            return Duration.between(latest, now) >= failedInterval
        }
        // A host that couldn't be reached is tried again after minimumInterval.
        podcast.lastNetworkFailureAt?.let { return Duration.between(it, now) >= minimumInterval }
        val last = podcast.lastRefreshAt ?: return true
        val elapsed = Duration.between(last, now)
        if (newestEpisode != null && Duration.between(newestEpisode, now) > quietAfter) return elapsed >= quietInterval
        return elapsed >= minimumInterval
    }
}

/** What a refresh run did. */
data class RefreshSummary(
    val updated: List<String> = emptyList(),
    val notModified: List<String> = emptyList(),
    val failed: Map<String, FeedFetchError> = emptyMap(),
    val skipped: List<String> = emptyList(),
)

/**
 * Refreshes subscriptions through a [FeedSource] into the [Library], a few
 * feeds at a time. Blocking: run it off the main thread (the app runs it
 * in a worker). Results are written on the calling thread as they arrive.
 */
class FeedRefresher(
    private val source: FeedSource,
    private val schedule: RefreshSchedule = RefreshSchedule(),
    concurrency: Int = 4,
) {
    private val concurrency = max(1, concurrency)

    /**
     * Refreshes every subscription that is due (all of them when [force],
     * as for pull to refresh). With [only], just those shows, due or not.
     */
    fun refreshAll(
        library: Library,
        force: Boolean = false,
        only: Set<String>? = null,
        now: () -> Instant = Instant::now,
    ): RefreshSummary {
        val updated = mutableListOf<String>()
        val notModified = mutableListOf<String>()
        val failed = LinkedHashMap<String, FeedFetchError>()
        val skipped = mutableListOf<String>()
        val due = mutableListOf<Podcast>()
        val start = now()
        for (podcast in library.subscriptions()) {
            if (only != null) {
                if (podcast.key in only) due += podcast
                continue
            }
            val newest = library.episodes(podcast.key).firstOrNull()?.publishedAt
            if (force || schedule.isDue(podcast, newest, start)) due += podcast else skipped += podcast.key
        }
        if (due.isEmpty()) return RefreshSummary(skipped = skipped)

        val pool = Executors.newFixedThreadPool(minOf(concurrency, due.size))
        try {
            val results = ExecutorCompletionService<Pair<String, Result<FetchResult>>>(pool)
            for (podcast in due) results.submit { podcast.key to fetch(podcast) }
            repeat(due.size) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val (key, outcome) = results.take().get()
                outcome.fold(
                    onSuccess = { result ->
                        library.apply(result, key, now())
                        if (result is FetchResult.NotModified) notModified += key else updated += key
                    },
                    onFailure = { error ->
                        error as FeedFetchError
                        library.recordFailure(error, key, now())
                        failed[key] = error
                    },
                )
            }
        } finally {
            pool.shutdownNow()
        }
        return RefreshSummary(updated, notModified, failed, skipped)
    }

    /** Refreshes one show, for example right after subscribing. Null when there is no such show. */
    fun refresh(key: String, library: Library, now: () -> Instant = Instant::now): Result<FetchResult>? {
        val podcast = library.podcast(key) ?: return null
        val outcome = fetch(podcast)
        outcome.fold(
            onSuccess = { library.apply(it, key, now()) },
            onFailure = { library.recordFailure(it as FeedFetchError, key, now()) },
        )
        return outcome
    }

    private fun fetch(podcast: Podcast): Result<FetchResult> = try {
        Result.success(
            source.fetch(podcast.feedUrl, Validators(podcast.etag, podcast.lastModified), podcast.upgradedFromHttp),
        )
    } catch (error: FeedFetchError) {
        Result.failure(error)
    }
}
