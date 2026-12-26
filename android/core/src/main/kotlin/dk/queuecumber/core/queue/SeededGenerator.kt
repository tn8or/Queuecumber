// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A small random number generator (SplitMix64) seeded from a string, so the
 * same seed draws the same numbers on every device, and on iOS and Android
 * alike (QueuecumberKit's SeededGenerator.swift; the shared test data checks
 * the draws). The seed is hashed with FNV-1a over its UTF-8 bytes.
 */
internal class SeededGenerator(seed: String) {
    private var state: Long

    init {
        var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (byte in seed.encodeToByteArray()) {
            hash = hash xor (byte.toLong() and 0xff)
            hash *= 0x100000001b3L
        }
        state = hash
    }

    /** The next 64 random bits, as Swift's UInt64 holds them. */
    fun next(): ULong {
        state += -0x61c8864680b583ebL // 0x9e3779b97f4a7c15
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xbf58476d1ce4e5b9
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94d049bb133111eb
        return (z xor (z ushr 31)).toULong()
    }

    /** Uniform in the open interval (0, 1). */
    fun nextUnit(): Double = ((next() shr 11).toDouble() + 0.5) / (1L shl 53).toDouble()

    /** Standard normal (Box-Muller). */
    fun nextNormal(): Double {
        val u1 = nextUnit()
        val u2 = nextUnit()
        return sqrt(-2 * ln(u1)) * cos(2 * Math.PI * u2)
    }

    /** Gamma(shape, 1), Marsaglia and Tsang; shapes below 1 are boosted. */
    fun nextGamma(shape: Double): Double {
        if (shape < 1) return nextGamma(shape + 1) * nextUnit().pow(1 / shape)
        val d = shape - 1.0 / 3.0
        val c = 1 / sqrt(9 * d)
        while (true) {
            var x: Double
            var v: Double
            do {
                x = nextNormal()
                v = 1 + c * x
            } while (v <= 0)
            v = v * v * v
            val u = nextUnit()
            if (u < 1 - 0.0331 * x * x * x * x) return d * v
            if (ln(u) < 0.5 * x * x + d * (1 - v + ln(v))) return d * v
        }
    }

    /** Beta(alpha, beta), in 0..1. */
    fun nextBeta(alpha: Double, beta: Double): Double {
        val x = nextGamma(maxOf(alpha, 0.000_1))
        val y = nextGamma(maxOf(beta, 0.000_1))
        return x / (x + y)
    }
}
