// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.drive

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.sync.DriveSync
import dk.queuecumber.core.sync.RemoteFile
import dk.queuecumber.core.sync.RemoteFolder
import dk.queuecumber.core.sync.SyncCrypto
import dk.queuecumber.core.sync.SyncKeyCode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Google's side, played on the device: a folder in memory and a key slot. */
class FakeDriveConnection : DriveConnection {
    private val files = LinkedHashMap<String, Pair<String, ByteArray>>()
    private var next = 0

    @Volatile var key: ByteArray? = null
    @Volatile var revoked = false

    val folder = object : RemoteFolder {
        override fun list() = synchronized(files) { files.map { (id, file) -> RemoteFile(id, file.first) } }
        override fun read(file: RemoteFile) = synchronized(files) { files.getValue(file.id).second }
        override fun create(name: String, bytes: ByteArray) = synchronized(files) {
            RemoteFile("f${next++}", name).also { files[it.id] = name to bytes }
        }
        override fun delete(file: RemoteFile) {
            synchronized(files) { files.remove(file.id) }
        }
    }

    fun names() = folder.list().map { it.name }

    override suspend fun authorize() = Authorization.Granted
    override suspend fun authorized(data: Intent?) = true
    override suspend fun revoke() {
        revoked = true
    }
    override fun folder(): RemoteFolder = folder
    override fun loadKey() = key
    override fun saveKey(key: ByteArray) {
        this.key = key
    }
    override fun deleteKey() {
        key = null
    }
    override fun keyFollowsToNewPhone() = true
}

/** Drive sync on Profile: turning it on, joining another phone's data with its code, and removing it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DriveSyncScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as QueuecumberApplication
    private val drive = FakeDriveConnection()
    private val episode = "drive-" + UUID.randomUUID().toString().take(8)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun start() {
        // Syncs and refreshes the last test left queued would run against this test's Drive.
        WorkManager.getInstance(context).run {
            cancelUniqueWork(Background.SYNC_DRIVE).result.get()
            cancelUniqueWork(Background.REFRESH_NOW).result.get()
        }
        app.drive = drive
        // Through the model, so what Profile shows is off too, not left over from the last test.
        onMain { app.model.turnOffDrive() }
    }

    /**
     * Until turning it on has finished: the setting alone isn't enough, since
     * it's saved before the first sync has sent anything.
     */
    private fun waitForSyncOn() =
        waitUntil(timeoutMillis = 30_000, message = "sync on") { app.model.driveStep == null && app.model.drive.enabled }

    private fun openDriveSection() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.onNodeWithTag("tab:Profile").performClick()
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("setting:drive"))
    }

    @After fun stop() {
        scenario.close()
        onMain { app.model.turnOffDrive() }
    }

    @Test fun theFirstPhoneMakesAKeyAndSends() {
        app.library.savePosition(30.0, episode)
        openDriveSection()
        compose.onNodeWithTag("setting:drive").performClick()
        waitForSyncOn()
        val key = drive.key!!
        assertTrue(drive.names().toString(), drive.names().any { it.startsWith("k-") } && drive.names().any { it.startsWith("c-") })

        // What it sent opens on another phone with the same key.
        val other = Library.inMemory()
        DriveSync(other, drive.folder, SyncCrypto(key)).sync()
        assertEquals(30.0, other.playState(episode)!!.position, 0.0)

        // The key, as a code for a phone that didn't get it with its backup.
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("driveShowCode"))
        compose.onNodeWithTag("driveShowCode").performClick()
        compose.waitUntilAtLeastOneExists(hasText(SyncKeyCode.format(key)), 5_000)
    }

    @Test fun aSecondPhoneJoinsWithTheCode() {
        // Another phone synced first, with its own key.
        val key = SyncCrypto.newKey()
        val other = Library.inMemory()
        other.savePosition(75.0, episode)
        DriveSync(other, drive.folder, SyncCrypto(key)).sync()

        openDriveSection()
        compose.onNodeWithTag("setting:drive").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("driveCode"), 10_000)
        compose.onNodeWithTag("driveCode").performTextInput("ABCDE")
        compose.onNodeWithTag("driveCodeOk").performClick()
        compose.waitUntilAtLeastOneExists(hasText(context.getString(R.string.drive_code_bad)), 5_000)
        assertTrue(!app.settings.driveEnabled)

        compose.onNodeWithTag("driveCode").performTextReplacement(SyncKeyCode.format(key).lowercase())
        compose.onNodeWithTag("driveCodeOk").performClick()
        waitForSyncOn()
        assertEquals(75.0, app.library.playState(episode)!!.position, 0.0)
        assertTrue(drive.key!!.contentEquals(key))
    }

    @Test fun removingTheDataEmptiesTheFolderAndTurnsSyncOff() {
        openDriveSection()
        compose.onNodeWithTag("setting:drive").performClick()
        waitForSyncOn()
        compose.onNodeWithTag("list").performScrollToNode(hasTestTag("driveRemove"))
        compose.onNodeWithTag("driveRemove").performClick()
        compose.onNodeWithText(context.getString(R.string.drive_remove_title)).assertExists()
        compose.onNodeWithTag("driveRemoveConfirm").performClick()
        waitUntil(timeoutMillis = 30_000, message = "sync off") { !app.model.drive.enabled && drive.revoked }
        assertTrue(drive.names().toString(), drive.names().isEmpty())
        assertNull(drive.key)
    }
}
