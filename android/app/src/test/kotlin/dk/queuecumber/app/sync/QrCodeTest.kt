// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.sync

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import dk.queuecumber.core.sync.SyncSecret

class QrCodeTest {
    // Always the same one: ZXing misses about one still picture in a hundred.
    // The camera takes many, each a little different.
    private val text = SyncSecret(ByteArray(SyncSecret.BYTES) { it.toByte() }).qrText

    /** The code as a camera would see it: grey values, each row padded to [stride]. */
    private fun picture(text: String, size: Int, stride: Int): ByteArray {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        return ByteArray(stride * size) { at ->
            val x = at % stride
            if (x < size && code[x, at / stride]) 20 else 230.toByte()
        }
    }

    @Test fun readsACodeFromACameraPicture() {
        assertEquals(text, QrCode.read(picture(text, 400, 448), rowStride = 448, width = 400, height = 400))
    }

    @Test fun aPictureWithoutACodeGivesNothing() {
        assertNull(QrCode.read(ByteArray(400 * 400) { 128.toByte() }, rowStride = 400, width = 400, height = 400))
    }

    @Test fun whatItDrawsCanBeRead() {
        val code = QrCode.draw(text)
        // Eight points a module, with the light edge a reader needs.
        val scale = 8
        val edge = 4
        val size = (code.size + 2 * edge) * scale
        val picture = ByteArray(size * size) { at ->
            val x = at % size / scale - edge
            val y = at / size / scale - edge
            if (code.isDark(x, y)) 0 else 255.toByte()
        }
        assertEquals(text, QrCode.read(picture, rowStride = size, width = size, height = size))
    }
}
