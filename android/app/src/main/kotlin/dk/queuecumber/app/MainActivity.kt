// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import android.Manifest
import android.app.SearchManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.provider.MediaStore
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dk.queuecumber.app.playback.PlaybackService
import dk.queuecumber.app.ui.QueuecumberApp
import dk.queuecumber.core.storage.ListeningSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    // Download progress shows outside the app only with this; nothing else depends on the answer.
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = (application as QueuecumberApplication).model
        model.askForNotifications = ::askForNotifications
        setContent { QueuecumberApp(model) }
        if (savedInstanceState == null) handle(intent)
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onDestroy() {
        val model = (application as QueuecumberApplication).model
        if (model.askForNotifications == ::askForNotifications) model.askForNotifications = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** A voice request to play: Up Next, or the series it names. A share page link: that series, ready to follow. */
    private fun handle(intent: Intent?) {
        val app = application as QueuecumberApplication
        when (intent?.action) {
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ->
                app.graph.playback.playForVoice(intent.getStringExtra(SearchManager.QUERY), ListeningSource.Remote)
            Intent.ACTION_VIEW -> intent.dataString?.let(app.model::openShared)
        }
    }

    private var session: ListenableFuture<MediaController>? = null
    private var review: Job? = null

    /** Connects to the playback service while visible, so it is running when playback starts. */
    override fun onStart() {
        super.onStart()
        // Back in front: show what the background refresh and downloads did.
        (application as QueuecumberApplication).model.reload()
        (application as QueuecumberApplication).model.cameToFront()
        session = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        review = lifecycleScope.launch { ReviewRequest.maybeAsk(this@MainActivity) }
    }

    override fun onStop() {
        review?.cancel()
        review = null
        (application as QueuecumberApplication).model.wentToBackground()
        session?.let(MediaController::releaseFuture)
        session = null
        super.onStop()
    }
}
