// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.storage.AudioRoute
import dk.queuecumber.core.storage.DeviceKind
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningEventKind.Dismissed
import dk.queuecumber.core.storage.ListeningEventKind.Finished
import dk.queuecumber.core.storage.ListeningEventKind.Skipped
import dk.queuecumber.core.storage.ListeningEventKind.Started
import dk.queuecumber.core.storage.ListeningEventKind.Switched
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.listeningEvents
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.setQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from QueuecumberKit/Tests/PlaybackTests/PlaybackControllerTests.swift. */
class PlaybackControllerTest {
    private val fixture = PlaybackFixture()
    private val library = fixture.library
    private val engine = fixture.engine
    private val keys = fixture.keys
    private val showKey = fixture.showKey

    private fun controller(settings: PlaybackSettings = PlaybackSettings()) =
        PlaybackController(library, engine, settings, clock = { start })

    private fun kinds() = library.listeningEvents().map { it.kind }

    @Test fun defaults() {
        val settings = PlaybackSettings()
        assertFalse(settings.autoplay)
        assertEquals(15.0, settings.skipBack, 0.0)
        assertEquals(30.0, settings.skipForward, 0.0)
        assertEquals(120.0, settings.completionTail, 0.0)
        assertEquals(0.9, settings.completionFraction, 0.0)
    }

    @Test fun playsFromWhereItWasLeftAtTheShowsSpeed() {
        library.savePosition(600.0, keys[1], start)
        library.setPlaybackSpeed(1.5, showKey)
        val player = controller()
        player.play(keys[1])
        assertEquals("https://cdn.example.com/1.mp3", engine.loaded)
        assertEquals(600.0, engine.loadedAt!!, 0.0)
        assertEquals(1.5f, engine.rate!!, 0f)
        assertTrue(player.isPlaying)
        assertEquals(listOf(Started), kinds())
    }

    @Test fun aVoiceRequestPlaysUpNextOrTheSeriesItNames() {
        library.setQueue(listOf(keys[2], keys[0]))
        val player = controller()
        for (query in listOf(null, "podcasts", "Not Followed")) {
            player.play(keys[1])
            player.playForVoice(query, ListeningSource.Remote)
            assertEquals(query, keys[2], player.current?.key)
        }
        // Nothing in Up Next: the loaded episode goes on.
        player.play(keys[1])
        player.pause()
        library.setQueue(emptyList())
        player.playForVoice(null, ListeningSource.Remote)
        assertEquals(keys[1], player.current?.key)
        assertTrue(player.isPlaying)
    }

    @Test fun pausingAndResumingRecordsOneStart() {
        val player = controller()
        player.play(keys[0])
        player.pause()
        player.resume()
        player.togglePlayPause()
        player.togglePlayPause()
        assertEquals(1, kinds().count { it == Started })
    }

    @Test fun finishedEpisodeStartsFromTheTop() {
        library.savePosition(3500.0, keys[0], start)
        library.markCompleted(keys[0], start)
        controller().play(keys[0])
        assertEquals(0.0, engine.loadedAt!!, 0.0)
    }

