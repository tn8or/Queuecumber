// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.assertJsonEquals
import dk.queuecumber.core.bool
import dk.queuecumber.core.doubleOrNull
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import dk.queuecumber.core.strOrNull
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** The shared feed test data (shared-tests/feeds), which the Swift tests check too. */
class SharedFeedTests {
    private val urls = Shared.json("feeds/urls.json").obj

    @Test
    fun normalisesFeedAddresses() {
        for (case in urls["normalise"]!!.arr.map { it.obj }) {
            val input = case.str("input")!!
            val error = case.str("error")
            if (error != null) {
                try {
                    FeedUrl.normalise(input)
                    fail("expected $error for '$input'")
                } catch (e: FeedUrlError) {
                    val name = when (e) {
                        FeedUrlError.Invalid -> "invalid"
                        is FeedUrlError.UnsupportedScheme -> "unsupportedScheme:" + e.scheme
                    }
                    assertEquals(input, error, name)
                }
                continue
            }
            val normalised = FeedUrl.normalise(input)
            assertEquals(input, case.str("normalised"), normalised)
            assertEquals(input, case.bool("upgraded"), FeedUrl.wasUpgraded(input))
            assertEquals(input, case.str("podcastKey"), Keys.podcastKey(normalised))
        }
    }

    @Test
    fun derivesEpisodeKeys() {
        for (case in urls["episodeKeys"]!!.arr.map { it.obj }) {
            assertEquals(case.str("episodeKey"), Keys.episodeKey(case.str("podcastKey")!!, case.str("guid")!!))
        }
    }

    @Test
    fun handlesLoginsInAddresses() {
        for (case in urls["credentials"]!!.arr.map { it.obj }) {
            val url = case.str("url")!!
            val credentials = FeedUrl.credentials(url)
            assertEquals(url, case.str("user"), credentials?.first)
            assertEquals(url, case.str("password"), credentials?.second)
            assertEquals(url, case.str("withoutCredentials"), FeedUrl.withoutCredentials(url))
            assertEquals(url, case.str("redacted"), FeedUrl.redacted(url))
        }
    }

    @Test
    fun keepsRedirectsSecure() {
        for (case in urls["redirects"]!!.arr.map { it.obj }) {
            val redirect = FeedUrl.secureRedirect(case.str("target")!!, case.str("credentialHost"))
            assertEquals(case.str("target"), case.str("url"), redirect?.url)
            if (redirect != null) assertEquals(case.str("target"), case.bool("keepsAuthorization"), redirect.keepsAuthorization)
        }
    }

    @Test
    fun parsesValues() {
        val values = Shared.json("feeds/values.json").obj
        for (pair in values["durations"]!!.arr.map { it.arr }) {
            assertEquals(pair[0].strOrNull(), pair[1].doubleOrNull(), ITunesDuration.parse(pair[0].strOrNull()!!))
        }
        for (pair in values["dates"]!!.arr.map { it.arr }) {
            assertEquals(pair[0].strOrNull(), pair[1].doubleOrNull()?.toLong(), Rfc822Date.parse(pair[0].strOrNull()!!))
        }
        for (pair in values["plainText"]!!.arr.map { it.arr }) {
            assertEquals(pair[0].strOrNull(), pair[1].strOrNull(), PlainText.from(pair[0].strOrNull()!!))
        }
    }

    @Test
    fun parsesFeeds() {
        val names = Shared.file("feeds/parse/basic.xml").parentFile.listFiles()!!
            .filter { it.name.endsWith(".xml") }.map { it.name.removeSuffix(".xml") }.sorted()
        assertFalse(names.isEmpty())
        for (name in names) {
            val expected = Shared.json("feeds/parse/$name.expected.json")
            val actual: JsonElement = try {
                feedJson(FeedParser.parse(Shared.bytes("feeds/parse/$name.xml")))
            } catch (e: FeedParseError) {
                buildJsonObject { put("error", if (e == FeedParseError.Malformed) "malformed" else "notAFeed") }
            }
            assertJsonEquals(expected, actual, name)
        }
    }

