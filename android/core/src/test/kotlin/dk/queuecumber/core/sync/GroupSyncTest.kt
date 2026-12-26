// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.obj
import dk.queuecumber.core.storage.AudioRoute
import dk.queuecumber.core.storage.DeviceKind
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.storage.QueueOrigin
import dk.queuecumber.core.storage.SyncPayload
import dk.queuecumber.core.storage.SyncRecordType
import dk.queuecumber.core.storage.SyncedQueueEntry
import dk.queuecumber.core.storage.SyncedSetting
import dk.queuecumber.core.storage.SyncedShow
import dk.queuecumber.core.storage.SyncedTopic
import dk.queuecumber.core.storage.applyRemote
import dk.queuecumber.core.storage.confirmedTopicNames
import dk.queuecumber.core.storage.heardTopics
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.storage.applyIfNewer
import dk.queuecumber.core.storage.listeningEvents
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.queueEverythingForSync
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.keepSharingQueue
import dk.queuecumber.core.storage.resetSync
import dk.queuecumber.core.storage.resetSyncToJoin
import dk.queuecumber.core.storage.setSharesQueue
import dk.queuecumber.core.storage.sharesQueue
import dk.queuecumber.core.storage.forgetSyncIdentity
import dk.queuecumber.core.storage.knownVersions
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.setQueue
import dk.queuecumber.core.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** A group's folder in memory, with the server's rules: a file never changes, and only a marker starts a group. */
class MemoryFolder : RemoteFolder {
    val files = LinkedHashMap<String, ByteArray>()
    var lists = 0

    override fun list(): List<String> {
        lists++
        return files.keys.toList()
    }
    override fun read(name: String) = files[name] ?: throw RemoteFileMissingException(name)
    override fun create(name: String, bytes: ByteArray) {
        if (files.isEmpty() && !name.startsWith("k-")) throw SyncRemovedException()
        val existing = files[name]
        if (existing != null && !existing.contentEquals(bytes)) throw IOException("$name exists")
        files[name] = bytes
    }
    override fun delete(name: String) {
        files.remove(name)
    }
    override fun deleteEverything() = files.clear()

    fun names() = files.keys.toList()
}

class GroupSyncTest {
    private val folder = MemoryFolder()
    private val key = SyncSecret.random().encryptionKey

    private fun device(compactAfter: Int = 100, sharing: Boolean = true): Pair<Library, GroupSync> {
        val library = Library.inMemory()
        // As if it was chosen long ago, so there's nothing about it to send.
        if (sharing) library.applyRemote(SyncPayload.Setting(SyncedSetting(SyncedSetting.SHARE_QUEUE, true)), Instant.EPOCH)
        return library to GroupSync(library, folder, SyncCrypto(key), compactAfter)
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
        assertEquals(GroupSync.Result(0, 0), syncB.sync())
        assertEquals(GroupSync.Result(0, 0), syncA.sync())
    }

    @Test fun confirmedTopicsReachTheOtherDevice() {
        val (a, syncA) = device(sharing = false)
        val (b, syncB) = device(sharing = false)
        val topic = SyncedTopic(Keys.topicId("Lighthouses"), "Lighthouses")
        a.applyRemote(SyncPayload.Topic(topic), Instant.now())
        a.queueEverythingForSync()
        assertEquals(1, syncA.sync().sent)
        assertEquals(1, syncB.sync().received)
        assertEquals(listOf("Lighthouses"), b.confirmedTopicNames())
        assertEquals(listOf(true), b.heardTopics().map { it.isConfirmed })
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
        b.resetSync()
        syncB.sync()
        assertEquals(1.0, b.playState("e")!!.position, 0.0)
    }

    /** The shared cases (shared-tests/sync), which iOS's tests run too. */
    @Test fun sharingUpNextIsOneSettingForAllDevices() {
        for (case in Shared.json("sync/share-queue.json").obj.getValue("cases").arr.map { it.obj }) {
            folder.files.clear()
            val devices = HashMap<String, Pair<Library, GroupSync>>()
            case.getValue("steps").arr.map { it.obj }.forEachIndexed { index, step ->
                val (library, sync) = devices.getOrPut(step.str("on")!!) {
                    device(case["compactAfter"]?.jsonPrimitive?.int ?: 100, sharing = false)
                }
                val message = "${case.str("name")}, step ${index + 1}"
                fun episodes(key: String) = step.getValue(key).arr.map { it.jsonPrimitive.content }
                tick()
                when (val action = step.str("do")) {
                    "queue" -> library.setQueue(episodes("episodes"))
                    "share" -> library.setSharesQueue(step.getValue("value").jsonPrimitive.boolean)
                    "hadItOn" -> library.keepSharingQueue()
                    "join" -> library.resetSyncToJoin()
                    "sync" -> sync.sync()
                    "expect" -> {
                        assertEquals(message, step.getValue("shares").jsonPrimitive.boolean, library.sharesQueue())
                        assertEquals(message, episodes("upNext"), library.queue().map { it.episodeKey })
                    }
                    else -> fail("Unknown step $action")
                }
            }
        }
    }

