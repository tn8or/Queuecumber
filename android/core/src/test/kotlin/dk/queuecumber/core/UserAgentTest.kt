// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core

import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    @Test
    fun namesOnlyTheAppAndVersion() {
        assertEquals("Queuecumber/1.0", UserAgent.forVersion("1.0"))
    }
}
