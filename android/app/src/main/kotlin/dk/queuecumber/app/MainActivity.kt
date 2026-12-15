// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dk.queuecumber.app.playback.PlaybackService
import dk.queuecumber.app.ui.QueuecumberApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = (application as QueuecumberApplication).model
        setContent { QueuecumberApp(model) }
    }

    private var session: ListenableFuture<MediaController>? = null

    /** Connects to the playback service while visible, so it is running when playback starts. */
    override fun onStart() {
        super.onStart()
        // Back in front: show what the background refresh and downloads did.
        (application as QueuecumberApplication).model.reload()
        session = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        session?.let(MediaController::releaseFuture)
        session = null
        super.onStop()
    }
}
