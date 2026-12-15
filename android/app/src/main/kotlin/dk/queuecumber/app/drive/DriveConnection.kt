// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.drive

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.DeleteBytesRequest
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import dk.queuecumber.core.sync.AccessTokens
import dk.queuecumber.core.sync.DriveAppFolder
import dk.queuecumber.core.sync.DriveAuthException
import dk.queuecumber.core.sync.RemoteFolder
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * What Drive sync needs from Google, behind one interface so the tests can
 * stand in for it: access to the hidden app folder in the user's Drive, and
 * a place for the sync key that follows the user to a new phone.
 */
interface DriveConnection {
    /** Asks for access to the app folder: granted, or a Google screen the user must see first. */
    suspend fun authorize(): Authorization

    /** The answer from the Google screen [authorize] asked for. */
    suspend fun authorized(data: Intent?): Boolean

    /** Drops the app's access to the user's Drive, for "Remove Drive data". */
    suspend fun revoke()

    /** The app folder, for a sync. Blocking calls. */
    fun folder(): RemoteFolder

    /** The sync key, if this phone has it. Blocking. */
    fun loadKey(): ByteArray?

    /** Keeps the key, and lets it follow Google's backup to a new phone. Blocking. */
    fun saveKey(key: ByteArray)

    /** Forgets the key. Blocking. */
    fun deleteKey()

    /** Whether the key is backed up end-to-end encrypted, so it reaches a new phone. Blocking. */
    fun keyFollowsToNewPhone(): Boolean
}

sealed interface Authorization {
    data object Granted : Authorization
    data class NeedsConsent(val screen: IntentSender) : Authorization
}

/**
 * Google's own parts: the Identity authorization client (play-services-auth)
 * for a drive.appdata token, which needs no sign-in button or client id in
 * the app (the OAuth client is matched by package name and signing
 * certificate), and Block Store (play-services-auth-blockstore) for the key.
 * Neither pulls in Google's usage logging (datatransport); the app checks.
 */
class GoogleDriveConnection(context: Context) : DriveConnection {
    private val context = context.applicationContext
    private val authorization get() = Identity.getAuthorizationClient(context)
    private val blockstore get() = Blockstore.getClient(context)

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_APPDATA))).build()

    override suspend fun authorize(): Authorization {
        val result = authorization.authorize(request).await()
        val screen = result.pendingIntent
        return if (result.hasResolution() && screen != null) Authorization.NeedsConsent(screen.intentSender) else Authorization.Granted
    }

    override suspend fun authorized(data: Intent?): Boolean =
        runCatching { authorization.getAuthorizationResultFromIntent(data).accessToken != null }.getOrDefault(false)

    override suspend fun revoke() {
        runCatching { authorization.revokeAccess(RevokeAccessRequest.builder().setScopes(listOf(Scope(DRIVE_APPDATA))).build()).await() }
    }

    override fun folder(): RemoteFolder = DriveAppFolder(tokens)

    private val tokens = object : AccessTokens {
        override fun token(): String {
            val result = try {
                Tasks.await(authorization.authorize(request), TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } catch (error: Exception) {
                throw DriveAuthException("Couldn't get access to Drive", error)
            }
            // The user took the access back, or must agree again: only the app can ask.
            if (result.hasResolution()) throw DriveAuthException("Drive needs the user to agree again")
            return result.accessToken ?: throw DriveAuthException("No access token")
        }

        override fun refresh(stale: String) {
            runCatching { Tasks.await(authorization.clearToken(ClearTokenRequest.builder().setToken(stale).build()), TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        }
    }

    override fun loadKey(): ByteArray? {
        val request = RetrieveBytesRequest.Builder().setKeys(listOf(KEY_NAME)).build()
        val response = Tasks.await(blockstore.retrieveBytes(request), TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return response.blockstoreDataMap[KEY_NAME]?.bytes?.takeIf { it.isNotEmpty() }
    }

    override fun saveKey(key: ByteArray) {
        val data = StoreBytesData.Builder().setKey(KEY_NAME).setBytes(key).setShouldBackupToCloud(true).build()
        Tasks.await(blockstore.storeBytes(data), TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    override fun deleteKey() {
        Tasks.await(blockstore.deleteBytes(DeleteBytesRequest.Builder().setKeys(listOf(KEY_NAME)).build()), TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    override fun keyFollowsToNewPhone(): Boolean =
        runCatching { Tasks.await(blockstore.isEndToEndEncryptionAvailable, TIMEOUT_SECONDS, TimeUnit.SECONDS) }.getOrDefault(false)

    private companion object {
        /** Only the app's own hidden folder: nothing else in the user's Drive. */
        const val DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        const val KEY_NAME = "dk.queuecumber.drive-sync-key"
        const val TIMEOUT_SECONDS = 30L
    }
}

/** Waits for a Play services task without blocking the thread. */
suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> continuation.resumeWithException(error)
            task.isCanceled -> continuation.cancel()
            else -> continuation.resume(task.result)
        }
    }
}
