// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.search

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import dk.queuecumber.core.strOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** The shared search test data (shared-tests/search), which the Swift tests check too. */
class SharedSearchTests {
    private val requests = Shared.json("search/requests.json").obj

    @Test
    fun signsPodcastIndexRequests() {
        val pi = requests["podcastIndex"]!!.obj
        val credentials = PodcastIndexCredentials.of(pi.str("key"), pi.str("secret"))!!
        assertEquals(pi.str("authorization"), PodcastIndexApi.authorization(credentials, pi.str("date")!!))
        for (pair in pi["urls"]!!.arr.map { it.arr }) {
            val request = PodcastIndexApi.request(pair[0].strOrNull()!!, credentials, pi.str("date")!!.toLong())
            assertEquals(pair[1].strOrNull(), request.url)
            assertEquals(pi.str("authorization"), request.headers["Authorization"])
            assertEquals(pi.str("date"), request.headers["X-Auth-Date"])
            assertEquals(pi.str("key"), request.headers["X-Auth-Key"])
        }
    }

    @Test
    fun buildsAppleRequests() {
        for (pair in requests["apple"]!!.arr.map { it.arr }) {
            assertEquals(pair[1].strOrNull(), AppleSearchApi.request(pair[0].strOrNull()!!).url)
        }
    }

    @Test
    fun acceptsOnlyRealKeys() {
        for (case in requests["credentials"]!!.arr.map { it.arr }) {
            val valid = PodcastIndexCredentials.of(case[0].strOrNull(), case[1].strOrNull()) != null
            assertEquals(case.toString(), (case[2] as JsonPrimitive).boolean, valid)
        }
    }

    @Test
    fun readsResults() {
        for (provider in listOf("podcastindex", "apple")) {
            val data = Shared.bytes("search/$provider-response.json")
            val results = PodcastSearch.unique(if (provider == "apple") AppleSearchApi.parse(data) else PodcastIndexApi.parse(data))
            val expected = Shared.json("search/$provider-expected.json").arr.map {
                val o = it.obj
                SearchResult(o.str("title")!!, o.str("author"), o.str("feedUrl")!!, o.str("artworkUrl"))
            }
            assertEquals(provider, expected, results)
        }
    }

    @Test
    fun rejectsResponsesOfTheWrongShape() {
        try {
            PodcastIndexApi.parse(Shared.bytes("search/bad-response.json"))
            fail("expected BadResponse")
        } catch (_: SearchError.BadResponse) {
        }
    }
}
