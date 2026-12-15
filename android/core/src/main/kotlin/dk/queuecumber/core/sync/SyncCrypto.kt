// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts what goes to Drive on the device, with AES-256-GCM, so Google
 * only ever stores data it can't read. A sealed box is a random 12-byte
 * nonce followed by the ciphertext and its tag.
 */
class SyncCrypto(key: ByteArray) {
    init {
        require(key.size == KEY_BYTES) { "The key must be $KEY_BYTES bytes" }
    }

    private val key = SecretKeySpec(key.copyOf(), "AES")

    fun seal(plain: ByteArray, random: SecureRandom = SecureRandom()): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        return nonce + cipher.doFinal(plain)
    }

    /** @throws javax.crypto.AEADBadTagException for another key or a changed file. */
    fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > NONCE_BYTES) { "Too short to be sealed" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
        return cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
    }

    companion object {
        const val KEY_BYTES = 32
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        /** A new random key. */
        fun newKey(random: SecureRandom = SecureRandom()): ByteArray = ByteArray(KEY_BYTES).also(random::nextBytes)

        /** A key from a passphrase the user types on each device, with PBKDF2-HMAC-SHA256. */
        fun keyFromPassphrase(passphrase: CharArray, salt: ByteArray, iterations: Int = PASSPHRASE_ITERATIONS): ByteArray {
            val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BYTES * 8)
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        /** OWASP's 2023 advice for PBKDF2-HMAC-SHA256. */
        const val PASSPHRASE_ITERATIONS = 600_000
    }
}
