// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.Worker
import androidx.work.WorkerParameters
import dk.queuecumber.app.R
import dk.queuecumber.app.background.Background.app
import dk.queuecumber.core.downloads.DownloadReconciler
import dk.queuecumber.core.downloads.EpisodeDownloader
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.download
import dk.queuecumber.core.storage.failDownload
import dk.queuecumber.core.storage.finishDownload
import dk.queuecumber.core.storage.markDownloading
import java.io.File
import java.time.Instant
import java.util.concurrent.CancellationException

/**
 * Downloads one episode. Runs as a foreground worker with a quiet
 * notification, so a long episode isn't cut off after ten minutes. A
 * failure is recorded for the rules, which retry with a back-off; this
 * worker itself never retries.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext.app
        val key = inputData.getString(EPISODE_KEY) ?: return Result.success()
        val record = app.library.download(key)
        if (record == null || (record.state != DownloadState.Queued && record.state != DownloadState.Downloading)) {
            return Result.success()
        }
        val episode = app.library.episode(key) ?: run {
            app.library.failDownload(key, Instant.now())
            return Result.success()
        }
        runCatching { setForegroundAsync(foregroundInfo(episode.title, 0, 0)).get() }
        app.library.markDownloading(key)

        val name = DownloadReconciler.fileName(episode)
        var lastShown = 0
        try {
            val bytes = EpisodeDownloader(app.appVersion, app.downloadsFolder).download(
                episode.enclosureUrl,
                name,
                isCancelled = { isStopped },
                onProgress = { done, total ->
                    val percent = if (total != null && total > 0) (done * 100 / total).toInt() else 0
                    if (percent >= lastShown + 5) {
                        lastShown = percent
                        runCatching { setForegroundAsync(foregroundInfo(episode.title, percent, 100)) }
                    }
                },
            )
            // Not wanted any more while it ran: the rules already let it go.
            if (!app.library.finishDownload(key, name, bytes, Instant.now())) File(app.downloadsFolder, name).delete()
        } catch (_: CancellationException) {
            // Cancelled by the rules or the system: the next sync decides.
        } catch (_: Exception) {
            if (!isStopped) app.library.failDownload(key, Instant.now())
        }
        return Result.success()
    }

    private fun foregroundInfo(title: String, progress: Int, max: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, applicationContext.getString(R.string.downloads_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.downloading))
            .setContentText(title)
            .setProgress(max, progress, max == 0)
            .setOngoing(true)
            .setSilent(true)
            .build()
        val id = NOTIFICATION_BASE + (inputData.getString(EPISODE_KEY)?.hashCode() ?: 0).mod(10_000)
        return ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val TAG = "download"
        const val EPISODE_KEY = "episodeKey"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_BASE = 20_000
    }
}
