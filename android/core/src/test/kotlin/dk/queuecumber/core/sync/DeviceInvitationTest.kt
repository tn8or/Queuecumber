// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec

/** The shared pairing data (shared-tests/sync), which iOS opens the messages of. */
class DeviceInvitationTest {
    private val cases = Shared.json("sync/pairing.json").obj.getValue("pairings").arr.map { it.obj }

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun pairingWorksTheSameOnEveryPlatform() {
        for (case in cases) {
            val invitation = DeviceInvitation.parse(case.str("qr")!!)!!
            assertEquals(case.str("id"), invitation.id)
            // The same keys and nonce give the same message.
            val message = hex(case.str("message")!!)
            val curve = DeviceInvitation.curve
            val public = ECPoint(BigInteger(1, message.copyOf(32)), BigInteger(1, message.copyOfRange(32, 64)))
            val factory = KeyFactory.getInstance("EC")
            val sender = KeyPair(
                factory.generatePublic(ECPublicKeySpec(public, curve)),
                factory.generatePrivate(ECPrivateKeySpec(BigInteger(1, hex(case.str("senderPrivateKey")!!)), curve)),
            )
            assertArrayEquals(message, invitation.seal(SyncSecret(hex(case.str("secret")!!)), sender, message.copyOfRange(64, 76)))
        }
    }

    @Test fun eachMessageHasAKeyOfItsOwn() {
        val invitation = DeviceInvitation.parse(cases[0].str("qr")!!)!!
        val secret = SyncSecret.random()
        // Many, as a number that starts with a zero byte has to keep its length.
        val messages = List(600) { invitation.seal(secret) }
        assertEquals(setOf(124), messages.map { it.size }.toSet())
        assertFalse(messages[0].contentEquals(messages[1]))
    }

    @Test fun theTwoKindsOfCodeArentMixedUp() {
        val code = cases[0].str("qr")!!
        assertNull(SyncSecret.parse(code))
        assertNull(DeviceInvitation.parse(SyncSecret.random().qrText))
        assertNull(DeviceInvitation.parse(code.dropLast(2)))
        assertNull(DeviceInvitation.parse("https://example.com/"))
        // A whole code, but no key.
        assertNull(DeviceInvitation.parse("QCPAIR1:" + CheckedCode.encode(ByteArray(64) { 1 })))
        assertNotNull(DeviceInvitation.parse(code))
    }
}
