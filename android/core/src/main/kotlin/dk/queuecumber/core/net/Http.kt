// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** One HTTP request, sent as it is: redirects are the caller's to follow. */
data class HttpRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

data class HttpResponse(
    val status: Int,
    /** Header names in lower case. */
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/** Why a request got no response. The same few kinds on every platform. */
enum class NetworkFailure {
    /** No network, or the host's name doesn't resolve. */
    Offline,
    Timeout,

    /** The host refused or couldn't be reached. */
    CannotConnect,

    /** TLS failed: certificate or handshake. */
    InsecureConnection,
    Other,
    ;

    companion object {
        fun of(error: IOException): NetworkFailure = when (error) {
            is SSLException -> InsecureConnection
            is UnknownHostException -> Offline
            is SocketTimeoutException -> Timeout
            is ConnectException, is NoRouteToHostException -> CannotConnect
            else -> Other
        }
    }
}

/**
 * Sends one request and returns its response, without following redirects,
 * caching or cookies. The app's is [UrlConnectionTransport]; tests use fakes.
 */
fun interface HttpTransport {
    @Throws(IOException::class)
    fun send(request: HttpRequest): HttpResponse
}

/**
 * java.net.HttpURLConnection, on both the JVM and Android: no redirects
 * followed, no cache, no cookies (no CookieHandler is ever installed).
 */
class UrlConnectionTransport(
    private val timeoutMillis: Int = 30_000,
    private val maxBytes: Int = 50 * 1024 * 1024,
) : HttpTransport {
    override fun send(request: HttpRequest): HttpResponse {
        val connection = URI(request.url).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = timeoutMillis
            connection.readTimeout = timeoutMillis
            for ((name, value) in request.headers) connection.setRequestProperty(name, value)
            val status = connection.responseCode
            val headers = connection.headerFields
                .filterKeys { it != null }
                .mapKeys { it.key.lowercase() }
                .mapValues { it.value.lastOrNull() ?: "" }
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val body = stream?.use { readAtMost(it, maxBytes) } ?: ByteArray(0)
            return HttpResponse(status, headers, body)
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        /**
         * The whole stream, or IOException past [maxBytes]. A plain read
         * loop: `InputStream.readNBytes` only exists from Android 13, and
         * this module also runs on Android 10 to 12.
         */
        fun readAtMost(input: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (out.size() + count > maxBytes) throw IOException("response too large")
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        }
    }
}
