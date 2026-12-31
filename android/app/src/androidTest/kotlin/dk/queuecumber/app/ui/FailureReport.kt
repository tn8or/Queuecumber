// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.ByteArrayOutputStream

/**
 * On a failed test, what was on screen goes to the log (tag UITREE): the
 * Compose tree and a small JPEG screenshot, base64 between
 * SCREENSHOT-BEGIN and SCREENSHOT-END, as the iOS UI tests print theirs.
 * android.yml prints these lines after the emulator tests.
 */
class FailureReport(private val compose: ComposeTestRule) : TestWatcher() {
    override fun failed(e: Throwable?, description: Description) {
        val name = description.methodName
        // Line by line: the log cuts a long message.
        runCatching {
            Log.i(TAG, "UI-TREE-BEGIN $name")
            compose.onRoot().printToString().lines().forEach { Log.i(TAG, it) }
            Log.i(TAG, "UI-TREE-END")
        }
        logScreenshot(name)
    }

    companion object {
        private const val TAG = "UITREE"

        /** What is on screen now, to the log; android.yml prints it. */
        fun logScreenshot(name: String) {
            runCatching {
                val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
                val small = Bitmap.createScaledBitmap(shot, shot.width / 3, shot.height / 3, true)
                val jpeg = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 50, it) }.toByteArray()
                Log.i(TAG, "SCREENSHOT-BEGIN $name ${shot.width}x${shot.height}")
                Base64.encodeToString(jpeg, Base64.NO_WRAP).chunked(1000).forEach { Log.i(TAG, it) }
                Log.i(TAG, "SCREENSHOT-END")
            }
        }
    }
}
