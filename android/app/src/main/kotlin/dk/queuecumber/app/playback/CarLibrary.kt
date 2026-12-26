// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dk.queuecumber.app.R
import dk.queuecumber.app.ui.ArtworkStore
import dk.queuecumber.app.ui.Format
import dk.queuecumber.core.queue.QueueMaintainer
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.Podcast
import dk.queuecumber.core.storage.queue
import java.time.Instant

/**
 * What Android Auto (and other media browsers) can browse, as the iOS
 * CarPlay tabs are (ARCHITECTURE.md, "CarPlay"): Up Next, Topics, Latest
 * and Library (shows, then their episodes). Read from the same library as
 * the phone. Artwork is only what's already on the device, as small
 * images in the items themselves: the car never triggers a download, and
 * no other app gets a link to the cache. Blocking: call it off the main thread.
 */
class CarLibrary(
    private val context: Context,
    private val library: Library,
    private val artwork: ArtworkStore,
) {
    fun root(): MediaItem = folder(ROOT, context.getString(R.string.app_name))

    /** The children of a folder, or null for an id that isn't one. */
    fun children(parentId: String): List<MediaItem>? = when {
        parentId == ROOT -> listOf(
            folder(UP_NEXT, context.getString(R.string.up_next)),
            folder(TOPICS, context.getString(R.string.mode_topics)),
            folder(LATEST, context.getString(R.string.latest)),
            folder(LIBRARY, context.getString(R.string.library)),
        )
        parentId == UP_NEXT -> {
            val keys = library.queue().map { it.episodeKey }
            val byKey = library.episodes(keys).associateBy { it.key }
            episodes(keys.mapNotNull { byKey[it] })
        }
        parentId == TOPICS -> {
            val picks = runCatching { QueueMaintainer().lists(library).first }.getOrDefault(emptyList())
            val byKey = library.episodes(picks.map { it.episodeKey }).associateBy { it.key }
            episodes(picks.mapNotNull { byKey[it.episodeKey] }, subtitle = { episode -> picks.firstOrNull { it.episodeKey == episode.key }?.topic })
        }
        parentId == LATEST -> episodes(library.latestEpisodes(LATEST_COUNT), withAge = true)
        parentId == LIBRARY -> library.subscriptions().map(::show)
        parentId.startsWith(SHOW) -> episodes(library.episodes(parentId.removePrefix(SHOW)).take(SHOW_COUNT), withAge = true)
        else -> null
    }

    /** One item by its id: a folder, a show or an episode. */
    fun item(mediaId: String): MediaItem? = when {
        mediaId == ROOT -> root()
        mediaId.startsWith(EPISODE) -> library.episode(mediaId.removePrefix(EPISODE))?.let { episodes(listOf(it)).single() }
        mediaId.startsWith(SHOW) -> library.podcast(mediaId.removePrefix(SHOW))?.let(::show)
        else -> children(ROOT)?.firstOrNull { it.mediaId == mediaId }
    }

    private fun folder(id: String, title: String) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build(),
        )
        .build()

    private fun show(podcast: Podcast) = MediaItem.Builder()
        .setMediaId(SHOW + podcast.key)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(podcast.title)
                .setArtist(podcast.author)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST)
                .apply { thumbnail(podcast.artworkUrl)?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
                .build(),
        )
        .build()

    /** [withAge]: the episode's age after the series, "Series · 3 hr", as in CarPlay's Latest. */
    private fun episodes(episodes: List<Episode>, withAge: Boolean = false, subtitle: (Episode) -> String? = { null }): List<MediaItem> {
        val shows = library.allPodcasts().associateBy { it.key }
        val now = Instant.now()
        return episodes.map { episode ->
            val show = shows[episode.podcastKey]
            MediaItem.Builder()
                .setMediaId(EPISODE + episode.key)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(episode.title)
                        .setArtist(show?.title)
                        .setSubtitle(subtitle(episode) ?: if (withAge) Format.withAge(show?.title, episode.publishedAt, now) else show?.title)
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .setMediaType(if (episode.isVideo) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                        .apply {
                            thumbnail(episode.artworkUrl ?: show?.artworkUrl)?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
                        }
                        .build(),
                )
                .build()
        }
    }

    private fun thumbnail(url: String?): ByteArray? = url?.let { artwork.cachedThumbnail(it) }

    companion object {
        const val ROOT = "root"
        const val UP_NEXT = "upNext"
        const val TOPICS = "topics"
        const val LATEST = "latest"
        const val LIBRARY = "library"
        const val SHOW = "show:"
        const val EPISODE = "episode:"
        private const val LATEST_COUNT = 50
        private const val SHOW_COUNT = 100

        /** The episode a media id names, or null. */
        fun episodeKey(mediaId: String): String? = mediaId.takeIf { it.startsWith(EPISODE) }?.removePrefix(EPISODE)
    }
}
