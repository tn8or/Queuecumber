// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dk.queuecumber.app.background.Background.app
import dk.queuecumber.app.topics.DevicePace
import dk.queuecumber.core.storage.updateConfirmedTopics
import dk.queuecumber.core.topics.TopicModel
import dk.queuecumber.core.topics.TopicTagger
import dk.queuecumber.core.topics.WordTopicExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Finds topics while the phone is charging, as iOS does then. Only with
 * word analysis: Gemini Nano runs only while the app is in front (ML Kit
 * blocks it in the background), so on phones that have it the app does
 * it when open, and nothing here tags with something else meanwhile.
 */
class TopicWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        if (app.nano.check() == TopicModel.Ready) return Result.success()
        val done = withContext(Dispatchers.IO) {
            val tagger = TopicTagger(app.library, WordTopicExtractor(), pace = { DevicePace.current(app) })
            for (batch in 0 until BATCHES) {
                if (isStopped || tagger.run(BATCH, cancelled = { isStopped }) < BATCH) break
            }
            val progress = tagger.progress()
            // So confirmed topics reach the other devices.
            if (!isStopped && progress.playedAreTagged) app.library.updateConfirmedTopics()
            progress.tagged >= progress.total
        }
        Background.syncGroup(app)
        // Paused for a warm phone or Battery Saver, or at the limit: again later,
        // with WorkManager's backoff and still only while charging.
        return if (done) Result.success() else Result.retry()
    }

    private companion object {
        /** As in the app, and on iOS: 40 at a time, at most 400 a run. */
        const val BATCH = 40
        const val BATCHES = 10
    }
}
