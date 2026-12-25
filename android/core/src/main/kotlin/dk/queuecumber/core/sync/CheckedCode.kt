// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** Bytes as a code to type or scan: Crockford's base32 (no I, L, O or U to mix up), with two check bytes at the end that catch a typo. */
internal object CheckedCode {
    private const val CHECK_BYTES = 2
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    fun encode(bytes: ByteArray): String = write(bytes + check(bytes))

    /** The [size] bytes in a code, or null when it isn't a whole, correct one. Spaces, dashes and case don't matter. */
    fun decode(code: String, size: Int): ByteArray? {
        val all = read(code) ?: return null
        if (all.size != size + CHECK_BYTES) return null
        return all.copyOf(size).takeIf { check(it).contentEquals(all.copyOfRange(size, all.size)) }
    }

    private fun check(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).copyOf(CHECK_BYTES)

    private fun write(bytes: ByteArray): String {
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

    private fun read(code: String): ByteArray? {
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