    @Test fun pauseAndTickSavePosition() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.currentTime = 300.0
        player.tick()
        assertEquals(300.0, library.playState(keys[0])!!.position, 0.0)
        engine.currentTime = 320.0
        player.pause()
        assertEquals(320.0, library.playState(keys[0])!!.position, 0.0)
        assertFalse(engine.playing)
    }

    @Test fun skipsFifteenBackAndThirtyForwardWithinTheEpisode() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.currentTime = 10.0
        player.skipBack()
        assertEquals(0.0, engine.currentTime, 0.0)
        player.skipForward()
        assertEquals(30.0, engine.currentTime, 0.0)
        engine.currentTime = 3590.0
        player.skipForward()
        assertEquals(3600.0, engine.currentTime, 0.0)
    }

    @Test fun countsAsPlayedInTheLast120SecondsOrPast90Percent() {
        for ((position, played) in listOf(3480.0 to true, 3240.0 to true, 3200.0 to false)) {
            val fixture = PlaybackFixture()
            val player = PlaybackController(fixture.library, fixture.engine, clock = { start })
            player.play(fixture.keys[0])
            fixture.engine.duration = 3600.0
            fixture.engine.currentTime = position
            player.tick()
            assertEquals("$position", played, fixture.library.playState(fixture.keys[0])?.completedAt != null)
            assertEquals("$position", !played, fixture.library.queue().any { it.episodeKey == fixture.keys[0] })
        }
    }

    @Test fun shortEpisodesOnlyCountAt90Percent() {
        for ((position, played) in listOf(30.0 to false, 100.0 to false, 108.0 to true)) {
            val fixture = PlaybackFixture()
            val player = PlaybackController(fixture.library, fixture.engine, clock = { start })
            player.play(fixture.keys[0])
            fixture.engine.duration = 120.0
            fixture.engine.currentTime = position
            player.tick()
            assertEquals("$position", played, fixture.library.playState(fixture.keys[0])?.completedAt != null)
        }
    }

    @Test fun playedOnlyOncePerPlay() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.currentTime = 3500.0
        player.tick()
        player.tick()
        engine.finish()
        assertEquals(1, kinds().count { it == Finished })
    }

    @Test fun withoutAutoplayTheNextEpisodeWaitsPaused() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.finish()
        assertEquals(keys[1], player.current?.key)
        assertFalse(player.isPlaying)
        assertFalse(engine.playing)
        assertNotNull(library.playState(keys[0])?.completedAt)
    }

    @Test fun reportsQueueChangesWhenAnEpisodeEndsOnItsOwn() {
        val player = controller()
        var changes = 0
        player.onQueueChange = { changes += 1 }
        player.play(keys[0])
        engine.duration = 3600.0
        engine.finish()
        assertTrue(changes >= 1)
        assertEquals(listOf(keys[1], keys[2]), library.queue().map { it.episodeKey })
    }

    @Test fun autoplayStartsTheNextEpisode() {
        val player = controller(PlaybackSettings(autoplay = true))
        player.play(keys[0])
        engine.duration = 3600.0
        engine.finish()
        assertEquals(keys[1], player.current?.key)
        assertTrue(player.isPlaying)
    }

    @Test fun emptyQueueStopsAtTheEnd() {
        library.setQueue(listOf(keys[0]))
        val player = controller(PlaybackSettings(autoplay = true))
        player.play(keys[0])
        engine.duration = 3600.0
        engine.finish()
        assertNull(player.current)
        assertNull(engine.loaded)
    }

    @Test fun skippingAnUnfinishedEpisodeRecordsItAndRemovesItFromTheQueue() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.currentTime = 200.0
        player.skipToNextEpisode()
        assertTrue(Skipped in kinds())
        assertEquals(listOf(keys[1], keys[2]), library.queue().map { it.episodeKey })
        assertEquals(200.0, library.playState(keys[0])!!.position, 0.0)
        assertEquals(keys[1], player.current?.key)
    }

    @Test fun eventsCarryTheirContext() {
        val player = controller()
        player.context = { ListeningContext(AudioRoute.Headphones, DeviceKind.Phone, "Europe/Copenhagen") }
        player.play(keys[0], ListeningSource.UpNext)
        engine.duration = 3600.0
        engine.currentTime = 200.0
        player.skipToNextEpisode(source = ListeningSource.Player)
        val events = library.listeningEvents()
        val started = events.first { it.kind == Started && it.episodeKey == keys[0] }
        assertEquals(ListeningSource.UpNext, started.source)
        assertEquals(0, started.queuePosition)
        val skipped = events.first { it.kind == Skipped }
        assertEquals(ListeningSource.Player, skipped.source)
        assertEquals(200.0, skipped.position!!, 0.0)
        assertEquals(3600.0, skipped.duration!!, 0.0)
        assertEquals(200.0 / 3600, skipped.fractionHeard!!, 1e-12)
        assertEquals(0, skipped.queuePosition)
        assertEquals(1.0, skipped.speed!!, 0.0)
        assertEquals(AudioRoute.Headphones, skipped.route)
        assertEquals(DeviceKind.Phone, skipped.device)
        assertEquals("Europe/Copenhagen", skipped.timeZone)
    }

    @Test fun eventsSayHowMuchWasHeardAndHowMuchJumpedOver() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.currentTime = 300.0
        player.tick()
        player.skipForward() // 300 -> 330
        player.seek(1000.0) // scrubbed 670 ahead
        engine.currentTime = 1100.0
        player.seek(900.0) // back: not skipped, and heard again from 900
        engine.currentTime = 950.0
        player.skipToNextEpisode()
        val events = library.listeningEvents()
        val skipped = events.first { it.kind == Skipped }
        assertEquals(450.0, skipped.heard!!, 1e-9) // 300 + 100 + 50
        assertEquals(700.0, skipped.skippedForward!!, 1e-9) // 30 + 670
        val started = events.first { it.kind == Started && it.episodeKey == keys[0] }
        assertNull(started.heard)
        assertNull(started.skippedForward)
    }

    @Test fun heardStartsOverForEachPlay() {
        library.savePosition(600.0, keys[1], start)
        val player = controller()
        player.play(keys[1])
        engine.duration = 3600.0
        // The player may still say 0 just after loading at 600.
        engine.currentTime = 0.0
        player.tick()
        engine.currentTime = 660.0
        player.play(keys[0])
        val switched = library.listeningEvents().first { it.kind == Switched }
        assertEquals(60.0, switched.heard!!, 0.0)
        assertEquals(0.0, switched.skippedForward!!, 0.0)
    }

    @Test fun choosingAnotherEpisodeMidwayRecordsASwitchAndKeepsItQueued() {
        val player = controller()
        player.play(keys[0], ListeningSource.UpNext)
        engine.duration = 3600.0
        engine.currentTime = 2000.0
        player.play(keys[2], ListeningSource.Latest)
        val events = library.listeningEvents()
        val switched = events.first { it.kind == Switched }
        assertEquals(keys[0], switched.episodeKey)
        assertEquals(ListeningSource.Latest, switched.source)
        assertEquals(2000.0, switched.position!!, 0.0)
        assertFalse(events.any { it.kind == Skipped })
        assertTrue(library.queue().any { it.episodeKey == keys[0] })
    }

    @Test fun noSwitchIsRecordedForAnEpisodeThatNeverPlayed() {
        val player = controller() // autoplay off
        player.play(keys[0])
        engine.duration = 3600.0
        engine.finish()
        // keys[1] is now loaded, paused, and was never started.
        assertEquals(keys[1], player.current?.key)
        player.play(keys[2])
        assertFalse(Switched in kinds())
    }

    @Test fun takingAnEpisodeOutOfTheQueueRecordsItsContext() {
        val player = controller()
        library.savePosition(600.0, keys[1], start)
        val episode = library.episode(keys[1])!!
        player.record(Dismissed, episode, ListeningSource.UpNext)
        val event = library.listeningEvents().first()
        assertEquals(Dismissed, event.kind)
        assertEquals(600.0, event.position!!, 0.0)
        assertEquals(3600.0, event.duration!!, 0.0)
        assertEquals(1, event.queuePosition)
        assertEquals(ListeningSource.UpNext, event.source)
    }

    @Test fun skippingWithoutHoldingItAgainstTheShowRecordsADismissal() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        engine.currentTime = 200.0
        player.skipToNextEpisode(holdAgainstShow = false)
        val kinds: List<ListeningEventKind> = kinds()
        assertTrue(Dismissed in kinds)
        assertFalse(Skipped in kinds)
        assertEquals(keys[1], player.current?.key)
    }

    @Test fun buttonsSkipTimeByDefaultAndEpisodesWhenSet() {
        val player = controller()
        player.play(keys[0])
        engine.duration = 3600.0
        player.nextCommand()
        assertEquals(30.0, engine.currentTime, 0.0)
        assertEquals(keys[0], player.current?.key)

        player.settings = player.settings.copy(buttonsSkipEpisodes = true)
        player.nextCommand()
        assertEquals(keys[1], player.current?.key)
    }

    @Test fun speedIsClampedAndSavedForTheShow() {
        val player = controller()
        player.play(keys[0])
        player.setSpeed(5.0)
        assertEquals(3.0, player.speed, 0.0)
        assertEquals(3f, engine.rate!!, 0f)
        assertEquals(3.0, library.podcast(showKey)!!.playbackSpeed, 0.0)
    }

    @Test fun sleepTimerPausesAfterItsTime() {
        var clock = start
        val player = PlaybackController(library, engine, clock = { clock })
        player.play(keys[0])
        engine.duration = 3600.0
        player.setSleepTimer(SleepTimer.After(15 * 60.0))
        clock = start.plusSeconds(14 * 60)
        player.tick()
        assertTrue(player.isPlaying)
        clock = start.plusSeconds(15 * 60)
        player.tick()
        assertFalse(player.isPlaying)
        assertNull(player.sleepTimer)
    }

    @Test fun sleepTimerAtEndOfEpisodeStopsAutoplay() {
        val player = controller(PlaybackSettings(autoplay = true))
        player.play(keys[0])
        engine.duration = 3600.0
        player.setSleepTimer(SleepTimer.EndOfEpisode)
        engine.finish()
        assertFalse(player.isPlaying)
        assertNull(player.sleepTimer)
    }

    @Test fun reportsStateChanges() {
        val player = controller()
        var changes = 0
        player.onStateChange = { changes += 1 }
        player.play(keys[0])
        val afterPlay = changes
        assertTrue(afterPlay >= 1)
        player.pause()
        assertTrue(changes > afterPlay)
    }
}
