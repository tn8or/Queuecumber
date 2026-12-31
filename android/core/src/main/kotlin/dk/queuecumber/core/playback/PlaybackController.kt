// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.storage.AudioRoute
import dk.queuecumber.core.storage.DeviceKind
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.QueueOrigin
import dk.queuecumber.core.storage.lastPlayedEpisode
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.queueEntry
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.removeFromQueue
import dk.queuecumber.core.storage.savePosition
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The part of a media player the controller needs: ExoPlayer in the app, a
 * fake in tests. Called on one thread (the app's main thread).
 */
interface PlayerEngine {
    /** Seconds into the current item. */
    val currentTime: Double

    /** Length of the current item, once known. */
    val duration: Double?

    /** Called when the current item plays to its end. */
    var onFinish: (() -> Unit)?

    fun load(url: String, startAt: Double)
    fun play(rate: Float)
    fun pause()
    fun seek(to: Double)
    fun unload()
}

/** User settings for playback (device-local). Same defaults as iOS. */
data class PlaybackSettings(
    /** Start the next episode in the queue when one ends. Off by default. */
    val autoplay: Boolean = false,
    val skipBack: Double = 15.0,
    val skipForward: Double = 30.0,
    /** Next/previous (headphones, car, notification) jump between episodes instead of skipping time. */
    val buttonsSkipEpisodes: Boolean = false,
    /**
     * An episode counts as played within its last [completionTail] seconds,
     * or past [completionFraction] of its length. The tail rule only applies
     * to episodes longer than [completionTailMinimumLength], so trailers
     * don't count as played the moment they start.
     */
    val completionTail: Double = 120.0,
    val completionTailMinimumLength: Double = 10 * 60.0,
    val completionFraction: Double = 0.9,
) {
    companion object {
        val speedRange = 0.5..3.0
    }
}

/** What the app knows about the moment an event happens, for the listening history. */
data class ListeningContext(
    val route: AudioRoute? = null,
    val device: DeviceKind? = null,
    val timeZone: String? = ZoneId.systemDefault().id,
)

sealed interface SleepTimer {
    data class After(val seconds: Double) : SleepTimer
    data object EndOfEpisode : SleepTimer
}

/**
 * Plays episodes from the queue and keeps the library up to date: where
 * you are, what you finished, and what you skipped. The app calls [tick]
 * every few seconds while playing. A port of the iOS PlaybackController;
 * the tests are ported with it. Not thread-safe: use it from one thread.
 *
 * @param mediaUrl where to play an episode from: its downloaded file when
 *   there is one, otherwise its enclosure URL.
 */
class PlaybackController(
    private val library: Library,
    private val engine: PlayerEngine,
    var settings: PlaybackSettings = PlaybackSettings(),
    private val mediaUrl: (Episode) -> String = { it.enclosureUrl },
    private val clock: () -> Instant = Instant::now,
) {
    var current: Episode? = null
        private set
    var isPlaying = false
        private set
    var speed = 1.0
        private set
    var sleepTimer: SleepTimer? = null
        private set

    /**
     * Called whenever the controller takes an episode out of the queue or
     * moves to another episode on its own (for example when one ends).
     */
    var onQueueChange: (() -> Unit)? = null

    /** Called after anything above (current, playing, speed, timer) may have changed. */
    var onStateChange: (() -> Unit)? = null

    /** The context recorded with each listening event. */
    var context: () -> ListeningContext = { ListeningContext() }

    private var sleepDeadline: Instant? = null
    private var completedThisPlay = false

    /** `started` is recorded once per opened episode, not on every resume. */
    private var startedThisPlay = false
    private var openedFrom: ListeningSource? = null

    /** Since the current episode was opened: seconds played, and seconds jumped forward. */
    private var heardThisPlay = 0.0
    private var skippedForwardThisPlay = 0.0
    private var lastObservedTime = 0.0

    /**
     * Whether the current episode has played or been moved since it was
     * opened. Until then its saved position stands: the player may not
     * have reached it yet, and saving would move it back.
     */
    private var movedThisPlay = false
    private var loadedAt = 0.0

    /**
     * When the user last did something with the player here, or when the
     * restored episode was last played. A play from another device only
     * replaces what's loaded when it is newer.
     */
    private var touchedAt: Instant? = null

    init {
        engine.onFinish = { handleFinish() }
    }

    // Starting and stopping

    /** Plays an episode from where it was left (from the start if it was finished). */
    fun play(episodeKey: String, source: ListeningSource = ListeningSource.Other) {
        if (current?.key == episodeKey) {
            resume(source)
            return
        }
        open(episodeKey, playing = true, source = source)
    }

    /**
     * Puts the episode played most recently back in the player, paused at
     * its saved position: at launch, and when another device played
     * something newer. Does nothing while playing, or when that episode is
     * already loaded there. Records and saves nothing for the episode it
     * replaces.
     *
     * @return whether it loaded or moved an episode.
     */
    fun restoreLastPlayed(): Boolean {
        if (isPlaying) return false
        val state = library.lastPlayedEpisode() ?: return false
        val touched = touchedAt
        if (touched != null && (state.lastPlayedAt ?: Instant.MIN) <= touched) return false
        if (current?.key == state.episodeKey) {
            if (abs(playerTime - state.position) <= 1) return false
            engine.seek(state.position)
            loadedAt = state.position
            lastObservedTime = state.position
            movedThisPlay = false
            touchedAt = state.lastPlayedAt
            changed()
            return true
        }
        open(state.episodeKey, playing = false, source = ListeningSource.Other, recordLeaving = false)
        if (current?.key != state.episodeKey) return false
        touchedAt = state.lastPlayedAt
        return true
    }

    /**
     * Makes [episodeKey] the current episode, playing or paused. Leaving a
     * started, unfinished episode for another one records `switched`.
     */
    private fun open(episodeKey: String, playing: Boolean, source: ListeningSource, recordLeaving: Boolean = true) {
        if (recordLeaving) saveCurrentPosition()
        val episode = library.episode(episodeKey) ?: return
        val leaving = current
        if (recordLeaving && leaving != null && leaving.key != episodeKey && startedThisPlay && !completedThisPlay) {
            library.record(event(ListeningEventKind.Switched, leaving, source))
        }
        openedFrom = source
        val state = library.playState(episodeKey)
        val start = if (state?.completedAt == null) state?.position ?: 0.0 else 0.0
        speed = library.podcast(episode.podcastKey)?.playbackSpeed ?: 1.0

        current = episode
        completedThisPlay = false
        startedThisPlay = false
        movedThisPlay = false
        isPlaying = false
        heardThisPlay = 0.0
        skippedForwardThisPlay = 0.0
        lastObservedTime = start
        loadedAt = start
        touchedAt = clock()
        engine.load(mediaUrl(episode), start)
        if (playing) resume() else changed()
    }

    /** Plays the first episode in the queue. */
    fun playQueue(source: ListeningSource = ListeningSource.Other) {
        library.queue().firstOrNull()?.let { play(it.episodeKey, source) }
    }

    /**
     * Plays what the assistant was asked for ([VoiceRequest]). A name that fits
     * no series plays Up Next: Android's guidance is to play something rather
     * than nothing. With Up Next empty, the loaded episode goes on.
     */
    fun playForVoice(query: String?, source: ListeningSource) {
        val key = library.episodeForVoice(query) ?: library.queue().firstOrNull()?.episodeKey
        if (key != null) play(key, source) else resume(source)
    }

    /** @param source where the user pressed play; when null, where the episode was opened from. */
    fun resume(source: ListeningSource? = null) {
        val episode = current ?: return
        if (isPlaying) return
        engine.play(speed.toFloat())
        isPlaying = true
        movedThisPlay = true
        touchedAt = clock()
        if (!startedThisPlay) {
            startedThisPlay = true
            runCatching { library.record(event(ListeningEventKind.Started, episode, source ?: openedFrom)) }
        }
        changed()
    }

    fun pause() {
        if (!isPlaying) return
        observeProgress()
        engine.pause()
        isPlaying = false
        touchedAt = clock()
        runCatching { saveCurrentPosition() }
        changed()
    }

    fun togglePlayPause() = if (isPlaying) pause() else resume()

    // Moving around

    fun skipForward() = seekBy(settings.skipForward)

    fun skipBack() = seekBy(-settings.skipBack)

    fun seek(to: Double) {
        if (current == null) return
        val upper = engine.duration ?: Double.MAX_VALUE
        val target = min(max(0.0, to), upper)
        observeProgress()
        skippedForwardThisPlay += max(0.0, target - playerTime)
        movedThisPlay = true
        touchedAt = clock()
        engine.seek(target)
        lastObservedTime = target
        runCatching { saveCurrentPosition() }
        changed()
    }

    private fun seekBy(delta: Double) = seek(playerTime + delta)

    /** The "next" button on headphones, in the car or in the notification. */
    fun nextCommand(source: ListeningSource = ListeningSource.Remote) {
        if (settings.buttonsSkipEpisodes) skipToNextEpisode(source = source) else skipForward()
    }

    /** The "previous" button: back in time, or to the start of the episode. */
    fun previousCommand() {
        if (settings.buttonsSkipEpisodes) seek(0.0) else skipBack()
    }

    /**
     * Leaves the current episode for the next one in the queue. An
     * unfinished episode leaves the queue and counts as skipped, or, when
     * [holdAgainstShow] is false ("Skip this episode"), as dismissed.
     */
    fun skipToNextEpisode(holdAgainstShow: Boolean = true, source: ListeningSource = ListeningSource.Player) {
        val episode = current ?: return playQueue(source)
        if (!completedThisPlay && library.playState(episode.key)?.completedAt == null) {
            saveCurrentPosition()
            val kind = if (holdAgainstShow) ListeningEventKind.Skipped else ListeningEventKind.Dismissed
            library.record(event(kind, episode, source))
        }
        library.removeFromQueue(episode.key)
        advance(autoplay = true)
        onQueueChange?.invoke()
    }

    /**
     * Records what the user did with an episode that isn't playing (taken
     * out of Up Next, say), with the same context as playback events.
     */
    fun record(kind: ListeningEventKind, episode: Episode, source: ListeningSource) {
        if (episode.key == current?.key) {
            library.record(event(kind, episode, source))
            return
        }
        val state = library.playState(episode.key)
        val position = if (state?.completedAt == null) state?.position ?: 0.0 else 0.0
        val speed = library.podcast(episode.podcastKey)?.playbackSpeed ?: 1.0
        library.record(event(kind, episode, source, position, episode.duration, speed))
    }

    // Speed and sleep

    /** Sets the playback speed for the current episode's show. */
    fun setSpeed(newSpeed: Double) {
        val clamped = newSpeed.coerceIn(PlaybackSettings.speedRange)
        speed = clamped
        if (isPlaying) engine.play(clamped.toFloat())
        current?.podcastKey?.let { library.setPlaybackSpeed(clamped, it) }
        changed()
    }

    fun setSleepTimer(timer: SleepTimer?) {
        sleepTimer = timer
        sleepDeadline = if (timer is SleepTimer.After) {
            clock().plus(Duration.ofMillis((timer.seconds * 1000).toLong()))
        } else {
            null
        }
        changed()
    }

    // Periodic work

    /** Saves the position, marks the episode played once it's past the completion point, and runs the sleep timer. */
    fun tick() {
        val episode = current ?: return
        observeProgress()
        if (isPlaying) saveCurrentPosition()
        if (!completedThisPlay && isPastCompletionPoint()) complete(episode)
        val deadline = sleepDeadline
        if (deadline != null && clock() >= deadline) {
            pause()
            setSleepTimer(null)
        }
    }

    /** Where playback is: until the episode has played or moved, where it was loaded. */
    val position: Double
        get() = playerTime

    // Internals

    private fun changed() = onStateChange?.invoke()

    /**
     * Counts playback moving forward since the last look as heard. A player
     * that reports an earlier time on its own (still at 0 just after
     * loading at a saved position) is ignored.
     */
    private fun observeProgress() {
        if (current == null) return
        val time = engine.currentTime
        if (time <= lastObservedTime) return
        heardThisPlay += time - lastObservedTime
        lastObservedTime = time
    }

    private fun isPastCompletionPoint(): Boolean {
        val duration = engine.duration ?: return false
        if (duration <= 0) return false
        val time = engine.currentTime
        val inTail = duration > settings.completionTailMinimumLength && duration - time <= settings.completionTail
        return inTail || time / duration >= settings.completionFraction
    }

    /** Marks the episode played and takes it out of the queue, once per play. */
    private fun complete(episode: Episode) {
        completedThisPlay = true
        touchedAt = clock()
        library.markCompleted(episode.key, clock())
        library.record(event(ListeningEventKind.Finished, episode, openedFrom))
        library.removeFromQueue(episode.key)
        onQueueChange?.invoke()
    }

    private fun handleFinish() {
        val episode = current ?: return
        if (!completedThisPlay) runCatching { complete(episode) }
        val stopHere = sleepTimer == SleepTimer.EndOfEpisode
        if (stopHere) setSleepTimer(null)
        runCatching { advance(autoplay = settings.autoplay && !stopHere) }
        onQueueChange?.invoke()
    }

    /** Moves on: the next in the queue, playing or paused, or nothing when the queue is empty. */
    private fun advance(autoplay: Boolean) {
        val leaving = current
        current = null
        isPlaying = false
        val next = library.queue().firstOrNull { it.episodeKey != leaving?.key }
        if (next == null) {
            engine.unload()
            changed()
            return
        }
        open(next.episodeKey, playing = autoplay, source = ListeningSource.Automatic)
    }

    /**
     * A listening event for [episode] now, with its place in the queue and
     * the app's context. Position, length and speed default to the player's.
     */
    private fun event(
        kind: ListeningEventKind,
        episode: Episode,
        source: ListeningSource?,
        position: Double? = null,
        duration: Double? = null,
        speed: Double? = null,
    ): ListeningEvent {
        val entry = library.queueEntry(episode.key)
        val context = context()
        val isCurrent = episode.key == current?.key && kind != ListeningEventKind.Started
        if (isCurrent) observeProgress()
        return ListeningEvent(
            episodeKey = episode.key,
            podcastKey = episode.podcastKey,
            kind = kind,
            at = clock(),
            position = position ?: engine.currentTime,
            duration = duration ?: engine.duration ?: episode.duration,
            source = source,
            queuePosition = entry?.position,
            queueReason = if (entry?.origin == QueueOrigin.Manual) "manual" else entry?.reason,
            speed = speed ?: this.speed,
            route = context.route,
            device = context.device,
            timeZone = context.timeZone,
            heard = if (isCurrent) heardThisPlay else null,
            skippedForward = if (isCurrent) skippedForwardThisPlay else null,
        )
    }

    private val playerTime: Double
        get() = if (movedThisPlay) engine.currentTime else loadedAt

    private fun saveCurrentPosition() {
        val episode = current ?: return
        // A finished episode is left at the start for next time.
        if (completedThisPlay || !movedThisPlay) return
        library.savePosition(engine.currentTime, episode.key, clock())
    }
}
