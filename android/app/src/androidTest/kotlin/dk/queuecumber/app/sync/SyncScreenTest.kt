// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.sync

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import dk.queuecumber.app.background.Background
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.playback.onMain
import dk.queuecumber.app.playback.waitUntil
import dk.queuecumber.app.ui.FailureReport
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.setSharesQueue
import dk.queuecumber.core.storage.sharesQueue
import dk.queuecumber.core.sync.GroupSync
import dk.queuecumber.core.sync.RemoteFileMissingException
import dk.queuecumber.core.sync.RemoteFolder
import dk.queuecumber.core.sync.SyncCrypto
import dk.queuecumber.core.sync.SyncRemovedException
import dk.queuecumber.core.sync.SyncSecret
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The server's side, played on the device: one folder per group, in memory. */
class FakeSyncServer {
    private val groups = HashMap<String, LinkedHashMap<String, ByteArray>>()

    @Volatile var reachable = true

    fun folder(secret: SyncSecret) = object : RemoteFolder {
        private fun <T> files(body: (LinkedHashMap<String, ByteArray>?) -> T): T = synchronized(groups) {
            if (!reachable) throw IOException("no connection")
            body(groups[secret.accessToken])
        }

        override fun list() = files { it?.keys?.toList().orEmpty() }
        override fun read(name: String) = files { it?.get(name) } ?: throw RemoteFileMissingException(name)
        override fun create(name: String, bytes: ByteArray) = files { files ->
            if (files == null && !name.startsWith("k-")) throw SyncRemovedException()
            groups.getOrPut(secret.accessToken) { LinkedHashMap() }[name] = bytes
        }
        override fun delete(name: String) {
            files { it?.remove(name) }
        }
        override fun deleteEverything() {
            files { groups.remove(secret.accessToken) }
        }
    }

    fun sync(library: Library, secret: SyncSecret) = GroupSync(library, folder(secret), SyncCrypto(secret.encryptionKey)).sync()
}

class MemorySecretStore : SecretStore {
    @Volatile var secret: SyncSecret? = null
    override fun load() = secret
    override fun save(secret: SyncSecret) {
        this.secret = secret
    }
    override fun delete() {
        secret = null
    }
}

