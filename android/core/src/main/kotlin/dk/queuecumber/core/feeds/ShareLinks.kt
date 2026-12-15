// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

/**
 * Which links the share button hands out for a show or an episode.
 *
 * Only links that come from the publisher's own feed: nothing goes through
 * a server of ours and nothing is added to them. Tracking parameters
 * (utm_* and the like) are removed, and so is any login.
 *
 * A private feed (a paid or members-only feed, with a login or a secret
 * token in its address) is never shared, nor are its media file links,
 * which often carry the same token. Its show and episode web pages are.
 */
object ShareLinks {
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
        return segments.any(::looksLikeToken)
    }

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
