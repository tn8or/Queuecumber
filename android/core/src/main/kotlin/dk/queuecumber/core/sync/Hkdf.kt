// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HKDF-SHA256 (RFC 5869), for 32 bytes, which take one block. */
internal object Hkdf {
    /** An empty salt is 32 zero bytes. */
    fun derive(input: ByteArray, salt: ByteArray, info: String): ByteArray =
        hmac(hmac(salt, input), info.toByteArray(Charsets.UTF_8) + 1)

    private fun hmac(key: ByteArray, message: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(message)
}
