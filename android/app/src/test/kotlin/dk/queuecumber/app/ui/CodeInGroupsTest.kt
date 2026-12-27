// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

/** How the code looks is in the core's tests, from shared-tests/sync/typing.json; this is the cursor. */
class CodeInGroupsTest {
    @Test fun theCursorStaysAfterTheCharacterItWasAfter() {
        val field = CodeInGroups.filter(AnnotatedString("abcdefghjkm"))
        assertEquals("ABCDE-FGHJK-M", field.text.text)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 7, 8, 9, 10, 11, 13), (0..11).map(field.offsetMapping::originalToTransformed))
        // Tapping on either side of a dash is the same place.
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 5, 6, 7, 8, 9, 10, 10, 11), (0..13).map(field.offsetMapping::transformedToOriginal))
    }

    @Test fun anEmptyFieldHasOnePlaceForTheCursor() {
        val field = CodeInGroups.filter(AnnotatedString(""))
        assertEquals(0, field.offsetMapping.originalToTransformed(0))
        assertEquals(0, field.offsetMapping.transformedToOriginal(0))
    }
}
