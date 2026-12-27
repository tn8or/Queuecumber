// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.background

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import dk.queuecumber.app.background.Background.app

/**
 * One sync with the other devices. When something came in from one, the feeds
 * are refreshed (new series need their episodes) and the queue ranked again.
 */
class GroupSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val received = applicationContext.app.syncer.sync() ?: return Result.success()
        if (received > 0) Background.refreshNow(applicationContext, force = false)
        return Result.success()
    }
}
