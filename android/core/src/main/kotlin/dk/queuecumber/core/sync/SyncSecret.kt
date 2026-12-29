// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import java.security.MessageDigest
import java.security.SecureRandom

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
    val code: String get() = grouped(CheckedCode.encode(secret))

    /** For a QR code. Plain text, not a link, so an ordinary camera app doesn't send it to a website. */
    val qrText: String get() = QR_PREFIX + code.replace("-", "")

    override fun equals(other: Any?) = other is SyncSecret && MessageDigest.isEqual(secret, other.secret)
    override fun hashCode() = secret.contentHashCode()

    private fun derive(info: String): ByteArray = Hkdf.derive(secret, ByteArray(BYTES), info)

    companion object {
        const val BYTES = 32
        private const val QR_PREFIX = "QCSYNC1:"

        /**
         * A code as far as it's typed, in groups like [code]. A dash only comes
         * once the next group has begun, so delete always takes a character away.
         */
        fun grouped(typed: String): String =
            // One capital for each letter, so nothing moves in the field it's typed in.
            ungrouped(typed).map(Char::uppercaseChar).chunked(5) { it.joinToString("") }.joinToString("-")

        /** What was typed without what [grouped] puts in, or a pasted code's prefix. */
        fun ungrouped(typed: String): String {
            val text = typed.filterNot { it.isWhitespace() || it == '-' }
            return if (text.startsWith(QR_PREFIX, ignoreCase = true)) text.drop(QR_PREFIX.length) else text
        }

        fun random() = SyncSecret(ByteArray(BYTES).also(SecureRandom()::nextBytes))

        /**
         * The secret in a typed or scanned code, or null when it isn't a
         * whole, correct one. Spaces, dashes and case don't matter.
         */
        fun parse(text: String): SyncSecret? {
            return CheckedCode.decode(text.trim().removePrefix(QR_PREFIX), BYTES)?.let(::SyncSecret)
        }
    }
}
