// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dk.queuecumber.app.MainActivity
import dk.queuecumber.app.QueuecumberApplication
import java.util.concurrent.Executors

/**
 * Keeps playing with the app in the background, and shows the episode in
 * the notification, on the lock screen and to Bluetooth devices. Media3
 * makes it a foreground service while playing. The player and the
 * controller live in the application, so they outlast this service.
 *
 * A library service, so Android Auto can browse Up Next, Topics, Latest
 * and Library ([CarLibrary]) and play from them.
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null

    /** Library reads for the browser, off the main thread, one at a time. */
    private val reads = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun onCreate() {
        super.onCreate()
        val graph = (application as QueuecumberApplication).graph
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val app = application as QueuecumberApplication
        val browser = CarLibrary(this, app.library, app.artwork)
        session = MediaLibrarySession.Builder(this, graph.sessionPlayer, Browsing(browser))
            .setSessionActivity(openApp)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    @androidx.annotation.OptIn(UnstableApi::class)
    private inner class Browsing(private val browser: CarLibrary) : MediaLibrarySession.Callback {
        private fun mayBrowse(controller: MediaSession.ControllerInfo) =
            BrowserAccess.mayBrowse(controller.packageName, controller.isTrusted, packageName)

        /**
         * Every controller gets play, pause and skip (the notification,
         * headphones); only [BrowserAccess] callers may browse the library
         * or pick what plays.
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (mayBrowse(controller)) return super.onConnect(session, controller)
            val player = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS)
                .setAvailablePlayerCommands(player)
                .build()
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            if (mayBrowse(browser)) LibraryResult.ofItem(this.browser.root(), params) else LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED),
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = reads.submit<LibraryResult<ImmutableList<MediaItem>>> {
            if (!mayBrowse(browser)) return@submit LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            val children = runCatching { this.browser.children(parentId) }.getOrNull()
                ?: return@submit LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            val from = (page.coerceAtLeast(0).toLong() * pageSize.coerceAtLeast(1)).coerceAtMost(children.size.toLong()).toInt()
            val to = (from + pageSize.coerceAtLeast(1)).coerceAtMost(children.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(children.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = reads.submit<LibraryResult<MediaItem>> {
            if (!mayBrowse(browser)) return@submit LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            runCatching { this.browser.item(mediaId) }.getOrNull()?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        /** Passed on as they are: the session player plays them through the controller. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            if (mayBrowse(controller)) Futures.immediateFuture(mediaItems) else Futures.immediateFailedFuture(SecurityException("not allowed to pick episodes"))
    }

    /** Swiped away while paused: nothing to keep running for. Playing on is the point of a podcast app. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        // The player (and the SessionPlayer around it) belong to the application; only the session goes.
        session?.release()
        session = null
        reads.shutdown()
        super.onDestroy()
    }
}
