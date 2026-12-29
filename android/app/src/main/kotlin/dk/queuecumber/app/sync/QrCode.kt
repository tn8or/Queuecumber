// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.sync

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** A QR code to draw: [size] modules on each side, without the light edge around it. */
class QrCode private constructor(val size: Int, private val dark: (x: Int, y: Int) -> Boolean) {
    /** Whether a module is dark; the ones outside the code are light. */
    fun isDark(x: Int, y: Int) = x in 0 until size && y in 0 until size && dark(x, y)

    companion object {
        fun draw(text: String): QrCode {
            val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "ISO-8859-1")).matrix
            return QrCode(matrix.width) { x, y -> matrix[x, y].toInt() == 1 }
        }

        /**
         * The text of the QR code in a camera picture, or null without one.
         * [luminance] is the picture's grey values (the Y plane), row by row.
         */
        fun read(luminance: ByteArray, rowStride: Int, width: Int, height: Int): String? {
            val source = PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)
            return try {
                QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
            } catch (_: ReaderException) {
                null
            }
        }
    }
}
