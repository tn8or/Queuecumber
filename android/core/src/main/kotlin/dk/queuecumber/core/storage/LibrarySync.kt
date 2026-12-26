// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import java.time.Instant

// What sync reads and writes (Library+Sync.swift). The sync itself
// (GroupSync) lives in core/sync; this side keeps track of what changed
// and applies what came in.

/**
 * The part of a show that syncs: the subscription and the settings the
 * user picked. Everything read from the feed is fetched by each device
 * itself; the title only fills the gap until it has.
 */
data class SyncedShow(
    val key: String,
    val feedUrl: String,
    val title: String,
    val subscribedAt: Instant,
    val unsubscribedAt: Instant? = null,
    val downloadPolicy: DownloadPolicy = DownloadPolicy.FollowQueue,
    val alwaysMaxEpisodes: Int = 3,
    val playbackSpeed: Double = 1.0,
) {
    internal constructor(podcast: Podcast) : this(
        podcast.key, podcast.feedUrl, podcast.title, podcast.subscribedAt, podcast.unsubscribedAt,
        podcast.downloadPolicy, podcast.alwaysMaxEpisodes, podcast.playbackSpeed,
    )
}

/** One place in the shared queue; the order of the list is the order of the queue. */
data class SyncedQueueEntry(
    val episodeKey: String,
    val origin: QueueOrigin = QueueOrigin.Auto,
    val pinned: Boolean = false,
)

/** A confirmed topic as it syncs: its name, not which episodes have it. */
data class SyncedTopic(
    /** See [dk.queuecumber.core.feeds.Keys.topicId]. */
    val id: String,
    val name: String,
)

/** A setting that's the same on all the devices. */
data class SyncedSetting(val id: String, val isOn: Boolean) {
    internal fun save(db: Db) = db.execute("INSERT OR REPLACE INTO syncedSetting (id, isOn) VALUES (?, ?)", id, isOn)

    companion object {
        /** Whether the devices share one Up Next. Off until it's turned on. */
        const val SHARE_QUEUE = "shareQueue"

        internal fun fetchAll(db: Db): List<SyncedSetting> =
            db.query("SELECT * FROM syncedSetting ORDER BY id") { SyncedSetting(it.text("id"), it.bool("isOn")) }

        internal fun fetch(db: Db, id: String): SyncedSetting? = fetchAll(db).firstOrNull { it.id == id }
    }
}

/** The contents of one synced record. */
sealed interface SyncPayload {
    val recordType: SyncRecordType
    val recordId: String

    data class Show(val show: SyncedShow) : SyncPayload {
        override val recordType get() = SyncRecordType.Podcast
        override val recordId get() = show.key
    }

    data class Played(val state: PlayState) : SyncPayload {
        override val recordType get() = SyncRecordType.PlayState
        override val recordId get() = state.episodeKey
    }

    data class Event(val event: ListeningEvent) : SyncPayload {
        override val recordType get() = SyncRecordType.ListeningEvent
        override val recordId get() = event.id
    }

    data class Queue(val entries: List<SyncedQueueEntry>) : SyncPayload {
        override val recordType get() = SyncRecordType.SharedQueue
        override val recordId get() = SyncRecordType.SHARED_QUEUE_ID
    }

    data class Topic(val topic: SyncedTopic) : SyncPayload {
        override val recordType get() = SyncRecordType.ConfirmedTopic
        override val recordId get() = topic.id
    }

    data class Setting(val setting: SyncedSetting) : SyncPayload {
        override val recordType get() = SyncRecordType.Setting
        override val recordId get() = setting.id
    }
}

// Sending

/** Records waiting to be sent, oldest change first. */
fun Library.pendingChanges(limit: Int = 400): List<SyncChange> = database.read { db ->
    db.query("SELECT * FROM syncChange ORDER BY seq LIMIT ?", limit, read = ::readChange)
}

