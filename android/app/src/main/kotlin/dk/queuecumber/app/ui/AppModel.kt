// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.WorkManager
import dk.queuecumber.app.BuildConfig
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.app.R
import dk.queuecumber.app.background.Background
import dk.queuecumber.app.background.DownloadWorker
import dk.queuecumber.app.sync.SyncProblem
import dk.queuecumber.app.sync.SyncSetup
import dk.queuecumber.core.feeds.FeedFetchError
import dk.queuecumber.core.feeds.FeedFetcher
import dk.queuecumber.core.feeds.FeedUrl
import dk.queuecumber.core.feeds.FeedUrlError
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.OpmlExport
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.ShareLinks
import dk.queuecumber.core.search.PodcastIndexCredentials
import dk.queuecumber.core.search.PodcastSearch
import dk.queuecumber.core.search.PodcastSearching
import dk.queuecumber.core.search.SearchProvider
import dk.queuecumber.core.search.SearchResult
import dk.queuecumber.core.net.UrlConnectionTransport
import dk.queuecumber.core.downloads.DownloadRules
import dk.queuecumber.core.downloads.DownloadSettings
import dk.queuecumber.core.playback.PlaybackSettings
import dk.queuecumber.core.playback.SleepTimer
import dk.queuecumber.core.queue.ListPick
import dk.queuecumber.core.queue.QueueMaintainer
import dk.queuecumber.core.refresh.FeedRefresher
import dk.queuecumber.core.refresh.RefreshEnd
import dk.queuecumber.core.refresh.asSource
import dk.queuecumber.core.sync.SyncSecret
import dk.queuecumber.app.topics.DevicePace
import dk.queuecumber.core.topics.TaggingPace
import dk.queuecumber.core.topics.TopicProgress
import dk.queuecumber.core.topics.TopicModel
import dk.queuecumber.core.topics.TopicTagger
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.DownloadRecord
import dk.queuecumber.core.storage.DownloadState
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.HeardTopic
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.storage.Podcast
import dk.queuecumber.core.storage.QueuePlacement
import dk.queuecumber.core.storage.addToQueue
import dk.queuecumber.core.storage.allEpisodeTopics
import dk.queuecumber.core.storage.deleteAllTopics
import dk.queuecumber.core.storage.deleteDownload
import dk.queuecumber.core.storage.downloadStates
import dk.queuecumber.core.storage.episodes
import dk.queuecumber.core.storage.heardTopics
import dk.queuecumber.core.storage.updateConfirmedTopics
import dk.queuecumber.core.storage.markCompleted
import dk.queuecumber.core.storage.markUnplayed
import dk.queuecumber.core.storage.playStates
import dk.queuecumber.core.storage.queue
import dk.queuecumber.core.storage.removeFromQueue
import dk.queuecumber.core.storage.requestDownload
import dk.queuecumber.core.storage.setSharesQueue
import dk.queuecumber.core.storage.sharesQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/** Everything a list shows, read from the library in one go off the main thread. */
data class LibrarySnapshot(
    val queue: List<Episode> = emptyList(),
    val queueReasons: Map<String, String> = emptyMap(),
    val topics: List<ListPick> = emptyList(),
    val suggestions: List<ListPick> = emptyList(),
    val latest: List<Episode> = emptyList(),
    val subscriptions: List<Podcast> = emptyList(),
    /** Every show, subscribed or not, for titles and artwork. */
    val shows: Map<String, Podcast> = emptyMap(),
    /** The episodes the Topics and Suggestions lists name. */
    val listEpisodes: Map<String, Episode> = emptyMap(),
    val downloads: Map<String, DownloadRecord> = emptyMap(),
    val playStates: Map<String, PlayState> = emptyMap(),
    /** The topics of what you've played, most recent first (Profile). */
    val heardTopics: List<HeardTopic> = emptyList(),
    /** How many episodes have their topics found (Profile). */
    val taggedEpisodes: Int = 0,
    /** Whether the user's devices share one Up Next: a setting that syncs, so another device can change it. */
    val sharesQueue: Boolean = false,
    /** Shown before the first read finishes, so empty lists don't flash "nothing here". */
    val loaded: Boolean = false,
) {
    fun showTitle(podcastKey: String): String = shows[podcastKey]?.title.orEmpty()

    /** The episode's own artwork, or its show's. */
    fun artwork(episode: Episode): String? = episode.artworkUrl ?: shows[episode.podcastKey]?.artworkUrl
}

