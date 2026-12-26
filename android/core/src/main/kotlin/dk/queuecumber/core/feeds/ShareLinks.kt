// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.net.URLEncoder

/**
 * Which links the share button hands out for a show or an episode
 * (ShareLinks.swift).
 *
 * A public series is shared as a link to the share page on queuecumber.dk
 * ([page]), which offers it to the recipient's podcast app. The series'
 * title and feed address, and the episode's, are in the link's fragment
 * (after #), which browsers never send to any server: the page is static,
 * and reads them on the recipient's device.
 *
 * A private feed (a paid or members-only feed, with a login or a secret
 * token in its address) is never shared, nor are its media file links,
 * which often carry the same token. Only its website or episode page is
 * ([show], [episode]), without a login or tracking parameters (utm_* and
 * the like).
 */
object ShareLinks {
    /** The share page. Its path is also the link the app opens. */
    const val PAGE_BASE = "https://queuecumber.dk/share/"
    private const val PAGE_HOST = "queuecumber.dk"
    private const val PAGE_PATH = "/share/"

    /** A series or episode, as carried by a share page link. */
    data class Shared(
        val feed: String,
        val title: String,
        val episodeTitle: String? = null,
        /** The episode's web page, or its media file when it has none. */
        val episodeLink: String? = null,
    )

    /** The share page link for a public series, or one of its episodes. Null for a private feed. */
    fun page(shared: Shared): String? {
        if (isPrivate(shared.feed)) return null
        val items = buildList {
            add("f" to FeedUrl.withoutCredentials(shared.feed))
            add("t" to shared.title)
            shared.episodeTitle?.let { add("e" to it) }
            // Already checked by episode(): a page as the feed gives it, or a media file without a token.
            shared.episodeLink?.let { add("l" to cleaned(it)) }
        }
        return PAGE_BASE + "#" + items.joinToString("&") { (name, value) -> name + "=" + encode(value) }
    }

    /** What a share page link carries, or null when the address isn't one, or its feed isn't an http(s) address. */
    fun shared(url: String): Shared? {
        val parts = UrlParts.parse(url) ?: return null
        if (parts.scheme?.lowercase() != "https" || parts.host?.lowercase() != PAGE_HOST) return null
        if (!parts.rawPath.startsWith(PAGE_PATH)) return null
        val fragment = parts.rawFragment ?: return null
        val items = fragment.split('&').filter { it.isNotEmpty() }.map { item ->
            val eq = item.indexOf('=')
            if (eq < 0) UrlParts.percentDecode(item) to "" else UrlParts.percentDecode(item.substring(0, eq)) to UrlParts.percentDecode(item.substring(eq + 1))
        }
        fun value(name: String) = items.firstOrNull { it.first == name }?.second?.trim()?.ifEmpty { null }
        val feed = value("f")?.let(::webUrl) ?: return null
        return Shared(
            feed = feed,
            title = value("t") ?: UrlParts.parse(feed)?.host.orEmpty(),
            episodeTitle = value("e"),
            episodeLink = value("l")?.let(::webUrl),
        )
    }

    /** Everything but letters, digits and -._~ encoded, spaces as %20: `&`, `=`, `#` and `+` must stay encoded in a fragment. */
    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    /** The link to share for a show: its website, or for a public feed without one the feed itself. */
    fun show(website: String?, feed: String): String? {
        if (website != null) return cleaned(website)
        return if (isPrivate(feed)) null else FeedUrl.withoutCredentials(feed)
    }

    /** The feed address to mention next to a show's website. Null for a private feed, and without a website. */
    fun feedToMention(website: String?, feed: String): String? {
        if (website == null || isPrivate(feed)) return null
        return FeedUrl.withoutCredentials(feed)
    }

    /** The link to share for an episode: its web page, or for a public feed without one the media file. */
    fun episode(page: String?, enclosure: String, feed: String): String? {
        if (page != null) return cleaned(page)
        if (isPrivate(feed) || isPrivate(enclosure)) return null
        val scheme = UrlParts.parse(enclosure)?.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return null
        return cleaned(enclosure)
    }

    private val harmlessQueryItems = setOf("format", "fmt", "feed", "type", "podcast", "output")
    private val privateHosts = listOf("patreon.com", "supercast.com", "supercast.tech", "supportingcast.fm", "memberful.com")
    private val privateSegments = setOf("private", "premium", "subscriber", "subscribers", "members", "supporters")

    /**
     * Whether an address looks like it carries access to a private feed.
     * Errs on the side of private: a public feed taken for private only loses
     * its share button when the show has no website.
     */
    fun isPrivate(url: String): Boolean {
        if (FeedUrl.credentials(url) != null) return true
        val parts = UrlParts.parse(url) ?: return true
        val host = parts.host?.lowercase()
        if (host != null && privateHosts.any { host == it || host.endsWith(".$it") }) return true
        val items = parts.queryItems
        if (items != null && items.any { it.first.lowercase() !in harmlessQueryItems }) return true
        val segments = parts.path.split('/').filter { it.isNotEmpty() }.map { it.lowercase() }
        if (segments.any { it in privateSegments }) return true
        // Acast and others put long ids in public feed addresses and say so.
        if ("public" in segments) return false
        if (isOmnyPlaylist(host, segments, parts.rawQuery)) return false
        return segments.any(::looksLikeToken)
    }

    /**
     * Omny Studio's public feed: three ids (network, program, playlist) and
     * podcast.rss, nothing more. Its members-only addresses add an access
     * token to that, so anything else on Omny stays private.
     */
    private fun isOmnyPlaylist(host: String?, segments: List<String>, query: String?): Boolean {
        if (host == null || !(host == "omnycontent.com" || host.endsWith(".omnycontent.com"))) return false
        if (query != null || segments.size != 6) return false
        if (segments[0] != "d" || segments[1] != "playlist" || segments[5] != "podcast.rss") return false
        return segments.subList(2, 5).all(::isUuid)
    }

    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    private fun isUuid(segment: String): Boolean = uuid.matches(segment)

    /** A long run of letters and digits, as in a secret feed token. */
    private fun looksLikeToken(segment: String): Boolean {
        val name = segment.split('.').firstOrNull { true } ?: segment
        if (name.codePointCount(0, name.length) < 24) return false
        if (!name.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return false
        return name.any { it.isLetter() } && name.any { it.isDigit() }
    }

    private val trackingNames = setOf("fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid", "igshid", "ref_src")

    private fun isTracking(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("utm_") || lower in trackingNames
    }

    /** The address without a login or tracking parameters. */
    internal fun cleaned(url: String): String {
        val parts = UrlParts.parse(FeedUrl.withoutCredentials(url)) ?: return url
        val query = parts.rawQuery ?: return parts.build()
        val kept = if (query.isEmpty()) emptyList() else query.split('&').filter { raw ->
            !isTracking(UrlParts.percentDecode(raw.substringBefore('=')))
        }
        return parts.copy(rawQuery = kept.joinToString("&").ifEmpty { null }).build()
    }
}