/** The change waiting to be sent for one record, if any. */
fun Library.pendingChange(type: SyncRecordType, recordId: String): SyncChange? = database.read { db -> pending(db, type, recordId) }

/** What to send for a change: the record as it is now, or null when it has been deleted here. */
fun Library.payload(change: SyncChange): SyncPayload? = database.read { db -> payload(db, change.recordType, change.recordId) }

/**
 * Forgets a change once it has been sent. A change made since [change] was
 * read has a higher seq and stays, so it's sent too.
 */
fun Library.markSent(change: SyncChange) = database.write { db ->
    db.execute(
        "DELETE FROM syncChange WHERE recordType = ? AND recordID = ? AND seq = ?",
        change.recordType, change.recordId, change.seq,
    )
}

/**
 * Queues everything for sending, for the first sync or after the account
 * changed. Each change is dated by when it actually happened where that's
 * known, so newer data already on the other devices still wins.
 */
fun Library.queueEverythingForSync() = database.write { db ->
    val origin = Instant.EPOCH
    for (show in db.query("SELECT * FROM podcast", read = Podcast::read)) {
        val unsubscribed = show.unsubscribedAt ?: origin
        note(db, SyncRecordType.Podcast, show.key, maxOf(show.subscribedAt, unsubscribed))
    }
    for (state in db.query("SELECT * FROM playState", read = PlayState::read)) {
        note(db, SyncRecordType.PlayState, state.episodeKey, state.lastPlayedAt ?: state.completedAt ?: origin)
    }
    for ((id, at) in db.query("SELECT id, at FROM listeningEvent") { it.text("id") to it.instant("at") }) {
        note(db, SyncRecordType.ListeningEvent, id, at)
    }
    for (topic in ConfirmedTopic.fetchAll(db)) note(db, SyncRecordType.ConfirmedTopic, topic.id, topic.confirmedAt)
    if (db.count("SELECT COUNT(*) FROM queueEntry") > 0) {
        note(db, SyncRecordType.SharedQueue, SyncRecordType.SHARED_QUEUE_ID, origin)
    }
    // Off is what a device without the setting has, so only on is offered.
    db.execute("DELETE FROM syncedSetting WHERE isOn = 0")
    for (setting in SyncedSetting.fetchAll(db)) note(db, SyncRecordType.Setting, setting.id, origin)
}

/**
 * Every synced record as it is now, for a full copy: shows, play states,
 * the history, confirmed topics, settings and the queue (when there is one).
 */
fun Library.allSyncPayloads(): List<SyncPayload> = database.read { db ->
    val shows = db.query("SELECT * FROM podcast", read = Podcast::read).map { SyncPayload.Show(SyncedShow(it)) }
    val states = db.query("SELECT * FROM playState", read = PlayState::read).map(SyncPayload::Played)
    val events = db.query("SELECT * FROM listeningEvent ORDER BY at", read = ListeningEvent::read).map(SyncPayload::Event)
    val queue = QueueEntry.fetchAll(db).map { SyncedQueueEntry(it.episodeKey, it.origin, it.pinned) }
    val topics = ConfirmedTopic.fetchAll(db).map { SyncPayload.Topic(SyncedTopic(it.id, it.name)) }
    val settings = SyncedSetting.fetchAll(db).map(SyncPayload::Setting)
    shows + states + events + topics + settings + listOfNotNull(queue.takeIf { it.isNotEmpty() }?.let(SyncPayload::Queue))
}

// Sharing Up Next

/** Whether the user's devices share one Up Next: the same on all of them. */
fun Library.sharesQueue(): Boolean = database.read { db -> SyncedSetting.fetch(db, SyncedSetting.SHARE_QUEUE)?.isOn ?: false }

/**
 * Turns sharing Up Next on or off for all the devices. Turned on, this
 * device's queue becomes the one they share.
 */
