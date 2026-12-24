// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.playback

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.listeningEvents
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Decides, on the device, when someone has listened enough to be asked to
 * rate the app (ReviewPrompt.swift). Whether Google Play then shows its
 * prompt is up to Play, which limits how often.
 */
object ReviewPrompt {
    /** How far back listening counts. */
    val window: Duration = Duration.ofDays(30)

    /** Different episodes heard to the end. */
    const val EPISODES = 5

    /** Different days they were finished on, so one binge isn't enough. */
    const val DAYS = 3

    /** At least this long between two asks. */
    val pause: Duration = Duration.ofDays(120)

    /** @param history listening events; ones older than the window are ignored. */
    fun isDue(history: List<ListeningEvent>, lastAsked: Instant?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (lastAsked != null && Duration.between(lastAsked, now) < pause) return false
        val since = now.minus(window)
        val finished = history.filter { it.kind == ListeningEventKind.Finished && it.at >= since }
        return finished.map { it.episodeKey }.toSet().size >= EPISODES &&
            finished.map { it.at.atZone(zone).toLocalDate() }.toSet().size >= DAYS
    }

    /** [isDue], read from the library. */
    fun isDue(library: Library, lastAsked: Instant?, now: Instant = Instant.now()): Boolean =
        isDue(library.listeningEvents(since = now.minus(window)), lastAsked, now)
}
