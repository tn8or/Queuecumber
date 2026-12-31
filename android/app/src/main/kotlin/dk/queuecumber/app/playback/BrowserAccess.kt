// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

/**
 * Who may browse the library (shows, Up Next, topics: what you listen to)
 * and pick what plays. The session itself must stay open to every
 * controller for its play and pause buttons, but the library is only for
 * the car, the assistant, the system's own media controls and this app.
 */
object BrowserAccess {
    /** Android Auto, the assistant (Gemini too), the system UI and Bluetooth. */
    val allowed = setOf(
        "com.google.android.projection.gearhead",
        "com.google.android.carassistant",
        "com.google.android.googlequicksearchbox",
        "com.google.android.apps.bard",
        "com.android.systemui",
        "com.android.bluetooth",
        "com.google.android.bluetooth",
    )

    /**
     * @param trusted Media3's check: the caller holds MEDIA_CONTENT_CONTROL
     *   or is an enabled notification listener (system media controls).
     */
    fun mayBrowse(packageName: String, trusted: Boolean, ownPackage: String): Boolean =
        trusted || packageName == ownPackage || packageName in allowed
}
