// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.topics

import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import dk.queuecumber.core.topics.TopicModel
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Whether Gemini Nano can be used on this phone, and its download where it
 * can be fetched (the system's AICore does that). Logs the status or error
 * code whenever it can't be used: `adb logcat -s Nano`.
 */
class NanoStatus(
    /** Replaced by tests with a stand-in. */
    @Volatile var model: () -> GenerativeModel = { Generation.getClient() },
    private val downloads: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val log: (String) -> Unit = { Log.i("Nano", it) },
) {
    private val _state = MutableStateFlow(TopicModel.Unavailable)

    /** As last seen; follows the download as it ends or fails. */
    val state: StateFlow<TopicModel> = _state.asStateFlow()

    private val downloading = AtomicBoolean(false)

    /** The last download failed: don't promise the next one before it gets anywhere. */
    @Volatile private var downloadFailed = false

    /**
     * Looks whether Nano is ready, and starts its download in the background
     * where it can be fetched. Never throws or hangs: a phone without AICore
     * simply has no model.
     */
    suspend fun check(): TopicModel {
        val status = look()
        val seen = _state.value
        if (status == FeatureStatus.DOWNLOADABLE) download()
        return seen
    }

    /** Which Nano the phone has, such as an update's new version; null when it can't say. */
    suspend fun baseModelName(): String? =
        withTimeoutOrNull(ANSWER_TIMEOUT_MILLIS) { runCatching { model().getBaseModelName() }.getOrNull() }

    /** Asks for the status and passes it on; null when there was no answer. */
    private suspend fun look(): Int? {
        var problem = "no answer in time"
        val status = withTimeoutOrNull(ANSWER_TIMEOUT_MILLIS) {
            try {
                model().checkStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                problem = describe(e)
                null
            }
        }
        when (status) {
            FeatureStatus.AVAILABLE -> downloadFailed = false
            FeatureStatus.UNAVAILABLE -> log("Not used: status UNAVAILABLE")
            FeatureStatus.DOWNLOADABLE -> log("Not used yet: status DOWNLOADABLE")
            FeatureStatus.DOWNLOADING -> log("Not used yet: status DOWNLOADING")
            null -> log("Not used: $problem")
            else -> log("Not used: status $status")
        }
        _state.value = when (status) {
            FeatureStatus.AVAILABLE -> TopicModel.Ready
            FeatureStatus.DOWNLOADING -> TopicModel.OnItsWay
            FeatureStatus.DOWNLOADABLE -> if (downloadFailed) TopicModel.Unavailable else TopicModel.OnItsWay
            else -> TopicModel.Unavailable
        }
        return status
    }

    private fun download() {
        if (!downloading.compareAndSet(false, true)) return
        downloads.launch {
            try {
                var failure: Throwable? = null
                try {
                    model().download().collect { step ->
                        when (step) {
                            is DownloadStatus.DownloadFailed -> failure = step.e
                            is DownloadStatus.DownloadProgress -> {
                                downloadFailed = false
                                _state.value = TopicModel.OnItsWay
                            }
                            else -> Unit
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failure = e
                }
                failure?.let {
                    downloadFailed = true
                    log("Download failed: ${describe(it)}")
                    _state.value = TopicModel.Unavailable
                } ?: look() // Downloaded: ready now, or soon.
            } finally {
                downloading.set(false)
            }
        }
    }

    private companion object {
        const val ANSWER_TIMEOUT_MILLIS = 10_000L

        /** The kind of error and its codes, without its message. */
        fun describe(error: Throwable): String =
            if (error is GenAiException) {
                "error ${error.errorCode} (AICore ${error.aiCoreErrorCode}, type ${error.aiCoreErrorType})"
            } else {
                error.javaClass.simpleName
            }
    }
}
