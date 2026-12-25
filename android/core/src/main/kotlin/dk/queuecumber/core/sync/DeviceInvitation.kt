// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The scanned code of an Apple TV, which has no camera and waits to be let
 * into this phone's group. The code is a one-time public key (P-256); the
 * group's secret is left for it on the server, sealed to that key, so it's
 * never on the TV's screen (sync-server/README.md).
 */
class DeviceInvitation private constructor(private val device: ByteArray) {
    /** Where the message is left. Only who saw the code can work it out. */
    val id: String get() = Hkdf.derive(device, ByteArray(32), "queuecumber-sync/1/pairing/id").joinToString("") { "%02x".format(it) }

    /** The group's secret, for the waiting device alone. */
    fun seal(secret: SyncSecret): ByteArray {
        val sender = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(CURVE)) }.generateKeyPair()
        return seal(secret, sender, ByteArray(NONCE_BYTES).also(SecureRandom()::nextBytes))
    }

    internal fun seal(secret: SyncSecret, sender: KeyPair, nonce: ByteArray): ByteArray {
        val own = (sender.public as ECPublicKey).w.run { fixed(affineX) + fixed(affineY) }
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(sender.private)
            doPhase(publicKey(device), true)
            generateSecret()
        }
        val key = Hkdf.derive(shared, device + own, "queuecumber-sync/1/pairing/key")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return own + nonce + cipher.doFinal(secret.bytes)
    }

    companion object {
        private const val QR_PREFIX = "QCPAIR1:"
        private const val CURVE = "secp256r1"
        private const val NUMBER_BYTES = 32
        private const val NONCE_BYTES = 12

        /** Null when it isn't the code of a waiting device. */
        fun parse(text: String): DeviceInvitation? {
            val code = text.trim()
            if (!code.startsWith(QR_PREFIX)) return null
            val key = CheckedCode.decode(code.removePrefix(QR_PREFIX), 2 * NUMBER_BYTES) ?: return null
            return if (onCurve(point(key))) DeviceInvitation(key) else null
        }

        internal val curve: ECParameterSpec by lazy {
            AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec(CURVE)) }.getParameterSpec(ECParameterSpec::class.java)
        }

        private fun point(key: ByteArray) =
            ECPoint(BigInteger(1, key.copyOf(NUMBER_BYTES)), BigInteger(1, key.copyOfRange(NUMBER_BYTES, key.size)))

        /** y² = x³ + ax + b. Not every Java library checks it. */
        private fun onCurve(point: ECPoint): Boolean {
            val p = (curve.curve.field as ECFieldFp).p
            val (x, y) = point.affineX to point.affineY
            return x < p && y < p && (y * y - (x * x * x + curve.curve.a * x + curve.curve.b)).mod(p).signum() == 0
        }

        private fun publicKey(key: ByteArray) = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point(key), curve))

        /** A number as exactly 32 bytes. */
        private fun fixed(number: BigInteger): ByteArray {
            val bytes = number.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            return ByteArray(NUMBER_BYTES - bytes.size) + bytes
        }
    }
}

/** Where a phone leaves a message for a waiting device. */
fun interface PairingServer {
    fun leave(id: String, message: ByteArray)
}
