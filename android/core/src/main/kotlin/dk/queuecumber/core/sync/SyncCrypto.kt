// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

/**
 * Encrypts what goes to the sync server on the device, with AES-256-GCM, so
 * the server only ever stores data it can't read. A sealed file is a random
 * 12-byte nonce followed by the ciphertext and its tag. The file's name is
 * bound to it, so the server can't pass one file off as another.
 */
class SyncCrypto(key: ByteArray) {
    init {
        require(key.size == SyncSecret.BYTES) { "The key must be ${SyncSecret.BYTES} bytes" }
    }

    private val key = SecretKeySpec(key.copyOf(), "AES")

    fun seal(plain: ByteArray, name: String): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(SecureRandom()::nextBytes)
        return nonce + cipher(Cipher.ENCRYPT_MODE, nonce, name).doFinal(plain)
    }

    /** @throws javax.crypto.AEADBadTagException for another key, a changed file or another file's name. */
    fun open(sealed: ByteArray, name: String): ByteArray {
        if (sealed.size < OVERHEAD_BYTES) throw javax.crypto.AEADBadTagException("Too short to be sealed")
        return cipher(Cipher.DECRYPT_MODE, sealed.copyOf(NONCE_BYTES), name).doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    }

    private fun cipher(mode: Int, nonce: ByteArray, name: String) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(TAG_BYTES * 8, nonce))
        updateAAD(name.toByteArray(Charsets.UTF_8))
    }

    companion object {
        private const val NONCE_BYTES = 12
        private const val TAG_BYTES = 16

        /** How much bigger a sealed file is than its contents. */
        const val OVERHEAD_BYTES = NONCE_BYTES + TAG_BYTES
    }
}
