// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

sealed class FeedUrlError : Exception() {
    data object Invalid : FeedUrlError()
    data class UnsupportedScheme(val scheme: String) : FeedUrlError()
}

/**
 * Feed address handling. Queuecumber never fetches over cleartext:
 * http:// and the podcast pseudo-schemes are rewritten to https://.
 * The same rules as FeedURL.swift; shared-tests/feeds/urls.json checks both.
 */
object FeedUrl {
    private val schemes = setOf("https", "http", "feed", "itpc", "pcast")

    /**
     * The canonical form of a feed address: https, lower-case host, no
     * default port, no fragment, and at least a "/" path. Two addresses
     * that normalise alike are the same feed; the result is also the input
     * to [Keys.podcastKey].
     */
    @Throws(FeedUrlError::class)
    fun normalise(string: String): String {
        val parts = UrlParts.parse(unwrapped(string)) ?: throw FeedUrlError.Invalid
        val scheme = parts.scheme?.lowercase() ?: throw FeedUrlError.Invalid
        val host = parts.host
        if (host.isNullOrEmpty()) throw FeedUrlError.Invalid
        if (scheme !in schemes) throw FeedUrlError.UnsupportedScheme(scheme)
        return parts.copy(
            scheme = "https",
            host = host.lowercase(),
            port = parts.port.takeUnless { it == 443 || it == 80 },
            rawPath = parts.rawPath.ifEmpty { "/" },
            rawFragment = null,
        ).build()
    }

    /** The normalised address, or null when it isn't a feed address. */
    fun normaliseOrNull(string: String): String? = try {
        normalise(string)
    } catch (_: FeedUrlError) {
        null
    }

    /**
     * True when [normalise] had to upgrade the address from a cleartext
     * scheme. A failure to reach such a feed over https is reported as
     * "Not available securely" rather than as a network error.
     */
    fun wasUpgraded(string: String): Boolean {
        val scheme = UrlParts.parse(unwrapped(string))?.scheme?.lowercase()
        return scheme != null && scheme != "https"
    }

    /** Where a redirect may go, and whether the feed's login goes with it. */
    data class Redirect(val url: String, val keepsAuthorization: Boolean)

    /**
     * Rewrites a redirect target to https, or returns null when it can't be
     * made secure. [credentialHost] is the host a private feed's login belongs
     * to: a redirect to any other host drops it.
     */
    fun secureRedirect(target: String, credentialHost: String? = null): Redirect? {
        val parts = UrlParts.parse(target) ?: return null
        val secure = when (parts.scheme?.lowercase()) {
            "https" -> parts
            "http" -> parts.copy(scheme = "https", port = parts.port.takeUnless { it == 80 })
            else -> return null
        }
        val keeps = credentialHost == null || secure.host?.lowercase() == credentialHost.lowercase()
        return Redirect(secure.build(), keeps)
    }

    /** The user name and password in a feed address (https://user:pass@host/feed), or null. */
    fun credentials(url: String): Pair<String, String>? {
        val parts = UrlParts.parse(url) ?: return null
        val user = parts.user
        if (user.isNullOrEmpty()) return null
        return user to (parts.password ?: "")
    }

    /** The address without its user name and password. */
    fun withoutCredentials(url: String): String {
        val parts = UrlParts.parse(url) ?: return url
        return parts.copy(rawUserInfo = null).build()
    }

    /**
     * A form of the address that is safe to log or show: scheme and host
     * only. Private feeds carry their access token in the path, the query or
     * the login, so none of those are ever included.
     */
    fun redacted(url: String): String {
        val host = UrlParts.parse(url)?.host ?: return "(feed)"
        return "https://$host/…"
    }

    /** The host of an address, as written, or null. */
    fun host(url: String): String? = UrlParts.parse(url)?.host

    /**
     * Trims white space and removes a pseudo-scheme wrapped around a full
     * address (feed:https://…, pcast:http://…, itpc:https://…). The
     * feed://host/… form is left alone; [normalise] rewrites it.
     */
    internal fun unwrapped(string: String): String {
        val trimmed = string.trim()
        for (prefix in listOf("feed:", "pcast:", "itpc:")) {
            if (trimmed.lowercase().startsWith(prefix)) {
                val rest = trimmed.substring(prefix.length)
                val lower = rest.lowercase()
                if (lower.startsWith("http://") || lower.startsWith("https://")) return rest
            }
        }
        return trimmed
    }
}