fun Library.setSharesQueue(on: Boolean, now: Instant = Instant.now()) = database.write { db ->
    // First, so the others have the queue when they hear about the setting.
    if (on && db.count("SELECT COUNT(*) FROM queueEntry") > 0) {
        note(db, SyncRecordType.SharedQueue, SyncRecordType.SHARED_QUEUE_ID, now)
    }
    SyncedSetting(SyncedSetting.SHARE_QUEUE, on).save(db)
    note(db, SyncRecordType.Setting, SyncedSetting.SHARE_QUEUE, now)
}

/**
 * Brings over that sharing was on when each device had its own setting.
 * Dated long ago, so any choice made since wins.
 */
fun Library.keepSharingQueue() = database.write { db ->
    if (SyncedSetting.fetch(db, SyncedSetting.SHARE_QUEUE) == null) {
        SyncedSetting(SyncedSetting.SHARE_QUEUE, true).save(db)
        note(db, SyncRecordType.Setting, SyncedSetting.SHARE_QUEUE, Instant.EPOCH)
    }
}

/**
 * Another device turned sharing on: replaces this one's queue with the
 * shared one, whatever it had before. Null when that device had nothing in
 * its queue: then this one is offered.
 */
fun Library.joinSharedQueue(payload: SyncPayload?, changedAt: Instant, now: Instant = Instant.now()) = database.write { db ->
    forget(db, SyncRecordType.SharedQueue, SyncRecordType.SHARED_QUEUE_ID)
    if (payload != null) {
        applyRemote(db, payload, changedAt, now)
        setKnownVersion(db, SyncRecordType.SharedQueue, SyncRecordType.SHARED_QUEUE_ID, changedAt)
    } else {
        note(db, SyncRecordType.SharedQueue, SyncRecordType.SHARED_QUEUE_ID, Instant.EPOCH)
    }
}

// Receiving

/**
 * Applies a record from another device. Returns false when this device has
 * a later change to the same record still waiting to be sent; that one
 * wins and goes out instead.
 */
fun Library.applyRemote(payload: SyncPayload, changedAt: Instant, now: Instant = Instant.now()): Boolean =
    database.write { db -> applyRemote(db, payload, changedAt, now) }

private fun applyRemote(db: Db, payload: SyncPayload, changedAt: Instant, now: Instant): Boolean {
    val pending = pending(db, payload.recordType, payload.recordId)
    if (pending != null && pending.changedAt > changedAt) return false
    var mergedLocalEdits = false
    asRemote(db) {
        when (payload) {
            is SyncPayload.Show -> apply(db, payload.show)
            is SyncPayload.Played -> db.execute(
                "INSERT OR REPLACE INTO playState (episodeKey, position, completedAt, lastPlayedAt) VALUES (?, ?, ?, ?)",
                payload.state.episodeKey, payload.state.position, payload.state.completedAt, payload.state.lastPlayedAt,
            )
            is SyncPayload.Event -> payload.event.insert(db, orIgnore = true)
            is SyncPayload.Queue -> mergedLocalEdits = apply(db, payload.entries, keepingLocalManual = pending != null)
            is SyncPayload.Topic -> {
                // Whether this device confirms it too is its own business.
                val existing = ConfirmedTopic.fetch(db, payload.topic.id)
                if (existing == null) {
                    ConfirmedTopic(payload.topic.id, payload.topic.name, changedAt, here = false).insert(db)
                } else {
                    db.execute("UPDATE confirmedTopic SET name = ? WHERE id = ?", payload.topic.name, payload.topic.id)
                }
            }
            is SyncPayload.Setting -> payload.setting.save(db)
        }
    }
    if (mergedLocalEdits) {
        // The merged queue differs from what came in, so it goes back out.
        note(db, SyncRecordType.SharedQueue, SyncRecordType.SHARED_QUEUE_ID, now)
    } else {
        forget(db, payload.recordType, payload.recordId)
    }
    return true
}

