// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.refresh

import java.util.concurrent.CancellationException

/**
 * How a refresh run ended, and what that does to the message on screen.
 * Shared cases: shared-tests/refresh/problem.json (iOS: RefreshEnd.swift).
 */
enum class RefreshEnd {
    /** It got through. Single feeds may have failed: those are noted on their shows, not here. */
    Finished,

    /** Stopped before it was done. Not an error: the next refresh picks up the rest. */
    Interrupted,

    /** It couldn't go on, for example because of a database error. */
    Failed,
    ;

    /**
     * The message to show after this refresh: [refreshFailed] after a real
     * failure, no longer [refreshFailed] after a success, and otherwise
     * what is [showing] already.
     */
    fun <T : Any> problem(showing: T?, refreshFailed: T): T? = when (this) {
        Finished -> showing.takeIf { it != refreshFailed }
        Interrupted -> showing
        Failed -> refreshFailed
    }

    companion object {
        /** Null when nothing was thrown. */
        fun of(error: Throwable?): RefreshEnd = when (error) {
            null -> Finished
            is InterruptedException, is CancellationException -> Interrupted
            else -> Failed
        }

        /**
         * What went wrong, for the device's log: the kinds of error and
         * SQLite's code. Never the messages themselves, as they could hold a
         * private feed's address with its access token.
         */
        fun cause(error: Throwable): String =
            generateSequence(error) { it.cause }.take(5).joinToString(", caused by ") { each ->
                val code = each.message?.let { sqliteCode.find(it) }?.value
                each.javaClass.name + if (code != null) " ($code)" else ""
            }

        private val sqliteCode = Regex("^Error code: \\d+")
    }
}
