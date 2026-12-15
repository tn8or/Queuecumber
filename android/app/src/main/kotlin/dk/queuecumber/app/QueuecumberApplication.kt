// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaMetadata
import dk.queuecumber.app.playback.ExoPlayerEngine
import dk.queuecumber.app.playback.ListeningContexts
import dk.queuecumber.app.playback.SessionPlayer
import dk.queuecumber.core.playback.PlaybackController
import dk.queuecumber.core.storage.Library

class QueuecumberApplication : Application() {
    /** Built on first use, on the main thread. */
    val graph: AppGraph by lazy { AppGraph(this) }
}

/**
 * The app's long-lived parts, which the activity, the playback service and
 * (later) the car share: the library, the player and the controller. The
 * counterpart of the iOS AppModel's wiring. Main thread only.
 */
class AppGraph(context: Context, databaseName: String = "library.sqlite") {
    private val appContext = context.applicationContext

    val library: Library = Library.open(appContext.getDatabasePath(databaseName).apply { parentFile?.mkdirs() }.path)

    val engine: ExoPlayerEngine = ExoPlayerEngine(ExoPlayerEngine.buildPlayer(appContext)) { describeCurrent() }

    val playback: PlaybackController = PlaybackController(library, engine)

    /**
     * What the media session shows. One for the app's lifetime: it listens
     * to the player, so a new one per service start would leave the old
     * ones attached.
     */
    val sessionPlayer: SessionPlayer by lazy { SessionPlayer(engine.player, { playback }) }

    private val main = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            runCatching { playback.tick() }
            ticking = playback.current != null
            if (ticking) main.postDelayed(this, TICK_MILLIS)
        }
    }
    private var ticking = false

    init {
        playback.context = { ListeningContexts.current(appContext) }
        playback.onStateChange = { keepTicking() }
        engine.onStoppedByItself = { playback.pause() }
        // The episode played last, paused where it was left.
        runCatching { playback.restoreLastPlayed() }
    }

    /** Every 5 seconds while an episode is loaded: save the position, check for "played", run the sleep timer. */
    private fun keepTicking() {
        if (playback.current == null) {
            main.removeCallbacks(ticker)
            ticking = false
        } else if (!ticking) {
            ticking = true
            main.postDelayed(ticker, TICK_MILLIS)
        }
    }

    private fun describeCurrent(): MediaMetadata? {
        val episode = playback.current ?: return null
        val show = library.podcast(episode.podcastKey)
        val artwork = episode.artworkUrl ?: show?.artworkUrl
        return MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(show?.title)
            .setAlbumTitle(show?.title)
            .setArtworkUri(artwork?.let(Uri::parse))
            .setMediaType(if (episode.isVideo) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
    }

    private companion object {
        const val TICK_MILLIS = 5_000L
    }
}
