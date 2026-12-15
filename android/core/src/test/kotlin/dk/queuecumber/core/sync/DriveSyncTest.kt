// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.storage.QueueOrigin
import dk.queuecumber.core.storage.SyncPayload
import dk.queuecumber.core.storage.SyncRecordType
import dk.queuecumber.core.storage.SyncedQueueEntry
import dk.queuecumber.core.storage.SyncedShow
import dk.queuecumber.core.storage.applyIfNewer
import dk.queuecumber.core.storage.listeningEvents
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.queueEverythingForSync
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.resetSync
import dk.queuecumber.core.storage.forgetSyncIdentity
import dk.queuecumber.core.storage.knownVersions
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.setQueue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

/** A shared folder in memory, standing in for Drive's app folder. */
class MemoryFolder : RemoteFolder {
    private val files = LinkedHashMap<String, Pair<String, ByteArray>>()
    private var next = 0
    var reads = 0

    override fun list() = files.map { (id, file) -> RemoteFile(id, file.first) }
    override fun read(file: RemoteFile): ByteArray {
        reads++
        return files.getValue(file.id).second
    }
    override fun create(name: String, bytes: ByteArray) = RemoteFile("f${next++}", name).also { files[it.id] = name to bytes }
    override fun delete(file: RemoteFile) {
        files.remove(file.id)
    }

    fun names() = files.values.map { it.first }
}

class DriveSyncTest {
    private val folder = MemoryFolder()
    private val key = SyncCrypto.newKey()

    private fun device(compactAfter: Int = 100): Pair<Library, DriveSync> {
        val library = Library.inMemory()
        return library to DriveSync(library, folder, SyncCrypto(key), compactAfter)
    }

    /** The trigger dates changes by the clock in milliseconds; keep devices apart. */
    private fun tick() = Thread.sleep(5)

    @Test fun subscriptionsPositionsAndHistoryReachTheOtherDevice() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        val show = a.subscribe("https://example.com/feed.xml")
        a.setPlaybackSpeed(1.5, show)
        a.savePosition(120.0, "episode-1")
        a.record(ListeningEvent(episodeKey = "episode-1", podcastKey = show, kind = ListeningEventKind.Started, at = Instant.now(), source = ListeningSource.UpNext))

        assertEquals(3, syncA.sync().sent)
        assertTrue(folder.names().all { !it.contains("example") })
        assertEquals(3, syncB.sync().received)

        val synced = b.podcast(show)!!
        assertEquals("https://example.com/feed.xml", synced.feedUrl)
        assertEquals(1.5, synced.playbackSpeed, 0.0)
        assertEquals(120.0, b.playState("episode-1")!!.position, 0.0)
        assertEquals(ListeningSource.UpNext, b.listeningEvents().single().source)