/** Sync on Profile: starting it, joining another device with its code, and stopping again. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SyncScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val report = FailureReport(compose)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val server = FakeSyncServer()
    private val secrets = MemorySecretStore()
    private val messages = ConcurrentHashMap<String, ByteArray>()
    private val episode = "sync-" + UUID.randomUUID().toString().take(8)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun start() {
        // Syncs and refreshes the last test left queued would run against this test's server.
        WorkManager.getInstance(context).run {
            cancelUniqueWork(Background.SYNC_GROUP).result.get()
            cancelUniqueWork(Background.REFRESH_NOW).result.get()
        }
        app.syncer = GroupSyncer(app.library, app.settings, secrets, { id, message -> messages[id] = message }, server::folder)
        turnOff()
    }

    @After fun stop() {
        scenario?.close()
        turnOff()
    }

    /** Through the model, so what Profile shows is off too, not left over from the last test. */
    private fun turnOff() {
        // Something to forget, so there's a sign that leaving is done and won't undo what the test does next.
        secrets.secret = SyncSecret.random()
        onMain { app.model.leaveSync() }
        waitUntil(message = "sync off") { secrets.secret == null && !app.model.sync.enabled }
    }

    /**
     * Until turning it on has finished: the setting alone isn't enough, since
     * it's saved before the first sync has sent anything.
     */
    private fun waitForSyncOn() =
        waitUntil(timeoutMillis = 30_000, message = "sync on") { app.model.syncStep == null && app.model.sync.enabled }

    private fun openProfile() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithTag("tab:Profile").performClick()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
    }

    @Test fun theFirstDeviceStartsAGroupAndShowsItsCode() {
        app.library.savePosition(30.0, episode)
        openProfile()
        tap("syncStart")
        waitForSyncOn()

        // What it sent opens on another device with the same secret.
        val secret = secrets.secret!!
        val other = Library.inMemory()
        server.sync(other, secret)
        assertEquals(30.0, other.playState(episode)!!.position, 0.0)

        tap("syncConnect")
        compose.waitUntilAtLeastOneExists(hasText(secret.code), 5_000)
        compose.onNodeWithContentDescription(context.getString(R.string.sync_qr)).assertExists()
    }

    /** As when Android switches to the dark theme, or its System UI restarts. */
    @Test fun theCodeStaysOnScreenWhenAndroidMakesTheScreenAnew() {
        openProfile()
        tap("syncStart")
        waitForSyncOn()
        tap("syncConnect")
        compose.waitUntilAtLeastOneExists(hasTestTag("syncSecret"), 5_000)
        scenario!!.recreate()
        compose.waitUntilAtLeastOneExists(hasTestTag("syncSecret"), 5_000)
    }

    // PROBE-BEGIN
    @Test fun probeSystemUiCrash() {
        fun shell(c: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(c),
        ).use { String(it.readBytes()).trim() }
        fun log(m: String) = android.util.Log.i("UITREE", "PROBE $m")
        openProfile()
        tap("syncStart")
        waitForSyncOn()
        tap("syncConnect")
        compose.waitUntilAtLeastOneExists(hasTestTag("syncSecret"), 5_000)
        log("jank=" + shell("device_config get interaction_jank_monitor enabled") + " pid=" + shell("pidof com.android.systemui"))
        log(shell("am crash com.android.systemui"))
        repeat(25) {
            var id = 0
            var conf = ""
            runCatching { scenario!!.onActivity { a -> id = System.identityHashCode(a); conf = a.resources.configuration.toString() } }
            val there = runCatching { compose.onAllNodes(hasTestTag("syncSecret")).fetchSemanticsNodes().size }.getOrDefault(-1)
            log("$it activity=$id dialog=$there systemui=" + shell("pidof com.android.systemui") + " " + conf.takeLast(60))
            Thread.sleep(1_000)
        }
    }
    // PROBE-END

    /** The key and code are from shared-tests/sync/pairing.json; the camera itself needs a real phone. */
    @Test fun anAppleTvIsLetInWithTheCodeItShows() {
        val code = "QCPAIR1:5ENA2Z419193K62SDDB9SMXQT96VMHHFMB2B0HNY1QT27VP2VYDMRQEXN3QHP3ZSE1Y389YNKTH8FB6149FT77MQ8ASDEJMQDND63BJ12C"
        assertTrue("not in a group itself", !app.syncer.letIn(code))
        openProfile()
        tap("syncStart")
        waitForSyncOn()
        tap("syncConnect")
        compose.waitUntilAtLeastOneExists(hasTestTag("syncScanTv"), 5_000)
        assertTrue("another kind of code", !app.syncer.letIn(secrets.secret!!.qrText))
        assertTrue(messages.isEmpty())
        assertTrue(app.syncer.letIn(code))
        assertEquals(setOf("ccae3b40d844d7f456fe9f3169e6be0f17e2f52cd6d4ff8f9ab1f5515dfc891f"), messages.keys.toSet())
    }

    @Test fun anotherDeviceJoinsWithTheCode() {
        val secret = SyncSecret.random()
        val other = Library.inMemory()
        other.savePosition(75.0, episode)
        server.sync(other, secret)

        openProfile()
        tap("syncJoin")
        compose.waitUntilAtLeastOneExists(hasTestTag("syncCode"), 10_000)
        compose.onNodeWithTag("syncCode").performTextInput("abcdefg")
        compose.onNodeWithTag("syncCodeOk").performClick()
        compose.waitUntilAtLeastOneExists(hasText(context.getString(R.string.sync_code_bad)), 5_000)

        // What was typed is still there to correct, with the dash put in.
        compose.onNodeWithTag("syncCode").assertTextContains("ABCDE-FG")

        // A whole code, but nobody syncs with it.
        compose.onNodeWithTag("syncCode").performTextReplacement(SyncSecret.random().code)
        compose.onNodeWithTag("syncCodeOk").performClick()
        compose.waitUntilAtLeastOneExists(hasText(context.getString(R.string.sync_code_no_group)), 5_000)
        assertTrue(!app.settings.syncEnabled)

        compose.onNodeWithTag("syncCode").performTextReplacement(secret.code.lowercase())
        compose.onNodeWithTag("syncCodeOk").performClick()
        waitForSyncOn()
        assertEquals(75.0, app.library.playState(episode)!!.position, 0.0)
        assertEquals(secret, secrets.secret)
    }

    /** What it does to the queues is in the core's tests (shared-tests/sync/share-queue.json). */
    @Test fun sharingUpNextIsSwitchedOnEveryDevice() {
        app.library.setSharesQueue(false)
        openProfile()
        tap("syncStart")
        waitForSyncOn()
        val secret = secrets.secret!!
        val other = Library.inMemory()

        tap("setting:syncShareQueue")
        waitUntil(timeoutMillis = 30_000, message = "sharing sent to the other device") {
            server.sync(other, secret)
            other.sharesQueue()
        }

        other.setSharesQueue(false)
        server.sync(other, secret)
        app.syncer.sync()
        onMain { app.model.reload() }
        waitUntil(message = "sharing off here too") { !app.model.snapshot.sharesQueue }
    }

    @Test fun deletingTheDataStopsEveryDevice() {
        openProfile()
        tap("syncStart")
        waitForSyncOn()
        val secret = secrets.secret!!
        val other = Library.inMemory()
        server.sync(other, secret)

        tap("syncRemove")
        compose.onNodeWithTag("syncRemoveConfirm").performClick()
        waitUntil(timeoutMillis = 30_000, message = "sync off") { !app.model.sync.enabled }
        assertNull(secrets.secret)
        assertTrue(server.folder(secret).list().isEmpty())
        try {
            server.sync(other, secret)
            fail("Expected the other device to notice")
        } catch (_: SyncRemovedException) {
        }
    }

    @Test fun leavingKeepsTheOthersSyncing() {
        openProfile()
        tap("syncStart")
        waitForSyncOn()
        val secret = secrets.secret!!
        tap("syncLeave")
        compose.onNodeWithTag("syncLeaveConfirm").performClick()
        waitUntil(timeoutMillis = 30_000, message = "sync off") { !app.model.sync.enabled }
        assertNull(secrets.secret)
        assertTrue(server.folder(secret).list().isNotEmpty())
    }

    @Test fun aStartWithoutConnectionTurnsNothingOnAndCanBeTriedAgain() {
        server.reachable = false
        assertEquals(SyncSetup.Failed, app.syncer.start())
        assertTrue(!app.settings.syncEnabled)
        assertNull(app.syncer.secret())
        server.reachable = true
        assertEquals(SyncSetup.Ready, app.syncer.start())
        assertTrue(server.folder(secrets.secret!!).list().isNotEmpty())
    }

    @Test fun aLostConnectionIsShownAndTriedAgain() {
        app.syncer.start()
        server.reachable = false
        assertNull(app.syncer.sync())
        assertEquals(SyncProblem.Offline, app.settings.syncProblem)
        assertTrue(app.settings.syncEnabled)
        server.reachable = true
        assertNotNull(app.syncer.sync())
        assertNull(app.settings.syncProblem)
    }

    @Test fun aDeviceWhoseGroupIsGoneTurnsSyncOff() {
        app.syncer.start()
        server.folder(secrets.secret!!).deleteEverything()
        assertNull(app.syncer.sync())
        assertEquals(SyncProblem.Removed, app.settings.syncProblem)
        assertTrue(!app.settings.syncEnabled)
        assertNull(secrets.secret)
    }

    @Test fun aRestoredPhoneAsksToBeConnectedAgain() {
        app.syncer.start()
        // The backup brings the settings, never the secret.
        secrets.secret = null
        assertNull(app.syncer.sync())
        assertEquals(SyncProblem.Disconnected, app.settings.syncProblem)
        assertTrue(!app.settings.syncEnabled)
    }
}
