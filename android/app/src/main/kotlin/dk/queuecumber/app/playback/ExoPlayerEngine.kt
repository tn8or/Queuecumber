// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import dk.queuecumber.core.playback.PlayerEngine
import java.util.UUID

/**
 * [PlayerEngine] on top of Media3's ExoPlayer. Use it on the main thread.
 *
 * ExoPlayer already does what the iOS engine has to work around:
 * `currentPosition` is the seek target as soon as a seek starts, and it
 * holds output while it fetches the new position. Seeks are exact, so a
 * video doesn't land on the nearest keyframe.
 *
 * @param describe what the notification, lock screen and car show for the
 *   item being loaded. Called from [load].
 */
@OptIn(UnstableApi::class)
class ExoPlayerEngine(
    val player: ExoPlayer,
    private val describe: () -> MediaMetadata? = { null },
) : PlayerEngine {
    override var onFinish: (() -> Unit)? = null

    /**
     * Called when the player stopped by itself: audio focus lost for good
     * (a call, another app), headphones unplugged, or an error. The
     * controller has to hear about it, or it would think it's still playing.
     */
    var onStoppedByItself: ((PlaybackException?) -> Unit)? = null

    /** The id of the item [load] put in, so an end reported for an older item is ignored. */
    private var loadedId: String? = null

    init {
        player.setSeekParameters(SeekParameters.EXACT)
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState != Player.STATE_ENDED) return
                    val id = player.currentMediaItem?.mediaId ?: return
                    if (id == loadedId) onFinish?.invoke()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (playWhenReady) return
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                    ) {
                        onStoppedByItself?.invoke(null)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    onStoppedByItself?.invoke(error)
                }
            },
        )
    }

    override val currentTime: Double
        get() = if (player.currentMediaItem == null) 0.0 else player.currentPosition.coerceAtLeast(0) / 1000.0

    override val duration: Double?
        get() {
            val ms = player.duration
            return if (ms == C.TIME_UNSET || ms <= 0) null else ms / 1000.0
        }

    override fun load(url: String, startAt: Double) {
        val id = UUID.randomUUID().toString()
        loadedId = id
        val item = MediaItem.Builder()
            .setMediaId(id)
            .setUri(url)
            .setMediaMetadata(describe() ?: MediaMetadata.EMPTY)
            .build()
        // Starts paused: the controller plays it when it should.
        player.playWhenReady = false
        player.setMediaItem(item, (startAt * 1000).toLong())
        player.prepare()
    }

    override fun play(rate: Float) {
        player.setPlaybackSpeed(rate)
        if (player.playbackState == Player.STATE_IDLE && player.currentMediaItem != null) {
            // After an error: try again from where it was.
            player.prepare()
        }
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun seek(to: Double) {
        player.seekTo((to * 1000).toLong())
    }

    override fun unload() {
        loadedId = null
        player.stop()
        player.clearMediaItems()
    }

    companion object {
        /** An ExoPlayer set up for spoken audio: audio focus, pause when headphones come out, kept awake over the network. */
        fun buildPlayer(context: Context): ExoPlayer = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }
}
