// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import java.time.Duration
import java.time.Instant

// Play state, listening history and the queue (Library+Playback.swift).

fun Library.playState(episodeKey: String): PlayState? = database.read { db ->
    db.queryOne("SELECT * FROM playState WHERE episodeKey = ?", episodeKey, read = PlayState::read)
}

/** The play states of these episodes, by episode key; episodes never played have none. */
fun Library.playStates(episodeKeys: Collection<String>): Map<String, PlayState> =
    if (episodeKeys.isEmpty()) {
        emptyMap()
    } else {
        database.read { db ->
            fetchByKeys(db, "playState", "episodeKey", episodeKeys, PlayState::read).associateBy { it.episodeKey }
        }
    }

/**
 * Saves where playback is. Doesn't change whether the episode counts as
 * played: listening to a finished episode again leaves it finished.
 */
fun Library.savePosition(position: Double, episodeKey: String, at: Instant = Instant.now()) = database.write { db ->
    db.execute(
        """
        INSERT INTO playState (episodeKey, position, lastPlayedAt) VALUES (?, ?, ?)
        ON CONFLICT(episodeKey) DO UPDATE SET position = excluded.position,
                                              lastPlayedAt = excluded.lastPlayedAt
        """,
        episodeKey, position.coerceAtLeast(0.0), at,
    )
}

/**
 * Marks an episode as played to the end. The position goes back to the
 * start, so playing it again begins from the top.
 */
fun Library.markCompleted(episodeKey: String, at: Instant = Instant.now()) = database.write { db ->
    db.execute(
        """
        INSERT INTO playState (episodeKey, position, completedAt, lastPlayedAt)
        VALUES (?, 0, ?, ?)
        ON CONFLICT(episodeKey) DO UPDATE SET completedAt = excluded.completedAt,
                                              position = 0,
                                              lastPlayedAt = excluded.lastPlayedAt
        """,
        episodeKey, at, at,
    )
}

/** Marks an episode as not played, from the start. */
fun Library.markUnplayed(episodeKey: String) = database.write { db ->
    db.execute("UPDATE playState SET completedAt = NULL, position = 0 WHERE episodeKey = ?", episodeKey)
}

/** When each played episode was finished, by episode key. */
fun Library.completedEpisodes(): Map<String, Instant> = database.read { db -> completedEpisodes(db) }

internal fun completedEpisodes(db: Db): Map<String, Instant> =
    db.query("SELECT episodeKey, completedAt FROM playState WHERE completedAt IS NOT NULL") {
        it.text("episodeKey") to it.instant("completedAt")
    }.toMap()

/**
 * The episode to put back in the player when the app starts, or when
 * another device played something newer: the one played most recently
 * that is started, not finished, of a show still followed, and wasn't
 * left with a skip or taken out of Up Next. Null when there's none.
 */
fun Library.lastPlayedEpisode(): PlayState? = database.read { db ->
    val candidates = db.query(
        """
        SELECT playState.* FROM playState
        JOIN episode ON episode.key = playState.episodeKey
        JOIN podcast ON podcast.key = episode.podcastKey
        WHERE playState.completedAt IS NULL
          AND playState.position > 0
          AND playState.lastPlayedAt IS NOT NULL
          AND podcast.unsubscribedAt IS NULL
        ORDER BY playState.lastPlayedAt DESC
        LIMIT 10
        """,
        read = PlayState::read,
    )
    val left = setOf(
        ListeningEventKind.Skipped, ListeningEventKind.Dismissed,
        ListeningEventKind.RemovedFromQueue, ListeningEventKind.Abandoned,
    )
    candidates.firstOrNull { state ->
        val last = db.queryOne(
            "SELECT kind FROM listeningEvent WHERE episodeKey = ? ORDER BY at DESC LIMIT 1",
            state.episodeKey,
        ) { enumOf<ListeningEventKind>(it.text(0)) }
        last == null || last !in left
    }
}

// Listening history

/** Long before any podcast, like Swift's Date.distantPast. */
val DISTANT_PAST: Instant = Instant.parse("0001-01-01T00:00:00Z")

fun Library.record(event: ListeningEvent) = database.write { db -> event.insert(db) }

/** Listening events since [since], oldest first. */
fun Library.listeningEvents(since: Instant = DISTANT_PAST): List<ListeningEvent> =
    database.read { db ->
        db.query("SELECT * FROM listeningEvent WHERE at >= ? ORDER BY at", since, read = ListeningEvent::read)
    }

// Queue

/** The queue, in order. */
fun Library.queue(): List<QueueEntry> = database.read { db -> QueueEntry.fetchAll(db) }

/** The episode's place in the queue, if it's queued. */
fun Library.queueEntry(episodeKey: String): QueueEntry? = database.read { db -> QueueEntry.fetch(db, episodeKey) }

/**
 * Replaces the whole queue with [episodeKeys] in that order, keeping each
 * entry's origin and pin when it's already queued. New entries get [newOrigin].
 */
fun Library.setQueue(episodeKeys: List<String>, newOrigin: QueueOrigin = QueueOrigin.Auto) = database.write { db ->
    writeQueue(db, episodeKeys, QueueEntry.fetchAll(db), newOrigin)
}

/**
 * Writes the queue in [order], touching only the rows that change, so
 * entries that only moved aren't seen by sync as removed and re-added.
 * [reasons] (episode key to queue reason) replaces the reasons of the
 * entries it names; others keep theirs.
 */
