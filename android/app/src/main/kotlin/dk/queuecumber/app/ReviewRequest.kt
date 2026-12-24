// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import android.app.Activity
import android.app.UiModeManager
import android.content.res.Configuration
import com.google.android.play.core.review.ReviewManagerFactory
import dk.queuecumber.core.playback.ReviewPrompt
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Asks for a rating, with Google Play's own prompt, at a quiet moment once
 * someone has finished enough episodes (ReviewPrompt, ReviewRequest.swift).
 * Play decides whether the prompt shows; it never does for an app not
 * installed from Play, so debug builds and CI see nothing.
 */
object ReviewRequest {
    /** Someone who opens the app to play something gets to do that. */
    private const val SETTLE_MILLIS = 4_000L

    /** Call when the activity comes to the front; cancelled when it leaves. */
    suspend fun maybeAsk(activity: Activity) {
        val app = activity.application as QueuecumberApplication
        delay(SETTLE_MILLIS)
        if (!isQuiet(activity, app)) return
        val due = withContext(Dispatchers.IO) {
            runCatching { ReviewPrompt.isDue(app.library, app.settings.reviewLastAsked) }.getOrDefault(false)
        }
        if (!due || !isQuiet(activity, app)) return
        app.settings.reviewLastAsked = Instant.now()
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            if (request.isSuccessful && !activity.isFinishing) manager.launchReviewFlow(activity, request.result)
        }
    }

    /** Nothing playing, no problem showing, no series open over the tabs, and not in a car. */
    private fun isQuiet(activity: Activity, app: QueuecumberApplication): Boolean {
        val model = app.model
        val inCar = activity.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_CAR
        return !model.player.isPlaying && model.problem == null && model.sharedSeries == null && !inCar
    }
}
