// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/**
 * Reads feed addresses out of an OPML file (the format podcast apps export
 * subscriptions in) or a pasted list of addresses.
 */
object FeedListImport {
    /**
     * The feed addresses in [data]: an OPML file, or text with one or more
     * addresses. Duplicates (by their normalised form) are left out, and the
     * order is kept.
     */
    fun addresses(data: ByteArray): List<String> {
        // An OPML file goes to the XML parser as it is, so it's read in the
        // encoding its own declaration names (Latin-1, UTF-16 …).
        val outlines = OpmlReader.feedUrls(data)
        if (outlines.isNotEmpty()) return valid(outlines)
        val text = decodeUtf8(data)
            ?: if (data.startsWith(0xFF, 0xFE) || data.startsWith(0xFE, 0xFF)) String(data, Charsets.UTF_16) else null
            ?: String(data, Charsets.ISO_8859_1)
        return addresses(text)
    }

    fun addresses(text: String): List<String> {
        if (text.contains("<opml", ignoreCase = true)) {
            return valid(OpmlReader.feedUrls(text.toByteArray(Charsets.UTF_8)))
        }
        // Anything separated by spaces, new lines, commas or semicolons.
        val words = text.split(separators).filter { it.contains("://") }
        return valid(words)
    }

    private val separators = Regex("""[\s\u0085   -     　,;"'<>]""")

    private fun valid(candidates: List<String>): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (candidate in candidates) {
            val trimmed = candidate.trim()
            val url = FeedUrl.normaliseOrNull(trimmed) ?: continue
            if (seen.add(url)) result += trimmed
        }
        return result
    }

    private fun decodeUtf8(data: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun ByteArray.startsWith(a: Int, b: Int) = size >= 2 && this[0] == a.toByte() && this[1] == b.toByte()
}

/** Collects xmlUrl from every <outline>, at any depth. */
private object OpmlReader {
    fun feedUrls(data: ByteArray): List<String> {
        val urls = ArrayList<String>()
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                val name = (qName?.ifEmpty { null } ?: localName ?: "").lowercase()
                if (name != "outline") return
                for (i in 0 until attributes.length) {
                    if (attributes.getQName(i).lowercase() == "xmlurl") {
                        urls += attributes.getValue(i)
                        break
                    }
                }
            }
        }
        try {
            Xml.parse(data, handler, namespaces = false)
        } catch (_: Exception) {
            // A truncated file still yields the outlines read before the error.
        }
        return urls
    }
}
