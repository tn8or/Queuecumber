// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.playState
import dk.queuecumber.core.storage.savePosition
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

/**
 * A stand-in for Drive's REST API on localhost: the requests the app makes,
 * answered as Drive answers them (pages of two, so paging is exercised).
 */
class FakeDrive {
    val files = LinkedHashMap<String, Pair<String, ByteArray>>()
    var validToken = "good"
    val requests = mutableListOf<String>()
    private var next = 0
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange -> exchange.use { handle(it) } }
        start()
    }
    val url = "http://127.0.0.1:${server.address.port}"

    fun stop() = server.stop(0)

    private fun handle(exchange: HttpExchange) {
        val method = exchange.requestMethod
        val path = exchange.requestURI.rawPath
        val query = (exchange.requestURI.rawQuery ?: "").split("&").filter { it.isNotEmpty() }.associate {
            val (k, v) = it.split("=", limit = 2)
            k to URLDecoder.decode(v, "UTF-8")
        }
        requests += "$method $path"
        if (exchange.requestHeaders.getFirst("Authorization") != "Bearer $validToken") {
            return answer(exchange, 401, """{"error":{"code":401,"message":"Invalid Credentials"}}""")
        }
        when {
            method == "GET" && path == "/drive/v3/files" -> {
                assertEquals("appDataFolder", query["spaces"])
                val start = query["pageToken"]?.toInt() ?: 0
                val page = files.entries.toList().drop(start).take(2)
                val listed = page.joinToString(",") { (id, file) -> """{"id":"$id","name":"${file.first}"}""" }
                val nextPage = if (start + 2 < files.size) ""","nextPageToken":"${start + 2}"""" else ""
                answer(exchange, 200, """{"files":[$listed]$nextPage}""")
            }
            method == "GET" && path.startsWith("/drive/v3/files/") -> {
                assertEquals("media", query["alt"])
                val file = files[path.removePrefix("/drive/v3/files/")] ?: return answer(exchange, 404, "{}")
                answer(exchange, 200, file.second)
            }
            method == "POST" && path == "/upload/drive/v3/files" -> {
                assertEquals("multipart", query["uploadType"])
                val boundary = exchange.requestHeaders.getFirst("Content-Type").substringAfter("boundary=")
                val body = exchange.requestBody.readBytes()
                val text = String(body, Charsets.ISO_8859_1)
                val parts = text.split("--$boundary").drop(1).dropLast(1).map { it.removePrefix("\r\n").removeSuffix("\r\n") }
                val metadata = parts[0].substringAfter("\r\n\r\n")
                assertTrue(metadata, metadata.contains(""""parents":["appDataFolder"]"""))
                val name = Regex(""""name":"([^"]+)"""").find(metadata)!!.groupValues[1]
                val bytes = parts[1].substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
                val id = "id${next++}"
                files[id] = name to bytes
                answer(exchange, 200, """{"id":"$id","name":"$name"}""")
            }
            method == "DELETE" && path.startsWith("/drive/v3/files/") -> {
                val gone = files.remove(path.removePrefix("/drive/v3/files/"))
                if (gone == null) answer(exchange, 404, """{"error":{"code":404,"message":"File not found"}}""") else answer(exchange, 204, null as ByteArray?)
            }
            else -> answer(exchange, 400, "{}")
        }
    }

    private fun answer(exchange: HttpExchange, status: Int, body: String?) = answer(exchange, status, body?.toByteArray())

    private fun answer(exchange: HttpExchange, status: Int, body: ByteArray?) {
        if (body == null) {
            exchange.sendResponseHeaders(status, -1)
        } else {
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
    }
}

class Tokens(var current: String = "good") : AccessTokens {
    var refreshed = 0
    var next = "good"
    override fun token() = current
    override fun refresh(stale: String) {
        refreshed++
        current = next
    }
}

class DriveAppFolderTest {
    private val drive = FakeDrive()

    @After fun stop() = drive.stop()

    @Test fun createsListsReadsAndDeletes() {
        val folder = DriveAppFolder(Tokens(), drive.url)
        val bytes = ByteArray(300) { it.toByte() }
        val made = (0 until 5).map { folder.create("c-$it.qcsync", bytes) }
        val listed = folder.list()
        assertEquals(made, listed)
        assertArrayEquals(bytes, folder.read(listed[3]))
        folder.delete(listed[0])
        // Gone already (another device got there first): not an error.
        folder.delete(listed[0])
        assertEquals(4, folder.list().size)
    }

    @Test fun aRefusedTokenIsRefreshedOnce() {
        val tokens = Tokens(current = "expired")
        val folder = DriveAppFolder(tokens, drive.url)
        assertTrue(folder.list().isEmpty())
        assertEquals(1, tokens.refreshed)

        tokens.current = "revoked"
        tokens.next = "still revoked"
        try {
            folder.list()
            fail("Expected the access to be turned down")
        } catch (_: DriveAuthException) {
        }
    }

    @Test fun otherErrorsCarryTheirStatus() {
        val folder = DriveAppFolder(Tokens(), drive.url)
        try {
            folder.read(RemoteFile("missing", "x"))
            fail("Expected a 404")
        } catch (error: DriveException) {
            assertEquals(404, error.status)
        }
    }

    @Test fun twoDevicesSyncThroughIt() {
        val key = SyncCrypto.newKey()
        val a = Library.inMemory()
        val b = Library.inMemory()
        a.savePosition(42.0, "episode")
        DriveSync(a, DriveAppFolder(Tokens(), drive.url), SyncCrypto(key)).sync()
        DriveSync(b, DriveAppFolder(Tokens(), drive.url), SyncCrypto(key)).sync()
        assertEquals(42.0, b.playState("episode")!!.position, 0.0)
        assertTrue(drive.files.values.none { String(it.second, Charsets.ISO_8859_1).contains("episode") })
    }
}
