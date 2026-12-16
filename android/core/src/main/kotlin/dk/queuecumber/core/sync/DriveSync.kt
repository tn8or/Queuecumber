// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.SyncChange
import dk.queuecumber.core.storage.SyncRecordType
import dk.queuecumber.core.storage.allSyncPayloads
import dk.queuecumber.core.storage.applyIfNewer
import dk.queuecumber.core.storage.knownVersions
import dk.queuecumber.core.storage.markSent
import dk.queuecumber.core.storage.payload
import dk.queuecumber.core.storage.queueSharedQueueForSync
import dk.queuecumber.core.storage.resetSync
import dk.queuecumber.core.storage.pendingChanges
import dk.queuecumber.core.storage.setSyncValue
import dk.queuecumber.core.storage.syncValue
import java.time.Instant
import java.util.UUID

/** A file in the sync folder. */
data class RemoteFile(val id: String, val name: String)

/**
 * The folder the devices share: the hidden app folder in the user's own
 * Google Drive (appDataFolder), or a fake one in tests. Blocking.
 */
interface RemoteFolder {
    fun list(): List<RemoteFile>
    fun read(file: RemoteFile): ByteArray
    fun create(name: String, bytes: ByteArray): RemoteFile
    fun delete(file: RemoteFile)
}

/** Why a sync stopped: the folder's files can't be opened with this key. */
class SyncKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Why a sync stopped: the sync data was removed from Drive (from another
 * device, or by the user in Drive's settings), so this device stops rather
 * than fill the folder up again on its own.
 */
class SyncRemovedException : Exception("The sync data was removed from Drive")

/**
 * Sync through a shared folder with no sync engine or push (POD-41), on the
 * same model as the iCloud sync: shows, play states, the history
 * (append-only) and the shared queue; the later change wins per record.
 *
 * Each device appends encrypted change files, named by its id and a
 * sequence number, and reads the other devices' files it hasn't read yet,
 * in order. When its own files pile up it writes one full copy (a
 * snapshot) and deletes the change files the copy covers; a device that
 * missed those reads the copy instead. Every record carries when it
 * changed, and each device remembers the version it has of each record,
 * so files read out of order never undo a later change.
 *
 * The first device writes a marker file with a new id for the folder's
 * data, sealed with the key, and each device remembers the id it joined:
 * a device that joins checks its key against the marker, and one whose
 * marker is gone knows the data was removed and stops.
 *
 * Up Next is synced only while [shareQueue] says so, as on iOS. Meanwhile
 * the newest shared queue from the others is kept aside, so turning it on
 * joins that queue ([joinSharedQueue]).
 */
class DriveSync(
    private val library: Library,
    private val folder: RemoteFolder,
    private val crypto: SyncCrypto,
    private val compactAfter: Int = 100,
    private val shareQueue: () -> Boolean = { true },
) {
    /** This device's id in the folder; made once, kept in the library. */
    val deviceId: String
        get() = library.syncValue(DEVICE)?.toString(Charsets.UTF_8) ?: UUID.randomUUID().toString().lowercase().also {
            library.setSyncValue(it.toByteArray(Charsets.UTF_8), DEVICE)
        }

    data class Result(val received: Int, val sent: Int)

    /**
     * Reads what the other devices wrote, then sends what changed here.
     * @throws SyncKeyException when another device's files can't be opened with this key.
     */
    fun sync(now: Instant = Instant.now()): Result {
        val me = deviceId
        val listing = folder.list()
        joinFolder(listing)
        val files = listing.mapNotNull { file -> Name.parse(file.name)?.let { it to file } }
        var received = 0
        for ((device, own) in files.groupBy { it.first.device }) {
            if (device == me) continue
            received += readDevice(device, own, now)
        }
        val sent = send(me, now)
        compact(me)
        return Result(received, sent)
    }

    /**
     * Whether the folder already holds sync data, and so needs the key
     * another device made rather than a new one.
     */
    fun folderInUse(): Boolean = folder.list().any { Marker.parse(it.name) != null }

    /**
     * Whether [crypto]'s key opens the folder's data; true for an empty folder.
     * For checking a key the user typed before it's kept.
     */
    fun keyFits(): Boolean {
        val marker = folder.list().filter { Marker.parse(it.name) != null }.minByOrNull { it.name } ?: return true
        return opensMarker(marker)
    }

    /**
     * Deletes everything in the folder, for every device, and forgets what
     * this device had sent; the library on the device stays. The others
     * stop at their next sync ([SyncRemovedException]).
     */
    fun removeEverything() {
        for (file in folder.list()) folder.delete(file)
        library.resetSync()
    }

    /** After [SyncRemovedException]: forgets the folder, so turning sync on again starts afresh. */
    fun leave() = library.resetSync()

    /**
     * Turning [shareQueue] on: takes the newest shared queue seen from the
     * others, or, when there is none, offers this device's queue as it.
     */
    fun joinSharedQueue(now: Instant = Instant.now()): Boolean {
        val kept = library.syncValue(KEPT_QUEUE)
        library.setSyncValue(null, KEPT_QUEUE)
        val record = kept?.let { SyncCodec.decode(it).singleOrNull() }
        if (record == null) {
            library.queueSharedQueueForSync()
            return false
        }
        return library.applyIfNewer(record.type, record.id, record.changedAt, record.payload, now)
    }

    private fun joinFolder(listing: List<RemoteFile>) {
        val markers = listing.mapNotNull { file -> Marker.parse(file.name)?.let { it to file } }.sortedBy { it.second.name }
        val joined = library.syncValue(GENERATION)?.toString(Charsets.UTF_8)
        if (markers.isEmpty()) {
            if (joined != null) throw SyncRemovedException()
            val id = UUID.randomUUID().toString().lowercase()
            folder.create(Marker(id).toString(), crypto.seal(MARKER_TEXT))
            library.setSyncValue(id.toByteArray(Charsets.UTF_8), GENERATION)
            return
        }
        // Two devices that started at once each wrote a marker: the first by name counts.
        val (first, file) = markers.first()
        if (joined == first.id) return
        if (joined != null && markers.none { it.first.id == joined }) throw SyncRemovedException()
        if (!opensMarker(file)) throw SyncKeyException("Can't open ${file.name} with this key")
        library.setSyncValue(first.id.toByteArray(Charsets.UTF_8), GENERATION)
        for ((marker, other) in markers.drop(1)) {
            if (marker.id == joined) runCatching { folder.delete(other) }
        }
    }

    private fun opensMarker(file: RemoteFile): Boolean = try {
        crypto.open(folder.read(file)).contentEquals(MARKER_TEXT)
    } catch (_: javax.crypto.AEADBadTagException) {
        false
    }

    private fun readDevice(device: String, files: List<Pair<Name, RemoteFile>>, now: Instant): Int {
        var readUpTo = library.syncValue(READ + device)?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0L
        val changes = files.filter { it.first.kind == Kind.Changes }.sortedBy { it.first.seq }
        val snapshot = files.filter { it.first.kind == Kind.Snapshot }.maxByOrNull { it.first.seq }
        var received = 0
        // Some change file up to the copy is gone (compacted, or a delete
        // that half-failed): read the copy. Reading it when nothing was
        // missing does no harm, since older versions never win.
        val present = changes.map { it.first.seq }.toSet()
        if (snapshot != null && snapshot.first.seq > readUpTo && (readUpTo + 1..snapshot.first.seq).any { it !in present }) {
            received += apply(snapshot.second, now)
            readUpTo = snapshot.first.seq
            library.setSyncValue(readUpTo.toString().toByteArray(Charsets.UTF_8), READ + device)
        }
        for ((name, file) in changes) {
            if (name.seq <= readUpTo) continue
            received += apply(file, now)
            readUpTo = name.seq
            library.setSyncValue(readUpTo.toString().toByteArray(Charsets.UTF_8), READ + device)
        }
        return received
    }

    private fun apply(file: RemoteFile, now: Instant): Int {
        val plain = try {
            crypto.open(folder.read(file))
        } catch (error: javax.crypto.AEADBadTagException) {
            throw SyncKeyException("Can't open ${file.name} with this key", error)
        }
        val sharing = shareQueue()
        return SyncCodec.decode(plain).count { record ->
            if (record.type == SyncRecordType.SharedQueue && !sharing) {
                keepQueue(record)
                false
            } else {
                library.applyIfNewer(record.type, record.id, record.changedAt, record.payload, now)
            }
        }
    }

    /** The newest shared queue from the others, kept for when this device starts sharing. */
    private fun keepQueue(record: SyncRecord) {
        val kept = library.syncValue(KEPT_QUEUE)?.let { SyncCodec.decode(it).singleOrNull() }
        if (kept != null && kept.changedAt >= record.changedAt) return
        library.setSyncValue(SyncCodec.encode(listOf(record)), KEPT_QUEUE)
    }

    private fun send(me: String, now: Instant): Int {
        var sent = 0
        while (true) {
            val pending = library.pendingChanges(BATCH)
            if (pending.isEmpty()) break
            val (changes, notShared) = pending.partition { it.recordType != SyncRecordType.SharedQueue || shareQueue() }
            for (change in notShared) library.markSent(change)
            if (changes.isEmpty()) {
                if (pending.size < BATCH) break else continue
            }
            val records = changes.map { record(it) }
            // Taken before writing, so a file whose upload failed half-way
            // never shares its number with the next one; readers skip gaps.
            val seq = ownSeq() + 1
            library.setSyncValue(seq.toString().toByteArray(Charsets.UTF_8), SEQ)
            folder.create(Name(Kind.Changes, me, seq).toString(), crypto.seal(SyncCodec.encode(records)))
            for (change in changes) library.markSent(change, change.changedAt)
            sent += changes.size
            if (pending.size < BATCH) break
        }
        return sent
    }

    private fun record(change: SyncChange) =
        SyncRecord(change.recordType, change.recordId, change.changedAt, library.payload(change))

    /** One full copy instead of many change files, so the folder doesn't grow forever. */
    private fun compact(me: String) {
        val all = folder.list().mapNotNull { file -> Name.parse(file.name)?.takeIf { it.device == me }?.let { it to file } }
        val changes = all.filter { it.first.kind == Kind.Changes }
        if (changes.size <= compactAfter) return
        val seq = ownSeq()
        val sharing = shareQueue()
        val versions = library.knownVersions().filterKeys { sharing || it.first != SyncRecordType.SharedQueue }
        val current = library.allSyncPayloads().filter { sharing || it.recordType != SyncRecordType.SharedQueue }
        val present = current.map { it.recordType to it.recordId }.toSet()
        val records = current.map { SyncRecord(it.recordType, it.recordId, versions[it.recordType to it.recordId] ?: Instant.EPOCH, it) } +
            // Deletions, so a device reading the copy deletes them too.
            versions.filterKeys { it !in present }.map { (key, at) -> SyncRecord(key.first, key.second, at, null) }
        folder.create(Name(Kind.Snapshot, me, seq).toString(), crypto.seal(SyncCodec.encode(records)))
        // Oldest first, stopping at a failure, so what's left is always a run up to the copy.
        val covered = all.filter { (name, _) ->
            (name.kind == Kind.Changes && name.seq <= seq) || (name.kind == Kind.Snapshot && name.seq < seq)
        }.sortedWith(compareBy({ it.first.seq }, { it.first.kind }))
        for ((_, file) in covered) {
            if (runCatching { folder.delete(file) }.isFailure) break
        }
    }

    private fun ownSeq(): Long = library.syncValue(SEQ)?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0L

    private enum class Kind(val prefix: String) { Changes("c"), Snapshot("s") }

    private data class Name(val kind: Kind, val device: String, val seq: Long) {
        override fun toString() = "${kind.prefix}-$device-${seq.toString().padStart(12, '0')}.qcsync"

        companion object {
            private val pattern = Regex("^([cs])-([0-9a-f-]{36})-(\\d{12})\\.qcsync$")

            fun parse(name: String): Name? {
                val match = pattern.matchEntire(name) ?: return null
                val kind = if (match.groupValues[1] == "c") Kind.Changes else Kind.Snapshot
                return Name(kind, match.groupValues[2], match.groupValues[3].toLong())
            }
        }
    }

    /** The marker of the folder's data: `k-<id>.qcsync`. */
    private data class Marker(val id: String) {
        override fun toString() = "k-$id.qcsync"

        companion object {
            private val pattern = Regex("^k-([0-9a-f-]{36})\\.qcsync$")

            fun parse(name: String): Marker? = pattern.matchEntire(name)?.let { Marker(it.groupValues[1]) }
        }
    }

    companion object {
        private val MARKER_TEXT = "queuecumber-drive-sync".toByteArray(Charsets.UTF_8)
        private const val GENERATION = "drive.folder"
        private const val KEPT_QUEUE = "drive.keptQueue"
        private const val DEVICE = "drive.device"
        private const val SEQ = "drive.seq"
        private const val READ = "drive.read."
        private const val BATCH = 400
    }
}
