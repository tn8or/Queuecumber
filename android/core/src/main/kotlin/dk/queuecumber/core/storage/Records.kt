// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID

// The rows of the database, as in QueuecumberKit's Storage/Records.swift.
// Raw values are the same strings, so data can move between the apps.

/** Whether the last refresh of a show worked. */
enum class FeedStatus(override val raw: String) : DbEnum {
    Ok("ok"),

    /** Only reachable over http://, which Queuecumber refuses. */
    InsecureOnly("insecureOnly"),

    /** The server answered with an error, or the address isn't a feed. */
    Broken("broken"),
}

enum class DownloadPolicy(override val raw: String) : DbEnum {
    FollowQueue("followQueue"),
    Always("always"),
    Never("never"),
}

data class Podcast(
    val key: String,
    val feedUrl: String,
    val title: String,
    val author: String? = null,
    val artworkUrl: String? = null,
    val podcastGuid: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastRefreshAt: Instant? = null,
    val status: FeedStatus = FeedStatus.Ok,
    val upgradedFromHttp: Boolean = false,
    val downloadPolicy: DownloadPolicy = DownloadPolicy.FollowQueue,
    val alwaysMaxEpisodes: Int = 3,
    val playbackSpeed: Double = 1.0,
    val subscribedAt: Instant,
    val unsubscribedAt: Instant? = null,
    /** When the last refresh failed with a network error. Cleared by the next answer from the host. */
    val lastNetworkFailureAt: Instant? = null,
    /** The show's website, from the feed. Shared by the share button. */
    val websiteUrl: String? = null,
) {
    internal fun save(db: Db) = db.execute(
        """
        INSERT INTO podcast (key, feedURL, title, author, artworkURL, podcastGUID, etag, lastModified,
            lastRefreshAt, status, upgradedFromHTTP, downloadPolicy, alwaysMaxEpisodes, playbackSpeed,
            subscribedAt, unsubscribedAt, lastNetworkFailureAt, websiteURL)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (key) DO UPDATE SET feedURL = excluded.feedURL, title = excluded.title,
            author = excluded.author, artworkURL = excluded.artworkURL, podcastGUID = excluded.podcastGUID,
            etag = excluded.etag, lastModified = excluded.lastModified, lastRefreshAt = excluded.lastRefreshAt,
            status = excluded.status, upgradedFromHTTP = excluded.upgradedFromHTTP,
            downloadPolicy = excluded.downloadPolicy, alwaysMaxEpisodes = excluded.alwaysMaxEpisodes,
            playbackSpeed = excluded.playbackSpeed, subscribedAt = excluded.subscribedAt,
            unsubscribedAt = excluded.unsubscribedAt, lastNetworkFailureAt = excluded.lastNetworkFailureAt,
            websiteURL = excluded.websiteURL
        """,
        key, feedUrl, title, author, artworkUrl, podcastGuid, etag, lastModified,
        lastRefreshAt, status, upgradedFromHttp, downloadPolicy, alwaysMaxEpisodes, playbackSpeed,
        subscribedAt, unsubscribedAt, lastNetworkFailureAt, websiteUrl,
    )

    internal companion object {
        fun read(row: Row) = Podcast(
            key = row.text("key"),
            feedUrl = row.text("feedURL"),
            title = row.text("title"),
            author = row.textOrNull("author"),
            artworkUrl = row.textOrNull("artworkURL"),
            podcastGuid = row.textOrNull("podcastGUID"),
            etag = row.textOrNull("etag"),
            lastModified = row.textOrNull("lastModified"),
            lastRefreshAt = row.instantOrNull("lastRefreshAt"),
            status = enumOf(row.text("status")),
            upgradedFromHttp = row.bool("upgradedFromHTTP"),
            downloadPolicy = enumOf(row.text("downloadPolicy")),
            alwaysMaxEpisodes = row.int("alwaysMaxEpisodes"),
            playbackSpeed = row.double("playbackSpeed"),
            subscribedAt = row.instant("subscribedAt"),
            unsubscribedAt = row.instantOrNull("unsubscribedAt"),
            lastNetworkFailureAt = row.instantOrNull("lastNetworkFailureAt"),
            websiteUrl = row.textOrNull("websiteURL"),
        )

        fun fetch(db: Db, key: String): Podcast? = db.queryOne("SELECT * FROM podcast WHERE key = ?", key, read = ::read)
    }
}

