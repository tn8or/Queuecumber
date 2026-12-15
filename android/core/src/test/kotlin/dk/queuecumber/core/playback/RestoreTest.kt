// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.lastPlayedEpisode
import dk.queuecumber.core.storage.listeningEvents
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.savePosition
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Putting the last episode back in the player at launch, and following a
 * newer play from another device. Ported from RestoreTests.swift.
 */
class RestoreTest {
    private val fixture = PlaybackFixture()
    private val library = fixture.library
    private val engine = fixture.engine
    private val keys = fixture.keys
    private var now = start

    private fun controller() = PlaybackController(library, engine, clock = { now })

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)

    @Test fun nothingToRestoreInANewLibrary() {
        val player = controller()
        assertFalse(player.restoreLastPlayed())
        assertNull(player.current)
    }

    @Test fun restoresTheLastPlayedEpisodePausedAtItsPosition() {
        library.savePosition(300.0, keys[0], at(-200))
        library.savePosition(900.0, keys[1], at(-100))
        val player = controller()
        assertTrue(player.restoreLastPlayed())
        assertEquals(keys[1], player.current?.key)
        assertFalse(player.isPlaying)
        assertFalse(engine.playing)
        assertEquals(900.0, engine.loadedAt!!, 0.0)
        // Loading records nothing and doesn't touch the saved play.
        assertTrue(library.listeningEvents().isEmpty())
        assertEquals(at(-100), library.playState(keys[1])?.lastPlayedAt)
    }

    @Test fun playingTheRestoredEpisodeContinuesIt() {
        library.savePosition(900.0, keys[1], at(-100))
        val player = controller()
        player.restoreLastPlayed()
        player.resume(ListeningSource.Remote)
        assertTrue(engine.playing)
        assertEquals(listOf(ListeningEventKind.Started), library.listeningEvents().map { it.kind })
    }

    @Test fun leavingARestoredEpisodeUnplayedKeepsItsPosition() {
        library.savePosition(900.0, keys[1], at(-100))
        val player = controller()
        player.restoreLastPlayed()
        // The real player can still be at 0 while it seeks to the position.
        engine.currentTime = 0.0
        player.play(keys[0])
        assertEquals(900.0, library.playState(keys[1])!!.position, 0.0)
        assertEquals(at(-100), library.playState(keys[1])?.lastPlayedAt)
        assertFalse(library.listeningEvents().any { it.kind == ListeningEventKind.Switched })
    }

    @Test fun skippingRightAfterARestoreStartsFromTheSavedPosition() {
        library.savePosition(900.0, keys[1], at(-100))
        val player = controller()
        player.restoreLastPlayed()
        engine.currentTime = 0.0
        player.skipForward()
        assertEquals(930.0, engine.currentTime, 0.0)
        assertEquals(930.0, library.playState(keys[1])!!.position, 0.0)
    }

    @Test fun skipsFinishedSkippedAndUnfollowedEpisodes() {
        library.savePosition(300.0, keys[0], at(-300))
        library.savePosition(600.0, keys[1], at(-200))
        library.record(ListeningEvent(episodeKey = keys[1], podcastKey = fixture.showKey, kind = ListeningEventKind.Skipped, at = at(-200)))
        library.markCompleted(keys[2], at(-100))
        assertEquals(keys[0], library.lastPlayedEpisode()?.episodeKey)

        library.unsubscribe(fixture.showKey, start)
        assertNull(library.lastPlayedEpisode())
    }

    @Test fun followsANewerPlayFromAnotherDevice() {
        library.savePosition(300.0, keys[0], at(-100))
        val player = controller()
        player.restoreLastPlayed()
        // Another device played a different episode later.
        library.savePosition(1200.0, keys[2], at(60))
        assertTrue(player.restoreLastPlayed())
        assertEquals(keys[2], player.current?.key)
        assertEquals(1200.0, engine.loadedAt!!, 0.0)
        // And then moved on in it: the player moves there.
        library.savePosition(1500.0, keys[2], at(120))
        assertTrue(player.restoreLastPlayed())
        assertEquals(1200.0, engine.loadedAt!!, 0.0)
        assertEquals(1500.0, engine.currentTime, 0.0)
        // Nothing newer: stays put.
        assertFalse(player.restoreLastPlayed())
    }

    @Test fun doesNotReplaceWhatIsPlayingOrWasDoneHereSince() {
        val player = controller()
        player.play(keys[0])
        library.savePosition(1200.0, keys[2], at(-60))
        assertFalse(player.restoreLastPlayed())
        player.pause()
        // Older than the pause here.
        assertFalse(player.restoreLastPlayed())
        assertEquals(keys[0], player.current?.key)
        // Newer than anything done here.
        library.savePosition(1300.0, keys[2], at(60))
        assertTrue(player.restoreLastPlayed())
        assertEquals(keys[2], player.current?.key)
    }

    @Test fun pausedHereThenContinuedElsewhereMovesToTheNewPosition() {
        val player = controller()
        player.play(keys[0])
        engine.currentTime = 600.0
        player.pause()
        assertEquals(600.0, library.playState(keys[0])!!.position, 0.0)
        library.savePosition(1800.0, keys[0], at(60))
        assertTrue(player.restoreLastPlayed())
        assertEquals(keys[0], player.current?.key)
        assertEquals(1800.0, engine.currentTime, 0.0)
        // Pressing play here goes on from there.
        player.resume()
        assertTrue(engine.playing)
    }
}
