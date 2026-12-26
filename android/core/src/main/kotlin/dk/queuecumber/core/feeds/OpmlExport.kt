// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Writes subscriptions as an OPML 2.0 file, the format other podcast apps
 * import. [FeedListImport] reads it back. Byte for byte the same file as
 * OPMLExport.swift writes.
 */
object OpmlExport {
    data class Show(val title: String, val feedUrl: String)

    private val rfc822 = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC)
    private val day = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

    /** The OPML document for [shows], in their order, as UTF-8. */
    fun document(shows: List<Show>, created: Instant = Instant.now()): ByteArray {
        val lines = mutableListOf(
            """<?xml version="1.0" encoding="UTF-8"?>""",
            """<opml version="2.0">""",
            "  <head>",
            "    <title>Queuecumber Subscriptions</title>",
            "    <dateCreated>${rfc822.format(created)}</dateCreated>",
            "  </head>",
            "  <body>",
        )
        for (show in shows) {
            val title = escape(show.title)
            val url = escape(show.feedUrl)
            lines += """    <outline type="rss" text="$title" title="$title" xmlUrl="$url"/>"""
        }
        lines += "  </body>"
        lines += "</opml>"
        return (lines.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)
    }

    /** The file name to share the export under, such as "Queuecumber 2026-12-11.opml". */
    fun fileName(on: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String =
        "Queuecumber ${day.format(on.atZone(zone))}.opml"

    /**
     * Text safe inside a double-quoted XML attribute. Control characters XML
     * 1.0 doesn't allow are dropped; new lines and tabs become spaces.
     */
    internal fun escape(text: String): String {
        val result = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when (cp) {
                '&'.code -> result.append("&amp;")
                '<'.code -> result.append("&lt;")
                '>'.code -> result.append("&gt;")
                '"'.code -> result.append("&quot;")
                '\''.code -> result.append("&apos;")
                '\n'.code, '\r'.code, '\t'.code -> result.append(' ')
                else -> if (cp >= 0x20 && cp != 0xFFFE && cp != 0xFFFF) result.appendCodePoint(cp)
            }
        }
        return result.toString()
    }
}
