// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.R

/**
 * What is on screen, without Android's own "System UI isn't responding" over
 * it. A busy emulator shows that just after it starts, when the tests start
 * too, and it stays until someone answers, darkening the app behind it. The
 * tests' taps go straight to the app and get past it; a screenshot doesn't.
 */
object TestScreen {
    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    fun take(): Bitmap? {
        if (InstrumentationRegistry.getArguments().getString("keepDialogs") != "1") answerSystemDialogs()
        return automation.takeScreenshot()
    }

    /** Answers "Wait" to every such dialog, except one about this app: that one is a finding. */
    private fun answerSystemDialogs() {
        val info = automation.serviceInfo
        if (info.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS == 0) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
        }
        val deadline = System.currentTimeMillis() + 5_000
        var answered = false
        while (System.currentTimeMillis() < deadline) {
            val waits = waitButtons()
            if (waits.isEmpty()) break
            waits.forEach { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            answered = true
            Thread.sleep(250)
        }
        if (answered) Thread.sleep(500) // The screen behind it is drawn bright again.
    }

    private fun waitButtons(): List<AccessibilityNodeInfo> {
        val name = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.app_name)
        return automation.windows.mapNotNull { it.root }
            .filter { it.packageName?.toString() == "android" && it.findAccessibilityNodeInfosByText(name).isEmpty() }
            .flatMap { it.findAccessibilityNodeInfosByViewId("android:id/aerr_wait") }
    }
}
