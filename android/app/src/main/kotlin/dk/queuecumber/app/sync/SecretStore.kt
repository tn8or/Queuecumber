// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dk.queuecumber.core.sync.SyncSecret
import java.io.File
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where this device keeps the group's secret. Blocking. */
interface SecretStore {
    /** The secret, or null when this device has none. */
    fun load(): SyncSecret?
    fun save(secret: SyncSecret)
    fun delete()
}

/**
 * The secret in a file that never leaves the phone (the no-backup folder),
 * encrypted with a key that never leaves Android's Keystore. A phone
 * restored from a backup therefore has to be connected again.
 */
class KeystoreSecretStore(context: Context) : SecretStore {
    private val file = File(context.noBackupFilesDir, "sync-secret")
    private val keystore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun load(): SyncSecret? {
        if (!file.exists()) return null
        val key = keystore.getKey(ALIAS, null) as SecretKey? ?: return null
        val sealed = file.readBytes()
        if (sealed.size <= NONCE_BYTES) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, NONCE_BYTES)) }
            SyncSecret(cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES))
        } catch (_: AEADBadTagException) {
            null
        }
    }

    override fun save(secret: SyncSecret) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, newKey()) }
        file.writeBytes(cipher.iv + cipher.doFinal(secret.bytes))
    }

    override fun delete() {
        file.delete()
        keystore.deleteEntry(ALIAS)
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
    }.generateKey()

    private companion object {
        const val ALIAS = "sync-secret"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val NONCE_BYTES = 12
    }
}
