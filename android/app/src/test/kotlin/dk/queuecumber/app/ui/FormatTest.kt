// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private fun length(seconds: Double) = Format.length(seconds, "h", "min")

    @Test fun lengthRoundsToTheMinuteBeforeSplittingHours() {
        assertEquals("1 h", length(3580.0))
        assertEquals("2 h", length(7180.0))
        assertEquals("1 h 5 min", length(3900.0))
        assertEquals("59 min", length(3539.0))
        assertEquals("1 min", length(10.0))
    }

    @Test fun clock() {
        assertEquals("0:05", Format.clock(5.4))
        assertEquals("1:02:03", Format.clock(3723.0))
        assertEquals("0:00", Format.clock(-3.0))
    }

    @Test fun speed() {
        assertEquals("1×", Format.speed(1.0))
        assertEquals("1.75×", Format.speed(1.75))
    }
}
