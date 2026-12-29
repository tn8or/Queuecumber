// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

sealed class FeedParseError : Exception() {
    /** The document isn't well-formed XML. */
    data object Malformed : FeedParseError()

    /** Well-formed, but not an RSS feed (an HTML page, an Atom feed, ...). */
    data object NotAFeed : FeedParseError()
}

/**
 * Parses RSS 2.0 podcast feeds, including the iTunes and Podcasting 2.0
 * namespaces. Items without a playable enclosure are left out. The same
 * rules as FeedParser.swift; shared-tests/feeds/parse checks both.
 */
object FeedParser {
    @Throws(FeedParseError::class)
    fun parse(data: ByteArray): ParsedFeed {
        val handler = RssHandler()
        try {
            Xml.parse(data, handler, namespaces = true)
        } catch (_: SAXException) {
            throw FeedParseError.Malformed
        } catch (_: java.io.IOException) {
            throw FeedParseError.Malformed
        }
        if (!handler.sawChannel) throw FeedParseError.NotAFeed
        return handler.feed() ?: throw FeedParseError.NotAFeed
    }
}

private const val ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
private const val PODCAST = "https://podcastindex.org/namespace/1.0"
private const val CONTENT = "http://purl.org/rss/1.0/modules/content/"

private class RssHandler : DefaultHandler() {
    var sawChannel = false
        private set

    private val path = ArrayList<String>()
    private val text = StringBuilder()

    private var title: String? = null
    private var author: String? = null
    private var artworkUrl: String? = null
    private var imageUrlFromRss: String? = null
    private var podcastGuid: String? = null
    private var websiteUrl: String? = null
    private var channelDescription: String? = null
    private var channelSummary: String? = null
    private val episodes = ArrayList<ParsedEpisode>()
    private var item: ItemBuilder? = null

    private class ItemBuilder {
        var guid: String? = null
        var title: String? = null
        var pubDate: String? = null
        var duration: String? = null
        var enclosure: Enclosure? = null
        var description: String? = null
        var itunesSummary: String? = null
        var showNotes: String? = null
        val keywords = ArrayList<String>()
        var artworkUrl: String? = null
        var link: String? = null
    }

    fun feed(): ParsedFeed? {
        val title = title ?: return null
        return ParsedFeed(
            title = title,
            author = author,
            artworkUrl = artworkUrl ?: imageUrlFromRss,
            podcastGuid = podcastGuid,
            episodes = episodes,
            websiteUrl = websiteUrl,
            description = (channelDescription ?: channelSummary)?.let(PlainText::from)?.ifEmpty { null },
        )
    }

    private fun key(local: String, uri: String?): String = when (uri) {
        ITUNES -> "itunes:$local"
        PODCAST -> "podcast:$local"
        CONTENT -> "content:$local"
        null, "" -> local
        else -> "other:$local"
    }

    private fun Attributes.named(name: String): String? {
        for (i in 0 until length) if (getLocalName(i).ifEmpty { getQName(i) } == name) return getValue(i)
        return null
    }

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
        val name = key(localName?.ifEmpty { null } ?: qName ?: "", uri)
        path += name
        text.setLength(0)
        when (name) {
            "channel" -> sawChannel = true
            "item" -> item = ItemBuilder()
            "enclosure" -> item?.let { built ->
                val url = attributes.named("url")?.trim(' ')?.let(::parseUrl)
                if (url != null) {
                    built.enclosure = Enclosure(
                        url = url,
                        length = attributes.named("length")?.toLongOrNull()?.takeIf { it > 0 },
                        mimeType = attributes.named("type"),
                    )
                }
            }
            "itunes:image" -> {
                val url = attributes.named("href")?.trim(' ')?.let(::parseUrl)
                val built = item
                if (built != null) built.artworkUrl = url else if (url != null) artworkUrl = url
            }
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        text.appendRange(ch, start, start + length)
    }

    override fun endElement(uri: String?, localName: String?, qName: String?) {
        val name = key(localName?.ifEmpty { null } ?: qName ?: "", uri)
        val value = text.toString().trim()
        val parent = if (path.size >= 2) path[path.size - 2] else null
        try {
            val built = item
            if (built != null) {
                when {
                    name == "item" -> finishItem(built)
                    name == "guid" -> built.guid = value.ifEmpty { null }
                    name == "title" && parent == "item" -> built.title = value.ifEmpty { null }
                    name == "pubDate" -> built.pubDate = value.ifEmpty { null }
                    name == "itunes:duration" -> built.duration = value.ifEmpty { null }
                    name == "description" -> built.description = value.ifEmpty { null }
                    name == "itunes:summary" -> built.itunesSummary = value.ifEmpty { null }
                    name == "content:encoded" -> built.showNotes = value.ifEmpty { null }
                    name == "itunes:keywords" -> built.keywords += value.split(',').map { it.trim(' ', '\t') }
                    name == "category" && parent == "item" -> built.keywords += value
                    name == "link" && parent == "item" -> built.link = webUrl(value)
                }
                return
            }
            when {
                name == "title" && parent == "channel" -> title = value.ifEmpty { null }
                name == "itunes:author" && parent == "channel" -> author = value.ifEmpty { null }
                name == "url" && parent == "image" -> imageUrlFromRss = parseUrl(value)
                name == "podcast:guid" && parent == "channel" -> podcastGuid = value.ifEmpty { null }
                name == "link" && parent == "channel" -> websiteUrl = webUrl(value)
                name == "description" && parent == "channel" -> channelDescription = value.ifEmpty { null }
                name == "itunes:summary" && parent == "channel" -> channelSummary = value.ifEmpty { null }
            }
        } finally {
            path.removeAt(path.size - 1)
            text.setLength(0)
        }
    }

    private fun finishItem(built: ItemBuilder) {
        item = null
        val enclosure = built.enclosure ?: return
        episodes += ParsedEpisode(
            guid = built.guid ?: enclosure.url,
            title = built.title ?: "Untitled episode",
            publishedAt = built.pubDate?.let(Rfc822Date::parse),
            duration = built.duration?.let(ITunesDuration::parse),
            enclosure = enclosure,
            summary = built.description ?: built.itunesSummary,
            artworkUrl = built.artworkUrl,
            showNotes = built.showNotes,
            keywords = uniqueKeywords(built.keywords),
            link = built.link,
        )
    }
}

/** Non-empty, in order, without repeats (ignoring case). */
internal fun uniqueKeywords(keywords: List<String>): List<String> {
    val seen = HashSet<String>()
    return keywords.filter { it.isNotEmpty() && seen.add(it.lowercase()) }
}