/** Applies a deletion from another device. A change here that's still waiting to be sent wins, and puts the record back. */
fun Library.applyRemoteDeletion(type: SyncRecordType, recordId: String, now: Instant = Instant.now()): Boolean =
    database.write { db -> applyRemoteDeletion(db, type, recordId, now) }

private fun applyRemoteDeletion(db: Db, type: SyncRecordType, recordId: String, now: Instant): Boolean {
    if (pending(db, type, recordId) != null) return false
    asRemote(db) {
        when (type) {
            // Shows are never deleted, only left; do the same here so the
            // downloads are cleaned up by the usual rules.
            SyncRecordType.Podcast ->
                db.execute("UPDATE podcast SET unsubscribedAt = COALESCE(unsubscribedAt, ?) WHERE key = ?", now, recordId)
            SyncRecordType.PlayState -> db.execute("DELETE FROM playState WHERE episodeKey = ?", recordId)
            SyncRecordType.ListeningEvent -> db.execute("DELETE FROM listeningEvent WHERE id = ?", recordId)
            // Another device stopped sharing; this one keeps its queue.
            SyncRecordType.SharedQueue -> Unit
            // If this device's history confirms it too, the next
            // updateConfirmedTopics puts it back.
            SyncRecordType.ConfirmedTopic -> db.execute("DELETE FROM confirmedTopic WHERE id = ?", recordId)
            SyncRecordType.Setting -> db.execute("DELETE FROM syncedSetting WHERE id = ?", recordId)
        }
    }
    db.execute("DELETE FROM syncRecord WHERE recordType = ? AND recordID = ?", type, recordId)
    return true
}

/**
 * Applies a record from another device (the sync server can't read
 * versions): only when it's newer than the version of that record this device
 * last applied or sent, so files read out of order can't undo a later
 * change. Then remembers its version. Returns whether it was applied.
 */
fun Library.applyIfNewer(
    type: SyncRecordType,
    recordId: String,
    changedAt: Instant,
    payload: SyncPayload?,
    now: Instant = Instant.now(),
): Boolean = database.write { db ->
    val known = knownVersion(db, type, recordId)
    if (known != null && known >= changedAt) return@write false
    val applied = if (payload != null) applyRemote(db, payload, changedAt, now) else applyRemoteDeletion(db, type, recordId, now)
    if (applied) setKnownVersion(db, type, recordId, changedAt)
    applied
}

/** Remembers the version of a record sent from here, so older copies from elsewhere are ignored. */
fun Library.markSent(change: SyncChange, version: Instant) = database.write { db ->
    db.execute(
        "DELETE FROM syncChange WHERE recordType = ? AND recordID = ? AND seq = ?",
        change.recordType, change.recordId, change.seq,
    )
    val known = knownVersion(db, change.recordType, change.recordId)
    if (known == null || known < version) setKnownVersion(db, change.recordType, change.recordId, version)
}

/** The version this device last applied or sent of every record, for a full copy. */
fun Library.knownVersions(): Map<Pair<SyncRecordType, String>, Instant> = database.read { db ->
    db.query("SELECT * FROM syncRecord") { row ->
        (enumOf<SyncRecordType>(row.text("recordType")) to row.text("recordID")) to
            Instant.parse(row.blob("systemFields").toString(Charsets.UTF_8))
    }.toMap()
}

// On Android, syncRecord.systemFields holds a record's version (when it was
// changed) as ISO-8601 text: the sync server keeps no change tags like CloudKit's.
private fun knownVersion(db: Db, type: SyncRecordType, recordId: String): Instant? =
    db.queryOne("SELECT systemFields FROM syncRecord WHERE recordType = ? AND recordID = ?", type, recordId) {
        runCatching { Instant.parse(it.blob("systemFields").toString(Charsets.UTF_8)) }.getOrNull()
    }

