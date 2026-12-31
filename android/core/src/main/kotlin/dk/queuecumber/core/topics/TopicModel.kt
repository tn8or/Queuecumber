// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

/**
 * Whether the phone's own model (Gemini Nano, Apple Intelligence on iOS)
 * can find topics. The same on iOS, tested against shared-tests/topics/model.json.
 */
enum class TopicModel {
    Ready,

    /** The phone supports it and is fetching it. */
    OnItsWay,

    /** Not on this phone, or it can't be fetched for now (the app logs why). */
    Unavailable;

    /** Whether Profile says the model is on its way, beside what topics are [foundWithModel] or without. */
    fun saysOnItsWay(foundWithModel: Boolean): Boolean = this == OnItsWay && !foundWithModel
}
