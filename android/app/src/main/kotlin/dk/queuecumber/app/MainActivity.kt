// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import android.content.ComponentName
import android.content.Intent
import android.provider.MediaStore
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dk.queuecumber.app.playback.PlaybackService
import dk.queuecumber.app.ui.QueuecumberApp
import dk.queuecumber.core.storage.ListeningSource

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = (application as QueuecumberApplication).model
        setContent { QueuecumberApp(model) }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** A voice request to play: Up Next, from the top. */
    private fun handle(intent: Intent?) {
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            (application as QueuecumberApplication).graph.playback.playQueue(ListeningSource.Remote)
        }
    }

    private var session: ListenableFuture<MediaController>? = null

    /** Connects to the playback service while visible, so it is running when playback starts. */
    override fun onStart() {
        super.onStart()
        // Back in front: show what the background refresh and downloads did.
        (application as QueuecumberApplication).model.reload()
        (application as QueuecumberApplication).model.cameToFront()
        session = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        (application as QueuecumberApplication).model.wentToBackground()
        session?.let(MediaController::releaseFuture)
        session = null
        super.onStop()
    }
}
