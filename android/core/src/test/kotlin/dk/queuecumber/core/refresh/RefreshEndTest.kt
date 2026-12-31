// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.refresh

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.obj
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.str
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshEndTest {
    /** The cases the Swift tests check too. */
    @Test fun sharedProblemCases() {
        val cases = Shared.json("refresh/problem.json").obj["cases"]!!.arr.map { it.obj }
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val end = RefreshEnd.entries.single { it.name.lowercase() == case.str("end") }
            assertEquals(case.str("name"), case.str("after"), end.problem(case.str("showing"), "refresh"))
        }
    }

    @Test fun onlyACancellationIsAnInterruption() {
        assertEquals(RefreshEnd.Finished, RefreshEnd.of(null))
        assertEquals(RefreshEnd.Interrupted, RefreshEnd.of(InterruptedException()))
        assertEquals(RefreshEnd.Interrupted, RefreshEnd.of(CancellationException()))
        assertEquals(RefreshEnd.Failed, RefreshEnd.of(IllegalStateException()))
    }

    @Test fun theLoggedCauseHoldsNoFeedAddress() {
        val address = "https://example.com/feed?token=secret"
        val error = ExecutionException(address, RuntimeException("Error code: 5, message: $address"))
        assertEquals(
            "java.util.concurrent.ExecutionException, caused by java.lang.RuntimeException (Error code: 5)",
            RefreshEnd.cause(error),
        )
    }

    @Test fun anInterruptedRefreshIsNotHeldAgainstTheShow() {
        val library = Library.inMemory()
        val key = library.subscribe("https://a.example.com/feed")
        val started = CountDownLatch(1)
        val source = FeedSource { _, _, _ ->
            started.countDown()
            Thread.sleep(60_000)
            error("never gets here")
        }
        var end: RefreshEnd? = null
        val run = thread {
            end = RefreshEnd.of(runCatching { FeedRefresher(source).refreshAll(library) }.exceptionOrNull())
        }
        assertTrue(started.await(10, TimeUnit.SECONDS))
        run.interrupt()
        run.join(10_000)

        assertEquals(RefreshEnd.Interrupted, end)
        assertNull(library.podcast(key)?.lastNetworkFailureAt)
    }
}
