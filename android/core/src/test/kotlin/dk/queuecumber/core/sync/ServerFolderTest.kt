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
import java.util.Base64

/** A stand-in for the sync server (sync-server/) on localhost: the same requests, answered the same way. */
class FakeSyncServer {
    private class File(val id: Long, val name: String, val data: ByteArray)

    private val groups = HashMap<String, MutableList<File>>()
    private var next = 1L
    val requests = mutableListOf<String>()
    val agents = mutableSetOf<String?>()
    val messages = HashMap<String, ByteArray>()

    /** Answers every request with this status instead. */
    @Volatile var broken: Int? = null

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange -> exchange.use { handle(it) } }
        start()
    }
    val url = "http://127.0.0.1:${server.address.port}"

    fun stop() = server.stop(0)
    fun contents() = groups.values.flatten().map { it.data }

    private fun handle(exchange: HttpExchange) {
        val method = exchange.requestMethod
        val path = exchange.requestURI.rawPath
        val body = exchange.requestBody.readBytes()
        requests += "$method $path" + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
        agents += exchange.requestHeaders.getFirst("User-Agent")
        broken?.let { return answer(exchange, it) }
        if (path.startsWith("/v1/pairings/")) {
            if (exchange.requestHeaders.getFirst("Authorization") != null) return answer(exchange, 400)
            messages[path.removePrefix("/v1/pairings/")] = body
            return answer(exchange, 201)
        }
        val group = Regex("Bearer ([0-9a-f]{64})").matchEntire(exchange.requestHeaders.getFirst("Authorization") ?: "")
            ?.groupValues?.get(1) ?: return answer(exchange, 401)
        val files = groups[group]
        if (path == "/v1/files") {
            if (method == "DELETE") {
                groups.remove(group)
                return answer(exchange, 204)
            }
            val after = exchange.requestURI.rawQuery?.removePrefix("after=")?.toLong() ?: 0
            val listed = files.orEmpty().joinToString(",") { file ->
                val data = if (file.id > after && file.data.size <= 32 * 1024) ""","data":"${Base64.getEncoder().encodeToString(file.data)}"""" else ""
                """{"name":"${file.name}","size":${file.data.size}$data}"""
            }
            return answer(exchange, 200, """{"cursor":${files?.lastOrNull()?.id ?: 0},"files":[$listed]}""".toByteArray())
        }
        val name = path.removePrefix("/v1/files/")
        if (!name.matches(Regex("^[a-z]-[0-9a-f-]{1,80}\\.qcsync$"))) return answer(exchange, 400)
        val file = files?.find { it.name == name }
        when (method) {
            "GET" -> if (file == null) answer(exchange, 404) else answer(exchange, 200, file.data)
            "PUT" -> when {
                body.size > 1024 * 1024 -> answer(exchange, 413)
                files == null && !name.startsWith("k-") -> answer(exchange, 410)
                file != null -> answer(exchange, if (file.data.contentEquals(body)) 200 else 409)
                else -> {
                    groups.getOrPut(group) { mutableListOf() } += File(next++, name, body)
                    answer(exchange, 201)
                }
            }
            "DELETE" -> {
                files?.remove(file)
                answer(exchange, 204)
            }
        }
    }

    private fun answer(exchange: HttpExchange, status: Int, body: ByteArray? = null) {
        exchange.sendResponseHeaders(status, body?.size?.toLong() ?: -1)
        if (body != null) exchange.responseBody.use { it.write(body) }
    }
}

class ServerFolderTest {
    private val server = FakeSyncServer()
    private val secret = SyncSecret.random()
    private val marker = "k-00000000-0000-4000-8000-000000000001.qcsync"
    private val change = "c-00000000-0000-4000-8000-000000000001-000000000001.qcsync"

    private fun folder(library: Library = Library.inMemory()) = ServerFolder(secret, server.url, library)

    @After fun stop() = server.stop()

    @Test fun createsListsReadsAndDeletes() {
        val bytes = ByteArray(300) { it.toByte() }
        val folder = folder()
        folder.create(marker, byteArrayOf(1))
        folder.create(change, bytes)
        // Sent again, as after an answer that was lost.
        folder.create(change, bytes)
        assertEquals(listOf(marker, change), folder.list())
        assertArrayEquals(bytes, folder().read(change))
        folder.delete(change)
        // Gone already (another device got there first): not an error.
        folder.delete(change)
        assertEquals(listOf(marker), folder.list())
        folder.deleteEverything()
        assertTrue(folder.list().isEmpty())
    }

    @Test fun aPairingShowsTheServerNoToken() {
        SyncServerPairings(server.url).leave("ab12", byteArrayOf(7))
        assertEquals(listOf("PUT /v1/pairings/ab12"), server.requests)
        assertArrayEquals(byteArrayOf(7), server.messages["ab12"])
        assertEquals(setOf<String?>("Queuecumber"), server.agents)
    }

    @Test fun whatCameWithTheListIsntAskedForAgain() {
        folder().create(marker, byteArrayOf(1))
        folder().create(change, byteArrayOf(2))
        server.requests.clear()
        val library = Library.inMemory()
        val folder = folder(library)
        folder.list()
        assertArrayEquals(byteArrayOf(2), folder.read(change))
        assertEquals(listOf("GET /v1/files?after=0"), server.requests)

        // The next sync only gets what's new.
        val next = folder(library)
        next.list()
        assertArrayEquals(byteArrayOf(2), next.read(change))
        assertEquals(listOf("GET /v1/files?after=2", "GET /v1/files/$change"), server.requests.drop(1))
    }

    @Test fun aMissingFileIsToldApart() {
        folder().create(marker, byteArrayOf(1))
        try {
            folder().read(change)
            fail("Expected the file to be missing")
        } catch (_: RemoteFileMissingException) {
        }
    }

    @Test fun aGroupThatIsGoneStaysGone() {
        try {
            folder().create(change, byteArrayOf(1))
            fail("Expected the group to be gone")
        } catch (_: SyncRemovedException) {
        }
    }

    @Test fun aFullGroupIsToldApart() {
        server.broken = 507
        try {
            folder().create(marker, byteArrayOf(1))
            fail("Expected the group to be full")
        } catch (_: SyncFullException) {
        }
    }

    @Test fun otherErrorsCarryTheirStatus() {
        server.broken = 429
        try {
            folder().list()
            fail("Expected to be turned down")
        } catch (error: SyncServerException) {
            assertEquals(429, error.status)
        }
    }

    @Test fun theServerLearnsNothingAboutThePhone() {
        folder().list()
        assertEquals(setOf<String?>("Queuecumber"), server.agents)
    }

    @Test fun twoDevicesSyncThroughIt() {
        val crypto = SyncCrypto(secret.encryptionKey)
        val a = Library.inMemory()
        val b = Library.inMemory()
        a.savePosition(42.0, "episode")
        GroupSync(a, folder(a), crypto).sync()
        GroupSync(b, folder(b), crypto).sync()
        assertEquals(42.0, b.playState("episode")!!.position, 0.0)
        assertTrue(server.contents().none { String(it, Charsets.ISO_8859_1).contains("episode") })
    }
}