    @Test
    fun importsFeedLists() {
        val import = Shared.json("feeds/import.json").obj
        for (case in import["text"]!!.arr.map { it.obj }) {
            assertEquals(case.str("text"), case["addresses"]!!.arr.map { it.strOrNull() }, FeedListImport.addresses(case.str("text")!!))
        }
        for (case in import["files"]!!.arr.map { it.obj }) {
            val file = case.str("file")!!
            assertEquals(file, case["addresses"]!!.arr.map { it.strOrNull() }, FeedListImport.addresses(Shared.bytes("feeds/$file")))
        }
    }

    @Test
    fun exportsOpml() {
        val export = Shared.json("feeds/opml-export.json").obj
        val shows = export["shows"]!!.arr.map { OpmlExport.Show(it.obj.str("title")!!, it.obj.str("feedUrl")!!) }
        val created = Instant.ofEpochSecond(export["created"]!!.jsonPrimitive.long)
        assertEquals(export.str("document"), String(OpmlExport.document(shows, created), Charsets.UTF_8))
        // And it reads back.
        assertEquals(shows.map { it.feedUrl }, FeedListImport.addresses(OpmlExport.document(shows, created)))
    }

    @Test
    fun choosesShareLinks() {
        val links = Shared.json("feeds/share-links.json").obj
        for (case in links["show"]!!.arr.map { it.obj }) {
            assertEquals(case.toString(), case.str("link"), ShareLinks.show(case.str("website"), case.str("feed")!!))
            assertEquals(case.toString(), case.str("feedToMention"), ShareLinks.feedToMention(case.str("website"), case.str("feed")!!))
        }
        for (case in links["episode"]!!.arr.map { it.obj }) {
            assertEquals(case.toString(), case.str("link"), ShareLinks.episode(case.str("page"), case.str("enclosure")!!, case.str("feed")!!))
        }
        for (pair in links["isPrivate"]!!.arr.map { it.arr }) {
            assertEquals(pair[0].strOrNull(), (pair[1] as JsonPrimitive).content.toBoolean(), ShareLinks.isPrivate(pair[0].strOrNull()!!))
        }
    }

    @Test
    fun opmlFileNameUsesTheDay() {
        assertEquals("Queuecumber 2026-12-02.opml", OpmlExport.fileName(Instant.ofEpochSecond(1796191200), java.time.ZoneOffset.UTC))
        assertNull(FeedUrl.normaliseOrNull("ftp://x.example/"))
    }

    companion object {
        fun feedJson(feed: ParsedFeed): JsonObject = JsonObject(
            mapOf(
                "title" to s(feed.title),
                "author" to s(feed.author),
                "artworkUrl" to s(feed.artworkUrl),
                "podcastGuid" to s(feed.podcastGuid),
                "websiteUrl" to s(feed.websiteUrl),
                "description" to s(feed.description),
                "episodes" to JsonArray(feed.episodes.map(::episodeJson)),
            ),
        )

        private fun episodeJson(e: ParsedEpisode) = JsonObject(
            mapOf(
                "guid" to s(e.guid),
                "title" to s(e.title),
                "publishedAt" to (e.publishedAt?.let { JsonPrimitive(it) } ?: JsonNull),
                "duration" to (e.duration?.let { JsonPrimitive(it) } ?: JsonNull),
                "enclosure" to JsonObject(
                    mapOf(
                        "url" to s(e.enclosure.url),
                        "length" to (e.enclosure.length?.let { JsonPrimitive(it) } ?: JsonNull),
                        "mimeType" to s(e.enclosure.mimeType),
                    ),
                ),
                "summary" to s(e.summary),
                "artworkUrl" to s(e.artworkUrl),
                "showNotes" to s(e.showNotes),
                "keywords" to JsonArray(e.keywords.map { JsonPrimitive(it) }),
                "link" to s(e.link),
            ),
        )

        private fun s(value: String?): JsonElement = value?.let { JsonPrimitive(it) } ?: JsonNull
    }
}
