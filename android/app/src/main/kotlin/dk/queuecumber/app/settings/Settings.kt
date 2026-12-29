// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dk.queuecumber.app.sync.SyncProblem
import dk.queuecumber.core.downloads.DownloadSettings
import dk.queuecumber.core.playback.PlaybackSettings
import dk.queuecumber.core.search.SearchProvider
import java.time.Instant

/**
 * The settings on the Profile tab, kept on this device only (as on iOS,
 * where they live in UserDefaults and aren't synced). Thread-safe: the
 * download workers read them too.
 */
class Settings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var playback: PlaybackSettings
        get() {
            val defaults = PlaybackSettings()
            return defaults.copy(
                autoplay = prefs.getBoolean(AUTOPLAY, defaults.autoplay),
                skipBack = prefs.getInt(SKIP_BACK, defaults.skipBack.toInt()).toDouble(),
                skipForward = prefs.getInt(SKIP_FORWARD, defaults.skipForward.toInt()).toDouble(),
                buttonsSkipEpisodes = prefs.getBoolean(BUTTONS_SKIP_EPISODES, defaults.buttonsSkipEpisodes),
            )
        }
        set(value) = prefs.edit {
            putBoolean(AUTOPLAY, value.autoplay)
            putInt(SKIP_BACK, value.skipBack.toInt())
            putInt(SKIP_FORWARD, value.skipForward.toInt())
            putBoolean(BUTTONS_SKIP_EPISODES, value.buttonsSkipEpisodes)
        }

    var downloads: DownloadSettings
        get() {
            val defaults = DownloadSettings()
            return defaults.copy(
                autoDownload = prefs.getBoolean(AUTO_DOWNLOAD, defaults.autoDownload),
                wifiOnly = prefs.getBoolean(WIFI_ONLY, defaults.wifiOnly),
                capBytes = prefs.getLong(CAP_BYTES, defaults.capBytes),
                keepManualDays = prefs.getInt(KEEP_MANUAL_DAYS, 0).takeIf { it > 0 },
            )
        }
        set(value) = prefs.edit {
            putBoolean(AUTO_DOWNLOAD, value.autoDownload)
            putBoolean(WIFI_ONLY, value.wifiOnly)
            putLong(CAP_BYTES, value.capBytes)
            putInt(KEEP_MANUAL_DAYS, value.keepManualDays ?: 0)
        }

    /** Whether the notification permission was asked for (once, at the first manual download). */
    var notificationsAsked: Boolean
        get() = prefs.getBoolean(NOTIFICATIONS_ASKED, false)
        set(value) = prefs.edit { putBoolean(NOTIFICATIONS_ASKED, value) }

    /** Where a search goes. Podcast Index by default, as on iOS. */
    var searchProvider: SearchProvider
        get() = prefs.getString(SEARCH_PROVIDER, null)?.let { name -> SearchProvider.entries.firstOrNull { it.name == name } }
            ?: SearchProvider.PodcastIndex
        set(value) = prefs.edit { putString(SEARCH_PROVIDER, value.name) }

    /** In a group of devices that sync (GroupSyncer). Off until turned on, as iCloud sync is on iOS. */
    var syncEnabled: Boolean
        get() = prefs.getBoolean(SYNC_ENABLED, false)
        set(value) = prefs.edit { putBoolean(SYNC_ENABLED, value) }

    /**
     * Whether this device shared Up Next before that became one setting for
     * all the devices, kept in the library ([dk.queuecumber.core.storage.sharesQueue]).
     */
    var oldSyncShareQueue: Boolean
        get() = prefs.getBoolean(SYNC_SHARE_QUEUE, false)
        set(value) = prefs.edit { putBoolean(SYNC_SHARE_QUEUE, value) }

    /** Why the last sync didn't work, if it didn't. */
    var syncProblem: SyncProblem?
        get() = prefs.getString(SYNC_PROBLEM, null)?.let { name -> SyncProblem.entries.firstOrNull { it.name == name } }
        set(value) = prefs.edit { putString(SYNC_PROBLEM, value?.name) }

    /** When the last sync went through. */
    var syncLast: Instant?
        get() = prefs.getLong(SYNC_LAST, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit { putLong(SYNC_LAST, value?.toEpochMilli() ?: 0) }

    /** When the app last asked for a rating (ReviewPrompt). */
    var reviewLastAsked: Instant?
        get() = prefs.getLong(REVIEW_LAST_ASKED, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit { putLong(REVIEW_LAST_ASKED, value?.toEpochMilli() ?: 0) }

    companion object {
        /** The choices the iOS app offers (SettingsSections.swift). */
        val skipChoices = listOf(10, 15, 30, 45, 60)
        val capChoices = listOf(1L, 2L, 5L, 10L, 20L).map { it * 1_000_000_000 }
        val keepChoices = listOf<Int?>(null, 3, 7, 14, 30)

        private const val FILE = "settings"
        private const val AUTOPLAY = "playback.autoplay"
        private const val SKIP_BACK = "playback.skipBack"
        private const val SKIP_FORWARD = "playback.skipForward"
        private const val BUTTONS_SKIP_EPISODES = "playback.buttonsSkipEpisodes"
        private const val AUTO_DOWNLOAD = "downloads.auto"
        private const val WIFI_ONLY = "downloads.wifiOnly"
        private const val CAP_BYTES = "downloads.capBytes"
        private const val KEEP_MANUAL_DAYS = "downloads.keepManualDays"
        private const val NOTIFICATIONS_ASKED = "notifications.asked"
        private const val SEARCH_PROVIDER = "search.provider"
        private const val SYNC_ENABLED = "sync.enabled"
        private const val SYNC_SHARE_QUEUE = "sync.shareQueue"
        private const val SYNC_PROBLEM = "sync.problem"
        private const val SYNC_LAST = "sync.lastSync"
        private const val REVIEW_LAST_ASKED = "review.lastAsked"
    }
}
