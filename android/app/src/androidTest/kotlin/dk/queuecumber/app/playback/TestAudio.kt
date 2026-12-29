// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** A short tone as a WAV file, so playback tests need no network and no checked-in media. */
fun writeTone(file: File, seconds: Double, sampleRate: Int = 8_000): File {
    val samples = (seconds * sampleRate).toInt()
    val data = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until samples) {
        data.putShort((sin(2 * PI * 440 * i / sampleRate) * 3_000).toInt().toShort())
    }
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + samples * 2); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
        putInt(sampleRate); putInt(sampleRate * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(samples * 2)
    }
    file.outputStream().use { it.write(header.array()); it.write(data.array()) }
    return file
}

/** Runs [block] on the main thread and returns its result. */
fun <T> onMain(block: () -> T): T {
    var result: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
    return result!!.getOrThrow()
}

/** Waits until [condition], checked on the main thread, holds. */
fun waitUntil(timeoutMillis: Long = 10_000, message: String = "condition", condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
        if (onMain(condition)) return
        Thread.sleep(50)
    }
    throw AssertionError("Timed out waiting for $message")
}
