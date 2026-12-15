// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication

/**
 * Keeps playing with the app in the background, and shows the episode in
 * the notification, on the lock screen and to Bluetooth devices. Media3
 * makes it a foreground service while playing. The player and the
 * controller live in the application, so they outlast this service.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val graph = (application as QueuecumberApplication).graph
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, SessionPlayer(graph.engine.player, { graph.playback }))
            .setSessionActivity(openApp)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiped away while paused: nothing to keep running for. Playing on is the point of a podcast app. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        // The player belongs to the application; only the session goes.
        session?.release()
        session = null
        super.onDestroy()
    }
}
