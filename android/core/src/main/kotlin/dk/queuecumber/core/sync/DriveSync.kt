// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.SyncChange
import dk.queuecumber.core.storage.allSyncPayloads
import dk.queuecumber.core.storage.applyIfNewer
import dk.queuecumber.core.storage.knownVersions
import dk.queuecumber.core.storage.markSent
import dk.queuecumber.core.storage.payload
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

/** Why a sync stopped. */
class SyncKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)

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
 */
class DriveSync(
    private val library: Library,
    private val folder: RemoteFolder,
    private val crypto: SyncCrypto,
    private val compactAfter: Int = 100,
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
        val files = folder.list().mapNotNull { file -> Name.parse(file.name)?.let { it to file } }
        var received = 0
        for ((device, own) in files.groupBy { it.first.device }) {
            if (device == me) continue
            received += readDevice(device, own, now)
        }
        val sent = send(me, now)
        compact(me)
        return Result(received, sent)
    }

    private fun readDevice(device: String, files: List<Pair<Name, RemoteFile>>, now: Instant): Int {
        var readUpTo = library.syncValue(READ + device)?.toString(Charsets.UTF_8)?.toLongOrNull() ?: 0L
        val changes = files.filter { it.first.kind == Kind.Changes }.sortedBy { it.first.seq }
        val snapshot = files.filter { it.first.kind == Kind.Snapshot }.maxByOrNull { it.first.seq }
        var received = 0
        // The next change file is gone: it's in the copy.
        if (snapshot != null && snapshot.first.seq > readUpTo && changes.none { it.first.seq == readUpTo + 1 }) {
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
        return SyncCodec.decode(plain).count { library.applyIfNewer(it.type, it.id, it.changedAt, it.payload, now) }
    }

    private fun send(me: String, now: Instant): Int {
        var sent = 0
        while (true) {
            val changes = library.pendingChanges(BATCH)
            if (changes.isEmpty()) break
            val records = changes.map { record(it) }
            // Taken before writing, so a file whose upload failed half-way
            // never shares its number with the next one; readers skip gaps.
            val seq = ownSeq() + 1
            library.setSyncValue(seq.toString().toByteArray(Charsets.UTF_8), SEQ)
            folder.create(Name(Kind.Changes, me, seq).toString(), crypto.seal(SyncCodec.encode(records)))
            for (change in changes) library.markSent(change, change.changedAt)
            sent += changes.size
            if (changes.size < BATCH) break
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
        val versions = library.knownVersions()
        val current = library.allSyncPayloads()
        val present = current.map { it.recordType to it.recordId }.toSet()
        val records = current.map { SyncRecord(it.recordType, it.recordId, versions[it.recordType to it.recordId] ?: Instant.EPOCH, it) } +
            // Deletions, so a device reading the copy deletes them too.
            versions.filterKeys { it !in present }.map { (key, at) -> SyncRecord(key.first, key.second, at, null) }
        folder.create(Name(Kind.Snapshot, me, seq).toString(), crypto.seal(SyncCodec.encode(records)))
        for ((name, file) in all) {
            val covered = (name.kind == Kind.Changes && name.seq <= seq) || (name.kind == Kind.Snapshot && name.seq < seq)
            if (covered) runCatching { folder.delete(file) }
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

    companion object {
        private const val DEVICE = "drive.device"
        private const val SEQ = "drive.seq"
        private const val READ = "drive.read."
        private const val BATCH = 400
    }
}
