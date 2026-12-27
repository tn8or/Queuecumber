// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import java.time.Instant

// Downloads (Library+Downloads.swift and Library+DownloadProgress.swift).

/**
 * What the download rules read and write, inside one database transaction.
 * Get one from [Library.downloadTransaction].
 */
class DownloadTransaction internal constructor(private val db: Db) {
    /** Every show, including ones the user has left (their downloads still need cleaning up). */
    fun allPodcasts(): List<Podcast> = db.query("SELECT * FROM podcast", read = Podcast::read)

    fun episodes(keys: Collection<String>): List<Episode> = Episode.fetchAll(db, keys)

    /** Episodes of one show, newest first. */
    fun episodes(podcastKey: String): List<Episode> =
        db.query("SELECT * FROM episode WHERE podcastKey = ? ORDER BY publishedAt DESC", podcastKey, read = Episode::read)

    /** When each played episode was finished, by episode key. */
    fun completedEpisodes(): Map<String, Instant> = completedEpisodes(db)

    fun downloads(): List<DownloadRecord> = db.query("SELECT * FROM download", read = DownloadRecord::read)

    fun saveDownload(record: DownloadRecord) = record.save(db)

    /**
     * Applies the bookkeeping part of a cleanup decision: starts or clears
     * the 24 h clock, marks expired downloads and forgets removed ones.
     * Deleting the files themselves is up to the caller.
     */
    fun updateDownloads(
        markUnwanted: Map<String, Instant>,
        clearUnwanted: Collection<String>,
        expire: Collection<String>,
        remove: Collection<String>,
    ) {
        for (key in expire) {
            db.execute(
                "UPDATE download SET state = ?, localFile = NULL, bytes = NULL, unwantedSince = NULL WHERE episodeKey = ?",
                DownloadState.Expired, key,
            )
        }
        for ((key, since) in markUnwanted) {
            db.execute("UPDATE download SET unwantedSince = ? WHERE episodeKey = ?", since, key)
        }
        for (key in clearUnwanted) {
            db.execute("UPDATE download SET unwantedSince = NULL WHERE episodeKey = ?", key)
        }
        for (key in remove) {
            db.execute("DELETE FROM download WHERE episodeKey = ?", key)
        }
    }
}

/**
 * Runs [body] in one write transaction, so reading the state, deciding and
 * recording the decision can't interleave with another run.
 */
fun <T> Library.downloadTransaction(body: (DownloadTransaction) -> T): T =
    database.write { db -> body(DownloadTransaction(db)) }

fun Library.downloads(): List<DownloadRecord> = database.read { db -> DownloadTransaction(db).downloads() }

fun Library.download(episodeKey: String): DownloadRecord? = database.read { db -> DownloadRecord.fetch(db, episodeKey) }

fun Library.saveDownload(record: DownloadRecord) = database.write { db -> record.save(db) }

fun Library.updateDownloads(
    markUnwanted: Map<String, Instant> = emptyMap(),
    clearUnwanted: Collection<String> = emptyList(),
    expire: Collection<String> = emptyList(),
    remove: Collection<String> = emptyList(),
) = database.write { db -> DownloadTransaction(db).updateDownloads(markUnwanted, clearUnwanted, expire, remove) }

// What the download executor records as a transfer runs. Each step only
// applies while the record is still queued or downloading: if the rules
// removed or expired it in the meantime, the result is dropped (and the
// caller deletes the file it got).

private val inFlight = setOf(DownloadState.Queued, DownloadState.Downloading)

/** The transfer has been handed to the system. */
fun Library.markDownloading(episodeKey: String) = database.write { db ->
    db.execute(
        "UPDATE download SET state = ? WHERE episodeKey = ? AND state IN (?, ?)",
        DownloadState.Downloading, episodeKey, DownloadState.Queued, DownloadState.Downloading,
    )
}

/**
 * The file is in the downloads folder. Returns false when the download is
 * no longer wanted, so the caller deletes the file.
 */
fun Library.finishDownload(episodeKey: String, file: String, bytes: Long, at: Instant): Boolean = database.write { db ->
    val record = DownloadRecord.fetch(db, episodeKey)
    if (record == null || record.state !in inFlight) return@write false
    record.copy(state = DownloadState.Done, localFile = file, bytes = bytes, finishedAt = at, failedAt = null).save(db)
    true
}

/** The transfer failed. The rules retry it after a back-off. */
fun Library.failDownload(episodeKey: String, at: Instant) = database.write { db ->
    val record = DownloadRecord.fetch(db, episodeKey)
    if (record == null || record.state !in inFlight) return@write
    record.copy(state = DownloadState.Failed, attempts = record.attempts + 1, failedAt = at).save(db)
}

/** The downloaded file for an episode, by name, if it has finished. */
fun Library.downloadedFile(episodeKey: String): String? = database.read { db ->
    DownloadRecord.fetch(db, episodeKey)?.takeIf { it.state == DownloadState.Done }?.localFile
}
