// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAccessTest {
    private val own = "dk.queuecumber.app"

    @Test fun theCarTheSystemAndTheAppMayBrowse() {
        assertTrue(BrowserAccess.mayBrowse("com.google.android.projection.gearhead", trusted = false, ownPackage = own))
        assertTrue(BrowserAccess.mayBrowse("com.google.android.apps.bard", trusted = false, ownPackage = own))
        assertTrue(BrowserAccess.mayBrowse("com.android.systemui", trusted = false, ownPackage = own))
        assertTrue(BrowserAccess.mayBrowse(own, trusted = false, ownPackage = own))
        assertTrue(BrowserAccess.mayBrowse("com.example.mediacontrols", trusted = true, ownPackage = own))
    }

    @Test fun otherAppsMayNot() {
        assertFalse(BrowserAccess.mayBrowse("com.example.snoop", trusted = false, ownPackage = own))
        assertFalse(BrowserAccess.mayBrowse("", trusted = false, ownPackage = own))
    }
}
