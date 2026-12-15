// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.search

import dk.queuecumber.core.Shared
import dk.queuecumber.core.net.HttpRequest
import dk.queuecumber.core.net.HttpResponse
import dk.queuecumber.core.net.HttpTransport
import dk.queuecumber.core.net.NetworkFailure
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PodcastSearchTest {
    private val credentials = PodcastIndexCredentials.of("KEY", "SECRET")

    @Test
    fun sendsOnlyTheSearchWordsToTheChosenProvider() {
        val sent = mutableListOf<HttpRequest>()
        val transport = HttpTransport { sent += it; HttpResponse(200, body = Shared.bytes("search/apple-response.json")) }
        val results = PodcastSearch("1.0", credentials, transport).search("  hygge ", SearchProvider.Apple)
        assertEquals(1, results.size)
        val request = sent.single()
        assertTrue(request.url.startsWith("https://itunes.apple.com/search?term=hygge&"))
        assertEquals("Queuecumber/1.0", request.headers["User-Agent"])
        assertEquals(setOf("User-Agent", "Accept"), request.headers.keys)
    }

    @Test
    fun signsPodcastIndexSearches() {
        val sent = mutableListOf<HttpRequest>()
        val transport = HttpTransport { sent += it; HttpResponse(200, body = Shared.bytes("search/podcastindex-response.json")) }
        val results = PodcastSearch("1.0", credentials, transport, now = { 1796191200 }).search("agurk", SearchProvider.PodcastIndex)
        assertEquals(listOf("Agurketid", "Second"), results.map { it.title })
        assertEquals("1796191200", sent.single().headers["X-Auth-Date"])
    }

    @Test
    fun podcastIndexNeedsAKey() {
        val search = PodcastSearch("1.0", null, { fail("nothing may be sent"); HttpResponse(500) })
        assertFalse(search.supports(SearchProvider.PodcastIndex))
        assertTrue(search.supports(SearchProvider.Apple))
        try {
            search.search("x", SearchProvider.PodcastIndex)
            fail()
        } catch (_: SearchError.NotConfigured) {
        }
        assertEquals(emptyList<SearchResult>(), search.search("   ", SearchProvider.PodcastIndex))
    }

    @Test
    fun reportsFailures() {
        val offline = PodcastSearch("1.0", credentials, { throw UnknownHostException() })
        try {
            offline.search("x", SearchProvider.Apple)
            fail()
        } catch (e: SearchError) {
            assertEquals(SearchError.Network(NetworkFailure.Offline), e)
        }
        val down = PodcastSearch("1.0", credentials, { HttpResponse(503) })
        try {
            down.search("x", SearchProvider.Apple)
            fail()
        } catch (e: SearchError) {
            assertEquals(SearchError.HttpStatus(503), e)
        }
        val garbage = PodcastSearch("1.0", credentials, { HttpResponse(200, body = "<html>".toByteArray()) })
        try {
            garbage.search("x", SearchProvider.Apple)
            fail()
        } catch (e: SearchError) {
            assertEquals(SearchError.BadResponse, e)
        }
    }
}
