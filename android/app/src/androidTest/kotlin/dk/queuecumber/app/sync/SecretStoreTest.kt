// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.queuecumber.core.sync.SyncSecret
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SecretStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = KeystoreSecretStore(context)
    private val file = File(context.noBackupFilesDir, "sync-secret")

    @After fun stop() = store.delete()

    @Test fun keepsTheSecretUntilItsDeleted() {
        assertNull(store.load())
        val first = SyncSecret.random()
        store.save(first)
        assertEquals(first, KeystoreSecretStore(context).load())
        val second = SyncSecret.random()
        store.save(second)
        assertEquals(second, store.load())
        store.delete()
        assertNull(store.load())
    }

    @Test fun theFileAloneIsNoUse() {
        val secret = SyncSecret.random()
        store.save(secret)
        val copy = file.readBytes()
        assertTrue(!String(copy, Charsets.ISO_8859_1).contains(String(secret.bytes, Charsets.ISO_8859_1)))
        // On another phone the key isn't there, or is another one.
        store.delete()
        file.writeBytes(copy)
        assertNull(store.load())
        store.save(SyncSecret.random())
        file.writeBytes(copy)
        assertNull(store.load())
    }
}
