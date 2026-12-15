// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.playback

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioManager
import dk.queuecumber.core.playback.ListeningContext
import dk.queuecumber.core.storage.AudioRoute
import dk.queuecumber.core.storage.DeviceKind
import java.time.ZoneId

/** What the listening history records about where and how an episode was heard. Read on the device only. */
object ListeningContexts {
    fun current(context: Context): ListeningContext =
        ListeningContext(route = route(context), device = device(context), timeZone = ZoneId.systemDefault().id)

    fun device(context: Context): DeviceKind {
        val uiMode = context.getSystemService(UiModeManager::class.java)?.currentModeType
        return when {
            uiMode == Configuration.UI_MODE_TYPE_TELEVISION -> DeviceKind.Tv
            context.resources.configuration.smallestScreenWidthDp >= 600 -> DeviceKind.Tablet
            else -> DeviceKind.Phone
        }
    }

    fun route(context: Context): AudioRoute {
        val uiMode = context.getSystemService(UiModeManager::class.java)?.currentModeType
        if (uiMode == Configuration.UI_MODE_TYPE_CAR) return AudioRoute.Car
        val audio = context.getSystemService(AudioManager::class.java) ?: return AudioRoute.Other
        val types = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        return when {
            types.any { it in bluetooth } -> AudioRoute.Bluetooth
            types.any { it in wired } -> AudioRoute.Headphones
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER in types -> AudioRoute.Speaker
            else -> AudioRoute.Other
        }
    }

    // The LE Audio types are from Android 12; older systems never report them.
    @SuppressLint("InlinedApi")
    private val bluetooth = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
    )
    private val wired = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET,
    )
}
