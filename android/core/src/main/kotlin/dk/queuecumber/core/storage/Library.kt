// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import dk.queuecumber.core.feeds.FeedFetchError
import dk.queuecumber.core.feeds.FeedUrl
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.Keys
import java.text.Collator
import java.time.Instant

/**
 * The on-device library: subscriptions, the episodes read from their
 * feeds, play state, history, the queue, downloads and topics. The Kotlin
 * port of QueuecumberKit's Storage module; the same rules, tested by the
 * same cases.
 */
class Library internal constructor(internal val database: Database) : AutoCloseable {
    init {
        Schema.migrate(database)
    }

    override fun close() = database.close()

    companion object {
        /** Opens (and migrates) the database file at [path]. */
        fun open(path: String) = Library(Database.open(path))

        /** An empty library in memory, for tests and previews. */
        fun inMemory() = Library(Database.inMemory())
    }

    // Subscriptions

    /**
     * Subscribes to a feed address. Re-subscribing to a show you left keeps
     * its settings and history. Returns the show's key.
     */
    fun subscribe(address: String, now: Instant = Instant.now()): String {
        val feedUrl = FeedUrl.normalise(address)
        val newKey = Keys.podcastKey(feedUrl)
        return database.write { db ->
            // A show that moved keeps its original key but stores its new
            // address, so look it up by address as well as by key.
            val existing = Podcast.fetch(db, newKey)
                ?: db.queryOne("SELECT * FROM podcast WHERE feedURL = ?", feedUrl, read = Podcast::read)
            if (existing != null) {
                db.execute("UPDATE podcast SET unsubscribedAt = NULL WHERE key = ?", existing.key)
                existing.key
            } else {
                Podcast(
                    key = newKey,
                    feedUrl = feedUrl,
                    title = FeedUrl.host(feedUrl) ?: feedUrl,
                    upgradedFromHttp = FeedUrl.wasUpgraded(address),
                    subscribedAt = now,
                ).save(db)
                newKey
            }
        }
    }

    /**
     * Marks a show as unsubscribed. Its downloads are cleaned up 24 h later,
     * so an accidental unsubscribe can be undone.
     */
    fun unsubscribe(key: String, now: Instant = Instant.now()) = database.write { db ->
        db.execute("UPDATE podcast SET unsubscribedAt = ? WHERE key = ?", now, key)
    }

    /** Current subscriptions, by title as the user's language sorts it. */
    fun subscriptions(): List<Podcast> = database.read { db ->
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        db.query("SELECT * FROM podcast WHERE unsubscribedAt IS NULL", read = Podcast::read)
            .sortedWith { a, b -> collator.compare(a.title, b.title) }
    }

    fun podcast(key: String): Podcast? = database.read { db -> Podcast.fetch(db, key) }

    // Refresh results

    /**
     * Stores the outcome of a successful fetch: show details, validators and
     * new or changed episodes. Episodes keep their firstSeenAt.
     *
     * When the feed moved permanently, the stored address is updated but the
     * key stays the same, so history and synced state remain attached.
     */
    fun apply(result: FetchResult, key: String, now: Instant = Instant.now()) = database.write { db ->
        var podcast = Podcast.fetch(db, key) ?: return@write
        podcast = podcast.copy(lastRefreshAt = now, lastNetworkFailureAt = null, status = FeedStatus.Ok)
        if (result !is FetchResult.Updated) {
            podcast.save(db)
            return@write
        }
        val feed = result.feed
        podcast = podcast.copy(
            title = feed.title,
            author = feed.author,
            artworkUrl = feed.artworkUrl,
            podcastGuid = feed.podcastGuid,
            websiteUrl = feed.websiteUrl,
            etag = result.validators.etag,
            lastModified = result.validators.lastModified,
        )
        val newAddress = result.movedTo?.let(FeedUrl::normaliseOrNull)
        // Skipped if another subscription already uses the new address,
        // so the move can't break the unique constraint.
        if (newAddress != null &&
            db.count("SELECT COUNT(*) FROM podcast WHERE feedURL = ? AND key != ?", newAddress, key) == 0L
        ) {
            podcast = podcast.copy(feedUrl = newAddress)
        }
        podcast.save(db)

        for (parsed in feed.episodes) {
            val episodeKey = Keys.episodeKey(key, parsed.guid)
            val firstSeen = Episode.fetch(db, episodeKey)?.firstSeenAt ?: now
            Episode(
                key = episodeKey,
                podcastKey = key,
                guid = parsed.guid,
                title = parsed.title,
                publishedAt = parsed.publishedAt?.let(Instant::ofEpochSecond),
                duration = parsed.duration,
                enclosureUrl = parsed.enclosure.url,
                enclosureLength = parsed.enclosure.length,
                mimeType = parsed.enclosure.mimeType,
                isVideo = parsed.enclosure.isVideo,
                summary = parsed.summary,
                firstSeenAt = firstSeen,
                artworkUrl = parsed.artworkUrl,
                showNotes = parsed.showNotes,
                keywords = parsed.keywords,
                link = parsed.link,
            ).save(db)
        }
    }

