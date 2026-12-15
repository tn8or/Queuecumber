// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dk.queuecumber.core.playback.PlaybackController
import dk.queuecumber.core.storage.ListeningSource

/**
 * The player the media session shows to the notification, headphones,
 * Bluetooth and the car. Their buttons go to the [PlaybackController],
 * not straight to ExoPlayer, so what they do is recorded and saved like a
 * tap in the app. Next and previous are always offered: they skip time,
 * or move between episodes when the setting says so.
 */
@OptIn(UnstableApi::class)
class SessionPlayer(
    player: Player,
    private val controller: () -> PlaybackController,
    private val source: () -> ListeningSource = { ListeningSource.Remote },
) : ForwardingPlayer(player) {
    override fun play() {
        val playback = controller()
        if (playback.current == null) playback.playQueue(source()) else playback.resume(source())
    }

    override fun pause() = controller().pause()

    override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) play() else pause()

    override fun seekToNext() = controller().nextCommand(source())

    override fun seekToNextMediaItem() = controller().nextCommand(source())

    override fun seekToPrevious() = controller().previousCommand()

    override fun seekToPreviousMediaItem() = controller().previousCommand()

    override fun seekForward() = controller().skipForward()

    override fun seekBack() = controller().skipBack()

    override fun seekTo(positionMs: Long) = controller().seek(positionMs / 1000.0)

    override fun setPlaybackSpeed(speed: Float) = controller().setSpeed(speed.toDouble())

    override fun getSeekForwardIncrement(): Long = (controller().settings.skipForward * 1000).toLong()

    override fun getSeekBackIncrement(): Long = (controller().settings.skipBack * 1000).toLong()

    override fun isCommandAvailable(command: Int): Boolean =
        command in always || super.isCommandAvailable(command)

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon().addAll(*always.toIntArray()).build()

    private companion object {
        val always = listOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SEEK_BACK,
        )
    }
}
