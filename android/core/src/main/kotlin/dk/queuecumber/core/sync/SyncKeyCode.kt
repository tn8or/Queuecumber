// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import java.security.MessageDigest

/**
 * The sync key written out as a code the user can type on another phone,
 * for when Google's Block Store didn't bring it along (a phone that was set
 * up without restoring from the old one). Crockford's base32, so it has no
 * I, L, O or U to mix up, in groups of five; two check bytes at the end
 * catch a typo before the key is tried.
 */
object SyncKeyCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val CHECK_BYTES = 2

    fun format(key: ByteArray): String {
        require(key.size == SyncCrypto.KEY_BYTES) { "The key must be ${SyncCrypto.KEY_BYTES} bytes" }
        return encode(key + check(key)).chunked(5).joinToString("-")
    }

    /** The key in [code], or null when it isn't a whole, correctly typed code. Spaces, dashes and case don't matter. */
    fun parse(code: String): ByteArray? {
        val bytes = decode(code) ?: return null
        if (bytes.size != SyncCrypto.KEY_BYTES + CHECK_BYTES) return null
        val key = bytes.copyOf(SyncCrypto.KEY_BYTES)
        return key.takeIf { check(it).contentEquals(bytes.copyOfRange(SyncCrypto.KEY_BYTES, bytes.size)) }
    }

    private fun check(key: ByteArray) = MessageDigest.getInstance("SHA-256").digest(key).copyOf(CHECK_BYTES)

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
        val out = java.io.ByteArrayOutputStream()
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