data class Episode(
    val key: String,
    val podcastKey: String,
    val guid: String,
    val title: String,
    val publishedAt: Instant? = null,
    /** Seconds. */
    val duration: Double? = null,
    val enclosureUrl: String,
    val enclosureLength: Long? = null,
    val mimeType: String? = null,
    val isVideo: Boolean = false,
    val summary: String? = null,
    val firstSeenAt: Instant,
    /** The episode's own artwork; the show's is used when this is null. */
    val artworkUrl: String? = null,
    /** The full show notes (content:encoded), when the feed has them. */
    val showNotes: String? = null,
    /** The feed's own keywords and categories for the episode. */
    val keywords: List<String> = emptyList(),
    /** The episode's web page, from the feed. */
    val link: String? = null,
) {
    internal fun save(db: Db) = db.execute(
        """
        INSERT INTO episode (key, podcastKey, guid, title, publishedAt, duration, enclosureURL,
            enclosureLength, mimeType, isVideo, summary, firstSeenAt, artworkURL, showNotes, keywords, link)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (key) DO UPDATE SET podcastKey = excluded.podcastKey, guid = excluded.guid,
            title = excluded.title, publishedAt = excluded.publishedAt, duration = excluded.duration,
            enclosureURL = excluded.enclosureURL, enclosureLength = excluded.enclosureLength,
            mimeType = excluded.mimeType, isVideo = excluded.isVideo, summary = excluded.summary,
            firstSeenAt = excluded.firstSeenAt, artworkURL = excluded.artworkURL,
            showNotes = excluded.showNotes, keywords = excluded.keywords, link = excluded.link
        """,
        key, podcastKey, guid, title, publishedAt, duration, enclosureUrl,
        enclosureLength, mimeType, isVideo, summary, firstSeenAt, artworkUrl, showNotes, JsonList.encode(keywords), link,
    )

    internal companion object {
        fun read(row: Row) = Episode(
            key = row.text("key"),
            podcastKey = row.text("podcastKey"),
            guid = row.text("guid"),
            title = row.text("title"),
            publishedAt = row.instantOrNull("publishedAt"),
            duration = row.doubleOrNull("duration"),
            enclosureUrl = row.text("enclosureURL"),
            enclosureLength = row.longOrNull("enclosureLength"),
            mimeType = row.textOrNull("mimeType"),
            isVideo = row.bool("isVideo"),
            summary = row.textOrNull("summary"),
            firstSeenAt = row.instant("firstSeenAt"),
            artworkUrl = row.textOrNull("artworkURL"),
            showNotes = row.textOrNull("showNotes"),
            keywords = JsonList.decode(row.text("keywords")),
            link = row.textOrNull("link"),
        )

        fun fetch(db: Db, key: String): Episode? = db.queryOne("SELECT * FROM episode WHERE key = ?", key, read = ::read)

        fun fetchAll(db: Db, keys: Collection<String>): List<Episode> = fetchByKeys(db, "episode", "key", keys, ::read)
    }
}

/**
 * Topics found in an episode's title and show notes, on this device.
 * Derived data: never synced, and rebuilt when the text or the tagger changes.
 */
