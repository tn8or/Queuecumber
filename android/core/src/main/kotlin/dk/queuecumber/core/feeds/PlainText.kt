// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

/** Readable text from the HTML that feeds put in descriptions. */
object PlainText {
    private val breaks = Regex("""<\s*(br|/p|/li|/div|/h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val tags = Regex("""<[^>]+>""")
    private val newlines = Regex("""\r\n|[\n\r\u000B\u000C\u0085  ]""")
    private val spaces = Regex("""[ \t ]+""")
    private val numeric = Regex("""&#([xX]?)([0-9a-fA-F]+);""")
    private val named = mapOf(
        "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'", "&nbsp;" to " ",
        "&aelig;" to "æ", "&oslash;" to "ø", "&aring;" to "å", "&AElig;" to "Æ", "&Oslash;" to "Ø", "&Aring;" to "Å",
        "&hellip;" to "…", "&ndash;" to "–", "&mdash;" to "—",
        "&rsquo;" to "’", "&lsquo;" to "‘", "&rdquo;" to "”", "&ldquo;" to "“",
    )

    /**
     * Tags out (paragraphs and line breaks become new lines), common entities
     * decoded, runs of spaces and blank lines collapsed.
     */
    fun from(html: String): String {
        var text = html.replace("\r\n", "\n")
        text = breaks.replace(text, "\n")
        text = tags.replace(text, "")
        text = decodeEntities(text)
        val lines = text.split(newlines).map { spaces.replace(it, " ").trim(' ', '\t', ' ') }
        val result = mutableListOf<String>()
        for (line in lines) {
            if (line.isEmpty() && (result.lastOrNull()?.isEmpty() ?: true)) continue
            result += line
        }
        while (result.lastOrNull()?.isEmpty() == true) result.removeAt(result.size - 1)
        return result.joinToString("\n")
    }

    internal fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        var result = text
        for ((entity, value) in named) result = result.replace(entity, value)
        result = numeric.replace(result) { m ->
            val code = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isNotEmpty()) 16 else 10)
            if (code != null && Character.isValidCodePoint(code) && code !in 0xD800..0xDFFF) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        // Last, so "&amp;lt;" stays "&lt;" as written.
        return result.replace("&amp;", "&")
    }
}
