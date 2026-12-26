// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.core.downloads.DownloadSettings
import java.util.concurrent.TimeUnit

/**
 * The work the app does in the background, through WorkManager (the
 * counterpart of iOS's background refresh and background URLSession):
 * refreshing feeds about once an hour while there is a network, keeping
 * the queue ranked, downloading what the rules say, and finding topics
 * while charging.
 */
object Background {
    internal const val REFRESH = "refresh"
    internal const val REFRESH_NOW = "refresh-now"
    internal const val SYNC_DOWNLOADS = "sync-downloads"
    internal const val SYNC_GROUP = "sync-group"
    internal const val TOPICS = "topics"

    /** At app start: the hourly refresh, kept if it is already scheduled, and a download sync. */
    fun schedule(context: Context) {
        val work = WorkManager.getInstance(context)
        val hourly = PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork(REFRESH, ExistingPeriodicWorkPolicy.KEEP, hourly)
        syncDownloads(context)
    }

    /** Refreshes now: pull to refresh ([force]), or the shows an import just added ([only]). */
    fun refreshNow(context: Context, force: Boolean = true, only: Set<String>? = null) {
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf(RefreshWorker.FORCE to force, RefreshWorker.ONLY to only?.toTypedArray()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(REFRESH_NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Applies the download rules to the current queue. Runs one at a time, in order. */
    fun syncDownloads(context: Context) {
        val request = OneTimeWorkRequestBuilder<DownloadSyncWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(SYNC_DOWNLOADS, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Syncs with the other devices, if it's on, once there is a network. Runs one at a time, in order. */
    fun syncGroup(context: Context) {
        if (!context.app.settings.syncEnabled) return
        val request = OneTimeWorkRequestBuilder<GroupSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SYNC_GROUP, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * Finds topics once the phone is charging, as iOS's background task: asked
     * for when the app goes to the background, at the earliest after 15
     * minutes, or 6 hours when every episode already has its topics. One
     * that is running is left to finish. Blocking: call it off the main thread.
     */
    fun tagTopicsWhileCharging(context: Context, allTagged: Boolean) {
        val work = WorkManager.getInstance(context)
        val running = runCatching { work.getWorkInfosForUniqueWork(TOPICS).get(5, TimeUnit.SECONDS) }
            .getOrNull().orEmpty().any { it.state == WorkInfo.State.RUNNING }
        val request = OneTimeWorkRequestBuilder<TopicWorker>()
            .setInitialDelay(if (allTagged) 6L * 60 else 15L, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .build()
        work.enqueueUniqueWork(TOPICS, if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, request)
    }

    /** The download settings from the Profile tab. */
    fun downloadSettings(context: Context): DownloadSettings = context.app.settings.downloads

    internal val Context.app: QueuecumberApplication
        get() = applicationContext as QueuecumberApplication
}
