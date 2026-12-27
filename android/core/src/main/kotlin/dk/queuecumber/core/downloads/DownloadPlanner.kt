// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import dk.queuecumber.core.storage.DISTANT_PAST
import dk.queuecumber.core.storage.DownloadOrigin
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.Podcast
import java.time.Duration
import java.time.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The download settings from ARCHITECTURE.md, with the same defaults as iOS. */
data class DownloadSettings(
    /** Keep the top of the queue downloaded. */
    val autoDownload: Boolean = true,
    /** How much of the queue to keep downloaded. */
    val queueDepth: Int = 5,
    /** Total space downloads may use. */
    val capBytes: Long = 5_000_000_000,
    /** "Keep manual downloads for X days": null when the switch is off. */
    val keepManualDays: Int? = null,
    /** Automatic downloads wait for an unmetered network. Downloads started by hand use any. */
    val wifiOnly: Boolean = true,
)

/** Everything the planner looks at. Built from the library by the caller. */
data class DownloadSnapshot(
    val podcasts: List<Podcast>,
    /** The queue's episodes, every existing download's, and the newest ones of "Always download" shows. */
    val episodes: List<Episode>,
    /** Episode keys in queue order, top first. */
    val queue: List<String>,
    /** Finished episodes and when they were finished. */
    val completed: Map<String, Instant>,
    val downloads: List<DownloadRecord>,
)

data class DownloadPlan(
    /** New downloads, in priority order, within the storage cap. */
    val start: List<Start> = emptyList(),
    /** Downloads that just stopped being wanted, and since when. */
    val markUnwanted: Map<String, Instant> = emptyMap(),
    /** Downloads that are wanted again within their 24 h grace period. */
    val clearUnwanted: List<String> = emptyList(),
    /** Past "Keep manual downloads for X days": delete the file, keep the record as expired. */
    val expire: List<String> = emptyList(),
    /** Downloads to delete now (files) or cancel (unfinished), and forget. */
    val remove: List<String> = emptyList(),
    /** Failed downloads whose back-off is over. Those still wanted (and within the cap) are also in [start]. */
    val retry: List<String> = emptyList(),
    /** Files the caller must delete from the downloads folder: those of [expire] and [remove]. */
    val filesToDelete: List<String> = emptyList(),
) {
    data class Start(val episodeKey: String, val origin: DownloadOrigin)
}

/**
 * Decides what to download and what to clean up. A pure function of the
 * snapshot, the settings and the time: the iOS DownloadPlanner ported, with
 * its tests. The rules are in docs/ARCHITECTURE.md, "Downloads".
 */
object DownloadPlanner {
    val gracePeriod: Duration = Duration.ofHours(24)

    /** A failed download is retried at most this many times by itself. */
    const val MAX_ATTEMPTS = 5

    /** Wait before retry number `attempts + 1`: 15 min, doubling, at most a day. */
    internal fun retryDelaySeconds(attempts: Int): Double =
        min(24 * 60 * 60.0, 15 * 60 * 2.0.pow(max(0, attempts - 1).toDouble()))

    /** Size assumed for an episode whose feed gives no length: its duration at 128 kbit/s, or 60 MB. */
    internal fun estimatedBytes(episode: Episode): Long {
        val length = episode.enclosureLength
        if (length != null && length > 0) return length
        val duration = episode.duration
        if (duration != null && duration > 0) return (duration * 16_000).toLong()
        return 60_000_000
    }

