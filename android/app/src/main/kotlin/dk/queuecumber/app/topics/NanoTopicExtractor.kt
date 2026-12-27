// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.topics

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import dk.queuecumber.core.topics.ExtractedTopics
import dk.queuecumber.core.topics.ModelTopicPrompt
import dk.queuecumber.core.topics.TopicExtractor
import dk.queuecumber.core.topics.TopicExtractorBusy
import dk.queuecumber.core.topics.TopicText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Topics with Gemini Nano, through ML Kit's Prompt API, on phones that
 * have it (Pixel 9 and newer, some others). Runs entirely on the phone;
 * the episode's text never leaves it, and ML Kit's usage logging has no
 * way out (see AndroidManifest.xml). Blocking, like every extractor.
 */
class NanoTopicExtractor(
    /** Nano's own name and version ([baseModelName]), so a new one tags again. */
    modelName: String?,
    private val model: GenerativeModel = Generation.getClient(),
) : TopicExtractor {
    override val name = ModelTopicPrompt.name(modelName)

    override fun topics(text: TopicText, known: List<String>): ExtractedTopics = runBlocking {
        val request = generateContentRequest(TextPart(ModelTopicPrompt.prompt(text, known))) {
            temperature = 0.2f
            maxOutputTokens = 256
        }
        // Bounded, so a busy or restarting AICore can't hold up tagging.
        val response = try {
            withTimeout(ANSWER_TIMEOUT_MILLIS) { model.generateContent(request) }
        } catch (e: GenAiException) {
            // Held back by the system, not a problem with this episode: later.
            if (e.errorCode in heldBack) throw TopicExtractorBusy(e)
            throw e
        }
        val answer = response.candidates.firstOrNull()?.text
            ?: throw IllegalStateException("No answer")
        ModelTopicPrompt.read(answer, known, text)
    }

    companion object {
        private const val ANSWER_TIMEOUT_MILLIS = 30_000L
        private val heldBack = setOf(
            GenAiException.ErrorCode.BUSY,
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED,
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED,
        )
        private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var downloading = false

        /**
         * Whether Nano is ready on this phone. When it can be fetched, starts
         * that in the background (the system's AICore downloads it) and says
         * no for now. Never throws or hangs: a phone without AICore simply
         * has no model.
         */
        suspend fun isReady(model: GenerativeModel = Generation.getClient()): Boolean {
            val status = withTimeoutOrNull(10_000) { runCatching { model.checkStatus() }.getOrNull() }
            if (status == FeatureStatus.DOWNLOADABLE && !downloading) {
                downloading = true
                downloads.launch {
                    try {
                        runCatching { model.download().collect {} }
                    } finally {
                        downloading = false
                    }
                }
            }
            return status == FeatureStatus.AVAILABLE
        }

        /** Which Nano the phone has, such as an update's new version; null when it can't say. */
        suspend fun baseModelName(model: GenerativeModel = Generation.getClient()): String? =
            withTimeoutOrNull(10_000) { runCatching { model.getBaseModelName() }.getOrNull() }
    }
}
