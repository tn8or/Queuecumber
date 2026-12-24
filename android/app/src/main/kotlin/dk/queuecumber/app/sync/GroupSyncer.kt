// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.sync

import dk.queuecumber.app.settings.Settings
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.forgetSyncIdentity
import dk.queuecumber.core.storage.resetSync
import dk.queuecumber.core.sync.DeviceInvitation
import dk.queuecumber.core.sync.GroupSync
import dk.queuecumber.core.sync.PairingServer
import dk.queuecumber.core.sync.RemoteFolder
import dk.queuecumber.core.sync.SyncCrypto
import dk.queuecumber.core.sync.SyncFullException
import dk.queuecumber.core.sync.SyncRemovedException
import dk.queuecumber.core.sync.SyncSecret
import java.io.IOException
import java.time.Instant

/** Why sync isn't working, for Profile. */
enum class SyncProblem {
    /** This phone hasn't got the group's secret (it was restored from a backup); sync is off. */
    Disconnected,

    /** The group's data was deleted, from another device or because nobody used it; sync is off. */
    Removed,

    /** The server holds no more for this group. */
    Full,

    /** No connection, or the server didn't answer. Tried again later by itself. */
    Offline,

    /** Something else went wrong, such as a damaged file. Tried again later by itself. */
    Failed,
}

/** How turning sync on went. */
enum class SyncSetup { Ready, BadCode, NoGroup, Failed }

/**
 * Sync on this device: starting a group, joining one, leaving it, and each
 * sync. All blocking, one at a time; call from a worker or an IO thread.
 */
class GroupSyncer(
    private val library: Library,
    private val settings: Settings,
    private val secrets: SecretStore,
    private val pairings: PairingServer,
    private val folder: (SyncSecret) -> RemoteFolder,
) {
    private fun engine(secret: SyncSecret) =
        GroupSync(library, folder(secret), SyncCrypto(secret.encryptionKey), shareQueue = { settings.syncShareQueue })

    /** One sync, if it's on. Returns how many records came in, or null when it didn't run. */
    @Synchronized
    fun sync(now: Instant = Instant.now()): Int? {
        if (!settings.syncEnabled) return null
        return try {
            val secret = secrets.load() ?: return stop(SyncProblem.Disconnected)
            val result = engine(secret).sync(now)
            settings.syncProblem = null
            settings.syncLast = now
            result.received
        } catch (_: SyncRemovedException) {
            stop(SyncProblem.Removed)
        } catch (_: SyncFullException) {
            problem(SyncProblem.Full)
        } catch (_: IOException) {
            problem(SyncProblem.Offline)
        } catch (_: Exception) {
            // Never let sync take the refresh or the app down with it.
            problem(SyncProblem.Failed)
        }
    }

    private fun problem(problem: SyncProblem): Int? {
        settings.syncProblem = problem
        return null
    }

    private fun stop(problem: SyncProblem): Int? {
        leave()
        return problem(problem)
    }

    /** Starts a group with this device in it. */
    @Synchronized
    fun start(): SyncSetup = try {
        // One is left only when an earlier try failed half-way: go on with that group.
        val secret = secrets.load() ?: SyncSecret.random().also(secrets::save)
        library.resetSync()
        // Only on once the server has the group, so the code never points at nothing.
        engine(secret).sync()
        turnedOn()
        settings.syncLast = Instant.now()
        SyncSetup.Ready
    } catch (_: Exception) {
        SyncSetup.Failed
    }

    /** Joins the group in a code from another device, scanned or typed. */
    @Synchronized
    fun join(code: String): SyncSetup {
        val secret = SyncSecret.parse(code) ?: return SyncSetup.BadCode
        return try {
            if (!engine(secret).groupExists()) return SyncSetup.NoGroup
            secrets.save(secret)
            // Everything here is sent, dated by when it happened, so newer
            // data from the other devices still wins.
            library.resetSync()
            turnedOn()
            sync()
            SyncSetup.Ready
        } catch (_: Exception) {
            SyncSetup.Failed
        }
    }

    private fun turnedOn() {
        settings.syncEnabled = true
        settings.syncProblem = null
        settings.syncLast = null
    }

    /** Takes this device out of the group. The others go on, and what's on this one stays. */
    @Synchronized
    fun leave() {
        settings.syncEnabled = false
        settings.syncProblem = null
        settings.syncLast = null
        runCatching { secrets.delete() }
        // A new id next time, so the server can't tell that two groups had the same device.
        library.forgetSyncIdentity()
        library.resetSync()
    }

    /** Turning Up Next sharing on joins the queue the others share. */
    @Synchronized
    fun shareQueue(on: Boolean) {
        settings.syncShareQueue = on
        if (!on || !settings.syncEnabled) return
        val secret = runCatching { secrets.load() }.getOrNull() ?: return
        engine(secret).joinSharedQueue()
    }

    /** What another device needs to join, when sync is on. */
    fun secret(): SyncSecret? = if (settings.syncEnabled) runCatching { secrets.load() }.getOrNull() else null

    /** Lets the Apple TV whose code was scanned into this group. Returns whether that worked. */
    fun letIn(code: String): Boolean = try {
        val secret = secret()
        val device = DeviceInvitation.parse(code)
        if (secret == null || device == null) false else {
            pairings.leave(device.id, device.seal(secret))
            true
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Deletes the group's data on the server and leaves; the other devices
     * stop at their next sync. What's on each device stays.
     */
    @Synchronized
    fun removeEverything(): Boolean = try {
        secrets.load()?.let { engine(it).removeEverything() }
        leave()
        true
    } catch (_: Exception) {
        false
    }
}
