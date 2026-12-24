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
import java.io.IOException
import java.time.Instant
import java.util.UUID
import javax.crypto.AEADBadTagException

/**
 * The folder the group's devices share: on the sync server
 * ([ServerFolder]), or in memory in tests. A file never changes once it's
 * written, and writing the same one again does nothing. Blocking.
 */
interface RemoteFolder {
    /** The names of all files, oldest first; empty for a group that doesn't exist. */
    fun list(): List<String>

    /** @throws RemoteFileMissingException when it's gone. */
    fun read(name: String): ByteArray

    /** @throws SyncRemovedException when the group is gone; only a marker starts one. */
    fun create(name: String, bytes: ByteArray)

    /** Deletes a file, if it's there. */
    fun delete(name: String)

    /** Deletes the group with everything in it, for every device. */
    fun deleteEverything()
}

/** A file that was in the list is gone: its device tidied up meanwhile. */
class RemoteFileMissingException(name: String) : IOException("$name is gone")

/** Why a sync stopped: the folder's files can't be opened with this key. */
class SyncKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Why a sync stopped: the group's data was deleted (from another device, or
 * by the server after a long time unused), so this device stops rather
 * than start it again on its own.
 */
class SyncRemovedException : Exception("The group's data was deleted")

/** Why a sync stopped: the server holds no more for this group. */
class SyncFullException : Exception("The group's folder is full")

/**
 * Sync through a shared folder with no sync engine or push, on the
 * same model as the iCloud sync: shows, play states, the history
 * (append-only) and the shared queue; the later change wins per record.
 *
 * Each device appends encrypted change files, named by its id and a
 * sequence number, and reads the other devices' files it hasn't read yet,
 * in order. When its own files pile up it writes one full copy (a
 * snapshot, in parts if it's big) and deletes the change files the copy covers; a device that
 * missed those reads the copy instead. Every record carries when it
 * changed, and each device remembers the version it has of each record,
 * so files read out of order never undo a later change.
 *
 * The first device writes a marker file with a new id for the group's data,
 * and each device remembers the id it joined: one whose marker is gone
 * knows the data was deleted and stops.
 *
 * Up Next is synced only while [shareQueue] says so, as on iOS. Meanwhile
 * the newest shared queue from the others is kept aside, so turning it on
 * joins that queue ([joinSharedQueue]).
 */