        // What came in isn't sent straight back, and nothing is read twice.
        assertEquals(DriveSync.Result(0, 0), syncB.sync())
        assertEquals(DriveSync.Result(0, 0), syncA.sync())
    }

    @Test fun theLaterChangeWins() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        a.savePosition(10.0, "e")
        syncA.sync()
        syncB.sync()
        tick()
        a.savePosition(20.0, "e")
        tick()
        b.savePosition(30.0, "e")
        // A sends first, but B's change is later: B keeps it and sends it on.
        syncA.sync()
        syncB.sync()
        syncA.sync()
        assertEquals(30.0, a.playState("e")!!.position, 0.0)
        assertEquals(30.0, b.playState("e")!!.position, 0.0)
    }

    @Test fun anOlderCopyReadLaterDoesNotUndoANewerOne() {
        val library = Library.inMemory()
        val newer = Instant.parse("2026-12-15T12:00:00Z")
        val older = newer.minusSeconds(60)
        assertTrue(library.applyIfNewer(SyncRecordType.PlayState, "e", newer, SyncPayload.Played(PlayState("e", 50.0))))
        assertTrue(!library.applyIfNewer(SyncRecordType.PlayState, "e", older, SyncPayload.Played(PlayState("e", 5.0))))
        assertEquals(50.0, library.playState("e")!!.position, 0.0)
        // A deletion is a version too.
        assertTrue(library.applyIfNewer(SyncRecordType.PlayState, "e", newer.plusSeconds(1), null))
        assertNull(library.playState("e"))
        assertTrue(!library.applyIfNewer(SyncRecordType.PlayState, "e", newer, SyncPayload.Played(PlayState("e", 50.0))))
    }

    @Test fun theSharedQueueSyncs() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        a.setQueue(listOf("one", "two", "three"))
        syncA.sync()
        syncB.sync()
        assertEquals(listOf("one", "two", "three"), b.queue().map { it.episodeKey })
    }

    @Test fun aNewDeviceReadsTheCopyOnceOldFilesAreGone() {
        val (a, syncA) = device(compactAfter = 2)
        repeat(5) { round ->
            a.savePosition(round.toDouble(), "e$round")
            syncA.sync()
        }
        val ownFiles = folder.names()
        assertTrue("compacted: $ownFiles", ownFiles.any { it.startsWith("s-") } && ownFiles.count { it.startsWith("c-") } <= 2)

        val (b, syncB) = device()
        syncB.sync()
        assertEquals((0 until 5).map { it.toDouble() }, (0 until 5).map { b.playState("e$it")!!.position })
    }

    @Test fun aDeviceThatJoinsLaterSendsItsOwnLibraryToo() {
        val (a, syncA) = device()
        a.subscribe("https://example.com/a.xml")
        syncA.sync()
        val (b, syncB) = device()
        b.subscribe("https://example.com/b.xml")
        b.queueEverythingForSync()
        syncB.sync()
        syncA.sync()
        assertEquals(setOf("https://example.com/a.xml", "https://example.com/b.xml"), a.subscriptions().map { it.feedUrl }.toSet())
        assertEquals(a.subscriptions().map { it.feedUrl }.toSet(), b.subscriptions().map { it.feedUrl }.toSet())
    }

    @Test fun aResetKeepsTheDeviceIdAndReadsEverythingAgain() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        a.savePosition(1.0, "e")
        syncA.sync()
        syncB.sync()
        val id = syncB.deviceId
        b.resetSync()
        assertEquals(id, syncB.deviceId)
        assertEquals(1, syncB.sync().received)
    }

    @Test fun aDeviceStopsWhenTheDataWasRemovedElsewhere() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        a.savePosition(1.0, "e")
        syncA.sync()
        syncB.sync()
        syncA.removeEverything()
        assertTrue(folder.names().isEmpty())
        try {
            syncB.sync()
            fail("Expected B to notice the removal")
        } catch (_: SyncRemovedException) {
        }
        assertTrue("B wrote nothing back", folder.names().isEmpty())
        // Turned on again on A it starts afresh; B, still on the old data, stops too.
        syncA.sync()
        try {
            syncB.sync()
            fail("Expected B to notice the new data")
        } catch (_: SyncRemovedException) {
        }
        syncB.leave()
        syncB.sync()
        assertEquals(1.0, b.playState("e")!!.position, 0.0)
    }

    @Test fun theKeyIsCheckedBeforeJoining() {
        val (_, syncA) = device()
        assertTrue(!syncA.folderInUse())
        syncA.sync()
        assertTrue(syncA.folderInUse())
        assertTrue(syncA.keyFits())
        val other = DriveSync(Library.inMemory(), folder, SyncCrypto(SyncCrypto.newKey()))
        assertTrue(!other.keyFits())
    }

    @Test fun twoDevicesStartingAtOnceEndUpInOneFolder() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        // Both write a marker before seeing the other's.
        syncB.sync()
        val elsewhere = MemoryFolder()
        DriveSync(a, elsewhere, SyncCrypto(key)).sync()
        val markerA = elsewhere.list().single { it.name.startsWith("k-") }
        folder.create(markerA.name, elsewhere.read(markerA))
        syncA.sync()
        syncB.sync()
        syncA.sync()
        a.savePosition(2.0, "e")
        syncA.sync()
        syncB.sync()
        assertEquals(2.0, b.playState("e")!!.position, 0.0)
        assertEquals(1, folder.names().count { it.startsWith("k-") })
    }

    @Test fun upNextIsOnlySharedWhenWanted() {
        var sharing = false
        val a = Library.inMemory()
        val b = Library.inMemory()
        val syncA = DriveSync(a, folder, SyncCrypto(key)) { true }
        val syncB = DriveSync(b, folder, SyncCrypto(key)) { sharing }
        a.setQueue(listOf("one", "two"))
        b.setQueue(listOf("mine"))
        syncA.sync()
        syncB.sync()
        assertEquals(listOf("mine"), b.queue().map { it.episodeKey })
        syncA.sync()
        assertEquals("B's queue wasn't sent", listOf("one", "two"), a.queue().map { it.episodeKey })
        // Turning it on joins the queue the others share.
        sharing = true
        assertTrue(syncB.joinSharedQueue())
        assertEquals(listOf("one", "two"), b.queue().map { it.episodeKey })
    }

    @Test fun theFirstToShareOffersItsOwnQueue() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        a.setQueue(listOf("one"))
        a.resetSync()
        assertTrue(!syncA.joinSharedQueue())
        syncA.sync()
        syncB.sync()
        assertEquals(listOf("one"), b.queue().map { it.episodeKey })
    }

    @Test fun aCompactionThatFailedHalfWayLosesNothing() {
        val (a, syncA) = device()
        val (b, syncB) = device()
        a.savePosition(1.0, "e1")
        syncA.sync()
        syncB.sync()
        for (round in 2..6) {
            a.savePosition(round.toDouble(), "e$round")
            syncA.sync()
        }
        // A writes its copy, but Drive refuses the deletes...
        val refusing = object : RemoteFolder by folder {
            override fun delete(file: RemoteFile) = throw java.io.IOException("refused")
        }
        DriveSync(a, refusing, SyncCrypto(key), compactAfter = 0).sync()
        assertTrue(folder.names().any { it.startsWith("s-") })
        // ...except one in the middle, which went through.
        folder.delete(folder.list().filter { it.name.startsWith("c-") }.sortedBy { it.name }[2])
        syncB.sync()
        for (round in 1..6) assertEquals("e$round", round.toDouble(), b.playState("e$round")!!.position, 0.0)
    }

    @Test fun anotherKeyStopsTheSync() {
        val (a, syncA) = device()
        a.savePosition(1.0, "e")
        syncA.sync()
        val other = DriveSync(Library.inMemory(), folder, SyncCrypto(SyncCrypto.newKey()))
        try {
            other.sync()
            fail("Expected the wrong key to be noticed")
        } catch (_: SyncKeyException) {
        }
    }
}

