// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core

/**
 * The User-Agent every request carries: the app's name and version, nothing
 * that identifies the device or the user (as on iOS, see ARCHITECTURE.md,
 * "Feed refresh").
 */
object UserAgent {
    fun forVersion(version: String): String = "Queuecumber/" + version
}