    @Test fun aGroupExistsOnceADeviceHasSynced() {
        val (_, syncA) = device()
        assertTrue(!syncA.groupExists())
        syncA.sync()
        assertTrue(syncA.groupExists())
    }

    @Test fun aStartWhoseAnswerWasLostIsPickedUp() {
        val (a, syncA) = device()
        a.savePosition(1.0, "e")
        val losing = object : RemoteFolder by folder {
            override fun create(name: String, bytes: ByteArray) {
                folder.create(name, bytes)
                throw IOException("no answer")
            }
        }
        try {
            GroupSync(a, losing, SyncCrypto(key)).sync()
            fail("Expected the lost answer to stop the sync")
        } catch (_: IOException) {
        }
        syncA.sync()
        assertEquals(1, folder.names().count { it.startsWith("k-") })
        assertEquals(1, folder.names().count { it.startsWith("c-") })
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
        // A writes its copy, but the server refuses the deletes...
        val refusing = object : RemoteFolder by folder {
            override fun delete(name: String) = throw IOException("refused")
        }
        GroupSync(a, refusing, SyncCrypto(key), compactAfter = 0).sync()
        assertTrue(folder.names().any { it.startsWith("s-") })
        // ...except one in the middle, which went through.
        folder.delete(folder.names().filter { it.startsWith("c-") }.sorted()[2])
        syncB.sync()
        for (round in 1..6) assertEquals("e$round", round.toDouble(), b.playState("e$round")!!.position, 0.0)
        // The next time the deletes go through, with no second copy.
        GroupSync(a, folder, SyncCrypto(key), compactAfter = 0).sync()
        assertEquals(listOf("k", "s"), folder.names().map { it.take(1) }.sorted())
    }

    @Test fun nothingIsBiggerThanTheServerTakes() {
        val (a, _) = device(sharing = false)
        val small = GroupSync(a, folder, SyncCrypto(key), compactAfter = 3, maxFileBytes = 2_000)
        repeat(60) { a.savePosition(it.toDouble(), "episode-$it") }
        small.sync()
        assertTrue(folder.names().toString(), folder.names().count { it.startsWith("s-") } > 1)
        assertTrue(folder.names().none { it.startsWith("c-") })
        assertTrue(folder.files.values.all { it.size <= 2_000 })
        val (b, syncB) = device(sharing = false)
        assertEquals(60, syncB.sync().received)
        assertEquals(59.0, b.playState("episode-59")!!.position, 0.0)
    }

    @Test fun aCopyThatIsntCompleteIsLeftAloneAndWrittenAgain() {
        val (a, _) = device(sharing = false)
        repeat(60) { a.savePosition(it.toDouble(), "episode-$it") }
        var room = 1
        val failing = object : RemoteFolder by folder {
            override fun create(name: String, bytes: ByteArray) {
                if (name.startsWith("s-") && room-- == 0) throw IOException("connection lost")
                folder.create(name, bytes)
            }
        }
        try {
            GroupSync(a, failing, SyncCrypto(key), compactAfter = 3, maxFileBytes = 2_000).sync()
            fail("Expected the lost connection to stop the sync")
        } catch (_: IOException) {
        }
        assertEquals(1, folder.names().count { it.startsWith("s-") })
        val (b, syncB) = device(sharing = false)
        assertEquals("read from the change files", 60, syncB.sync().received)
        assertEquals(59.0, b.playState("episode-59")!!.position, 0.0)

        GroupSync(a, folder, SyncCrypto(key), compactAfter = 3, maxFileBytes = 2_000).sync()
        assertTrue(folder.names().none { it.startsWith("c-") })
        val (_, syncC) = device(sharing = false)
        assertEquals(60, syncC.sync().received)
    }

    @Test fun aSyncAsksForTheListOnce() {
        val (a, syncA) = device(compactAfter = 0)
        a.savePosition(1.0, "e")
        syncA.sync()
        assertEquals(1, folder.lists)
        assertTrue(folder.names().any { it.startsWith("s-") })
    }

