// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.net

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The real transport against a local server, and the size limit. */
class UrlConnectionTransportTest {
    @Test fun readsTheWholeBodyUpToTheLimit() {
        val bytes = ByteArray(20_000) { it.toByte() }
        assertArrayEquals(bytes, UrlConnectionTransport.readAtMost(ByteArrayInputStream(bytes), 20_000))
        assertThrows(IOException::class.java) {
            UrlConnectionTransport.readAtMost(ByteArrayInputStream(bytes), 19_999)
        }
        assertEquals(0, UrlConnectionTransport.readAtMost(ByteArrayInputStream(ByteArray(0)), 10).size)
    }

    @Test fun fetchesStatusHeadersAndBody() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/feed") { exchange ->
            val body = "<rss/>".toByteArray()
            exchange.responseHeaders.add("ETag", "\"abc\"")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val response = UrlConnectionTransport().send(
                HttpRequest("http://127.0.0.1:${server.address.port}/feed", emptyMap()),
            )
            assertEquals(200, response.status)
            assertEquals("\"abc\"", response.headers["etag"])
            assertEquals("<rss/>", response.body.decodeToString())
        } finally {
            server.stop(0)
        }
    }
}
