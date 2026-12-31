// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.topics

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.GenerativeModel
import dk.queuecumber.core.topics.TopicModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** What each answer from ML Kit means for Profile, and that the log says why Nano isn't used. */
class NanoStatusTest {
    private var status: () -> Int = { FeatureStatus.UNAVAILABLE }
    private var steps = Channel<DownloadStatus>(Channel.UNLIMITED)
    private var downloads = 0
    private val log = mutableListOf<String>()

    private val model = Proxy.newProxyInstance(
        GenerativeModel::class.java.classLoader, arrayOf(GenerativeModel::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "checkStatus" -> status()
            "download" -> download()
            else -> throw UnsupportedOperationException(method.name)
        }
    } as GenerativeModel

    private fun download(): Flow<DownloadStatus> {
        downloads++
        return steps.receiveAsFlow()
    }

    // Unconfined, so the download follows each step at once.
    private val nano = NanoStatus({ model }, CoroutineScope(Dispatchers.Unconfined), { log += it })

    private fun check() = runBlocking { nano.check() }

    @Test fun readyIsNotLogged() {
        status = { FeatureStatus.AVAILABLE }
        assertEquals(TopicModel.Ready, check())
        assertEquals(emptyList<String>(), log)
    }

    @Test fun beingDownloadedIsOnItsWay() {
        status = { FeatureStatus.DOWNLOADING }
        assertEquals(TopicModel.OnItsWay, check())
        assertEquals(listOf("Not used yet: status DOWNLOADING"), log)
        assertEquals(0, downloads)
    }

    @Test fun notOnThisPhone() {
        assertEquals(TopicModel.Unavailable, check())
        assertEquals(listOf("Not used: status UNAVAILABLE"), log)
    }

    @Test fun anErrorIsLoggedWithItsCode() {
        // Thrown here, as a proxy would wrap it.
        nano.model = { throw GenAiException(null, GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE) }
        assertEquals(TopicModel.Unavailable, check())
        assertEquals(1, log.size)
        assertEquals(log.single(), true, log.single().startsWith("Not used: error 604 "))
    }

    @Test fun downloadedOnceAndThenReady() {
        status = { FeatureStatus.DOWNLOADABLE }
        assertEquals(TopicModel.OnItsWay, check())
        assertEquals(TopicModel.OnItsWay, check())
        assertEquals(1, downloads)
        status = { FeatureStatus.AVAILABLE }
        steps.close()
        assertEquals(TopicModel.Ready, nano.state.value)
    }

    @Test fun aFailedDownloadIsNotOnItsWayUntilTheNextGetsSomewhere() {
        status = { FeatureStatus.DOWNLOADABLE }
        check()
        steps.trySend(DownloadStatus.DownloadFailed(GenAiException(null, GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE)))
        steps.close()
        assertEquals(TopicModel.Unavailable, nano.state.value)
        assertEquals(log.last(), true, log.last().startsWith("Download failed: error 501 "))

        steps = Channel(Channel.UNLIMITED)
        assertEquals(TopicModel.Unavailable, check())
        assertEquals(2, downloads)
        steps.trySend(DownloadStatus.DownloadProgress(1_000))
        assertEquals(TopicModel.OnItsWay, nano.state.value)
    }
}