class SyncCodecTest {
    @Test fun everyKindOfRecordRoundTrips() {
        val at = Instant.parse("2026-12-15T10:15:30.123Z")
        val records = listOf(
            SyncRecord(SyncRecordType.Podcast, "p", at, SyncPayload.Show(SyncedShow("p", "https://example.com/f", "Show", at, null, playbackSpeed = 1.25))),
            SyncRecord(SyncRecordType.PlayState, "e", at, SyncPayload.Played(PlayState("e", 12.5, null, at))),
            SyncRecord(
                SyncRecordType.ListeningEvent, "ID", at,
                SyncPayload.Event(ListeningEvent("ID", "e", "p", ListeningEventKind.Finished, at, position = 3.0, queuePosition = 2, timeZone = "Europe/Copenhagen")),
            ),
            SyncRecord(SyncRecordType.SharedQueue, "queue", at, SyncPayload.Queue(listOf(SyncedQueueEntry("e", QueueOrigin.Manual, pinned = true)))),
            SyncRecord(SyncRecordType.PlayState, "gone", at, null),
        )
        assertEquals(records, SyncCodec.decode(SyncCodec.encode(records)))
    }

    @Test fun unknownRecordsAreSkippedAndNewerFilesRefused() {
        val text = """{"version":1,"records":[{"type":"somethingNew","id":"x","changedAt":"2026-12-15T10:00:00Z"}]}"""
        assertTrue(SyncCodec.decode(text.toByteArray()).isEmpty())
        try {
            SyncCodec.decode("""{"version":99,"records":[]}""".toByteArray())
            fail("Expected a newer file to be refused")
        } catch (_: IllegalArgumentException) {
        }
    }
}

class SyncCryptoTest {
    @Test fun sealsAndOpensAndNoticesChanges() {
        val crypto = SyncCrypto(SyncCrypto.newKey())
        val sealed = crypto.seal("hello".toByteArray())
        assertArrayEquals("hello".toByteArray(), crypto.open(sealed))
        sealed[sealed.size - 1] = (sealed[sealed.size - 1] + 1).toByte()
        try {
            crypto.open(sealed)
            fail("Expected a changed file to be refused")
        } catch (_: javax.crypto.AEADBadTagException) {
        }
    }

    @Test fun thePassphraseGivesTheSameKeyOnEveryDevice() {
        val salt = ByteArray(16) { it.toByte() }
        val one = SyncCrypto.keyFromPassphrase("pickled cucumbers".toCharArray(), salt, iterations = 1_000)
        val two = SyncCrypto.keyFromPassphrase("pickled cucumbers".toCharArray(), salt, iterations = 1_000)
        assertArrayEquals(one, two)
        assertEquals(32, one.size)
        assertTrue(!one.contentEquals(SyncCrypto.keyFromPassphrase("pickled cucumber".toCharArray(), salt, iterations = 1_000)))
    }
}

class SyncKeyCodeTest {
    @Test fun theCodeGivesBackTheKey() {
        val key = SyncCrypto.newKey()
        val code = SyncKeyCode.format(key)
        assertTrue(code, code.matches(Regex("([0-9A-HJKMNP-TV-Z]{5}-)*[0-9A-HJKMNP-TV-Z]{1,5}")))
        assertArrayEquals(key, SyncKeyCode.parse(code))
        // Typed sloppily: lower case, spaces, O for 0 and l for 1.
        val sloppy = code.lowercase().replace("-", " ").replace('0', 'o').replace('1', 'l')
        assertArrayEquals(key, SyncKeyCode.parse(sloppy))
    }

    @Test fun aTypoIsCaught() {
        val code = SyncKeyCode.format(SyncCrypto.newKey())
        val wrong = code.replaceRange(0, 1, if (code[0] == 'A') "B" else "A")
        assertNull(SyncKeyCode.parse(wrong))
        assertNull(SyncKeyCode.parse(code.dropLast(3)))
        assertNull(SyncKeyCode.parse("not a code!"))
    }
}

class SyncIdentityTest {
    @Test fun aRestoredLibraryGetsANewIdButKeepsItsVersions() {
        val folder = MemoryFolder()
        val library = Library.inMemory()
        val sync = DriveSync(library, folder, SyncCrypto(SyncCrypto.newKey()))
        library.savePosition(1.0, "e")
        sync.sync()
        val id = sync.deviceId
        library.forgetSyncIdentity()
        assertTrue(sync.deviceId != id)
        assertTrue(library.knownVersions().isNotEmpty())
    }
}