    /**
     * Records a failed refresh. Insecure-only and broken feeds keep their
     * episodes; the UI explains the status.
     *
     * A network error says nothing about the feed, so it leaves the status
     * and lastRefreshAt alone. It only records the failure, so the show is
     * tried again after a short wait instead of on every refresh.
     */
    fun recordFailure(error: FeedFetchError, key: String, now: Instant = Instant.now()) = database.write { db ->
        val podcast = Podcast.fetch(db, key) ?: return@write
        val updated = when (error) {
            is FeedFetchError.Network -> podcast.copy(lastNetworkFailureAt = now)
            FeedFetchError.InsecureOnly ->
                podcast.copy(lastRefreshAt = now, lastNetworkFailureAt = null, status = FeedStatus.InsecureOnly)
            is FeedFetchError.HttpStatus, is FeedFetchError.Parse ->
                podcast.copy(lastRefreshAt = now, lastNetworkFailureAt = null, status = FeedStatus.Broken)
        }
        updated.save(db)
    }

    // Episodes

    /** Episodes of one show, newest first. */
    fun episodes(podcastKey: String): List<Episode> = database.read { db ->
        db.query("SELECT * FROM episode WHERE podcastKey = ? ORDER BY publishedAt DESC", podcastKey, read = Episode::read)
    }

    /** Newest episodes across all current subscriptions (the Latest view). */
    fun latestEpisodes(limit: Int = 100): List<Episode> = database.read { db ->
        db.query(
            """
            SELECT episode.* FROM episode
            JOIN podcast ON podcast.key = episode.podcastKey
            WHERE podcast.unsubscribedAt IS NULL
            ORDER BY episode.publishedAt DESC
            LIMIT ?
            """,
            limit,
            read = Episode::read,
        )
    }

    fun episode(key: String): Episode? = database.read { db -> Episode.fetch(db, key) }

    /** Every episode on this device, of shows followed or left. */
    fun allEpisodes(): List<Episode> = database.read { db -> db.query("SELECT * FROM episode", read = Episode::read) }

    fun episodes(keys: Collection<String>): List<Episode> =
        if (keys.isEmpty()) emptyList() else database.read { db -> Episode.fetchAll(db, keys) }

    fun allPodcasts(): List<Podcast> = database.read { db -> db.query("SELECT * FROM podcast", read = Podcast::read) }

    fun setPlaybackSpeed(speed: Double, podcastKey: String) = database.write { db ->
        db.execute("UPDATE podcast SET playbackSpeed = ? WHERE key = ?", speed, podcastKey)
    }

    /**
     * Sets a show's download policy, and for "Always download" how many of
     * its newest unplayed episodes to keep.
     */
    fun setDownloadPolicy(policy: DownloadPolicy, maxEpisodes: Int? = null, podcastKey: String) = database.write { db ->
        val podcast = Podcast.fetch(db, podcastKey) ?: return@write
        podcast.copy(
            downloadPolicy = policy,
            alwaysMaxEpisodes = maxEpisodes?.coerceAtLeast(1) ?: podcast.alwaysMaxEpisodes,
        ).save(db)
    }
}
