// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.store

import android.content.Context
import android.net.Uri
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.ui.ArtworkStore
import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.queue.QueueMaintainer
import dk.queuecumber.core.search.PodcastSearching
import dk.queuecumber.core.search.SearchProvider
import dk.queuecumber.core.search.SearchResult
import dk.queuecumber.core.storage.EpisodeTopics
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.savePosition
import dk.queuecumber.core.storage.saveTopics
import dk.queuecumber.core.topics.TopicText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/**
 * The made-up library for the Google Play screenshots, the same one the App
 * Store screenshots show (ScreenshotSeed.swift): shared-tests/ui/screenshots.json,
 * with the artwork from Queuecumber/Resources/Screenshots, never a real
 * subscription list. Every episode plays the same silent 47-minute file.
 * Put into the app's own library, so the screenshots are taken on a fresh
 * emulator only (the screenshot workflow).
 */
class ScreenshotSeed(private val assets: Context, private val danish: Boolean) {
    private val seed = JSONObject(assets.assets.open("screenshots.json").bufferedReader().readText())

    private fun JSONObject.text(name: String): String = getJSONObject(name).getString(if (danish) "da" else "en")
    private fun JSONObject.words(name: String): List<String> = getJSONObject(name).getJSONArray(if (danish) "da" else "en").strings()
    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    /** What every search finds. */
    val search = object : PodcastSearching {
        override fun supports(provider: SearchProvider) = true
        override fun search(term: String, provider: SearchProvider): List<SearchResult> =
            seed.getJSONObject("search").getJSONArray(if (danish) "da" else "en").objects().mapIndexed { index, found ->
                SearchResult(found.getString("title"), found.getString("author"), "https://screenshots.queuecumber.dk/search-$index.xml")
            }
    }

    fun showTitle(slug: String): String =
        seed.getJSONArray("shows").objects().first { it.getString("slug") == slug }.text("title")

    /** The title of series [slug]'s newest (first) episode. */
    fun firstEpisodeTitle(slug: String): String =
        seed.getJSONArray("shows").objects().first { it.getString("slug") == slug }
            .getJSONArray("episodes").getJSONObject(0).text("title")

    fun put(app: QueuecumberApplication) {
        val library = app.library
        val now = Instant.now()
        val audio = File(app.cacheDir, "screenshot-episode.m4a")
        assets.assets.open("screenshot-episode.m4a").use { input -> audio.outputStream().use { input.copyTo(it) } }
        val artworkFolder = File(app.cacheDir, "Artwork").apply { mkdirs() }
        val tagger = app.topicExtractor().name
        val extraTopics = seed.getJSONObject("extraTopics")
        val started = seed.getJSONArray("started").objects()
        val finished = seed.getJSONArray("finished").objects()
        for ((showIndex, show) in seed.getJSONArray("shows").objects().withIndex()) {
            val slug = show.getString("slug")
            val art = show.getString("art")
            // The artwork as if fetched already: the made-up address never is.
            val artworkUrl = "https://screenshots.queuecumber.dk/$art.png"
            assets.assets.open("$art.png").use { input ->
                File(artworkFolder, ArtworkStore.fileName(artworkUrl)).outputStream().use { input.copyTo(it) }
            }
            fun topics(guid: String) = show.words("topics") + (extraTopics.optJSONObject(guid)?.let { extra ->
                extra.getJSONArray(if (danish) "da" else "en").strings()
            } ?: emptyList())
            val key = library.subscribe("https://screenshots.queuecumber.dk/$slug.xml", now)
            val episodes = show.getJSONArray("episodes").objects().mapIndexed { index, episode ->
                ParsedEpisode(
                    guid = "$slug-$index",
                    title = episode.text("title"),
                    publishedAt = now.epochSecond - (episode.getDouble("hoursAgo") * 3600).toLong(),
                    duration = episode.getDouble("minutes") * 60,
                    enclosure = Enclosure(Uri.fromFile(audio).toString(), null, "audio/mp4"),
                    summary = null,
                    keywords = topics("$slug-$index"),
                )
            }
            val feed = ParsedFeed(title = show.text("title"), author = show.getString("author"), artworkUrl = artworkUrl, podcastGuid = null, episodes = episodes)
            library.apply(FetchResult.Updated(feed, Validators(), null), key, now)
            for (episode in library.episodes(key)) {
                // Topics up front, as the tagger would find them from the
                // keywords, so the Topics list is there the moment the app opens.
                library.saveTopics(
                    EpisodeTopics(
                        episodeKey = episode.key, topics = topics(episode.guid), source = EpisodeTopics.Source.Language,
                        tagger = tagger, textHash = TopicText.of(episode).hash, taggedAt = now,
                    ),
                )
                for (heard in finished) {
                    if (heard.getInt("show") != showIndex || episode.guid != "$slug-${heard.getInt("episode")}") continue
                    val at = (episode.publishedAt ?: now).plusSeconds(3 * 3600)
                    val duration = episode.duration ?: 1800.0
                    library.record(ListeningEvent(episodeKey = episode.key, podcastKey = key, kind = ListeningEventKind.Started, at = at.minusSeconds(duration.toLong())))
                    library.record(
                        ListeningEvent(
                            episodeKey = episode.key, podcastKey = key, kind = ListeningEventKind.Finished, at = at,
                            position = duration, duration = duration, heard = duration,
                        ),
                    )
                    library.markCompleted(episode.key, at)
                }
                for (begun in started) {
                    if (begun.getInt("show") != showIndex || episode.guid != "$slug-${begun.getInt("episode")}") continue
                    val duration = episode.duration ?: continue
                    library.savePosition(duration * begun.getDouble("fraction"), episode.key, now.minusSeconds(7200))
                }
            }
        }
        QueueMaintainer().rebuild(library, now)
    }
}