data class EpisodeTopics(
    val episodeKey: String,
    /** Short topics, most telling first, as shown to the user. */
    val topics: List<String>,
    /** A one-sentence summary, when the model made one. */
    val summary: String? = null,
    val source: Source,
    /** The tagger that ran (its kind and version); a different one tags again. */
    val tagger: String,
    /** A hash of the text the topics came from; changed text is tagged again. */
    val textHash: String,
    val taggedAt: Instant,
) {
    /** How the topics were found. */
    enum class Source(override val raw: String) : DbEnum {
        /** An on-device model (Gemini Nano on Android, Foundation Models on iOS). */
        Model("model"),

        /** Keywords picked from the text itself. */
        Language("language"),
    }

    internal fun save(db: Db) = db.execute(
        """
        INSERT OR REPLACE INTO episodeTopics (episodeKey, topics, summary, source, tagger, textHash, taggedAt)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
        episodeKey, JsonList.encode(topics), summary, source, tagger, textHash, taggedAt,
    )

    internal companion object {
        fun read(row: Row) = EpisodeTopics(
            episodeKey = row.text("episodeKey"),
            topics = JsonList.decode(row.text("topics")),
            summary = row.textOrNull("summary"),
            source = enumOf(row.text("source")),
            tagger = row.text("tagger"),
            textHash = row.text("textHash"),
            taggedAt = row.instant("taggedAt"),
        )
    }
}

/**
 * A topic of several episodes you've played, on this device or another
 * (ConfirmedTopic on iOS). Only [id] and [name] sync.
 */
data class ConfirmedTopic(
    /** [dk.queuecumber.core.feeds.Keys.topicId], the same on every device. */
    val id: String,
    val name: String,
    val confirmedAt: Instant,
    /** Whether this device's own history confirms it; device-local. */
    val here: Boolean,
) {
    internal fun insert(db: Db) = db.execute(
        "INSERT INTO confirmedTopic (id, name, confirmedAt, here) VALUES (?, ?, ?, ?)", id, name, confirmedAt, here,
    )

    internal companion object {
        fun read(row: Row) = ConfirmedTopic(row.text("id"), row.text("name"), row.instant("confirmedAt"), row.bool("here"))

        fun fetchAll(db: Db): List<ConfirmedTopic> =
            db.query("SELECT * FROM confirmedTopic ORDER BY confirmedAt, id", read = ::read)

        fun fetch(db: Db, id: String): ConfirmedTopic? =
            db.queryOne("SELECT * FROM confirmedTopic WHERE id = ?", id, read = ::read)
    }
}

/** Why an episode was downloaded. Decides which cleanup rules apply. */
enum class DownloadOrigin(override val raw: String) : DbEnum {
    /** Part of the top of the queue. */
    Auto("auto"),

    /** From a show set to "Always download". */
    Always("always"),

    /** Downloaded by the user. */
    Manual("manual"),
}

enum class DownloadState(override val raw: String) : DbEnum {
    Queued("queued"),
    Downloading("downloading"),
    Done("done"),
    Failed("failed"),

    /** Removed by a cleanup rule or by hand. The record stays, without a file, so it isn't downloaded straight back. */
    Expired("expired"),
}

data class DownloadRecord(
    val episodeKey: String,
    val state: DownloadState,
    /** File name inside the app's downloads folder, once finished. */
    val localFile: String? = null,
    val bytes: Long? = null,
    val origin: DownloadOrigin,
    val finishedAt: Instant? = null,
    /** When the episode stopped being wanted; drives the 24 h cleanup. */
    val unwantedSince: Instant? = null,
    /** When the download was asked for. */
    val requestedAt: Instant? = null,
    /** Failed attempts so far; a manual retry resets it. */
    val attempts: Int = 0,
    val failedAt: Instant? = null,
) {
    internal fun save(db: Db) = db.execute(
        """
        INSERT OR REPLACE INTO download (episodeKey, state, localFile, bytes, origin, finishedAt,
            unwantedSince, requestedAt, attempts, failedAt)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        episodeKey, state, localFile, bytes, origin, finishedAt, unwantedSince, requestedAt, attempts, failedAt,
    )

    internal companion object {
        fun read(row: Row) = DownloadRecord(
            episodeKey = row.text("episodeKey"),
            state = enumOf(row.text("state")),
            localFile = row.textOrNull("localFile"),
            bytes = row.longOrNull("bytes"),
            origin = enumOf(row.text("origin")),
            finishedAt = row.instantOrNull("finishedAt"),
            unwantedSince = row.instantOrNull("unwantedSince"),
            requestedAt = row.instantOrNull("requestedAt"),
            attempts = row.int("attempts"),
            failedAt = row.instantOrNull("failedAt"),
        )

        fun fetch(db: Db, key: String): DownloadRecord? =
            db.queryOne("SELECT * FROM download WHERE episodeKey = ?", key, read = ::read)
    }
}

