// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.pendingChanges
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The database on a real Android system: the bundled SQLite loads on
 * every API level CI runs (29 and the newest), and a file survives
 * being closed and opened again. The rules themselves are tested on the
 * JVM in :core.
 */
@RunWith(AndroidJUnit4::class)
class LibraryOnDeviceTest {
    @Test fun storesAndReopensTheLibrary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "library-test.sqlite")
        listOf("", "-wal", "-shm").forEach { File(file.path + it).delete() }

        Library.open(file.path).use { library ->
            val key = library.subscribe("https://example.com/feed")
            library.savePosition(42.0, "e1")
            assertEquals(listOf("podcast", "playState"), library.pendingChanges().map { it.recordType.raw })
            assertEquals(key, library.subscriptions().single().key)
        }
        Library.open(file.path).use { library ->
            assertEquals(1, library.subscriptions().size)
            assertEquals(42.0, library.playState("e1")!!.position, 0.0)
        }
    }
}
