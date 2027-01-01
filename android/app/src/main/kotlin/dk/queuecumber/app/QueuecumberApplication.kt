// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaMetadata
import dk.queuecumber.app.background.Background
import dk.queuecumber.app.playback.CarLibrary
import dk.queuecumber.app.playback.ExoPlayerEngine
import dk.queuecumber.app.playback.ListeningContexts
import dk.queuecumber.app.playback.SessionPlayer
import dk.queuecumber.app.settings.Settings
import dk.queuecumber.app.sync.GroupSyncer
import dk.queuecumber.app.sync.KeystoreSecretStore
import dk.queuecumber.app.topics.NanoStatus
import dk.queuecumber.app.topics.NanoTopicExtractor
import dk.queuecumber.app.ui.AppModel
import dk.queuecumber.app.ui.ArtworkStore
import dk.queuecumber.core.playback.PlaybackController
import dk.queuecumber.core.downloads.DownloadRules
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.downloadedFile
import dk.queuecumber.core.storage.forgetSyncIdentity
import dk.queuecumber.core.storage.keepSharingQueue
import dk.queuecumber.core.sync.ServerFolder
import dk.queuecumber.core.sync.SyncServerPairings
import dk.queuecumber.core.topics.TopicExtractor
import dk.queuecumber.core.topics.TopicModel
import dk.queuecumber.core.topics.WordTopicExtractor
import java.io.File

class QueuecumberApplication : Application() {
    /** The library, for every part of the app; opened once, on first use, from any thread. */
    val library: Library by lazy {
        Library.open(getDatabasePath(DATABASE).apply { parentFile?.mkdirs() }.path).also(::forgetRestoredSyncIdentity)
            .also(::keepOldQueueSharing)
    }

    /** Playback: built on first use, on the main thread. */
    val graph: AppGraph by lazy { AppGraph(this, library) }

    /** The downloaded episode files, outside backups (no-backup folder). */
    val downloadsFolder: File by lazy { File(noBackupFilesDir, "Downloads").apply { mkdirs() } }

    /** Artwork, cached in the cache folder (Android may clear it; it's fetched again then). */
    val artwork: ArtworkStore by lazy { ArtworkStore(File(cacheDir, "Artwork"), appVersion) }

    /** The Profile tab's settings, on this device only. */
    val settings: Settings by lazy { Settings(this) }

    /** Sync with the user's other devices; tests put one with stand-ins here before using it. */
    var syncer: GroupSyncer
        get() = syncerStandIn ?: serverSyncer
        set(value) {
            syncerStandIn = value
        }
    @Volatile private var syncerStandIn: GroupSyncer? = null
    private val serverSyncer by lazy {
        GroupSyncer(library, settings, KeystoreSecretStore(this), SyncServerPairings(BuildConfig.SYNC_SERVER)) { secret ->
            ServerFolder(secret, BuildConfig.SYNC_SERVER, library)
        }
    }

    /** Gemini Nano on this phone. */
    val nano = NanoStatus()

    /** Whether Gemini Nano was ready the last time [checkTopicModel] looked. */
    @Volatile
    var topicModelReady = false
        private set

    /**
     * Which Gemini Nano it is, as last read. Kept across launches, so a lookup
     * that fails or times out doesn't change the tagger's name and tag every
     * episode again.
     */
    private val topicModelName: String?
        get() = getSharedPreferences(TOPIC_MODEL_PREFS, MODE_PRIVATE).getString(TOPIC_MODEL_NAME, null)

    /** Looks whether Gemini Nano is ready (and starts its download where it can be fetched), and which one. */
    suspend fun checkTopicModel() {
        val ready = nano.check() == TopicModel.Ready
        if (ready) {
            nano.baseModelName()?.takeIf { it != topicModelName }?.let { name ->
                getSharedPreferences(TOPIC_MODEL_PREFS, MODE_PRIVATE).edit().putString(TOPIC_MODEL_NAME, name).apply()
            }
        }
        topicModelReady = ready
    }

    /** How episode topics are found: Gemini Nano where the phone has it, words from the text otherwise. */
    fun topicExtractor(): TopicExtractor =
        if (topicModelReady) NanoTopicExtractor(topicModelName) else WordTopicExtractor()

    /** What the screens show and do. Main thread only, like the graph. */
    val model: AppModel by lazy { AppModel(this).also { it.start() } }

    val appVersion: String by lazy {
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "0"
    }

    override fun onCreate() {
        super.onCreate()
        Background.schedule(this)
    }

    /**
     * The library comes with backups and phone transfers, the no-backup
     * folder never does. A library without this install's marker there was
     * restored (or is new): it gets a sync identity of its own.
     */
    private fun forgetRestoredSyncIdentity(library: Library) {
        val marker = File(noBackupFilesDir, INSTALLATION_MARKER)
        if (marker.exists()) return
        runCatching {
            library.forgetSyncIdentity()
            marker.createNewFile()
        }
    }