/** Where an episode was left, and whether it was played to the end. */
data class PlayState(
    val episodeKey: String,
    /** Seconds into the episode. */
    val position: Double = 0.0,
    val completedAt: Instant? = null,
    val lastPlayedAt: Instant? = null,
) {
    internal companion object {
        fun read(row: Row) = PlayState(
            episodeKey = row.text("episodeKey"),
            position = row.double("position"),
            completedAt = row.instantOrNull("completedAt"),
            lastPlayedAt = row.instantOrNull("lastPlayedAt"),
        )
    }
}

/** What the user did with an episode; the queue ranking learns from these. */
enum class ListeningEventKind(override val raw: String) : DbEnum {
    Started("started"),
    Finished("finished"),
    Skipped("skipped"),
    Abandoned("abandoned"),
    RemovedFromQueue("removedFromQueue"),
    MovedUp("movedUp"),
    MovedDown("movedDown"),

    /** "Skip this episode": out of the queue, held against the show only a little. */
    Dismissed("dismissed"),

    /** Left unfinished for another episode. It stays in the queue; neutral. */
    Switched("switched"),
}

/** Where in the app the user did what an event records. */
enum class ListeningSource(override val raw: String) : DbEnum {
    UpNext("upNext"),
    Latest("latest"),
    Show("show"),
    Player("player"),

    /** The car's screen. Stored as "carPlay" on both platforms, so Android Auto reads like CarPlay. */
    Car("carPlay"),

    /** Headphones, the lock screen, notifications or the car's own buttons. */
    Remote("remote"),

    /** Playback moved on by itself (an episode ended, autoplay). */
    Automatic("automatic"),
    Other("other"),
}

/** Where the sound went when the event happened. */
enum class AudioRoute(override val raw: String) : DbEnum {
    Speaker("speaker"),
    Headphones("headphones"),
    Bluetooth("bluetooth"),

    /** The car: CarPlay on iOS, Android Auto here. */
    Car("carPlay"),

    /** AirPlay on iOS; Cast here. */
    Cast("airPlay"),
    Other("other"),
}

/** What kind of device recorded an event. */
enum class DeviceKind(override val raw: String) : DbEnum {
    Phone("phone"),
    Tablet("pad"),
    Tv("tv"),
    Computer("mac"),
    Headset("vision"),
    Other("other"),
}

/**
 * One entry in the append-only listening history. Everything after
 * [position] is optional context for on-device learning.
 */
