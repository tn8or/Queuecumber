// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

/**
 * The parts of an absolute or relative URL, as written (percent-encoded),
 * the way Foundation's URLComponents sees them. Kotlin works on strings, so
 * this keeps the text exactly as the iOS app would, which matters because
 * keys are hashes of it.
 */
internal data class UrlParts(
    val scheme: String?,
    /** The authority without user info: host and port, as written. Null without "//". */
    val hasAuthority: Boolean,
    val rawUserInfo: String?,
    val host: String?,
    val port: Int?,
    val rawPath: String,
    val rawQuery: String?,
    val rawFragment: String?,
) {
    fun build(): String = buildString {
        if (scheme != null) append(scheme).append(':')
        if (hasAuthority) {
            append("//")
            if (rawUserInfo != null) append(rawUserInfo).append('@')
            if (host != null) append(if (host.contains(':')) "[$host]" else host)
            if (port != null) append(':').append(port)
        }
        append(rawPath)
        if (rawQuery != null) append('?').append(rawQuery)
        if (rawFragment != null) append('#').append(rawFragment)
    }

    /** The user info's user and password, percent-decoded. */
    val user: String? get() = rawUserInfo?.substringBefore(':')?.let(::percentDecode)
    val password: String? get() = rawUserInfo?.let { if (it.contains(':')) percentDecode(it.substringAfter(':')) else null }

    /** The path, percent-decoded. */
    val path: String get() = percentDecode(rawPath)

    /** The query items, as Foundation splits them: on "&", then on the first "=". */
    val queryItems: List<Pair<String, String?>>?
        get() = rawQuery?.let { query ->
            if (query.isEmpty()) emptyList() else query.split('&').map { item ->
                val eq = item.indexOf('=')
                if (eq < 0) percentDecode(item) to null
                else percentDecode(item.substring(0, eq)) to percentDecode(item.substring(eq + 1))
            }
        }

    companion object {
        /**
         * Parses [string] as URLComponents(string:) does on iOS 17 and later:
         * characters that aren't allowed in a URL are percent-encoded first,
         * then the result must be a valid URL reference. Null when it isn't.
         */
        fun parse(string: String): UrlParts? {
            val encoded = encodeInvalidCharacters(string)
            val uri = try {
                URI(encoded)
            } catch (_: URISyntaxException) {
                return null
            }
            val scheme = uri.scheme
            val authority = uri.rawAuthority
            var userInfo: String? = null
            var host: String? = null
            var port: Int? = null
            if (authority != null) {
                var hostPort = authority
                val at = authority.lastIndexOf('@')
                if (at >= 0) {
                    userInfo = authority.substring(0, at)
                    hostPort = authority.substring(at + 1)
                }
                if (hostPort.startsWith("[")) {
                    val close = hostPort.indexOf(']')
                    if (close < 0) return null
                    host = hostPort.substring(1, close)
                    val rest = hostPort.substring(close + 1)
                    if (rest.startsWith(":") && rest.length > 1) port = rest.substring(1).toIntOrNull() ?: return null
                } else {
                    val colon = hostPort.lastIndexOf(':')
                    if (colon >= 0) {
                        host = hostPort.substring(0, colon)
                        val digits = hostPort.substring(colon + 1)
                        if (digits.isNotEmpty()) port = digits.toIntOrNull() ?: return null
                    } else {
                        host = hostPort
                    }
                }
            }
            val hasAuthority = authority != null || encoded.substringAfter(':', "").startsWith("//") && scheme != null
            return UrlParts(
                scheme = scheme,
                hasAuthority = hasAuthority,
                rawUserInfo = userInfo,
                host = host?.let(::percentDecode),
                port = port,
                rawPath = uri.rawPath ?: "",
                rawQuery = uri.rawQuery,
                rawFragment = uri.rawFragment,
            )
        }

        private const val ALLOWED = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~:/?#[]@!$&'()*+,;=%"

        /** Percent-encodes, as UTF-8, every character a URL can't hold as it is. */
        internal fun encodeInvalidCharacters(string: String): String {
            if (string.all { it in ALLOWED }) return string
            val out = StringBuilder()
            var i = 0
            while (i < string.length) {
                val cp = string.codePointAt(i)
                val chars = Character.toChars(cp)
                if (chars.size == 1 && chars[0] in ALLOWED) {
                    out.append(chars[0])
                } else {
                    for (b in String(chars).toByteArray(Charsets.UTF_8)) {
                        out.append('%').append("%02X".format(b.toInt() and 0xFF))
                    }
                }
                i += chars.size
            }
            return out.toString()
        }

        /** A user name or password as it goes into the user info part. */
        internal fun encodeUserInfo(s: String): String {
            val out = StringBuilder()
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c.isLetterOrDigit() && c.code < 128 || c in "-._~!\$&'()*+,;=") out.append(c)
                else out.append('%').append("%02X".format(b.toInt() and 0xFF))
            }
            return out.toString()
        }

        internal fun percentDecode(s: String): String =
            if (!s.contains('%')) s else try {
                URLDecoder.decode(s.replace("+", "%2B"), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                s
            }
    }
}

/** The address, or null when it isn't a URL (URL(string:) on iOS). */
internal fun parseUrl(string: String): String? = UrlParts.parse(string)?.build()

/** An http(s) address with a host, or null. */
internal fun webUrl(string: String): String? {
    val parts = UrlParts.parse(string) ?: return null
    val scheme = parts.scheme?.lowercase()
    if (scheme != "https" && scheme != "http" || parts.host == null) return null
    return parts.build()
}
