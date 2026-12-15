// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real ExoPlayer behind the engine: loading at a position, playing, seeking and the end of an item. */
@RunWith(AndroidJUnit4::class)
class ExoPlayerEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var engine: ExoPlayerEngine
    private lateinit var url: String

    @Before fun setUp() {
        url = Uri.fromFile(writeTone(File(context.cacheDir, "tone-3s.wav"), 3.0)).toString()
        engine = onMain { ExoPlayerEngine(ExoPlayerEngine.buildPlayer(context)) }
    }

    @After fun tearDown() = onMain { engine.player.release() }

    @Test fun loadsPausedAtThePositionAskedFor() {
        onMain { engine.load(url, 1.5) }
        waitUntil(message = "duration") { engine.duration != null }
        onMain {
            assertEquals(3.0, engine.duration!!, 0.05)
            assertEquals(1.5, engine.currentTime, 0.05)
            assertEquals(false, engine.player.playWhenReady)
        }
    }

    @Test fun playsAndReportsTheEndOnce() {
        var finished = 0
        onMain {
            engine.onFinish = { finished += 1 }
            engine.load(url, 2.0)
            engine.play(2f)
        }
        waitUntil(message = "end") { finished > 0 }
        Thread.sleep(300)
        assertEquals(1, onMain { finished })
        onMain { assertEquals(2f, engine.player.playbackParameters.speed, 0f) }
    }

    @Test fun seeksExactlyAndReportsTheTargetAtOnce() {
        onMain { engine.load(url, 0.0) }
        waitUntil(message = "duration") { engine.duration != null }
        onMain {
            engine.seek(2.25)
            assertEquals(2.25, engine.currentTime, 0.01)
        }
    }

    @Test fun anEndFromTheItemBeforeIsIgnored() {
        var finished = 0
        onMain {
            engine.onFinish = { finished += 1 }
            engine.load(url, 2.9)
            engine.play(1f)
        }
        waitUntil(message = "first end") { finished == 1 }
        // A new item: still loading, nothing has ended.
        onMain { engine.load(url, 0.0) }
        Thread.sleep(300)
        assertEquals(1, onMain { finished })
    }

    @Test fun unloadLeavesNothing() {
        onMain { engine.load(url, 0.0) }
        onMain {
            engine.unload()
            assertNull(engine.player.currentMediaItem)
            assertEquals(0.0, engine.currentTime, 0.0)
        }
    }

    @Test fun reportsWhenItStopsByItself() {
        var stopped: Any? = null
        onMain {
            engine.onStoppedByItself = { stopped = it ?: "no error" }
            engine.load(Uri.fromFile(File(context.cacheDir, "missing.mp3")).toString(), 0.0)
            engine.play(1f)
        }
        waitUntil(message = "error") { stopped != null }
        assertNotNull(stopped)
    }
}
