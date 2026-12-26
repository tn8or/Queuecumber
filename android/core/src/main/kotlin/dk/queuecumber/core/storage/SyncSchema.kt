// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

/**
 * Change tracking for sync, as in QueuecumberKit's Storage/SyncSchema.swift.
 *
 * Triggers note every change to a synced row in `syncChange`, whichever
 * code made it, so nothing can be forgotten. Changes that came from
 * another device are applied with `syncControl.applyingRemote` set, which
 * the triggers skip, so they aren't sent straight back. `syncRecord` and
 * `syncState` are the sync service's own bookkeeping (CloudKit on iOS;
 * GroupSync here).
 */
internal object SyncSchema {

    /** Show columns whose change is sent to the other devices. */
    val trackedPodcastColumns = listOf(
        "feedURL", "subscribedAt", "unsubscribedAt", "downloadPolicy", "alwaysMaxEpisodes", "playbackSpeed",
    )

    val statements: List<String>
        get() = listOf(
            // One row per record waiting to be sent. `seq` grows with every
            // change, so a change made while a record was being sent is not
            // lost when the send finishes. `changedAt` decides conflicts.
            """
            CREATE TABLE syncChange (
                recordType TEXT NOT NULL,
                recordID TEXT NOT NULL,
                seq INTEGER NOT NULL,
                changedAt DATETIME NOT NULL,
                PRIMARY KEY (recordType, recordID)
            )
            """,
            """
            CREATE TABLE syncRecord (
                recordType TEXT NOT NULL,
                recordID TEXT NOT NULL,
                systemFields BLOB NOT NULL,
                PRIMARY KEY (recordType, recordID)
            )
            """,
            "CREATE TABLE syncState (key TEXT PRIMARY KEY NOT NULL, value BLOB NOT NULL)",
            """
            CREATE TABLE syncControl (
                id INTEGER PRIMARY KEY,
                applyingRemote BOOLEAN NOT NULL DEFAULT 0,
                changeCounter INTEGER NOT NULL DEFAULT 0
            )
            """,
            "INSERT INTO syncControl (id) VALUES (1)",
        ) + triggers

    /** Confirmed topics, added after the rest (v10-confirmed-topics). */
    val confirmedTopicTriggers: List<String>
        get() = listOf(
            trigger("sync_confirmedTopic_insert", "INSERT", "confirmedTopic", body = note(SyncRecordType.ConfirmedTopic, "NEW.id")),
            trigger("sync_confirmedTopic_delete", "DELETE", "confirmedTopic", body = note(SyncRecordType.ConfirmedTopic, "OLD.id")),
        )

    /** Notes a change to one record. [id] is an SQL expression. */
    private fun note(type: SyncRecordType, id: String) = """
        UPDATE syncControl SET changeCounter = changeCounter + 1;
        INSERT INTO syncChange (recordType, recordID, seq, changedAt)
        VALUES ('${type.raw}', $id, (SELECT changeCounter FROM syncControl),
                strftime('%Y-%m-%d %H:%M:%f', 'now'))
        ON CONFLICT (recordType, recordID) DO UPDATE SET seq = excluded.seq, changedAt = excluded.changedAt;
    """.trimIndent()

    private const val LOCAL = "(SELECT applyingRemote FROM syncControl) = 0"

    private fun trigger(name: String, event: String, table: String, condition: String? = null, body: String): String {
        val whenClause = listOfNotNull(LOCAL, condition).joinToString(" AND ") { "($it)" }
        return "CREATE TRIGGER $name AFTER $event ON $table WHEN $whenClause\nBEGIN\n$body\nEND"
    }

    /** Whether any of [columns] differ between OLD and NEW. */
    private fun changed(columns: List<String>) = columns.joinToString(" OR ") { "OLD.$it IS NOT NEW.$it" }

    private val queueId = "'${SyncRecordType.SHARED_QUEUE_ID}'"

    private val triggers: List<String>
        get() = listOf(
            // Shows: the subscription and the settings the user picks. The
            // details read from the feed are left out; each device fetches
            // the feed itself.
            trigger("sync_podcast_insert", "INSERT", "podcast", body = note(SyncRecordType.Podcast, "NEW.key")),
            trigger(
                "sync_podcast_update", "UPDATE", "podcast", changed(trackedPodcastColumns),
                note(SyncRecordType.Podcast, "NEW.key"),
            ),
            trigger("sync_podcast_delete", "DELETE", "podcast", body = note(SyncRecordType.Podcast, "OLD.key")),

            trigger("sync_playState_insert", "INSERT", "playState", body = note(SyncRecordType.PlayState, "NEW.episodeKey")),
            trigger(
                "sync_playState_update", "UPDATE", "playState", changed(listOf("position", "completedAt", "lastPlayedAt")),
                note(SyncRecordType.PlayState, "NEW.episodeKey"),
            ),
            trigger("sync_playState_delete", "DELETE", "playState", body = note(SyncRecordType.PlayState, "OLD.episodeKey")),

            // The history only ever grows.
            trigger("sync_listeningEvent_insert", "INSERT", "listeningEvent", body = note(SyncRecordType.ListeningEvent, "NEW.id")),

            // The whole queue is one record, for devices set to share it.
            trigger("sync_queueEntry_insert", "INSERT", "queueEntry", body = note(SyncRecordType.SharedQueue, queueId)),
            trigger(
                "sync_queueEntry_update", "UPDATE", "queueEntry", changed(listOf("position", "origin", "pinned")),
                note(SyncRecordType.SharedQueue, queueId),
            ),
            trigger("sync_queueEntry_delete", "DELETE", "queueEntry", body = note(SyncRecordType.SharedQueue, queueId)),
        )
}

/** The kinds of record that sync between devices. */
enum class SyncRecordType(override val raw: String) : DbEnum {
    Podcast("podcast"),
    PlayState("playState"),
    ListeningEvent("listeningEvent"),

    /** The queue of devices set to share it, as one record. */
    SharedQueue("sharedQueue"),

    /** A topic of several episodes you've played: only its name. */
    ConfirmedTopic("confirmedTopic"),

    /** A choice that holds for all the devices, such as sharing Up Next. */
    Setting("setting"),
    ;

    companion object {
        /** The record ID of the shared queue; there is only one. */
        const val SHARED_QUEUE_ID = "queue"
    }
}

/** A record waiting to be sent to the other devices. */
data class SyncChange(
    val recordType: SyncRecordType,
    val recordId: String,
    /** Grows with every change; see [Library.markSent]. */
    val seq: Long,
    /** When the change was made. The later change wins a conflict. */
    val changedAt: java.time.Instant,
)
