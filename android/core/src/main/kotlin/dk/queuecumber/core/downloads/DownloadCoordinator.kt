// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.downloads

import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.DownloadTransaction
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.downloadTransaction
import java.time.Instant

/**
 * Runs the planner against the library and records its decisions. The app
 * then deletes `plan.filesToDelete` and starts `plan.start`. Starts are
 * saved as queued records straight away, so running it again before they
 * finish doesn't start them twice, even when two runs overlap.
 */
object DownloadCoordinator {
    fun run(library: Library, queue: List<String>, settings: DownloadSettings, now: Instant = Instant.now()): DownloadPlan =
        // Snapshot, plan and bookkeeping share one write transaction, so two
        // runs at the same time can't both start the same episode.
        library.downloadTransaction { tx ->
            val current = snapshot(tx, queue)
            val plan = DownloadPlanner.plan(current, settings, now)
            tx.updateDownloads(plan.markUnwanted, plan.clearUnwanted, plan.expire, plan.remove)
            val existing = LinkedHashMap<String, DownloadRecord>().apply {
                current.downloads.forEach { putIfAbsent(it.episodeKey, it) }
            }
            for (start in plan.start) {
                // A retry keeps its attempt count, so the back-off grows.
                val previous = existing[start.episodeKey]
                tx.saveDownload(
                    DownloadRecord(
                        episodeKey = start.episodeKey,
                        state = DownloadState.Queued,
                        origin = start.origin,
                        requestedAt = previous?.requestedAt ?: now,
                        attempts = previous?.attempts ?: 0,
                        failedAt = previous?.failedAt,
                    ),
                )
            }
            plan
        }

    internal fun snapshot(tx: DownloadTransaction, queue: List<String>): DownloadSnapshot {
        val podcasts = tx.allPodcasts()
        val downloads = tx.downloads()
        val keys = queue.toSet() + downloads.map { it.episodeKey }
        val episodes = tx.episodes(keys).toMutableList()
        for (show in podcasts) {
            if (show.downloadPolicy != DownloadPolicy.Always || show.unsubscribedAt != null) continue
            val known = episodes.map { it.key }.toSet()
            episodes += tx.episodes(show.key).filter { it.key !in known }
        }
        return DownloadSnapshot(podcasts, episodes, queue, tx.completedEpisodes(), downloads)
    }
}