data class ListeningEvent(
    val id: String = UUID.randomUUID().toString().uppercase(),
    val episodeKey: String,
    val podcastKey: String,
    val kind: ListeningEventKind,
    val at: Instant,
    /** Seconds into the episode. */
    val position: Double? = null,
    /** The episode's length, so [position] can be read as a share of it. */
    val duration: Double? = null,
    val source: ListeningSource? = null,
    /** Zero-based place in Up Next at the time, if it was queued. */
    val queuePosition: Int? = null,
    /** Why it was there: a queue reason raw value. */
    val queueReason: String? = null,
    val speed: Double? = null,
    val route: AudioRoute? = null,
    val device: DeviceKind? = null,
    /** The device's time zone id, so [at] can be read as local time. */
    val timeZone: String? = null,
    /** Seconds actually played since it was opened this time. Not on started. */
    val heard: Double? = null,
    /** Seconds jumped forward since it was opened this time. Not on started. */
    val skippedForward: Double? = null,
) {
    /** How far into the episode, from 0 to 1, when both are known. */
    val fractionHeard: Double?
        get() {
            val position = position ?: return null
            val duration = duration ?: return null
            if (duration <= 0) return null
            return (position / duration).coerceIn(0.0, 1.0)
        }

    internal fun insert(db: Db, orIgnore: Boolean = false) = db.execute(
        """
        INSERT ${if (orIgnore) "OR IGNORE " else ""}INTO listeningEvent (id, episodeKey, podcastKey, kind, at,
            position, duration, source, queuePosition, queueReason, speed, route, device, timeZone, heard, skippedForward)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        id, episodeKey, podcastKey, kind, at, position, duration, source, queuePosition, queueReason,
        speed, route, device, timeZone, heard, skippedForward,
    )

    internal companion object {
        fun read(row: Row) = ListeningEvent(
            id = row.text("id"),
            episodeKey = row.text("episodeKey"),
            podcastKey = row.text("podcastKey"),
            kind = enumOf(row.text("kind")),
            at = row.instant("at"),
            position = row.doubleOrNull("position"),
            duration = row.doubleOrNull("duration"),
            source = row.textOrNull("source")?.let { enumOf<ListeningSource>(it) },
            queuePosition = row.intOrNull("queuePosition"),
            queueReason = row.textOrNull("queueReason"),
            speed = row.doubleOrNull("speed"),
            route = row.textOrNull("route")?.let { enumOf<AudioRoute>(it) },
            device = row.textOrNull("device")?.let { enumOf<DeviceKind>(it) },
            timeZone = row.textOrNull("timeZone"),
            heard = row.doubleOrNull("heard"),
            skippedForward = row.doubleOrNull("skippedForward"),
        )
    }
}

/** How an episode got into the queue. */
enum class QueueOrigin(override val raw: String) : DbEnum {
    /** Put there by the ranking. */
    Auto("auto"),

    /** Put there, or moved, by the user; the ranking never moves it. */
    Manual("manual"),
}

/** One place in the queue. */
data class QueueEntry(
    val episodeKey: String,
    val position: Int,
    val origin: QueueOrigin = QueueOrigin.Auto,
    val pinned: Boolean = false,
    /** Why the ranking put it here: a queue reason raw value. Device-local, not synced. */
    val reason: String? = null,
) {
    internal fun insert(db: Db) = db.execute(
        "INSERT INTO queueEntry (episodeKey, position, origin, pinned, reason) VALUES (?, ?, ?, ?, ?)",
        episodeKey, position, origin, pinned, reason,
    )

    internal companion object {
        fun read(row: Row) = QueueEntry(
            episodeKey = row.text("episodeKey"),
            position = row.int("position"),
            origin = enumOf(row.text("origin")),
            pinned = row.bool("pinned"),
            reason = row.textOrNull("reason"),
        )

        fun fetch(db: Db, key: String): QueueEntry? =
            db.queryOne("SELECT * FROM queueEntry WHERE episodeKey = ?", key, read = ::read)

        fun fetchAll(db: Db): List<QueueEntry> = db.query("SELECT * FROM queueEntry ORDER BY position", read = ::read)
    }
}

/** Lists of strings are stored as JSON arrays, as GRDB stores Swift arrays. */
internal object JsonList {
    private val serializer = ListSerializer(String.serializer())

    fun encode(list: List<String>): String = Json.encodeToString(serializer, list)

    fun decode(text: String): List<String> = Json.decodeFromString(serializer, text)
}

/** Rows whose [column] is one of [keys], in chunks that stay under SQLite's argument limit. */
internal fun <T> fetchByKeys(db: Db, table: String, column: String, keys: Collection<String>, read: (Row) -> T): List<T> =
    keys.distinct().chunked(500).flatMap { chunk ->
        val marks = chunk.joinToString(",") { "?" }
        db.query("SELECT * FROM $table WHERE $column IN ($marks)", *chunk.toTypedArray(), read = read)
    }
