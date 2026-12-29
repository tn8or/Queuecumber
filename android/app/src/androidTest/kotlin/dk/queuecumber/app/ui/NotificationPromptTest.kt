// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.app.QueuecumberApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The notification permission (download progress outside the app) is asked
 * for once, at the first download the user starts, and never again.
 * Android's own prompt is replaced by a counter here.
 */
@RunWith(AndroidJUnit4::class)
class NotificationPromptTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as QueuecumberApplication
    private val realAsk = app.model.askForNotifications
    private val realAsked = app.settings.notificationsAsked
    private var asks = 0

    @Before fun setUp() {
        app.settings.notificationsAsked = false
        app.model.askForNotifications = { asks++ }
    }

    @After fun tearDown() {
        app.model.askForNotifications = realAsk
        app.settings.notificationsAsked = realAsked
    }

    @Test fun theFirstDownloadAsksOnce() {
        app.model.download("no-such-episode-1")
        app.model.download("no-such-episode-2")
        assertEquals(1, asks)
        assertTrue(app.settings.notificationsAsked)
    }
}
