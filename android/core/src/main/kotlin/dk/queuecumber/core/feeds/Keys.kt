// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import java.security.MessageDigest

/**
 * Deterministic identifiers, so every device (iPhone, iPad, Apple TV and
 * Android alike) derives the same keys for the same show and episode
 * without syncing episodes. See docs/ARCHITECTURE.md, "Data model".
 */
object Keys {
    /** SHA-256 of the normalised feed URL, as lower-case hex. */
    fun podcastKey(normalisedFeedUrl: String): String = sha256Hex(normalisedFeedUrl)

    /** The podcast key and the SHA-256 of the episode's GUID, joined by ":". */
    fun episodeKey(podcastKey: String, guid: String): String = podcastKey + ":" + sha256Hex(guid)

    internal fun sha256Hex(string: String): String = hex("SHA-256", string)

    internal fun hex(algorithm: String, string: String): String =
        MessageDigest.getInstance(algorithm).digest(string.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
