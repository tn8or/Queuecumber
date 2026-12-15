// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import java.time.Instant

// Things the user does by hand from the Latest and Library screens
// (Library+UserActions.swift).

enum class QueuePlacement {
    /** Right after the episode at the top (usually the one playing). */
    Next,

    /** At the end. */
    Last,
}

/**
 * Puts an episode in the queue by hand, or moves it if it's already there.
 * It becomes a manual entry, so the ranking leaves it in place.
 */
fun Library.addToQueue(episodeKey: String, placement: QueuePlacement) = database.write { db ->
    QueueEntry.fetch(db, episodeKey)?.let { existing ->
        db.execute("DELETE FROM queueEntry WHERE episodeKey = ?", episodeKey)
        db.execute("UPDATE queueEntry SET position = position - 1 WHERE position > ?", existing.position)
    }
    val count = db.count("SELECT COUNT(*) FROM queueEntry").toInt()
    val position = when (placement) {
        QueuePlacement.Next -> minOf(1, count)
        QueuePlacement.Last -> count
    }
    db.execute("UPDATE queueEntry SET position = position + 1 WHERE position >= ?", position)
    QueueEntry(episodeKey, position, QueueOrigin.Manual).insert(db)
}

/**
 * Asks for an episode to be downloaded by hand. A failed or expired
 * download starts over with a fresh attempt count; one that is already
 * done or under way is left alone.
 */
fun Library.requestDownload(episodeKey: String, now: Instant = Instant.now()) = database.write { db ->
    val record = DownloadRecord.fetch(db, episodeKey)
    if (record != null && record.state in setOf(DownloadState.Queued, DownloadState.Downloading, DownloadState.Done)) {
        return@write
    }
    DownloadRecord(episodeKey, DownloadState.Queued, origin = DownloadOrigin.Manual, requestedAt = now).save(db)
}

/**
 * Deletes a download by hand. Returns the file name to delete, if it had
 * finished. The record stays as expired, so the rules don't download it
 * straight back while it's still in the top of the queue; a running
 * transfer is cancelled on the next download run.
 */
fun Library.deleteDownload(episodeKey: String): String? = database.write { db ->
    val record = DownloadRecord.fetch(db, episodeKey)
    if (record == null || record.state == DownloadState.Expired) return@write null
    record.copy(state = DownloadState.Expired, localFile = null, bytes = null, unwantedSince = null).save(db)
    record.localFile
}

/** Download records of the given episodes, for the show page. */
fun Library.downloadStates(episodeKeys: Collection<String>): Map<String, DownloadRecord> =
    if (episodeKeys.isEmpty()) {
        emptyMap()
    } else {
        database.read { db ->
            fetchByKeys(db, "download", "episodeKey", episodeKeys, DownloadRecord::read).associateBy { it.episodeKey }
        }
    }
