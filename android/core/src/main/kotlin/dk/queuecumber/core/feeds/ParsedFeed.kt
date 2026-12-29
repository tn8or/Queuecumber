// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

/** A podcast feed as read from RSS, before it is stored. */
data class ParsedFeed(
    val title: String,
    val author: String?,
    val artworkUrl: String?,
    /** The Podcasting 2.0 <podcast:guid>, if the feed has one. */
    val podcastGuid: String?,
    val episodes: List<ParsedEpisode>,
    /** The show's website, from the channel's <link>. Only http(s). */
    val websiteUrl: String? = null,
    /** The channel's <description> (or <itunes:summary>), as plain text. Only for previews; not stored. */
    val description: String? = null,
)

data class ParsedEpisode(
    /** The item's <guid>, or the enclosure URL when the feed has none. */
    val guid: String,
    val title: String,
    /** Seconds since 1970. */
    val publishedAt: Long?,
    /** Length in seconds, from <itunes:duration>. */
    val duration: Double?,
    val enclosure: Enclosure,
    val summary: String?,
    /** The episode's own <itunes:image>, when it has one. */
    val artworkUrl: String? = null,
    /** The full show notes, <content:encoded>, when the feed has them. */
    val showNotes: String? = null,
    /** The episode's <itunes:keywords> and <category> values. */
    val keywords: List<String> = emptyList(),
    /** The episode's web page, from the item's <link>. Only http(s). */
    val link: String? = null,
)

data class Enclosure(val url: String, val length: Long?, val mimeType: String?) {
    /** True for video enclosures, which the player shows with a video view. */
    val isVideo: Boolean get() = mimeType?.lowercase()?.startsWith("video/") == true
}
