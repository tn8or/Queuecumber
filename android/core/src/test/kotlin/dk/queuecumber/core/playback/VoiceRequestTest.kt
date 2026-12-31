// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import dk.queuecumber.core.strOrNull
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.setQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases the Swift tests check too. */
class VoiceRequestTest {
    private val cases = Shared.json("voice/requests.json").obj

    @Test fun whatIsAskedFor() {
        val series = cases["series"]!!.arr.map { it.obj }.map { VoiceRequest.Series(it.str("key")!!, it.str("title")!!) }
        val requests = cases["requests"]!!.arr.map { it.obj }
        assertTrue(requests.isNotEmpty())
        for (case in requests) {
            val expected = when (val plays = case.str("plays")) {
                null -> VoiceRequest.Unknown
                "upNext" -> VoiceRequest.UpNext
                else -> VoiceRequest.OneSeries(plays)
            }
            assertEquals(case.str("name"), expected, VoiceRequest.of(case.str("query"), series))
        }
    }

    @Test fun whichEpisodeOfASeries() {
        val episodes = cases["episodes"]!!.arr.map { it.obj }
        assertTrue(episodes.isNotEmpty())
        for (case in episodes) {
            fun keys(name: String) = case[name]!!.arr.map { it.strOrNull()!! }
            assertEquals(
                case.str("name"),
                case.str("plays"),
                VoiceRequest.episode(keys("newestFirst"), upNext = keys("upNext")) { it in keys("finished") },
            )
        }
    }

    @Test fun findsTheEpisodeInTheLibrary() {
        val fixture = PlaybackFixture()
        val library = fixture.library
        library.setQueue(listOf(fixture.keys[1], fixture.keys[0]))
        val show = library.podcast(fixture.showKey)!!.title
        assertEquals(fixture.keys[1], library.episodeForVoice("podcasts"))
        assertEquals(fixture.keys[1], library.episodeForVoice(show))
        assertNull(library.episodeForVoice("Nothing Like It"))

        library.setQueue(emptyList())
        assertNull(library.episodeForVoice(null))
        val newest = library.episodes(fixture.showKey).map { it.key }
        library.markCompleted(newest[0])
        assertEquals(newest[1], library.episodeForVoice(show))
    }
}