    /** Sharing Up Next was each device's own setting before it synced. */
    private fun keepOldQueueSharing(library: Library) {
        if (!settings.oldSyncShareQueue) return
        runCatching {
            library.keepSharingQueue()
            settings.oldSyncShareQueue = false
        }
    }

    private companion object {
        const val DATABASE = "library.sqlite"
        const val INSTALLATION_MARKER = "installation"
    }
}

/**
 * The app's long-lived parts, which the activity, the playback service and
 * (later) the car share: the library, the player and the controller. The
 * counterpart of the iOS AppModel's wiring. Main thread only.
 */
class AppGraph(context: Context, val library: Library) {
    private val appContext = context.applicationContext as QueuecumberApplication

    val engine: ExoPlayerEngine = ExoPlayerEngine(ExoPlayerEngine.buildPlayer(appContext)) { describeCurrent() }

    /** A downloaded episode plays from its file; otherwise it streams, over https only. */
    val playback: PlaybackController = PlaybackController(library, engine, mediaUrl = { episode ->
        library.downloadedFile(episode.key)
            ?.let { File(appContext.downloadsFolder, it) }
            ?.takeIf { it.exists() }
            ?.let { Uri.fromFile(it).toString() }
            ?: DownloadRules.secureUrl(episode.enclosureUrl)
            ?: episode.enclosureUrl
    })

    /**
     * What the media session shows. One for the app's lifetime: it listens
     * to the player, so a new one per service start would leave the old
     * ones attached.
     */
    val sessionPlayer: SessionPlayer by lazy { SessionPlayer(engine.player, { playback }) }

    private val main = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            runCatching { playback.tick() }
            ticking = playback.current != null
            if (ticking) main.postDelayed(this, TICK_MILLIS)
        }
    }
    private var ticking = false

    private val stateListeners = mutableListOf<() -> Unit>()
    private val queueListeners = mutableListOf<() -> Unit>()

    /** Called after every change to what plays, whether it plays, speed or sleep timer. */
    fun onPlaybackStateChange(listener: () -> Unit) {
        stateListeners += listener
    }

    /** Called after playback changed the queue (an episode finished or was skipped). */
    fun onQueueChange(listener: () -> Unit) {
        queueListeners += listener
    }

    init {
        playback.settings = appContext.settings.playback
        playback.context = { ListeningContexts.current(appContext) }
        playback.onStateChange = {
            keepTicking()
            stateListeners.forEach { it() }
        }
        // Played, skipped or moved on: the downloads follow the queue.
        playback.onQueueChange = {
            Background.syncDownloads(appContext)
            queueListeners.forEach { it() }
        }
        engine.onStoppedByItself = { playback.pause() }
        // The episode played last, paused where it was left.
        runCatching { playback.restoreLastPlayed() }
    }

    /** Every 5 seconds while an episode is loaded: save the position, check for "played", run the sleep timer. */
    private fun keepTicking() {
        if (playback.current == null) {
            main.removeCallbacks(ticker)
            ticking = false
        } else if (!ticking) {
            ticking = true
            main.postDelayed(ticker, TICK_MILLIS)
        }
    }

    private fun describeCurrent(): MediaMetadata? {
        val episode = playback.current ?: return null
        val show = library.podcast(episode.podcastKey)
        val artwork = episode.artworkUrl ?: show?.artworkUrl
        return MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(show?.title)
            .setAlbumTitle(show?.title)
            // The car makes the subtitle a link to the series' page, where it can.
            .setSubtitle(show?.title)
            .setExtras(Bundle().apply { putString(SUBTITLE_LINK_MEDIA_ID, CarLibrary.SHOW + episode.podcastKey) })
            // Only artwork already on the device, handed over as an image: the
            // notification and the car never fetch anything themselves.
            .apply {
                artwork?.let { appContext.artwork.cachedThumbnail(it, NOW_PLAYING_PIXELS) }
                    ?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
            }
            .setMediaType(if (episode.isVideo) MediaMetadata.MEDIA_TYPE_VIDEO else MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
    }

    private companion object {
        const val TICK_MILLIS = 5_000L
        const val NOW_PLAYING_PIXELS = 512

        /** `MetadataExtras.KEY_SUBTITLE_LINK_MEDIA_ID` in androidx.car.app, written out to do without that library. */
        const val SUBTITLE_LINK_MEDIA_ID = "androidx.car.app.mediaextensions.KEY_SUBTITLE_LINK_MEDIA_ID"
    }
}

private const val TOPIC_MODEL_PREFS = "topic-model"
private const val TOPIC_MODEL_NAME = "nano"