internal fun writeQueue(
    db: Db,
    order: List<String>,
    existing: List<QueueEntry>,
    newOrigin: QueueOrigin,
    reasons: Map<String, String> = emptyMap(),
) {
    val wanted = order.distinct()
    val seen = wanted.toSet()
    val byKey = existing.associateBy { it.episodeKey }
    for (entry in existing) {
        if (entry.episodeKey !in seen) db.execute("DELETE FROM queueEntry WHERE episodeKey = ?", entry.episodeKey)
    }
    wanted.forEachIndexed { position, key ->
        val entry = byKey[key]
        if (entry != null) {
            val reason = reasons[key] ?: entry.reason
            if (entry.position != position || entry.reason != reason) {
                db.execute(
                    "UPDATE queueEntry SET position = ?, reason = ? WHERE episodeKey = ?",
                    position, reason, key,
                )
            }
        } else {
            QueueEntry(key, position, newOrigin, reason = reasons[key]).insert(db)
        }
    }
}

/**
 * Takes an episode out of the queue and closes the gap, in one
 * transaction so a concurrent queue change isn't overwritten.
 */
fun Library.removeFromQueue(episodeKey: String) = database.write { db ->
    val entry = QueueEntry.fetch(db, episodeKey) ?: return@write
    db.execute("DELETE FROM queueEntry WHERE episodeKey = ?", episodeKey)
    db.execute("UPDATE queueEntry SET position = position - 1 WHERE position > ?", entry.position)
}

// Rebuilding the queue

/** What the queue ranking needs, read in the same transaction that writes the new queue. */
data class QueueInputs(
    /**
     * Episodes that could be in the queue: unplayed ones from subscribed
     * shows published within the window, plus anything started or queued.
     */
    val candidates: List<Episode>,
    val playStates: Map<String, PlayState>,
    val history: List<ListeningEvent>,
    val queue: List<QueueEntry>,
    /** When the episodes in [history] came out, where known. */
    val publishedDates: Map<String, Instant> = emptyMap(),
)

/** One place in a rebuilt queue, and why the ranking put it there. */
data class QueuePick(val episodeKey: String, val reason: String? = null)

/** How far back the queue looks for new episodes: 90 days. */
val DEFAULT_QUEUE_WINDOW: Duration = Duration.ofDays(90)

/**
 * Rebuilds the queue in one transaction: reads the inputs, lets [build]
 * order them, and writes the result (keeping each entry's origin and pin).
 */
fun Library.updateQueue(
    historySince: Instant,
    window: Duration = DEFAULT_QUEUE_WINDOW,
    now: Instant = Instant.now(),
    build: (QueueInputs) -> List<QueuePick>,
) = database.write { db ->
    val inputs = queueInputs(db, window, historySince, now)
    val picks = build(inputs)
    val reasons = picks.mapNotNull { pick -> pick.reason?.let { pick.episodeKey to it } }.toMap()
    writeQueue(db, picks.map { it.episodeKey }, inputs.queue, QueueOrigin.Auto, reasons)
}

/** What the ranking reads, without changing anything: for lists other than the queue. */
fun Library.queueInputs(
    historySince: Instant,
    window: Duration = DEFAULT_QUEUE_WINDOW,
    now: Instant = Instant.now(),
): QueueInputs = database.read { db -> queueInputs(db, window, historySince, now) }

internal fun queueInputs(db: Db, window: Duration, historySince: Instant, now: Instant): QueueInputs {
    val queue = QueueEntry.fetchAll(db)
    val states = db.query("SELECT * FROM playState", read = PlayState::read).associateBy { it.episodeKey }
    val started = states.values.filter { it.completedAt == null && it.position > 0 }.map { it.episodeKey }
    val recent = db.query(
        """
        SELECT episode.* FROM episode
        JOIN podcast ON podcast.key = episode.podcastKey
        LEFT JOIN playState ON playState.episodeKey = episode.key
        WHERE podcast.unsubscribedAt IS NULL
          AND playState.completedAt IS NULL
          AND COALESCE(episode.publishedAt, episode.firstSeenAt) >= ?
        """,
        now.minus(window),
        read = Episode::read,
    )
    val extraKeys = (queue.map { it.episodeKey } + started).toSet() - recent.map { it.key }.toSet()
    // Queued or started episodes of a show the user has left go too; only
    // ones placed by hand stay.
    val manualKeys = queue.filter { it.origin == QueueOrigin.Manual }.map { it.episodeKey }.toSet()
    val leftShows = db.query("SELECT key FROM podcast WHERE unsubscribedAt IS NOT NULL") { it.text(0) }.toSet()
    val extra = Episode.fetchAll(db, extraKeys).filter { it.podcastKey !in leftShows || it.key in manualKeys }
    val history = db.query(
        "SELECT * FROM listeningEvent WHERE at >= ? ORDER BY at", historySince, read = ListeningEvent::read,
    )
    val published = db.query(
        """
        SELECT DISTINCT episode.key, episode.publishedAt FROM episode
        JOIN listeningEvent ON listeningEvent.episodeKey = episode.key
        WHERE listeningEvent.at >= ? AND episode.publishedAt IS NOT NULL
        """,
        historySince,
    ) { it.text("key") to it.instant("publishedAt") }.toMap()
    return QueueInputs(recent + extra, states, history, queue, published)
}
