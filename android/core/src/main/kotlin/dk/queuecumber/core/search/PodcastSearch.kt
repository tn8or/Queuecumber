// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.search

import dk.queuecumber.core.UserAgent
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.feeds.UrlParts
import dk.queuecumber.core.net.HttpRequest
import dk.queuecumber.core.net.HttpTransport
import dk.queuecumber.core.net.NetworkFailure
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Where a search goes. One provider per search, never both (POD-9). */
enum class SearchProvider { PodcastIndex, Apple }

/** A show found by a search. */
data class SearchResult(
    val title: String,
    val author: String? = null,
    val feedUrl: String,
    val artworkUrl: String? = null,
)

sealed class SearchError : Exception() {
    /** The provider needs an API key this build doesn't have. */
    data object NotConfigured : SearchError()
    data class HttpStatus(val status: Int) : SearchError()
    data object BadResponse : SearchError()
    data class Network(val failure: NetworkFailure) : SearchError()
}

/**
 * The app's Podcast Index API key. Official builds get it at build time;
 * the repository holds none (see docs/developers.md).
 */
class PodcastIndexCredentials private constructor(val key: String, val secret: String) {
    companion object {
        /** Null when either part is missing, empty, or a build setting never filled in. */
        fun of(key: String?, secret: String?): PodcastIndexCredentials? {
            val k = key?.trim().orEmpty()
            val s = secret?.trim().orEmpty()
            if (k.isEmpty() || s.isEmpty() || k.startsWith("$(") || s.startsWith("$(") || k.startsWith("\${") || s.startsWith("\${")) return null
            return PodcastIndexCredentials(k, s)
        }
    }
}

/** Searches for shows. The app's own is [PodcastSearch]; UI tests use a stub. */
interface PodcastSearching {
    fun supports(provider: SearchProvider): Boolean

    @Throws(SearchError::class)
    fun search(term: String, provider: SearchProvider): List<SearchResult>
}

/**
 * Sends the search words, and nothing else about the user, straight to the
 * chosen provider, with the same minimal User-Agent as feeds. Blocking.
 */
class PodcastSearch(
    appVersion: String,
    private val podcastIndex: PodcastIndexCredentials?,
    private val transport: HttpTransport,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) : PodcastSearching {
    private val userAgent = UserAgent.forVersion(appVersion)

    override fun supports(provider: SearchProvider): Boolean = when (provider) {
        SearchProvider.PodcastIndex -> podcastIndex != null
        SearchProvider.Apple -> true
    }

    override fun search(term: String, provider: SearchProvider): List<SearchResult> {
        val trimmed = term.trim()
        if (trimmed.isEmpty()) return emptyList()
        val request = when (provider) {
            SearchProvider.PodcastIndex ->
                PodcastIndexApi.request(trimmed, podcastIndex ?: throw SearchError.NotConfigured, now())
            SearchProvider.Apple -> AppleSearchApi.request(trimmed)
        }
        val response = try {
            transport.send(request.copy(headers = request.headers + mapOf("User-Agent" to userAgent, "Accept" to "application/json")))
        } catch (error: IOException) {
            throw SearchError.Network(NetworkFailure.of(error))
        }
        if (response.status !in 200..299) throw SearchError.HttpStatus(response.status)
        val results = when (provider) {
            SearchProvider.PodcastIndex -> PodcastIndexApi.parse(response.body)
            SearchProvider.Apple -> AppleSearchApi.parse(response.body)
        }
        return unique(results)
    }

    companion object {
        /** Drops repeats of the same feed, keeping the first (best ranked). */
        internal fun unique(results: List<SearchResult>): List<SearchResult> {
            val seen = HashSet<String>()
            return results.filter { seen.add(it.feedUrl.lowercase()) }
        }
    }
}

/** Podcast Index search/byterm: https://podcastindex-org.github.io/docs-api/ */
internal object PodcastIndexApi {
    const val ENDPOINT = "https://api.podcastindex.org/api/1.0/search/byterm"
    const val MAX_RESULTS = 30

