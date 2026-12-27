// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import dk.queuecumber.app.background.Background.app
import dk.queuecumber.core.feeds.FeedFetcher
import dk.queuecumber.core.net.UrlConnectionTransport
import dk.queuecumber.core.queue.QueueMaintainer
import dk.queuecumber.core.refresh.FeedRefresher
import dk.queuecumber.core.refresh.asSource

/** Syncs with the other devices (if on), refreshes the feeds that are due, ranks the queue again, then lets the downloads follow. */
class RefreshWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext.app
        val refresher = FeedRefresher(FeedFetcher(app.appVersion, UrlConnectionTransport()).asSource())
        val force = inputData.getBoolean(FORCE, false)
        val only = inputData.getStringArray(ONLY)?.toSet()
        // The hourly refresh syncs too, as on iOS, so the other devices' changes arrive meanwhile.
        if (only == null) runCatching { app.syncer.sync() }
        refresher.refreshAll(app.library, force = force, only = only)
        QueueMaintainer().rebuild(app.library)
        Background.syncDownloads(applicationContext)
        return Result.success()
    }

    companion object {
        const val FORCE = "force"
        const val ONLY = "only"
    }
}