class GroupSync(
    private val library: Library,
    private val folder: RemoteFolder,
    private val crypto: SyncCrypto,
    private val compactAfter: Int = 100,
    private val maxFileBytes: Int = MAX_FILE_BYTES,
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
    fun sync(now: Instant = Instant.now()): Result = try {
        syncOnce(now)
    } catch (_: RemoteFileMissingException) {
        // Another device replaced its files with a copy between the list and the read: look again.
        syncOnce(now)
    }

    private fun syncOnce(now: Instant): Result {
        val me = deviceId
        val listing = folder.list()
        joinFolder(listing)
        val files = listing.mapNotNull(Name::parse)
        var received = 0
        for ((device, own) in files.groupBy { it.device }) {
            if (device == me) continue
            received += readDevice(device, own, now)
        }
        val written = mutableListOf<Name>()
        val sent = send(me, written)
        compact(files.filter { it.device == me } + written, me)
        return Result(received, sent)
    }

    /** Whether there is a group to join: some device has started it, and nobody deleted it. */
    fun groupExists(): Boolean = folder.list().any { Marker.parse(it) != null }

    /**
     * Deletes the group's data, for every device, and forgets what this
     * device had sent; the library on the device stays. The others stop at
     * their next sync ([SyncRemovedException]).
     */
    fun removeEverything() {
        folder.deleteEverything()
        library.resetSync()
    }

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

    private fun joinFolder(listing: List<String>) {
        val marker = listing.firstNotNullOfOrNull(Marker::parse)
        val joined = library.syncValue(GENERATION)?.toString(Charsets.UTF_8)
        if (joined != null) {
            if (marker?.id != joined) throw SyncRemovedException()
            return
        }
        if (marker != null) {
            if (!open(marker.toString()).contentEquals(MARKER_TEXT)) throw SyncKeyException("$marker isn't a marker")
            library.setSyncValue(marker.id.toByteArray(Charsets.UTF_8), GENERATION)
            return
        }
        val new = Marker(UUID.randomUUID().toString().lowercase())
        folder.create(new.toString(), crypto.seal(MARKER_TEXT, new.toString()))
        library.setSyncValue(new.id.toByteArray(Charsets.UTF_8), GENERATION)
    }

    private fun open(name: String): ByteArray = try {
        crypto.open(folder.read(name), name)
    } catch (error: AEADBadTagException) {
        throw SyncKeyException("Can't open $name with this key", error)
    }

    private fun readDevice(device: String, files: List<Name>, now: Instant): Int {
        var readUpTo = library.syncValue(READ + device)?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0L
        fun haveRead(seq: Long) {
            readUpTo = seq
            library.setSyncValue(seq.toString().toByteArray(Charsets.UTF_8), READ + device)
        }
        val changes = files.filter { it.part == null }.sortedBy { it.seq }
        val snapshot = snapshots(files).filterValues(::isWhole).maxByOrNull { it.key }
        var received = 0
        // Some change file up to the copy is gone (compacted, or a delete
        // that half-failed): read the copy. Reading it when nothing was
        // missing does no harm, since older versions never win.
        val present = changes.map { it.seq }.toSet()
        if (snapshot != null && snapshot.key > readUpTo && (readUpTo + 1..snapshot.key).any { it !in present }) {
            for (part in snapshot.value) received += apply(part, now)
            haveRead(snapshot.key)
        }
        for (file in changes) {
            if (file.seq <= readUpTo) continue
            received += apply(file, now)
            haveRead(file.seq)
        }
        return received
    }

    private fun snapshots(files: List<Name>): Map<Long, List<Name>> = files.filter { it.part != null }.groupBy { it.seq }

    /** Whether every part of a copy is there; one whose device lost its connection half-way isn't. */
    private fun isWhole(parts: List<Name>) = parts.size == parts.first().part!!.of

    private fun apply(file: Name, now: Instant): Int {
        val sharing = shareQueue()
        return SyncCodec.decode(open(file.toString())).count { record ->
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

    private fun send(me: String, written: MutableList<Name>): Int {
        var sent = 0
        while (true) {
            val pending = library.pendingChanges(BATCH)
            if (pending.isEmpty()) break
            val (changes, notShared) = pending.partition { it.recordType != SyncRecordType.SharedQueue || shareQueue() }
            for (change in notShared) library.markSent(change)
            if (changes.isEmpty()) {
                if (pending.size < BATCH) break else continue
            }
            for ((some, bytes) in split(changes) { SyncCodec.encode(it.map(::record)) }) {
                // Taken before writing, so a file whose upload failed half-way
                // never shares its number with the next one; readers skip gaps.
                val seq = ownSeq() + 1
                library.setSyncValue(seq.toString().toByteArray(Charsets.UTF_8), SEQ)
                val file = Name(me, seq)
                write(file, bytes)
                written += file
                for (change in some) library.markSent(change, change.changedAt)
            }
            sent += changes.size
            if (pending.size < BATCH) break
        }
        return sent
    }

    private fun record(change: SyncChange) =
        SyncRecord(change.recordType, change.recordId, change.changedAt, library.payload(change))

    private fun write(file: Name, bytes: ByteArray) = folder.create(file.toString(), crypto.seal(bytes, file.toString()))

    /** [items] in as few files as the server's size limit allows, each with its contents. */
    private fun <T> split(items: List<T>, encode: (List<T>) -> ByteArray): List<Pair<List<T>, ByteArray>> {
        val bytes = encode(items)
        if (bytes.size + SyncCrypto.OVERHEAD_BYTES <= maxFileBytes || items.size < 2) return listOf(items to bytes)
        val half = items.size / 2
        return split(items.take(half), encode) + split(items.drop(half), encode)
    }

    /** One full copy instead of many change files, so the folder doesn't grow forever. */
    private fun compact(own: List<Name>, me: String) {
        if (own.count { it.part == null } <= compactAfter) return
        val seq = ownSeq()
        // The last try may have got as far as writing this copy, or half of it.
        val existing = snapshots(own)[seq].orEmpty()
        if (existing.isEmpty() || !isWhole(existing)) {
            for (part in existing) folder.delete(part.toString())
            val parts = split(everything(), SyncCodec::encode)
            parts.forEachIndexed { index, (_, bytes) -> write(Name(me, seq, Part(index + 1, parts.size)), bytes) }
        }
        // Oldest first, stopping at a failure, so what's left is always a run up to the copy.
        val covered = own.filter { if (it.part == null) it.seq <= seq else it.seq < seq }.sortedBy { it.seq }
        for (file in covered) {
            if (runCatching { folder.delete(file.toString()) }.isFailure) break
        }
    }

    /** Every record this device has. */
    private fun everything(): List<SyncRecord> {
        val sharing = shareQueue()
        val versions = library.knownVersions().filterKeys { sharing || it.first != SyncRecordType.SharedQueue }
        val current = library.allSyncPayloads().filter { sharing || it.recordType != SyncRecordType.SharedQueue }
        val present = current.map { it.recordType to it.recordId }.toSet()
        return current.map { SyncRecord(it.recordType, it.recordId, versions[it.recordType to it.recordId] ?: Instant.EPOCH, it) } +
            // Deletions, so a device reading the copy deletes them too.
            versions.filterKeys { it !in present }.map { (key, at) -> SyncRecord(key.first, key.second, at, null) }
    }

    private fun ownSeq(): Long = library.syncValue(SEQ)?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0L

    /** Which part of a copy a file is, counted from 1. */
    private data class Part(val number: Int, val of: Int)

    /** A change file, `c-<device>-<sequence>.qcsync`, or part of a copy, `s-<device>-<sequence>-<part>-<parts>.qcsync`. */
    private data class Name(val device: String, val seq: Long, val part: Part? = null) {
        override fun toString(): String {
            val number = seq.toString().padStart(12, '0')
            return if (part == null) "c-$device-$number.qcsync" else "s-$device-$number-${part.number}-${part.of}.qcsync"
        }

        companion object {
            private val pattern = Regex("^(?:c-([0-9a-f-]{36})-(\\d{12})|s-([0-9a-f-]{36})-(\\d{12})-(\\d{1,4})-(\\d{1,4}))\\.qcsync$")

            fun parse(name: String): Name? {
                val (device, seq, copyDevice, copySeq, number, of) = pattern.matchEntire(name)?.destructured ?: return null
                if (device.isNotEmpty()) return Name(device, seq.toLong())
                return Name(copyDevice, copySeq.toLong(), Part(number.toInt(), of.toInt()))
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
        private val MARKER_TEXT = "queuecumber-sync".toByteArray(Charsets.UTF_8)
        private const val GENERATION = "group.folder"
        private const val KEPT_QUEUE = "group.keptQueue"
        private const val DEVICE = "group.device"
        private const val SEQ = "group.seq"
        private const val READ = "group.read."
        private const val BATCH = 400

        /** What the server takes (sync-server/src/limits.ts). */
        private const val MAX_FILE_BYTES = 1024 * 1024
    }
}
