// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import dk.queuecumber.core.UserAgent
import dk.queuecumber.core.net.HttpRequest
import dk.queuecumber.core.net.HttpTransport
import dk.queuecumber.core.net.NetworkFailure
import java.io.IOException
import java.net.URI
import java.util.Base64

/**
 * HTTP validators from the last successful fetch, sent back as
 * If-None-Match / If-Modified-Since so unchanged feeds cost a 304.
 */
data class Validators(val etag: String? = null, val lastModified: String? = null)

sealed class FetchResult {
    /** The feed changed. [movedTo] is set when every redirect on the way was permanent (301/308). */
    data class Updated(val feed: ParsedFeed, val validators: Validators, val movedTo: String?) : FetchResult()
    data object NotModified : FetchResult()
}

sealed class FeedFetchError : Exception() {
    /** The feed was given as http:// and can't be reached over https ("Not available securely"). */
    data object InsecureOnly : FeedFetchError()
    data class HttpStatus(val status: Int) : FeedFetchError()
    data class Parse(val error: FeedParseError) : FeedFetchError()
    data class Network(val failure: NetworkFailure) : FeedFetchError()
}

/**
 * Fetches feeds over https only, with no cookies, no cache and a minimal
 * User-Agent, as described in docs/ARCHITECTURE.md ("Feed refresh", "Private
 * (paid) feeds"). Blocking: call it off the main thread.
 */
class FeedFetcher(appVersion: String, private val transport: HttpTransport) {
    private val userAgent = UserAgent.forVersion(appVersion)

    /**
     * Fetches [feedUrl] (already normalised to https).
     * @param upgradedFromHttp the user's original address was http://, so a
     *   TLS or connection failure means the feed is insecure-only.
     */
    @Throws(FeedFetchError::class)
    fun fetch(feedUrl: String, validators: Validators = Validators(), upgradedFromHttp: Boolean = false): FetchResult {
        // A login in the address is sent as Basic auth, never in the URL, and
        // only to the feed's own host.
        val credentials = FeedUrl.credentials(feedUrl)
        val credentialHost = if (credentials == null) null else FeedUrl.host(feedUrl)
        val authorization = credentials?.let { (user, password) ->
            "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
        }
        val baseHeaders = buildMap {
            put("User-Agent", userAgent)
            put("Accept", "application/rss+xml, application/xml;q=0.9, text/xml;q=0.8, */*;q=0.1")
            validators.etag?.let { put("If-None-Match", it) }
            validators.lastModified?.let { put("If-Modified-Since", it) }
        }

        var url = if (credentials == null) feedUrl else FeedUrl.withoutCredentials(feedUrl)
        var sendsAuthorization = authorization != null
        var target: String? = null
        var allPermanent = true
        repeat(MAX_REDIRECTS + 1) {
            val headers = if (sendsAuthorization && authorization != null) baseHeaders + ("Authorization" to authorization) else baseHeaders
            val response = try {
                transport.send(HttpRequest(url, headers))
            } catch (error: IOException) {
                throw classify(NetworkFailure.of(error), upgradedFromHttp)
            }
            val location = response.header("location")
            if (response.status in REDIRECTS && location != null) {
                val resolved = resolve(url, location)
                val redirect = resolved?.let { FeedUrl.secureRedirect(it, credentialHost) }
                    ?: throw FeedFetchError.HttpStatus(response.status)
                if (response.status != 301 && response.status != 308) allPermanent = false
                target = redirect.url
                url = redirect.url
                sendsAuthorization = authorization != null && redirect.keepsAuthorization
                return@repeat
            }
            return when (response.status) {
                304 -> FetchResult.NotModified
                in 200..299 -> {
                    val feed = try {
                        FeedParser.parse(response.body)
                    } catch (error: FeedParseError) {
                        throw FeedFetchError.Parse(error)
                    }
                    FetchResult.Updated(
                        feed,
                        Validators(response.header("etag"), response.header("last-modified")),
                        movedTarget(if (allPermanent) target else null, feedUrl),
                    )
                }
                else -> throw FeedFetchError.HttpStatus(response.status)
            }
        }
        throw FeedFetchError.Network(NetworkFailure.Other)
    }

    companion object {
        private const val MAX_REDIRECTS = 10
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        private fun resolve(base: String, location: String): String? = try {
            URI(base).resolve(URI(UrlParts.encodeInvalidCharacters(location.trim()))).toString()
        } catch (_: Exception) {
            null
        }

        /**
         * Where a feed moved to, as an address to store. A private feed keeps
         * its login only when it moved within the same host; a move to another
         * host isn't followed, because the login can't go with it.
         */
        internal fun movedTarget(target: String?, feedUrl: String): String? {
            if (target == null) return null
            val credentials = FeedUrl.credentials(feedUrl) ?: return target
            val parts = UrlParts.parse(target) ?: return null
            if (parts.host?.lowercase() != FeedUrl.host(feedUrl)?.lowercase()) return null
            val userInfo = UrlParts.encodeUserInfo(credentials.first) + ":" + UrlParts.encodeUserInfo(credentials.second)
            return parts.copy(rawUserInfo = userInfo).build()
        }

        internal fun classify(failure: NetworkFailure, upgradedFromHttp: Boolean): FeedFetchError =
            if (upgradedFromHttp && (failure == NetworkFailure.InsecureConnection || failure == NetworkFailure.CannotConnect)) {
                FeedFetchError.InsecureOnly
            } else {
                FeedFetchError.Network(failure)
            }
    }
}