private fun setKnownVersion(db: Db, type: SyncRecordType, recordId: String, version: Instant) = db.execute(
    """
    INSERT INTO syncRecord (recordType, recordID, systemFields) VALUES (?, ?, ?)
    ON CONFLICT (recordType, recordID) DO UPDATE SET systemFields = excluded.systemFields
    """,
    type, recordId, version.toString().toByteArray(Charsets.UTF_8),
)

// Sync bookkeeping

/** A value the sync keeps between launches. */
fun Library.syncValue(key: String): ByteArray? = database.read { db ->
    db.queryOne("SELECT value FROM syncState WHERE key = ?", key) { it.blob("value") }
}

fun Library.setSyncValue(value: ByteArray?, key: String) = database.write { db ->
    if (value != null) {
        db.execute("INSERT INTO syncState (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value", key, value)
    } else {
        db.execute("DELETE FROM syncState WHERE key = ?", key)
    }
}

/**
 * Forgets everything the sync learnt, for when the account changes or its
 * data was removed. What's on the device stays, and is queued to be sent again.
 */
fun Library.resetSync() {
    database.write { db ->
        db.execute("DELETE FROM syncRecord")
        // This device keeps its id and file numbers in the folder, so its own
        // files go on being compacted rather than left behind under an old id.
        db.execute("DELETE FROM syncState WHERE key NOT IN ('group.device', 'group.seq')")
    }
    queueEverythingForSync()
}

/** [resetSync] for joining a group, whose settings this device takes over rather than bring its own. */
fun Library.resetSyncToJoin() {
    database.write { db ->
        db.execute("DELETE FROM syncedSetting")
        db.execute("DELETE FROM syncChange WHERE recordType = ?", SyncRecordType.Setting)
    }
    resetSync()
}

/**
 * Forgets this device's identity in the sync folder (its id, file numbers
 * and read positions), for a library restored from a backup onto another
 * phone: two phones must never write under one id. The records' versions
 * stay; what's waiting to be sent stays waiting.
 */
fun Library.forgetSyncIdentity() = database.write { db ->
    db.execute("DELETE FROM syncState WHERE key LIKE 'group.%'")
}

// Helpers

private fun readChange(row: Row) = SyncChange(enumOf(row.text("recordType")), row.text("recordID"), row.long("seq"), row.instant("changedAt"))

private fun pending(db: Db, type: SyncRecordType, recordId: String): SyncChange? =
    db.queryOne("SELECT * FROM syncChange WHERE recordType = ? AND recordID = ?", type, recordId, read = ::readChange)

private fun forget(db: Db, type: SyncRecordType, recordId: String) =
    db.execute("DELETE FROM syncChange WHERE recordType = ? AND recordID = ?", type, recordId)

/** Queues a record for sending, keeping the later date if it's already queued. */
private fun note(db: Db, type: SyncRecordType, recordId: String, at: Instant) {
    db.execute("UPDATE syncControl SET changeCounter = changeCounter + 1")
    db.execute(
        """
        INSERT INTO syncChange (recordType, recordID, seq, changedAt)
        VALUES (?, ?, (SELECT changeCounter FROM syncControl), ?)
        ON CONFLICT (recordType, recordID) DO UPDATE SET seq = excluded.seq,
            changedAt = MAX(syncChange.changedAt, excluded.changedAt)
        """,
        type, recordId, at,
    )
}

/** Runs [body] with change tracking off, so what came from another device isn't sent straight back. */
private fun asRemote(db: Db, body: () -> Unit) {
    db.execute("UPDATE syncControl SET applyingRemote = 1")
    try {
        body()
    } finally {
        db.execute("UPDATE syncControl SET applyingRemote = 0")
    }
}

