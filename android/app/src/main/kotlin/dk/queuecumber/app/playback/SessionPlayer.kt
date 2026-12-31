// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dk.queuecumber.core.playback.PlaybackController
import dk.queuecumber.core.storage.ListeningSource

/**
 * The player the media session shows to the notification, headphones,
 * Bluetooth and the car. Their buttons go to the [PlaybackController],
 * not straight to ExoPlayer, so what they do is recorded and saved like a
 * tap in the app. Next and previous are always offered: they skip time,
 * or move between episodes when the setting says so.
 *
 * A ForwardingSimpleBasePlayer rather than a ForwardingPlayer: the session
 * reads the commands from the state, so they can't be replaced by the
 * wrapped player's own when that reports a change.
 */
@OptIn(UnstableApi::class)
class SessionPlayer(
    player: Player,
    private val controller: () -> PlaybackController,
    private val source: () -> ListeningSource = { ListeningSource.Remote },
) : ForwardingSimpleBasePlayer(player) {
    override fun getState(): State {
        val settings = controller().settings
        val state = super.getState()
        return state.buildUpon()
            .setAvailableCommands(state.availableCommands.buildUpon().addAll(*always).build())
            .setSeekForwardIncrementMs((settings.skipForward * 1000).toLong())
            .setSeekBackIncrementMs((settings.skipBack * 1000).toLong())
            .build()
    }

    /** The skip settings changed: the session and notification pick up the new increments. */
    fun settingsChanged() = invalidateState()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val playback = controller()
        when {
            !playWhenReady -> playback.pause()
            playback.current == null -> playback.playQueue(source())
            else -> playback.resume(source())
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val playback = controller()
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> playback.nextCommand(source())
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> playback.previousCommand()
            Player.COMMAND_SEEK_FORWARD -> playback.skipForward()
            Player.COMMAND_SEEK_BACK -> playback.skipBack()
            else -> playback.seek(positionMs / 1000.0)
        }
        return Futures.immediateVoidFuture()
    }

    /**
     * A media browser (Android Auto, an assistant) picked something: an
     * episode by its media id, a series by name ("play Genstart on
     * Queuecumber"), or nothing in particular ("play podcasts"), which
     * plays Up Next. Through the controller, so it is
     * recorded as played from the car's screen, like CarPlay on iOS.
     */
    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        val playback = controller()
        val picked = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
        val key = picked?.mediaId?.let(CarLibrary::episodeKey)
        if (key != null) playback.play(key, ListeningSource.Car) else playback.playForVoice(picked?.requestMetadata?.searchQuery, ListeningSource.Car)
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        controller().setSpeed(playbackParameters.speed.toDouble())
        return Futures.immediateVoidFuture()
    }

    private companion object {
        val always = intArrayOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS,
        )
    }
}
