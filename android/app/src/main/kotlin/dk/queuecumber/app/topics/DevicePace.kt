// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.topics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import dk.queuecumber.core.topics.TaggingPace

/** How hard topic tagging may work on this phone now, as iOS's TaggingPace.current. */
object DevicePace {
    fun current(context: Context): TaggingPace {
        val power = context.getSystemService(PowerManager::class.java) ?: return TaggingPace.Full
        if (power.isPowerSaveMode) return TaggingPace.Waiting(TaggingPace.Reason.PowerSaver)
        return when (power.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> TaggingPace.Full
            PowerManager.THERMAL_STATUS_LIGHT -> TaggingPace.Eased
            else -> TaggingPace.Waiting(TaggingPace.Reason.Warm)
        }
    }

    /** Calls [changed] on the main thread when the phone warms up or cools down, or Battery Saver turns on or off. */
    fun watch(context: Context, changed: () -> Unit) {
        val power = context.getSystemService(PowerManager::class.java) ?: return
        power.addThermalStatusListener(ContextCompat.getMainExecutor(context)) { changed() }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = changed()
            },
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}
