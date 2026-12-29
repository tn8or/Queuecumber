// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import dk.queuecumber.core.Shared
import dk.queuecumber.core.net.HttpRequest
import dk.queuecumber.core.net.HttpResponse
import dk.queuecumber.core.net.HttpTransport
import dk.queuecumber.core.net.NetworkFailure
import java.io.IOException
import java.net.ConnectException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FeedFetcherTest {
    private val feed = Shared.bytes("feeds/parse/basic.xml")

    /** Answers from a table by URL, and records every request. */
    private class FakeTransport(val routes: Map<String, () -> HttpResponse>) : HttpTransport {
        val sent = mutableListOf<HttpRequest>()
        override fun send(request: HttpRequest): HttpResponse {
            sent += request
            return routes[request.url]?.invoke() ?: HttpResponse(404)
        }
    }

    private fun redirect(status: Int, to: String) = HttpResponse(status, mapOf("location" to to))

    @Test
    fun sendsOnlyTheUserAgentAndValidators() {
        val transport = FakeTransport(mapOf("https://example.com/feed" to { HttpResponse(200, mapOf("etag" to "\"v2\""), feed) }))
        val result = FeedFetcher("1.0", transport).fetch("https://example.com/feed", Validators(etag = "\"v1\"", lastModified = "Tue, 01 Dec 2026 00:00:00 GMT"))
        val headers = transport.sent.single().headers
        assertEquals("Queuecumber/1.0", headers["User-Agent"])
        assertEquals("\"v1\"", headers["If-None-Match"])
        assertEquals("Tue, 01 Dec 2026 00:00:00 GMT", headers["If-Modified-Since"])
        assertNull(headers["Authorization"])
        assertNull(headers["Cookie"])
        result as FetchResult.Updated
        assertEquals("Pickled Thoughts", result.feed.title)
        assertEquals(Validators(etag = "\"v2\""), result.validators)
        assertNull(result.movedTo)
    }

    @Test
    fun unchangedFeedIsNotModified() {
        val transport = FakeTransport(mapOf("https://example.com/feed" to { HttpResponse(304) }))
        assertEquals(FetchResult.NotModified, FeedFetcher("1.0", transport).fetch("https://example.com/feed"))
    }

    @Test
    fun permanentRedirectsMoveTheFeedAndHttpIsUpgraded() {
        val transport = FakeTransport(
            mapOf(
                "https://old.example.com/feed" to { redirect(301, "http://new.example.com/feed") },
                "https://new.example.com/feed" to { HttpResponse(200, body = feed) },
            ),
        )
        val result = FeedFetcher("1.0", transport).fetch("https://old.example.com/feed") as FetchResult.Updated
        assertEquals("https://new.example.com/feed", result.movedTo)
        assertEquals(listOf("https://old.example.com/feed", "https://new.example.com/feed"), transport.sent.map { it.url })
    }

    @Test
    fun aTemporaryRedirectDoesNotMoveTheFeed() {
        val transport = FakeTransport(
            mapOf(
                "https://example.com/feed" to { redirect(301, "/feed2") },
                "https://example.com/feed2" to { redirect(302, "https://cdn.example.com/feed") },
                "https://cdn.example.com/feed" to { HttpResponse(200, body = feed) },
            ),
        )
        val result = FeedFetcher("1.0", transport).fetch("https://example.com/feed") as FetchResult.Updated
        assertNull(result.movedTo)
    }

    @Test
    fun aRedirectThatCantBeSecureFails() {
        val transport = FakeTransport(mapOf("https://example.com/feed" to { redirect(302, "ftp://example.com/feed") }))
        expect(FeedFetchError.HttpStatus(302)) { FeedFetcher("1.0", transport).fetch("https://example.com/feed") }
    }

    @Test
    fun aLoginGoesOnlyToTheFeedsOwnHost() {
        val transport = FakeTransport(
            mapOf(
                "https://members.example.com/feed" to { redirect(301, "https://members.example.com/feed2") },
                "https://members.example.com/feed2" to { redirect(302, "https://cdn.example.com/feed") },
                "https://cdn.example.com/feed" to { HttpResponse(200, body = feed) },
            ),
        )
        FeedFetcher("1.0", transport).fetch("https://user:p%40ss@members.example.com/feed")
        val auth = transport.sent.map { it.headers["Authorization"] }
        val basic = "Basic " + java.util.Base64.getEncoder().encodeToString("user:p@ss".toByteArray())
        assertEquals(listOf(basic, basic, null), auth)
        assertTrue(transport.sent.none { it.url.contains("user") })
    }

    @Test
    fun aPrivateFeedMovesOnlyWithinItsHost() {
        assertEquals(
            "https://user:p%40ss@members.example.com/new",
            FeedFetcher.movedTarget("https://members.example.com/new", "https://user:p%40ss@members.example.com/feed"),
        )
        assertNull(FeedFetcher.movedTarget("https://other.example.com/new", "https://user:pw@members.example.com/feed"))
        assertEquals("https://other.example.com/new", FeedFetcher.movedTarget("https://other.example.com/new", "https://members.example.com/feed"))
    }

    @Test
    fun anUpgradedFeedThatFailsSecurelyIsInsecureOnly() {
        val tls = HttpTransport { throw SSLHandshakeException("bad certificate") }
        expect(FeedFetchError.InsecureOnly) { FeedFetcher("1.0", tls).fetch("https://example.com/feed", upgradedFromHttp = true) }
        expect(FeedFetchError.Network(NetworkFailure.InsecureConnection)) { FeedFetcher("1.0", tls).fetch("https://example.com/feed") }
        val refused = HttpTransport { throw ConnectException("refused") }
        expect(FeedFetchError.InsecureOnly) { FeedFetcher("1.0", refused).fetch("https://example.com/feed", upgradedFromHttp = true) }
        val other = HttpTransport { throw IOException("reset") }
        expect(FeedFetchError.Network(NetworkFailure.Other)) { FeedFetcher("1.0", other).fetch("https://example.com/feed", upgradedFromHttp = true) }
    }

    @Test
    fun reportsHttpAndParseErrors() {
        expect(FeedFetchError.HttpStatus(404)) { FeedFetcher("1.0", FakeTransport(emptyMap())).fetch("https://example.com/feed") }
        val html = FakeTransport(mapOf("https://example.com/feed" to { HttpResponse(200, body = Shared.bytes("feeds/parse/not-a-feed.xml")) }))
        expect(FeedFetchError.Parse(FeedParseError.NotAFeed)) { FeedFetcher("1.0", html).fetch("https://example.com/feed") }
    }

    @Test
    fun stopsFollowingEndlessRedirects() {
        val loop = FakeTransport(mapOf("https://example.com/feed" to { redirect(302, "https://example.com/feed") }))
        expect(FeedFetchError.Network(NetworkFailure.Other)) { FeedFetcher("1.0", loop).fetch("https://example.com/feed") }
        assertEquals(11, loop.sent.size)
    }

    private fun expect(error: FeedFetchError, block: () -> Unit) {
        try {
            block()
            fail("expected $error")
        } catch (e: FeedFetchError) {
            assertEquals(error, e)
        }
    }
}
