// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import dk.queuecumber.core.storage.DISTANT_PAST
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.Episode
import java.net.URI
import java.security.MessageDigest

/**
 * Lines the running transfers up with the download records: every queued
 * or downloading record without a running transfer becomes a start
 * (including ones left behind when the app was closed), and every running
 * transfer without such a record a cancel (the rules removed it).
 */
object DownloadReconciler {
    data class Actions(val start: List<String> = emptyList(), val cancel: List<String> = emptyList())

    fun reconcile(records: List<DownloadRecord>, running: Set<String>): Actions {
        val wanted = records.filter { it.state == DownloadState.Queued || it.state == DownloadState.Downloading }
        val wantedKeys = wanted.map { it.episodeKey }.toSet()
        // Oldest request first, so the queue order the planner chose holds.
        val start = wanted
            .filter { it.episodeKey !in running }
            .sortedWith(compareBy<DownloadRecord> { it.requestedAt ?: DISTANT_PAST }.thenBy { it.episodeKey })
            .map { it.episodeKey }
        return Actions(start, (running - wantedKeys).sorted())
    }

    /**
     * The name a downloaded episode gets in the downloads folder: the same
     * as on iOS. The extension matters: the player goes by it to recognise
     * the format.
     */
    fun fileName(episode: Episode): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(episode.key.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return "$digest.${fileExtension(episode.enclosureUrl, episode.mimeType)}"
    }

    internal val knownExtensions = setOf("mp3", "m4a", "m4b", "mp4", "m4v", "mov", "aac", "wav", "aiff", "caf", "flac", "opus", "ogg")

    internal fun fileExtension(url: String, mimeType: String?): String {
        val path = runCatching { URI(url).rawPath }.getOrNull() ?: ""
        val last = path.substringAfterLast('/')
        val fromUrl = if ('.' in last) last.substringAfterLast('.').lowercase() else ""
        if (fromUrl in knownExtensions) return fromUrl
        return when (mimeType?.lowercase()) {
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "video/mp4" -> "mp4"
            "video/x-m4v" -> "m4v"
            "video/quicktime" -> "mov"
            "audio/aac", "audio/x-aac" -> "aac"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/wav", "audio/x-wav" -> "wav"
            else -> "mp3"
        }
    }
}
