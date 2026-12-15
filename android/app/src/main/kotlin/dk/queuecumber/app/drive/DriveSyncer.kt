// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.drive

import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.core.storage.resetSync
import dk.queuecumber.core.sync.DriveAuthException
import dk.queuecumber.core.sync.DriveSync
import dk.queuecumber.core.sync.SyncCrypto
import dk.queuecumber.core.sync.SyncKeyCode
import dk.queuecumber.core.sync.SyncKeyException
import dk.queuecumber.core.sync.SyncRemovedException
import java.io.IOException
import java.time.Instant

/** Why Drive sync isn't working, for Profile. */
enum class DriveProblem {
    /** Google no longer gives the app access: turn sync on again. */
    SignIn,

    /** This phone hasn't got the key the data in Drive was made with. */
    Key,

    /** The data was removed from Drive (from another phone); sync is off. */
    Removed,

    /** No connection, or Drive didn't answer. Tried again later by itself. */
    Offline,

    /** Something else went wrong, such as a damaged file in Drive. Tried again later by itself. */
    Failed,
}

/** How turning sync on went. */
enum class DriveSetup { Ready, NeedsCode, BadCode, WrongCode, Failed }

/**
 * Drive sync on this phone: turning it on and off, the key, and each sync.
 * All blocking, one at a time; call from a worker or an IO thread.
 */
class DriveSyncer(private val app: QueuecumberApplication) {
    private val settings get() = app.settings
    private val drive get() = app.drive

    private fun engine(key: ByteArray) =
        DriveSync(app.library, drive.folder(), SyncCrypto(key), shareQueue = { settings.driveShareQueue })

    /** One sync, if it's on. Returns how many records came in, or null when it didn't run. */
    @Synchronized
    fun sync(now: Instant = Instant.now()): Int? {
        if (!settings.driveEnabled) return null
        val key = try {
            drive.loadKey()
        } catch (_: Exception) {
            return problem(DriveProblem.Offline)
        } ?: return problem(DriveProblem.Key)
        val sync = engine(key)
        return try {
            val result = sync.sync(now)
            settings.driveProblem = null
            settings.driveLastSync = now
            result.received
        } catch (_: SyncKeyException) {
            problem(DriveProblem.Key)
        } catch (_: SyncRemovedException) {
            sync.leave()
            settings.driveEnabled = false
            problem(DriveProblem.Removed)
        } catch (_: DriveAuthException) {
            problem(DriveProblem.SignIn)
        } catch (_: IOException) {
            problem(DriveProblem.Offline)
        } catch (_: Exception) {
            // Never let Drive take the refresh or the app down with it.
            problem(DriveProblem.Failed)
        }
    }

    private fun problem(problem: DriveProblem): Int? {
        settings.driveProblem = problem
        return null
    }

    /**
     * After Google gave access: uses the key this phone has (or that
     * Block Store brought from the old one), makes one if Drive has no data
     * yet, or asks for the code from another phone.
     */
    @Synchronized
    fun connect(): DriveSetup = try {
        val existing = drive.loadKey()
        val probe = DriveSync(app.library, drive.folder(), SyncCrypto(existing ?: SyncCrypto.newKey()))
        when {
            !probe.folderInUse() -> start(existing ?: SyncCrypto.newKey().also(drive::saveKey))
            existing != null && probe.keyFits() -> start(existing)
            else -> DriveSetup.NeedsCode
        }
    } catch (_: Exception) {
        DriveSetup.Failed
    }

    /** The code from another phone, typed in when Block Store didn't bring the key. */
    @Synchronized
    fun useCode(code: String): DriveSetup {
        val key = SyncKeyCode.parse(code) ?: return DriveSetup.BadCode
        return try {
            if (!DriveSync(app.library, drive.folder(), SyncCrypto(key)).keyFits()) return DriveSetup.WrongCode
            drive.saveKey(key)
            start(key)
        } catch (_: Exception) {
            DriveSetup.Failed
        }
    }

    private fun start(key: ByteArray): DriveSetup {
        // Everything here is sent, dated by when it happened, so newer data
        // from the other phones still wins.
        app.library.resetSync()
        settings.driveEnabled = true
        settings.driveProblem = null
        sync()
        return DriveSetup.Ready
    }

    /** Turns sync off on this phone; Drive's data and the key stay, for turning it on again. */
    fun turnOff() {
        settings.driveEnabled = false
        settings.driveProblem = null
    }

    /** Turning Up Next sharing on joins the queue the others share. */
    @Synchronized
    fun shareQueue(on: Boolean) {
        settings.driveShareQueue = on
        if (!on || !settings.driveEnabled) return
        val key = runCatching { drive.loadKey() }.getOrNull() ?: return
        engine(key).joinSharedQueue()
    }

    /** The key as a code to type on another phone, when sync is on. */
    fun keyCode(): String? = runCatching { drive.loadKey() }.getOrNull()?.let(SyncKeyCode::format)

    /**
     * Deletes the app's data in Drive and the key, and turns sync off here;
     * the other phones turn it off at their next sync. What's on each phone stays.
     */
    @Synchronized
    fun removeEverything(): Boolean = try {
        DriveSync(app.library, drive.folder(), SyncCrypto(SyncCrypto.newKey())).removeEverything()
        runCatching { drive.deleteKey() }
        settings.driveEnabled = false
        settings.driveProblem = null
        settings.driveLastSync = null
        true
    } catch (_: Exception) {
        false
    }
}
