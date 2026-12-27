// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.topics

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.QueuecumberApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ML Kit (Gemini Nano) must never send usage data to Google: its data
 * transport library may queue events, but no upload backend is registered
 * to send them (AndroidManifest.xml). Fails if a dependency update brings
 * one back.
 */
@RunWith(AndroidJUnit4::class)
class NoUsageLoggingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun noDataTransportBackendIsRegistered() {
        val discovery = ComponentName(context, "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery")
        val info = try {
            context.packageManager.getServiceInfo(discovery, PackageManager.GET_META_DATA)
        } catch (_: PackageManager.NameNotFoundException) {
            return
        }
        val backends = info.metaData?.keySet().orEmpty().filter { it.startsWith("backend:") }
        assertTrue("Upload backends registered: $backends", backends.isEmpty())
    }

    @Test fun withoutNanoTopicsComeFromWords() {
        // The emulator has no AICore, so the check says no and words are used.
        val app = context.applicationContext as QueuecumberApplication
        runBlocking { app.checkTopicModel() }
        assertTrue(app.topicExtractor().name.startsWith("words"))
    }
}