private fun payload(db: Db, type: SyncRecordType, recordId: String): SyncPayload? = when (type) {
    SyncRecordType.Podcast -> Podcast.fetch(db, recordId)?.let { SyncPayload.Show(SyncedShow(it)) }
    SyncRecordType.PlayState ->
        db.queryOne("SELECT * FROM playState WHERE episodeKey = ?", recordId, read = PlayState::read)?.let(SyncPayload::Played)
    SyncRecordType.ListeningEvent ->
        db.queryOne("SELECT * FROM listeningEvent WHERE id = ?", recordId, read = ListeningEvent::read)?.let(SyncPayload::Event)
    SyncRecordType.SharedQueue -> SyncPayload.Queue(QueueEntry.fetchAll(db).map { SyncedQueueEntry(it.episodeKey, it.origin, it.pinned) })
    SyncRecordType.ConfirmedTopic -> ConfirmedTopic.fetch(db, recordId)?.let { SyncPayload.Topic(SyncedTopic(it.id, it.name)) }
    SyncRecordType.Setting -> SyncedSetting.fetch(db, recordId)?.let(SyncPayload::Setting)
}

private fun apply(db: Db, show: SyncedShow) {
    // A show this device knows under another key (it moved before this
    // device subscribed) is matched by its address instead.
    val existing = Podcast.fetch(db, show.key)
        ?: db.queryOne("SELECT * FROM podcast WHERE feedURL = ?", show.feedUrl, read = Podcast::read)
    if (existing == null) {
        Podcast(
            key = show.key, feedUrl = show.feedUrl, title = show.title, downloadPolicy = show.downloadPolicy,
            alwaysMaxEpisodes = show.alwaysMaxEpisodes, playbackSpeed = show.playbackSpeed,
            subscribedAt = show.subscribedAt, unsubscribedAt = show.unsubscribedAt,
        ).save(db)
        return
    }
    val feedUrl = if (
        existing.feedUrl != show.feedUrl &&
        db.count("SELECT COUNT(*) FROM podcast WHERE feedURL = ? AND key != ?", show.feedUrl, existing.key) == 0L
    ) show.feedUrl else existing.feedUrl
    existing.copy(
        feedUrl = feedUrl, subscribedAt = show.subscribedAt, unsubscribedAt = show.unsubscribedAt,
        downloadPolicy = show.downloadPolicy, alwaysMaxEpisodes = show.alwaysMaxEpisodes, playbackSpeed = show.playbackSpeed,
    ).save(db)
}

/**
 * Replaces the queue with the shared one. When this device edited its queue
 * since it last sent it (and lost, being older), its places picked by hand
 * that the shared queue lacks are kept, so a manual change is never
 * silently dropped. Returns whether any were kept.
 */
private fun apply(db: Db, shared: List<SyncedQueueEntry>, keepingLocalManual: Boolean): Boolean {
    val local = QueueEntry.fetchAll(db)
    val order = ArrayList<SyncedQueueEntry>()
    val seen = HashSet<String>()
    for (entry in shared) if (seen.add(entry.episodeKey)) order.add(entry)

    var kept = false
    if (keepingLocalManual) {
        for (entry in local) {
            if (entry.origin != QueueOrigin.Manual || entry.episodeKey in seen) continue
            order.add(minOf(entry.position, order.size), SyncedQueueEntry(entry.episodeKey, QueueOrigin.Manual, entry.pinned))
            seen.add(entry.episodeKey)
            kept = true
        }
    }

    val byKey = local.associateBy { it.episodeKey }
    for (entry in local) if (entry.episodeKey !in seen) db.execute("DELETE FROM queueEntry WHERE episodeKey = ?", entry.episodeKey)
    order.forEachIndexed { position, synced ->
        // The reason is device-local: keep this device's, if it had one.
        val reason = byKey[synced.episodeKey]?.reason
        if (byKey.containsKey(synced.episodeKey)) {
            db.execute(
                "UPDATE queueEntry SET position = ?, origin = ?, pinned = ? WHERE episodeKey = ?",
                position, synced.origin, synced.pinned, synced.episodeKey,
            )
        } else {
            QueueEntry(synced.episodeKey, position, synced.origin, synced.pinned, reason).insert(db)
        }
    }
    return kept
}
