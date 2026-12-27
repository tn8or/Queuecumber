// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dk.queuecumber.app.background.Background.app
import dk.queuecumber.core.downloads.DownloadCoordinator
import dk.queuecumber.core.downloads.DownloadReconciler
import dk.queuecumber.core.downloads.DownloadRules
import dk.queuecumber.core.storage.downloads
import dk.queuecumber.core.storage.queue
import java.io.File

/**
 * Runs the download rules against the queue, deletes what they say to
 * delete, then lines the per-episode [DownloadWorker]s up with the records:
 * starts the missing ones and cancels the ones no longer wanted. A
 * transfer whose network rule got stricter (Wi-Fi only switched on) starts
 * over, so it stops using mobile data.
 */
class DownloadSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext.app
        val settings = Background.downloadSettings(applicationContext)
        val queue = app.library.queue().map { it.episodeKey }
        val plan = DownloadCoordinator.run(app.library, queue, settings)
        for (name in plan.filesToDelete) File(app.downloadsFolder, name).delete()

        val work = WorkManager.getInstance(applicationContext)
        val records = app.library.downloads()
        val byKey = records.associateBy { it.episodeKey }
        val running = mutableSetOf<String>()
        for (info in work.getWorkInfosByTag(DownloadWorker.TAG).get()) {
            if (info.state.isFinished) continue
            val key = info.tags.firstOrNull { it.startsWith(EPISODE) }?.removePrefix(EPISODE) ?: continue
            val startedOnAny = ANY in info.tags
            val record = byKey[key]
            if (record != null &&
                DownloadRules.needsRestart(startedOnAny, DownloadRules.anyNetwork(record, settings.wifiOnly), info.state == WorkInfo.State.RUNNING)
            ) {
                work.cancelUniqueWork(uniqueName(key))
                continue
            }
            running += key
        }

        val actions = DownloadReconciler.reconcile(records, running)
        for (key in actions.cancel) work.cancelUniqueWork(uniqueName(key))
        for (key in actions.start) {
            val record = byKey[key] ?: continue
            val anyNetwork = DownloadRules.anyNetwork(record, settings.wifiOnly)
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(DownloadWorker.EPISODE_KEY to key))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (anyNetwork) NetworkType.CONNECTED else NetworkType.UNMETERED)
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                .addTag(DownloadWorker.TAG)
                .addTag(EPISODE + key)
                .addTag(if (anyNetwork) ANY else WIFI)
                .build()
            work.enqueueUniqueWork(uniqueName(key), ExistingWorkPolicy.REPLACE, request)
        }
        return Result.success()
    }

    internal companion object {
        const val EPISODE = "episode:"
        const val ANY = "net:any"
        const val WIFI = "net:wifi"

        fun uniqueName(episodeKey: String) = "download:$episodeKey"
    }
}