    @Test fun aFileTidiedAwayMeanwhileIsLookedForAgain() {
        val (a, syncA) = device()
        repeat(3) {
            a.savePosition(it.toDouble(), "e$it")
            syncA.sync()
        }
        var compacted = false
        val racing = object : RemoteFolder by folder {
            override fun read(name: String): ByteArray {
                if (name.startsWith("c-") && !compacted) {
                    compacted = true
                    GroupSync(a, folder, SyncCrypto(key), compactAfter = 0).sync()
                }
                return folder.read(name)
            }
        }
        val b = Library.inMemory()
        GroupSync(b, racing, SyncCrypto(key)).sync()
        assertTrue(compacted)
        assertEquals(2.0, b.playState("e2")!!.position, 0.0)
    }

    @Test fun aFileUnderAnothersNameIsRefused() {
        val (a, syncA) = device()
        a.savePosition(1.0, "e")
        syncA.sync()
        val name = folder.names().single { it.startsWith("c-") }
        folder.files[name.replace("000000000001", "000000000002")] = folder.files.getValue(name)
        val (_, syncB) = device()
        try {
            syncB.sync()
            fail("Expected the copied file to be noticed")
        } catch (_: SyncKeyException) {
        }
    }

    @Test fun anotherKeyStopsTheSync() {
        val (a, syncA) = device()
        a.savePosition(1.0, "e")
        syncA.sync()
        val other = GroupSync(Library.inMemory(), folder, SyncCrypto(SyncSecret.random().encryptionKey))
        try {
            other.sync()
            fail("Expected the wrong key to be noticed")
        } catch (_: SyncKeyException) {
        }
    }
}

class SyncCodecTest {
    /** The shared change file (shared-tests/sync), which iOS's tests read too. */
    @Test fun aChangeFileIsTheSameOnEveryPlatform() {
        val at = Instant::parse
        val expected = listOf(
            SyncRecord(
                SyncRecordType.Podcast, "p1", at("2026-12-15T10:15:30.123Z"),
                SyncPayload.Show(
                    SyncedShow(
                        "p1", "https://example.com/feed.xml", "Æble & pære", at("2026-12-01T08:00:00Z"), at("2026-12-14T09:30:00.500Z"),
                        DownloadPolicy.Always, alwaysMaxEpisodes = 5, playbackSpeed = 1.25,
                    ),
                ),
            ),
            SyncRecord(
                SyncRecordType.PlayState, "e1", at("2026-12-15T10:16:00Z"),
                SyncPayload.Played(PlayState("e1", 12.5, at("2026-12-15T10:15:59.999Z"), at("2026-12-15T10:16:00Z"))),
            ),
            SyncRecord(
                SyncRecordType.ListeningEvent, "A1", at("2026-12-15T10:17:00.007Z"),
                SyncPayload.Event(
                    ListeningEvent(
                        id = "A1", episodeKey = "e1", podcastKey = "p1", kind = ListeningEventKind.Finished, at = at("2026-12-15T10:17:00.007Z"),
                        position = 3000.0, duration = 3100.0, source = ListeningSource.UpNext, queuePosition = 2, queueReason = "explore",
                        speed = 1.5, route = AudioRoute.Bluetooth, device = DeviceKind.Phone, timeZone = "Europe/Copenhagen",
                        heard = 2900.5, skippedForward = 30.0,
                    ),
                ),
            ),
            SyncRecord(
                SyncRecordType.SharedQueue, "queue", at("2026-12-15T10:18:00Z"),
                SyncPayload.Queue(listOf(SyncedQueueEntry("e2", QueueOrigin.Manual, pinned = true), SyncedQueueEntry("e3"))),
            ),
            SyncRecord(
                SyncRecordType.ConfirmedTopic, Keys.topicId("Lighthouses"), at("2026-12-15T10:18:30Z"),
                SyncPayload.Topic(SyncedTopic(Keys.topicId("Lighthouses"), "Lighthouses")),
            ),
            SyncRecord(
                SyncRecordType.Setting, "shareQueue", at("2026-12-15T10:18:45Z"),
                SyncPayload.Setting(SyncedSetting("shareQueue", isOn = true)),
            ),
            SyncRecord(SyncRecordType.PlayState, "gone", at("2026-12-15T10:19:00Z"), null),
        )
        val file = Shared.json("sync/changes.json")
        assertEquals(expected, SyncCodec.decode(file.toString().toByteArray()))
        assertEquals(file, Json.parseToJsonElement(SyncCodec.encode(expected).toString(Charsets.UTF_8)))
    }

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
            SyncRecord(SyncRecordType.ConfirmedTopic, "t1", at, SyncPayload.Topic(SyncedTopic("t1", "Lighthouses"))),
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
    private val crypto = SyncCrypto(SyncSecret.random().encryptionKey)

