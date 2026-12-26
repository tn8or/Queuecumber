// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import com.sun.net.httpserver.HttpServer
import dk.queuecumber.core.storage.DownloadOrigin
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeDownloaderTest {
    @Test fun secureUrlsAreHttpsOnly() {
        assertEquals("https://cdn.example.com/a.mp3", DownloadRules.secureUrl("https://cdn.example.com/a.mp3"))
        assertEquals("https://cdn.example.com/a.mp3?x=1", DownloadRules.secureUrl("http://cdn.example.com/a.mp3?x=1"))
        assertEquals("https://cdn.example.com/a%20b.mp3", DownloadRules.secureUrl("http://cdn.example.com:80/a%20b.mp3"))
        assertEquals("https://cdn.example.com:8080/a.mp3", DownloadRules.secureUrl("http://cdn.example.com:8080/a.mp3"))
        assertNull(DownloadRules.secureUrl("ftp://cdn.example.com/a.mp3"))
        assertNull(DownloadRules.secureUrl("file:///etc/passwd"))
    }

    @Test fun manualDownloadsUseAnyNetwork() {
        val manual = DownloadRecord(episodeKey = "e", state = DownloadState.Queued, origin = DownloadOrigin.Manual)
        val auto = manual.copy(origin = DownloadOrigin.Auto)
        assertTrue(DownloadRules.anyNetwork(manual, wifiOnly = true))
        assertFalse(DownloadRules.anyNetwork(auto, wifiOnly = true))
        assertTrue(DownloadRules.anyNetwork(auto, wifiOnly = false))
    }

    @Test fun restartsOnlyWhenTheNetworkRuleGetsStricterOrNothingHasArrived() {
        assertTrue(DownloadRules.needsRestart(startedOnAnyNetwork = true, nowAnyNetwork = false, started = true))
        assertTrue(DownloadRules.needsRestart(startedOnAnyNetwork = false, nowAnyNetwork = true, started = false))
        assertFalse(DownloadRules.needsRestart(startedOnAnyNetwork = false, nowAnyNetwork = true, started = true))
        assertFalse(DownloadRules.needsRestart(startedOnAnyNetwork = true, nowAnyNetwork = true, started = false))
    }

    // The transfer itself, against a local server (plain http, allowed for tests only).

    @Test fun refusesPlainHttpTargetsItCannotUpgrade() {
        val folder = Files.createTempDirectory("dl").toFile()
        assertThrows(EpisodeDownloader.Failed::class.java) {
            EpisodeDownloader("1.0", folder).download("ftp://example.com/a.mp3", "a.mp3")
        }
    }

    @Test fun downloadsIntoPlaceAndCleansUpWhenCancelled() {
        val body = ByteArray(300_000) { (it % 251).toByte() }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/a.mp3") { exchange ->
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val folder = Files.createTempDirectory("dl").toFile()
        try {
            val downloader = EpisodeDownloader("1.0", folder, allowPlainHttpForTests = true)
            val url = "http://127.0.0.1:${server.address.port}/a.mp3"
            var lastProgress = 0L
            assertEquals(body.size.toLong(), downloader.download(url, "a.mp3", onProgress = { done, _ -> lastProgress = done }))
            assertArrayEquals(body, File(folder, "a.mp3").readBytes())
            assertEquals(body.size.toLong(), lastProgress)
            assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })

            assertThrows(CancellationException::class.java) { downloader.download(url, "b.mp3", isCancelled = { true }) }
            assertFalse(File(folder, "b.mp3").exists())
            assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })
        } finally {
            server.stop(0)
            folder.deleteRecursively()
        }
    }

    @Test fun aCancelledAttemptDoesNotSpoilTheOneReplacingIt() {
        // Served slowly, so the two attempts overlap.
        val chunk = ByteArray(30_000) { 7 }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/slow.mp3") { exchange ->
            exchange.sendResponseHeaders(200, chunk.size * 10L)
            exchange.responseBody.use { out ->
                repeat(10) {
                    out.write(chunk)
                    out.flush()
                    Thread.sleep(50)
                }
            }
        }
        server.executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        server.start()
        val folder = Files.createTempDirectory("dl").toFile()
        try {
            val url = "http://127.0.0.1:${server.address.port}/slow.mp3"
            val downloader = EpisodeDownloader("1.0", folder, allowPlainHttpForTests = true)
            val firstStarted = java.util.concurrent.CountDownLatch(1)
            val secondStarted = java.util.concurrent.CountDownLatch(1)
            val cancelFirst = java.util.concurrent.atomic.AtomicBoolean(false)
            val first = Thread {
                runCatching {
                    downloader.download(url, "e.mp3", isCancelled = { cancelFirst.get() }, onProgress = { _, _ -> firstStarted.countDown() })
                }
            }
            first.start()
            firstStarted.await()
            var secondResult: Result<Long>? = null
            val second = Thread {
                secondResult = runCatching {
                    downloader.download(url, "e.mp3", onProgress = { _, _ -> secondStarted.countDown() })
                }
            }
            second.start()
            secondStarted.await()
            cancelFirst.set(true)
            first.join()
            second.join()
            assertEquals(chunk.size * 10L, secondResult!!.getOrThrow())
            assertEquals(chunk.size * 10L, File(folder, "e.mp3").length())
            assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })
        } finally {
            server.stop(0)
            folder.deleteRecursively()
        }
    }

    @Test fun leftoversFromAKilledAttemptAreSweptAway() {
        val folder = Files.createTempDirectory("dl").toFile()
        try {
            val old = File(folder, "e.mp3.123.part").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 2 * 3_600_000) }
            val live = File(folder, "e.mp3.456.part").apply { writeText("y") }
            val episode = File(folder, "e.mp3").apply { writeText("done"); setLastModified(System.currentTimeMillis() - 2 * 3_600_000) }
            EpisodeDownloader("1.0", folder).sweepStalePartials()
            assertFalse(old.exists())
            assertTrue(live.exists())
            assertTrue(episode.exists())
        } finally {
            folder.deleteRecursively()
        }
    }
}
