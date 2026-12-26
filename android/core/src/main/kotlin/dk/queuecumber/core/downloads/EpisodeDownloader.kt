// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import dk.queuecumber.core.UserAgent
import dk.queuecumber.core.storage.DownloadOrigin
import dk.queuecumber.core.storage.DownloadRecord
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CancellationException

/** The rules the app's download worker follows, as on iOS (DownloadExecutor). */
object DownloadRules {
    /** Manual downloads use any connection; automatic ones follow "Wi-Fi only". */
    fun anyNetwork(record: DownloadRecord, wifiOnly: Boolean): Boolean = record.origin == DownloadOrigin.Manual || !wifiOnly

    /**
     * Whether a transfer must start over after the Wi-Fi setting changed.
     * Stricter: yes, so it stops using mobile data. Looser: only while it's
     * still waiting, so progress on Wi-Fi isn't thrown away.
     */
    fun needsRestart(startedOnAnyNetwork: Boolean, nowAnyNetwork: Boolean, started: Boolean): Boolean = when {
        startedOnAnyNetwork && !nowAnyNetwork -> true
        !startedOnAnyNetwork && nowAnyNetwork -> !started
        else -> false
    }

    /** Episode files are fetched over https only; http is tried as https. Null for anything else. */
    fun secureUrl(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.host.isNullOrEmpty()) return null
        return when (uri.scheme?.lowercase()) {
            "https" -> url
            "http" -> {
                val rest = url.substring(url.indexOf(':') + 1) // "//host:port/path?query"
                val authority = uri.rawAuthority ?: return null
                val secureAuthority = if (uri.port == 80) authority.removeSuffix(":80") else authority
                "https:" + rest.replaceFirst("//$authority", "//$secureAuthority")
            }
            else -> null
        }
    }
}

/**
 * Fetches one episode file into [folder]: https only, redirects followed
 * only to https, no cookies or cache, the app's plain User-Agent. Writes
 * to a temporary file of its own first, so a half-finished download is
 * never played.
 * Blocking; [isCancelled] is checked as it goes.
 */
class EpisodeDownloader(
    appVersion: String,
    private val folder: File,
    private val timeoutMillis: Int = 30_000,
    /** Tests only: a local server has no TLS. */
    private val allowPlainHttpForTests: Boolean = false,
) {
    private val userAgent = UserAgent.forVersion(appVersion)

    class Failed(message: String) : IOException(message)

    /** @return the file's size in bytes. */
    fun download(url: String, fileName: String, isCancelled: () -> Boolean = { false }, onProgress: (Long, Long?) -> Unit = { _, _ -> }): Long {
        var target = secure(url) ?: throw Failed("not an http(s) address")
        folder.mkdirs()
        sweepStalePartials()
        // Each attempt writes its own temporary file: a cancelled attempt
        // still winding down must not delete the one replacing it.
        val partial = File.createTempFile("$fileName.", ".part", folder)
        try {
            repeat(MAX_REDIRECTS + 1) {
                val connection = URI(target).toURL().openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.connectTimeout = timeoutMillis
                    connection.readTimeout = timeoutMillis
                    connection.setRequestProperty("User-Agent", userAgent)
                    val status = connection.responseCode
                    if (status in 300..399) {
                        val location = connection.getHeaderField("Location") ?: throw Failed("redirect without a location")
                        val next = URI(target).resolve(location).toString()
                        // An http hop is tried as https, like the first address.
                        target = secure(next) ?: throw Failed("redirect to a non-http address")
                        return@repeat
                    }
                    if (status !in 200..299) throw Failed("HTTP $status")
                    val expected = connection.contentLengthLong.takeIf { it > 0 }
                    var written = 0L
                    connection.inputStream.use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (isCancelled()) throw CancellationException()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                written += count
                                onProgress(written, expected)
                            }
                        }
                    }
                    if (expected != null && written != expected) throw Failed("incomplete: $written of $expected bytes")
                    val file = File(folder, fileName)
                    if (!partial.renameTo(file)) throw Failed("could not move the file into place")
                    return written
                } finally {
                    connection.disconnect()
                }
            }
            throw Failed("too many redirects")
        } finally {
            partial.delete()
        }
    }

    /**
     * Deletes temporary files left by attempts that died with the process
     * (force-stop, reboot), where `finally` never ran. One still being
     * written changes with every chunk, and a stalled read gives up after
     * [timeoutMillis], so an hour without a change means nobody owns it.
     */
    fun sweepStalePartials(now: Long = System.currentTimeMillis()) {
        folder.listFiles { file -> file.name.endsWith(".part") && now - file.lastModified() > STALE_MILLIS }
            ?.forEach { it.delete() }
    }

    private fun secure(url: String): String? =
        if (allowPlainHttpForTests && url.startsWith("http://127.0.0.1")) url else DownloadRules.secureUrl(url)

    private companion object {
        const val MAX_REDIRECTS = 10
        const val STALE_MILLIS = 60 * 60 * 1000L
    }
}