    @Test fun opensWhatItSealed() {
        assertArrayEquals("hello".toByteArray(), crypto.open(crypto.seal("hello".toByteArray(), "name"), "name"))
    }

    @Test fun aChangedOrRenamedFileIsRefused() {
        val sealed = crypto.seal("hello".toByteArray(), "name")
        val changed = sealed.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }
        for ((bytes, name) in listOf(changed to "name", sealed to "other")) {
            try {
                crypto.open(bytes, name)
                fail("Expected the file to be refused")
            } catch (_: javax.crypto.AEADBadTagException) {
            }
        }
    }
}

/** The shared key data (shared-tests/sync), for the apps on every platform. */
class SyncSecretTest {
    private val cases = Shared.json("sync/keys.json").obj.getValue("keys").arr.map { it.obj }

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun everyPlatformDerivesTheSameKeys() {
        for (case in cases) {
            val secret = SyncSecret(hex(case.str("secret")!!))
            assertArrayEquals(hex(case.str("encryptionKey")!!), secret.encryptionKey)
            assertEquals(case.str("accessToken"), secret.accessToken)
            assertEquals(case.str("code"), secret.code)
            assertEquals(case.str("qr"), secret.qrText)
            val file = case.getValue("file").obj
            val plain = SyncCrypto(secret.encryptionKey).open(hex(file.str("sealed")!!), file.str("name")!!)
            assertEquals(file.str("plain"), plain.toString(Charsets.UTF_8))
        }
    }

    @Test fun aCodeLooksTheSameWhileTypedOnEveryPlatform() {
        for (case in Shared.json("sync/typing.json").obj.getValue("cases").arr.map { it.obj }) {
            val typed = case.str("typed")!!
            val shown = SyncSecret.grouped(typed.replace("|", ""))
            // The cursor stays after the character it was after.
            val cursor = SyncSecret.grouped(typed.substringBefore("|")).length
            assertEquals(case.str("shown"), shown.replaceRange(cursor, cursor, "|"))
            assertEquals(shown, SyncSecret.grouped(shown))
        }
        for (case in Shared.json("sync/typing.json").obj.getValue("deletes").arr.map { it.obj }) {
            val (before, after) = case.str("from")!!.split("|")
            // The dashes aren't in the field's text, so delete always meets a character.
            val left = SyncSecret.ungrouped(before).dropLast(1)
            val cursor = SyncSecret.grouped(left).length
            assertEquals(case.str("to"), SyncSecret.grouped(left + after).replaceRange(cursor, cursor, "|"))
        }
    }

    @Test fun aCodeTypedOrScannedGivesBackTheSecret() {
        val secret = SyncSecret.random()
        assertEquals(secret, SyncSecret.parse(secret.code))
        assertEquals(secret, SyncSecret.parse(secret.qrText))
        // Typed sloppily: lower case, spaces, O for 0 and l for 1.
        assertEquals(secret, SyncSecret.parse(secret.code.lowercase().replace("-", " ").replace('0', 'o').replace('1', 'l')))
    }

    @Test fun anythingElseIsNoCode() {
        val code = SyncSecret.random().code
        assertNull(SyncSecret.parse(code.replaceRange(0, 1, if (code[0] == 'A') "B" else "A")))
        assertNull(SyncSecret.parse(code.dropLast(3)))
        assertNull(SyncSecret.parse("not a code!"))
        assertNull(SyncSecret.parse("https://example.com/"))
        assertNull("a later version", SyncSecret.parse("QCSYNC2:" + code.replace("-", "")))
    }

    @Test fun theSecretStaysOutOfLogs() {
        val secret = SyncSecret.random()
        assertTrue(secret.code !in secret.toString())
    }
}

class SyncIdentityTest {
    @Test fun aRestoredLibraryGetsANewIdButKeepsItsVersions() {
        val folder = MemoryFolder()
        val library = Library.inMemory()
        val sync = GroupSync(library, folder, SyncCrypto(SyncSecret.random().encryptionKey))
        library.savePosition(1.0, "e")
        sync.sync()
        val id = sync.deviceId
        library.forgetSyncIdentity()
        assertTrue(sync.deviceId != id)
        assertTrue(library.knownVersions().isNotEmpty())
    }
}