    fun request(term: String, credentials: PodcastIndexCredentials, nowEpochSeconds: Long): HttpRequest {
        val date = nowEpochSeconds.toString()
        return HttpRequest(
            url = ENDPOINT + "?" + Query.encode(listOf("q" to term, "max" to MAX_RESULTS.toString())),
            headers = mapOf(
                "X-Auth-Key" to credentials.key,
                "X-Auth-Date" to date,
                "Authorization" to authorization(credentials, date),
            ),
        )
    }

    /** SHA-1 of key + secret + date, as lower-case hex. */
    fun authorization(credentials: PodcastIndexCredentials, date: String): String =
        Keys.hex("SHA-1", credentials.key + credentials.secret + date)

    fun parse(data: ByteArray): List<SearchResult> {
        val feeds = Strict.array(Strict.root(data), "feeds") ?: return emptyList()
        return feeds.mapNotNull { element ->
            val feed = element as? JsonObject ?: throw SearchError.BadResponse
            val artwork = listOf(Strict.string(feed, "artwork"), Strict.string(feed, "image")).firstOrNull { !it.isNullOrEmpty() }
            searchResult(Strict.string(feed, "title"), Strict.string(feed, "author"), Strict.string(feed, "url"), artwork)
        }
    }
}

/** Apple's iTunes Search API, podcasts only. No key; no country or language is sent. */
internal object AppleSearchApi {
    const val ENDPOINT = "https://itunes.apple.com/search"
    const val MAX_RESULTS = 30

    fun request(term: String): HttpRequest = HttpRequest(
        ENDPOINT + "?" + Query.encode(
            listOf("term" to term, "media" to "podcast", "entity" to "podcast", "limit" to MAX_RESULTS.toString()),
        ),
    )

    fun parse(data: ByteArray): List<SearchResult> {
        val items = Strict.array(Strict.root(data), "results") ?: return emptyList()
        // Some results (shows only in Apple's own app) have no feed: skipped.
        return items.mapNotNull { element ->
            val item = element as? JsonObject ?: throw SearchError.BadResponse
            searchResult(
                Strict.string(item, "collectionName"),
                Strict.string(item, "artistName"),
                Strict.string(item, "feedUrl"),
                Strict.string(item, "artworkUrl600"),
            )
        }
    }
}

/** A result from a provider's fields, or null without a usable title or http(s) feed address. */
internal fun searchResult(title: String?, author: String?, feed: String?, artwork: String?): SearchResult? {
    val t = title?.trim().orEmpty()
    if (t.isEmpty()) return null
    val parts = feed?.trim()?.let { UrlParts.parse(it) } ?: return null
    val scheme = parts.scheme?.lowercase()
    if (scheme != "https" && scheme != "http" || parts.host == null) return null
    val a = author?.trim()
    return SearchResult(
        title = t,
        author = a?.ifEmpty { null },
        feedUrl = parts.build(),
        artworkUrl = artwork?.let { UrlParts.parse(it)?.build() },
    )
}

/**
 * Query strings as Foundation's URLQueryItem writes them, plus "+" as %2B
 * (servers read a bare "+" as a space).
 */
internal object Query {
    private const val ALLOWED = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~!$'()*,;:@/?"

    fun encode(items: List<Pair<String, String>>): String =
        items.joinToString("&") { (name, value) -> component(name) + "=" + component(value) }

    private fun component(s: String): String {
        val out = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c.code < 128 && c in ALLOWED) out.append(c) else out.append('%').append("%02X".format(b.toInt() and 0xFF))
        }
        return out.toString()
    }
}

/** JSON read the way Swift's Decodable does: a field of the wrong type fails the whole response. */
private object Strict {
    fun root(data: ByteArray): JsonObject = try {
        Json.parseToJsonElement(String(data, Charsets.UTF_8)) as? JsonObject
    } catch (_: Exception) {
        null
    } ?: throw SearchError.BadResponse

    fun array(obj: JsonObject, name: String): JsonArray? = when (val value = obj[name]) {
        null, JsonNull -> null
        is JsonArray -> value
        else -> throw SearchError.BadResponse
    }

    fun string(obj: JsonObject, name: String): String? = when (val value: JsonElement? = obj[name]) {
        null, JsonNull -> null
        is JsonPrimitive -> if (value.isString) value.content else throw SearchError.BadResponse
        else -> throw SearchError.BadResponse
    }
}
