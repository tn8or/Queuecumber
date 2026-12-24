// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * What a group of devices shares, and all it takes to be in it: 32 random
 * bytes, made by the first device and shown to the others as a QR code or a
 * code to type. The key and the access token both come from it (HKDF, see
 * sync-server/README.md), so the server can be shown the token without
 * learning the key.
 */
class SyncSecret(bytes: ByteArray) {
    init {
        require(bytes.size == BYTES) { "The secret must be $BYTES bytes" }
    }

    private val secret = bytes.copyOf()

    val bytes: ByteArray get() = secret.copyOf()

    /** For [SyncCrypto]. Never leaves the device. */
    val encryptionKey: ByteArray get() = derive("queuecumber-sync/1/encryption")

    /** What the server asks for: 64 hex digits. */
    val accessToken: String get() = derive("queuecumber-sync/1/access").joinToString("") { "%02x".format(it) }

    /**
     * The secret as a code to type. Crockford's base32, so it has no I, L, O
     * or U to mix up, in groups of five; two check bytes at the end catch a typo.
     */
    val code: String get() = encode(secret + check(secret)).chunked(5).joinToString("-")

    /** For a QR code. Plain text, not a link, so an ordinary camera app doesn't send it to a website. */
    val qrText: String get() = QR_PREFIX + code.replace("-", "")

    override fun equals(other: Any?) = other is SyncSecret && MessageDigest.isEqual(secret, other.secret)
    override fun hashCode() = secret.contentHashCode()

    /** HKDF-SHA256 (RFC 5869) with an empty salt; one block is all 32 bytes need. */
    private fun derive(info: String): ByteArray {
        val extracted = hmac(ByteArray(BYTES), secret)
        return hmac(extracted, info.toByteArray(Charsets.UTF_8) + 1)
    }

    private fun hmac(key: ByteArray, message: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(message)

    companion object {
        const val BYTES = 32
        private const val CHECK_BYTES = 2
        private const val QR_PREFIX = "QCSYNC1:"
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        fun random() = SyncSecret(ByteArray(BYTES).also(SecureRandom()::nextBytes))

        /**
         * The secret in a typed or scanned code, or null when it isn't a
         * whole, correct one. Spaces, dashes and case don't matter.
         */
        fun parse(text: String): SyncSecret? {
            val bytes = decode(text.trim().removePrefix(QR_PREFIX)) ?: return null
            if (bytes.size != BYTES + CHECK_BYTES) return null
            val secret = bytes.copyOf(BYTES)
            return if (check(secret).contentEquals(bytes.copyOfRange(BYTES, bytes.size))) SyncSecret(secret) else null
        }

        private fun check(secret: ByteArray) = MessageDigest.getInstance("SHA-256").digest(secret).copyOf(CHECK_BYTES)

        private fun encode(bytes: ByteArray): String {
            val out = StringBuilder()
            var buffer = 0
            var bits = 0
            for (byte in bytes) {
                buffer = (buffer shl 8) or (byte.toInt() and 0xff)
                bits += 8
                while (bits >= 5) {
                    out.append(ALPHABET[(buffer shr (bits - 5)) and 31])
                    bits -= 5
                }
            }
            if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 31])
            return out.toString()
        }

        private fun decode(code: String): ByteArray? {
            val out = ByteArrayOutputStream()
            var buffer = 0
            var bits = 0
            for (char in code.uppercase()) {
                val value = when (char) {
                    ' ', '-', '\n', '\t' -> continue
                    'O' -> 0
                    'I', 'L' -> 1
                    else -> ALPHABET.indexOf(char).takeIf { it >= 0 } ?: return null
                }
                buffer = (buffer shl 5) or value
                bits += 5
                if (bits >= 8) {
                    out.write((buffer shr (bits - 8)) and 0xff)
                    bits -= 8
                }
            }
            return out.toByteArray()
        }
    }
}