/** The player as the screens show it. Position and duration are read on demand: they change all the time. */
data class PlayerState(
    val current: Episode? = null,
    val isPlaying: Boolean = false,
    val speed: Double = 1.0,
    val sleepTimer: SleepTimer? = null,
)

/** Sync with the other devices as Profile shows it. */
data class SyncState(
    val enabled: Boolean = false,
    val lastSync: Instant? = null,
    val problem: SyncProblem? = null,
)

/** A step of turning sync on that needs the screen. */
sealed interface SyncStep {
    data object Working : SyncStep

    /** The code from another device; when the last one didn't work, that [code] and its [error]. */
    data class Join(val code: String = "", val error: SyncSetup? = null) : SyncStep
}

/**
 * What the screens show and what they do: the Android counterpart of the
 * iOS AppModel's screen-facing half. Reads and writes the library off the
 * main thread, drives the [dk.queuecumber.core.playback.PlaybackController]
 * on it, and lets the downloads follow every change to the queue.
 */
class AppModel(private val app: QueuecumberApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val library get() = app.library
    private val playback get() = app.graph.playback
    private val maintainer = QueueMaintainer()
    private val refresher by lazy { FeedRefresher(FeedFetcher(app.appVersion, UrlConnectionTransport()).asSource()) }

    var snapshot by mutableStateOf(LibrarySnapshot())
        private set
    var player by mutableStateOf(PlayerState())
        private set
    var isRefreshing by mutableStateOf(false)
        private set

    /** Something that went wrong, for a short message; cleared once shown. */
    @get:StringRes
    var problem by mutableStateOf<Int?>(null)
        private set

    private var reloading = false
    private var reloadAgain = false

    private var tagging: Job? = null
    private var retagRequested = false
    private var inFront = false

    /**
     * On a network that isn't metered (Wi-Fi, Ethernet), so "Wi-Fi only"
     * downloads can run: the same rule as WorkManager's UNMETERED. Off,
     * they wait, and their rows say so.
     */
    var onWiFi by mutableStateOf(true)
        private set

    /** How many episodes have been through the tagger; null until first counted (Profile). */
    var topicProgress by mutableStateOf<TopicProgress?>(null)
        private set

    /** Why finding topics isn't going on for now, if it isn't (Profile). */
    var topicWait by mutableStateOf<TaggingPace.Reason?>(null)
        private set

    /** True when topics come from the on-device model (Gemini Nano), for Profile. */
    var topicsFromModel by mutableStateOf(false)
        private set

    /** Whether Gemini Nano is ready or on its way, so Profile can say so. */
    var topicModel by mutableStateOf(TopicModel.Unavailable)
        private set
    private var topicModelWatch: Job? = null

    /** Starts following the player and the background work. Call once, on the main thread. */
    @OptIn(FlowPreview::class)
    fun start() {
        val graph = app.graph
        graph.onPlaybackStateChange { updatePlayer() }
        graph.onQueueChange { reload() }
        updatePlayer()
        reload()
        readSync()
        watchNetwork()
        // Goes on once the phone has cooled down or Battery Saver is off.
        DevicePace.watch(app) { tagTopics() }
        // A refresh or a download finished in the background: show it.
        val work = WorkManager.getInstance(app)
        scope.launch {
            merge(
                work.getWorkInfosByTagFlow(DownloadWorker.TAG),
                work.getWorkInfosForUniqueWorkFlow(Background.REFRESH),
                work.getWorkInfosForUniqueWorkFlow(Background.REFRESH_NOW),
                work.getWorkInfosForUniqueWorkFlow(Background.SYNC_GROUP),
            ).debounce(500).collect {
                reload()
                readSync()
            }
        }
    }

    private fun watchNetwork() {
        val connectivity = app.getSystemService(ConnectivityManager::class.java) ?: return
        fun unmetered(capabilities: NetworkCapabilities?) =
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        onWiFi = unmetered(connectivity.getNetworkCapabilities(connectivity.activeNetwork))
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val free = unmetered(capabilities)
                scope.launch { if (onWiFi != free) onWiFi = free }
            }

            override fun onLost(network: Network) {
                scope.launch { onWiFi = false }
            }
        })
    }

    /**
     * Whether a download is held back until Wi-Fi: an automatic one, with
     * "Wi-Fi only" on, while on a metered network. WorkManager keeps it
     * waiting, so it isn't shown as running (AppModel+Library.swift).
     */
    fun waitsForWiFi(record: DownloadRecord?): Boolean {
        if (record == null || (record.state != DownloadState.Queued && record.state != DownloadState.Downloading)) return false
        return !DownloadRules.anyNetwork(record, downloadSettings.wifiOnly) && !onWiFi
    }

    fun problemShown() {
        problem = null
    }

    /** Reads every list again. Runs one read at a time; asking during one runs one more after it. */
    fun reload() {
        if (reloading) {
            reloadAgain = true
            return
        }
        reloading = true
        scope.launch {
            try {
                do {
                    reloadAgain = false
                    // A failed read keeps the lists as they were rather than ending the app.
                    runCatching { withContext(Dispatchers.IO) { read() } }.onSuccess { snapshot = it }
                } while (reloadAgain)
            } finally {
                reloading = false
            }
        }
    }

    private fun read(): LibrarySnapshot {
        val entries = library.queue()
        val queue = library.episodes(entries.map { it.episodeKey }).associateBy { it.key }
        val (topics, suggestions) = runCatching { maintainer.lists(library) }.getOrDefault(emptyList<ListPick>() to emptyList())
        val listEpisodes = library.episodes((topics + suggestions).map { it.episodeKey }).associateBy { it.key }
        val latest = library.latestEpisodes()
        val keys = queue.keys + listEpisodes.keys + latest.map { it.key }
        return LibrarySnapshot(
            queue = entries.mapNotNull { queue[it.episodeKey] },
            queueReasons = entries.mapNotNull { entry -> entry.reason?.let { entry.episodeKey to it } }.toMap(),
            topics = topics,
            suggestions = suggestions,
            latest = latest,
            subscriptions = library.subscriptions(),
            shows = library.allPodcasts().associateBy { it.key },
            listEpisodes = listEpisodes,
            downloads = library.downloadStates(keys),
            playStates = library.playStates(keys),
            heardTopics = library.heardTopics(),
            taggedEpisodes = library.allEpisodeTopics().size,
            sharesQueue = library.sharesQueue(),
            loaded = true,
        )
    }

    /** A show's episodes with their download and play states, for its page. Blocking: call it off the main thread. */
    fun showPage(podcastKey: String): Triple<List<Episode>, Map<String, DownloadRecord>, Map<String, PlayState>> {
        val episodes = library.episodes(podcastKey)
        val keys = episodes.map { it.key }
        return Triple(episodes, library.downloadStates(keys), library.playStates(keys))
    }

    /** Episodes of your shows about [topic], newest first, with their states. Blocking: call it off the main thread. */
    fun topicPage(topic: String): Triple<List<Episode>, Map<String, DownloadRecord>, Map<String, PlayState>> {
        val episodes = library.episodes(matchingTopic = topic)
        val keys = episodes.map { it.key }
        return Triple(episodes, library.downloadStates(keys), library.playStates(keys))
    }

    // Search and import

    /** Podcast Index or Apple. Tests put a stand-in here, as iOS's UI tests do. */
    var searcher: PodcastSearching = PodcastSearch(
        app.appVersion,
        PodcastIndexCredentials.of(BuildConfig.PODCASTINDEX_API_KEY, BuildConfig.PODCASTINDEX_API_SECRET),
        UrlConnectionTransport(),
    )

    var searchProvider by mutableStateOf(app.settings.searchProvider)
        private set

    fun chooseSearchProvider(provider: SearchProvider) {
        searchProvider = provider
        app.settings.searchProvider = provider
    }

    fun searchAvailable(provider: SearchProvider = searchProvider): Boolean = searcher.supports(provider)

    /** Sends [term], and nothing else, to the chosen provider. */
    suspend fun search(term: String): Result<List<SearchResult>> =
        withContext(Dispatchers.IO) { runCatching { searcher.search(term, searchProvider) } }

    /**
     * Subscribes to many shows at once (an OPML file or a pasted list) and
     * fetches just those. `added` counts the shows now in the library,
     * `failed` the addresses that couldn't be added plus the shows that
     * couldn't be fetched yet (they're tried again on the next refresh).
     */
    suspend fun subscribeAll(addresses: List<String>): Pair<Int, Int> {
        val outcome = withContext(Dispatchers.IO) {
            val keys = mutableSetOf<String>()
            var failed = 0
            for (address in addresses) {
                runCatching { library.subscribe(address) }.onSuccess { keys += it }.onFailure { failed++ }
            }
            if (keys.isNotEmpty()) {
                runCatching {
                    failed += refresher.refreshAll(library, only = keys).failed.size
                    maintainer.rebuild(library)
                }
            }
            keys.size to failed
        }
        afterWrite()
        return outcome
    }

    /**
     * Reads a series' feed for its details sheet, from the publisher's own
     * server as subscribing would, and stores nothing. Tests put a stand-in here.
     */
    var previewFeeds: (String) -> ParsedFeed = { address ->
        when (val result = FeedFetcher(app.appVersion, UrlConnectionTransport()).fetch(FeedUrl.normalise(address))) {
            is FetchResult.Updated -> result.feed
            else -> throw IllegalStateException("no feed")
        }
    }

    suspend fun previewFeed(address: String): ParsedFeed = withContext(Dispatchers.IO) { previewFeeds(address) }

    /** A series someone shared, opened from its queuecumber.dk/share link: shown ready to follow. */
    var sharedSeries by mutableStateOf<SearchResult?>(null)
        private set

    /** True when [address] was a share page link. */
    fun openShared(address: String): Boolean {
        val shared = ShareLinks.shared(address) ?: return false
        sharedSeries = SearchResult(title = shared.title, feedUrl = shared.feed)
        return true
    }

    fun sharedSeriesClosed() {
        sharedSeries = null
    }

    /** The subscriptions as an OPML file, by title, for other podcast apps. */
    suspend fun exportOpml(): ByteArray = withContext(Dispatchers.IO) {
        OpmlExport.document(library.subscriptions().map { OpmlExport.Show(it.title, it.feedUrl) })
    }

    // Settings

    var playbackSettings by mutableStateOf(app.settings.playback)
        private set
    var downloadSettings by mutableStateOf(app.settings.downloads)
        private set

    fun updatePlayback(change: (PlaybackSettings) -> PlaybackSettings) {
        val updated = change(playbackSettings)
        playbackSettings = updated
        app.settings.playback = updated
        playback.settings = updated
        app.graph.sessionPlayer.settingsChanged()
    }

    fun updateDownloads(change: (DownloadSettings) -> DownloadSettings) {
        val updated = change(downloadSettings)
        downloadSettings = updated
        app.settings.downloads = updated
        // The rules changed (Wi-Fi only, how much, how long): the downloads follow.
        Background.syncDownloads(app)
    }

    private fun updatePlayer() {
        val playback = playback
        val wasPlaying = player.isPlaying
        player = PlayerState(playback.current, playback.isPlaying, playback.speed, playback.sleepTimer)
        // Paused: where it stopped reaches the other phones, to go on from there.
        if (wasPlaying && !playback.isPlaying) syncSoon()
    }

    // Player

    /** Where the current episode is and how long it is, in seconds. */
    fun progress(): Pair<Double, Double?> = playback.position to app.graph.engine.duration

    fun play(episodeKey: String, source: ListeningSource) = afterPlayback { playback.play(episodeKey, source) }

    fun togglePlayPause() = afterPlayback { playback.togglePlayPause() }

    fun skipForward() = afterPlayback { playback.skipForward() }

    fun skipBack() = afterPlayback { playback.skipBack() }

    fun seek(to: Double) = afterPlayback { playback.seek(to) }

    fun skipToNextEpisode() = afterPlayback { playback.skipToNextEpisode(source = ListeningSource.Player) }

    fun setSpeed(speed: Double) = afterPlayback { playback.setSpeed(speed) }

    fun setSleepTimer(timer: SleepTimer?) = afterPlayback { playback.setSleepTimer(timer) }

    /** The ExoPlayer itself, for a video's picture. */
    val videoPlayer: androidx.media3.common.Player get() = app.graph.engine.player

    val skipBackSeconds: Int get() = playbackSettings.skipBack.toInt()
    val skipForwardSeconds: Int get() = playbackSettings.skipForward.toInt()

    private fun afterPlayback(action: () -> Unit) {
        runCatching(action).onFailure { problem = R.string.problem_play }
        updatePlayer()
        reload()
    }

    // Queue

    fun addToQueue(episodeKey: String, placement: QueuePlacement) = write { library.addToQueue(episodeKey, placement) }

    /** "Skip This Episode": out of Up Next, counting only a little against the show. */
    fun skipEpisode(episodeKey: String) = leaveQueue(episodeKey, holdAgainstShow = false)

    /** "Less From This Series": out of Up Next, and the show ranks lower. */
    fun lessFromShow(episodeKey: String) = leaveQueue(episodeKey, holdAgainstShow = true)

    private fun leaveQueue(episodeKey: String, holdAgainstShow: Boolean) {
        // The episode playing moves on to the next one.
        if (playback.current?.key == episodeKey) {
            return afterPlayback { playback.skipToNextEpisode(holdAgainstShow, ListeningSource.UpNext) }
        }
        val episode = snapshot.queue.firstOrNull { it.key == episodeKey }
        if (episode != null) {
            val kind = if (holdAgainstShow) ListeningEventKind.RemovedFromQueue else ListeningEventKind.Dismissed
            runCatching { playback.record(kind, episode, ListeningSource.UpNext) }
        }
        write { library.removeFromQueue(episodeKey) }
    }

    fun markPlayed(episodeKey: String, played: Boolean) = write {
        if (played) {
            library.markCompleted(episodeKey)
            library.removeFromQueue(episodeKey)
        } else {
            library.markUnplayed(episodeKey)
        }
    }

    // Downloads

    /**
     * Shows Android's notification permission prompt (set by MainActivity while it is open).
     * Asked the first time the user downloads an episode themselves, so that the
     * download's progress shows outside the app; downloads work without it.
     */
    var askForNotifications: (() -> Unit)? = null

    fun download(episodeKey: String) {
        if (!app.settings.notificationsAsked) {
            askForNotifications?.let { ask ->
                app.settings.notificationsAsked = true
                ask()
            }
        }
        write { library.requestDownload(episodeKey) }
    }

    fun deleteDownload(episodeKey: String) = write {
        library.deleteDownload(episodeKey)?.let { File(app.downloadsFolder, it).delete() }
    }

    fun setDownloadPolicy(podcastKey: String, policy: DownloadPolicy) = write {
        library.setDownloadPolicy(policy, podcastKey = podcastKey)
    }

    // Shows

    /** Adds a show by its feed address, fetches it and ranks the queue again. True when it was added. */
    fun subscribe(address: String, done: (Boolean) -> Unit = {}) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val key = library.subscribe(address)
                    val fetched = refresher.refresh(key, library)
                    maintainer.rebuild(library)
                    fetched?.exceptionOrNull()
                }
            }
            outcome.fold(
                onSuccess = { failure -> (failure as? FeedFetchError)?.let { problem = describe(it) } },
                onFailure = { problem = if (it is FeedUrlError) R.string.problem_not_a_feed else R.string.problem_subscribe },
            )
            afterWrite()
            done(outcome.isSuccess)
        }
    }

    fun unsubscribe(podcastKey: String) = write {
        library.unsubscribe(podcastKey)
        maintainer.rebuild(library)
    }

    fun setShowSpeed(podcastKey: String, speed: Double) {
        // The episode playing follows its show's speed right away.
        if (playback.current?.podcastKey == podcastKey) return setSpeed(speed)
        write { library.setPlaybackSpeed(speed, podcastKey) }
    }

    /** Checks every show for new episodes (pull to refresh) and ranks the queue again. */
    fun refresh() {
        if (isRefreshing) return
        isRefreshing = true
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching {
                    refresher.refreshAll(library, force = true)
                    maintainer.rebuild(library)
                }.exceptionOrNull()
            }
            refreshEnded(error)
            isRefreshing = false
            afterWrite()
            tagTopics()
        }
    }

    /** Shows, keeps or removes the refresh message; [error] is what stopped the refresh, if anything. */
    private fun refreshEnded(error: Throwable?) {
        val end = RefreshEnd.of(error)
        if (error != null && end == RefreshEnd.Failed) Log.e("Refresh", "Refresh failed: ${RefreshEnd.cause(error)}")
        problem = end.problem(showing = problem, refreshFailed = R.string.problem_refresh)
    }

    /** The app came to the front: find topics while it's there, and fetch what the other devices did. */
    fun cameToFront() {
        inFront = true
        tagTopics()
        Background.syncGroup(app)
    }

    /** The app left the front: stop finding topics after the episode it's on, and send what changed. */
    fun wentToBackground() {
        inFront = false
        tagging?.cancel()
        Background.syncGroup(app)
        val progress = topicProgress
        val allTagged = progress != null && progress.tagged >= progress.total
        scope.launch(Dispatchers.IO) { Background.tagTopicsWhileCharging(app, allTagged) }
    }

    // Sync with the user's other devices

    var sync by mutableStateOf(SyncState())
        private set

    /** The step of turning sync on that the screen must show, if any. */
    var syncStep by mutableStateOf<SyncStep?>(null)
        private set

    private var syncSoon: Job? = null

    private fun readSync() {
        val settings = app.settings
        sync = SyncState(settings.syncEnabled, settings.syncLast, settings.syncProblem)
    }

    /** Syncs shortly, once for a burst of changes. */
    private fun syncSoon() {
        if (!sync.enabled) return
        syncSoon?.cancel()
        syncSoon = scope.launch {
            delay(SYNC_DELAY_MILLIS)
            Background.syncGroup(app)
        }
    }

    /** Starts a group of devices with this one in it. */
    fun startSync() {
        if (syncStep != null) return
        syncStep = SyncStep.Working
        scope.launch {
            if (withContext(Dispatchers.IO) { app.syncer.start() } == SyncSetup.Ready) {
                syncIsOn()
            } else {
                syncStep = null
                problem = R.string.sync_setup_failed
            }
        }
    }

    /** Asks for the code from another device. */
    fun askForSyncCode() {
        if (syncStep == null) syncStep = SyncStep.Join()
    }

    /** The code shown on another device, scanned or typed. */
    fun joinSync(code: String) {
        syncStep = SyncStep.Working
        scope.launch {
            val setup = withContext(Dispatchers.IO) { app.syncer.join(code) }
            // It's a long code: keep what was typed.
            if (setup == SyncSetup.Ready) syncIsOn() else syncStep = SyncStep.Join(code, setup)
        }
    }

    fun cancelSyncSetup() {
        syncStep = null
    }

    private fun syncIsOn() {
        syncStep = null
        readSync()
        reload()
        // Series from the other devices need their episodes.
        Background.refreshNow(app, force = false)
    }

    /** Takes this device out of the group. */
    fun leaveSync() {
        scope.launch {
            withContext(Dispatchers.IO) { app.syncer.leave() }
            readSync()
        }
    }

    fun shareQueueInSync(on: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { library.setSharesQueue(on) }
            reload()
            Background.syncGroup(app)
        }
    }

    /** What another device needs to join. */
    suspend fun syncSecret(): SyncSecret? = withContext(Dispatchers.IO) { app.syncer.secret() }

    /** Lets the Apple TV whose code was scanned into the group. Returns whether that worked. */
    suspend fun letIntoSync(code: String): Boolean = withContext(Dispatchers.IO) { app.syncer.letIn(code) }

    /** Deletes the group's data on the server, for every device. */
    fun removeSyncData() {
        scope.launch {
            val removed = withContext(Dispatchers.IO) { app.syncer.removeEverything() }
            if (!removed) problem = R.string.sync_remove_failed
            readSync()
        }
    }

    /**
     * Finds topics for episodes that have none yet (or whose show notes
     * changed), in batches, while the app is in front, as on iOS. Never in
     * the background: no churning through text while the phone is in a pocket.
     */
    fun tagTopics() {
        if (tagging != null || !inFront) return
        tagging = scope.launch {
            var cancelled = false
            try {
                // Gemini Nano where the phone has it (looked up each time: it may have just downloaded).
                withContext(Dispatchers.IO) { app.checkTopicModel() }
                val tagger = TopicTagger(library, app.topicExtractor(), pace = { DevicePace.current(app) })
                topicsFromModel = tagger.usesModel
                topicProgress = withContext(Dispatchers.IO) { runCatching { tagger.progress() }.getOrNull() }
                for (batch in 0 until TAGGING_BATCHES) {
                    val (tagged, progress) = withContext(Dispatchers.IO) {
                        val job = coroutineContext[Job]
                        val stopped = { job?.isActive == false }
                        val tagged = runCatching { tagger.run(TAGGING_BATCH, cancelled = stopped) }.getOrDefault(0)
                        val progress = runCatching { tagger.progress() }.getOrNull()
                        // What recurs is known, and synced, without waiting for the rest.
                        if (progress?.playedAreTagged == true && !stopped()) runCatching { library.updateConfirmedTopics() }
                        tagged to progress
                    }
                    topicProgress = progress
                    val pace = DevicePace.current(app)
                    topicWait = if (progress != null && progress.tagged < progress.total && pace is TaggingPace.Waiting) pace.reason else null
                    if (tagged > 0) reload()
                    if (tagged < TAGGING_BATCH) break
                }
            } catch (stopped: CancellationException) {
                cancelled = true
                throw stopped
            } finally {
                tagging = null
                if (retagRequested) {
                    retagRequested = false
                    forgetTopics()
                } else if (cancelled && inFront) {
                    // Cancelled for a retag or a quick trip to the background: start again.
                    tagTopics()
                }
            }
        }
        followTopicModel()
    }

    /** Keeps [topicModel] up to date, and starts using the model once its download ends. */
    private fun followTopicModel() {
        if (topicModelWatch != null) return
        topicModelWatch = scope.launch {
            app.nano.state.collect {
                topicModel = it
                // Does nothing during a run: the next one uses it.
                if (it == TopicModel.Ready && !topicsFromModel) tagTopics()
            }
        }
    }

    /** Forgets every episode's topics and finds them again, once a run in progress has stopped. */
    fun retagTopics() {
        val running = tagging
        if (running != null) {
            retagRequested = true
            running.cancel()
        } else {
            forgetTopics()
        }
    }

    private fun forgetTopics() {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { library.deleteAllTopics() } }
            reload()
            tagTopics()
        }
    }

    /** Writes off the main thread, then reloads the lists and lets the downloads follow. */
    private fun write(body: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching(body) }
            afterWrite()
        }
    }

    private fun afterWrite() {
        reload()
        Background.syncDownloads(app)
        syncSoon()
    }

    private companion object {
        /** How long to wait for more changes before a sync. */
        const val SYNC_DELAY_MILLIS = 3_000L

        /** Episodes tagged per run of the tagger, between list updates. */
        const val TAGGING_BATCH = 40
        /** At most this many batches each time the app comes to the front. */
        const val TAGGING_BATCHES = 10

        @StringRes
        fun describe(error: FeedFetchError): Int = when (error) {
            FeedFetchError.InsecureOnly -> R.string.problem_insecure_feed
            is FeedFetchError.HttpStatus -> if (error.status == 401 || error.status == 403) R.string.problem_feed_refused else R.string.problem_feed_unreadable
            is FeedFetchError.Parse -> R.string.problem_feed_unreadable
            is FeedFetchError.Network -> R.string.problem_offline
        }
    }
}