    fun plan(snapshot: DownloadSnapshot, settings: DownloadSettings, now: Instant): DownloadPlan {
        val podcasts = LinkedHashMap<String, Podcast>().apply { snapshot.podcasts.forEach { putIfAbsent(it.key, it) } }
        val episodes = LinkedHashMap<String, Episode>().apply { snapshot.episodes.forEach { putIfAbsent(it.key, it) } }

        fun podcastOf(episodeKey: String): Podcast? = episodes[episodeKey]?.let { podcasts[it.podcastKey] }
        fun isPlayed(key: String) = snapshot.completed.containsKey(key)

        // 1. What should be on the device.
        val wantedAuto = mutableListOf<String>()
        if (settings.autoDownload) {
            for (key in snapshot.queue) {
                if (wantedAuto.size >= settings.queueDepth) break
                if (isPlayed(key) || key in wantedAuto) continue
                val show = podcastOf(key) ?: continue
                if (show.unsubscribedAt != null || show.downloadPolicy == DownloadPolicy.Never) continue
                wantedAuto.add(key)
            }
        }

        val wantedAlways = mutableListOf<String>()
        val newestFirst = snapshot.episodes.sortedByDescending { it.publishedAt ?: DISTANT_PAST }
        for (show in snapshot.podcasts) {
            if (show.downloadPolicy != DownloadPolicy.Always || show.unsubscribedAt != null) continue
            wantedAlways += newestFirst
                .filter { it.podcastKey == show.key && !isPlayed(it.key) }
                .take(max(0, show.alwaysMaxEpisodes))
                .map { it.key }
        }
        val wanted = wantedAuto.toSet() + wantedAlways

        // 2. Existing downloads: keep, start the clock, or remove.
        val markUnwanted = LinkedHashMap<String, Instant>()
        val clearUnwanted = mutableListOf<String>()
        val expire = mutableListOf<String>()
        val retry = mutableListOf<String>()
        val removing = mutableSetOf<String>()
        val kept = mutableSetOf<String>()
        var usedBytes = 0L

        for (record in snapshot.downloads) {
            val key = record.episodeKey
            val show = podcastOf(key)

            if (record.state == DownloadState.Expired) {
                // Keep the marker while the episode would otherwise be
                // downloaded again; forget it once nothing wants it.
                if (key in wanted && !isPlayed(key)) kept += key else removing += key
                continue
            }

            // The moment this download stopped being wanted, if it has.
            var unwantedSince: Instant? = null
            var removeNow = false
            val playedAt = snapshot.completed[key]
            val left = show?.unsubscribedAt

            if (left != null) {
                unwantedSince = left
            } else if (playedAt != null && playedAt >= (record.requestedAt ?: DISTANT_PAST)) {
                // Played after it was asked for. One downloaded again to
                // listen to again waits for the next play.
                unwantedSince = playedAt
            } else if (show == null) {
                // The episode or show is gone from the library.
                unwantedSince = record.unwantedSince ?: now
            } else {
                when (record.origin) {
                    DownloadOrigin.Manual -> removeNow = isExpiredManual(record, settings, now)
                    DownloadOrigin.Always -> if (isExpiredManual(record, settings, now)) {
                        removeNow = true
                    } else if (key !in wanted) {
                        unwantedSince = record.unwantedSince ?: now
                    }
                    DownloadOrigin.Auto -> if (key !in wanted) unwantedSince = record.unwantedSince ?: now
                }
            }

            if (record.state == DownloadState.Failed) {
                // Nothing on disk. Forget it once it isn't wanted; otherwise
                // keep it (the UI shows the failure) and retry after a
                // back-off, a limited number of times.
                if (unwantedSince != null || removeNow) {
                    removing += key
                } else if (record.attempts < MAX_ATTEMPTS &&
                    secondsBetween(record.failedAt ?: DISTANT_PAST, now) >= retryDelaySeconds(record.attempts)
                ) {
                    retry += key
                } else {
                    kept += key
                }
                continue
            }
            if (removeNow) {
                expire += key
                kept += key
                continue
            }
            if (record.state != DownloadState.Done && unwantedSince != null) {
                // Unfinished and no longer wanted: cancel, no grace period.
                removing += key
                continue
            }
            if (unwantedSince != null) {
                val previous = record.unwantedSince
                val clockStart = if (previous != null && previous < unwantedSince) previous else unwantedSince
                if (secondsBetween(clockStart, now) >= gracePeriod.seconds) {
                    removing += key
                    continue
                }
                if (record.unwantedSince != clockStart) markUnwanted[key] = clockStart
            } else if (record.unwantedSince != null) {
                clearUnwanted += key
            }

            kept += key
            usedBytes += record.bytes ?: episodes[key]?.let(::estimatedBytes) ?: 0
        }

        // 3. New downloads, queue first, within the cap.
        val candidates = mutableListOf<Pair<String, DownloadOrigin>>()
        wantedAuto.mapTo(candidates) { it to DownloadOrigin.Auto }
        wantedAlways.filter { it !in wantedAuto }.mapTo(candidates) { it to DownloadOrigin.Always }
        // Manual downloads that failed aren't in the wanted sets; retry them last.
        val origins = LinkedHashMap<String, DownloadOrigin>().apply {
            snapshot.downloads.forEach { putIfAbsent(it.episodeKey, it.origin) }
        }
        for (key in retry) if (key !in wanted) candidates += key to (origins[key] ?: DownloadOrigin.Manual)

        val start = mutableListOf<DownloadPlan.Start>()
        for ((key, origin) in candidates) {
            if (key in kept) continue
            val episode = episodes[key] ?: continue
            val size = estimatedBytes(episode)
            if (usedBytes + size > settings.capBytes) continue
            usedBytes += size
            // A retried manual download stays manual, even if the queue
            // wants it too, so it keeps the manual cleanup rules.
            val keptOrigin = if (origins[key] == DownloadOrigin.Manual) DownloadOrigin.Manual else origin
            start += DownloadPlan.Start(key, keptOrigin)
        }

        val remove = snapshot.downloads.map { it.episodeKey }.filter { it in removing }
        val deleting = remove.toSet() + expire
        val filesToDelete = snapshot.downloads.filter { it.episodeKey in deleting }.mapNotNull { it.localFile }
        return DownloadPlan(
            start = start,
            markUnwanted = markUnwanted,
            clearUnwanted = clearUnwanted.sorted(),
            expire = expire,
            remove = remove,
            retry = retry,
            filesToDelete = filesToDelete,
        )
    }

    private fun isExpiredManual(record: DownloadRecord, settings: DownloadSettings, now: Instant): Boolean {
        val days = settings.keepManualDays ?: return false
        val finished = record.finishedAt ?: return false
        return secondsBetween(finished, now) >= days * 24 * 60 * 60.0
    }

    private fun secondsBetween(from: Instant, to: Instant): Double =
        (to.epochSecond - from.epochSecond) + (to.nano - from.nano) / 1e9
}
