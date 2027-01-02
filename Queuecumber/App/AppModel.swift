// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Artwork
import Downloads
import Feeds
import Foundation
import Observation
import os
import Playback
import Queue
import Refresh
import Search
import Storage
import Sync
import Topics
import UIKit

/// The app's state: the library, the player and the queue on screen.
@MainActor
@Observable
final class AppModel {
    let library: Library
    let playback: PlaybackController
    let engine: AVPlayerEngine
    let artwork: ArtworkStore
    /// Nil in UI tests, whose episodes are local files.
    let downloads: DownloadExecutor?
    /// Fetches a feed to show a series from search before subscribing.
    /// A stub in UI tests.
    @ObservationIgnored let previewFeeds: any FeedSource

    /// The queue, as episodes, in order.
    private(set) var queue: [Episode] = []
    private(set) var isRefreshing = false
    /// The Topics and Suggestions lists beside Up Next; set by
    /// `reloadLists()` (AppModel+Topics.swift).
    var topicPicks: [ListPick] = []
    var suggestionPicks: [ListPick] = []
    /// A message for the user when something went wrong. Never contains a
    /// feed address: private feeds carry their access token in it.
    var problem: String?
    /// What the last play request did; shown to UI tests only.
    private(set) var debugStatus = ""
    /// Bumped whenever the library changes (refresh, queue, downloads), so
    /// screens that read from it redraw. See `AppModel+Library.swift`.
    var revision = 0

    /// The model the app runs on, for the CarPlay scene, which SwiftUI's
    /// environment doesn't reach.
    static weak var current: AppModel?

    /// Playback settings, saved on this device.
    var playbackSettings: PlaybackSettings {
        didSet {
            playback.settings = playbackSettings
            Self.save(playbackSettings, as: Self.playbackSettingsKey)
            nowPlaying?.applySettings()
        }
    }

    /// Download settings, saved on this device.
    var downloadSettings: DownloadSettings {
        didSet {
            Self.save(downloadSettings, as: Self.downloadSettingsKey)
            runDownloads()
        }
    }

    /// iCloud sync settings, saved on this device.
    var syncSettings: SyncSettings {
        didSet { applySyncSettings(from: oldValue) }
    }

    /// Whether the user's devices share one Up Next: a setting that syncs,
    /// so it's kept in the library and follows a change on another device.
    var sharesQueue = false {
        didSet {
            guard sharesQueue != (try? library.sharesQueue()) else { return }
            do {
                try library.setSharesQueue(sharesQueue)
            } catch {
                sharesQueue = oldValue
                return
            }
            // iCloud sends it by itself.
            if groupSync.enabled { Task { await syncGroup() } }
        }
    }

    /// Where show searches go, saved on this device.
    var searchProvider: SearchProvider {
        didSet { Self.save(searchProvider, as: Self.searchProviderKey) }
    }

    /// Searches for shows with the chosen provider.
    @ObservationIgnored let search: any PodcastSearching

    /// Running while iCloud sync is on.
    @ObservationIgnored private(set) var cloudSync: CloudSync?
    /// Off in UI tests and previews, which have no iCloud entitlement.
    @ObservationIgnored let syncAllowed: Bool
    /// Sync with a group of devices through Queuecumber's server, instead
    /// of iCloud (AppModel+GroupSync.swift). Saved on this device.
    var groupSync: GroupSyncState {
        didSet { if syncAllowed { Self.save(groupSync, as: Self.groupSyncKey) } }
    }
    /// Starting or joining a group right now.
    var groupSyncWorking = false
    @ObservationIgnored let groupSyncer: GroupSyncer
    @ObservationIgnored var groupObservation: SyncObservation?
    @ObservationIgnored var groupSyncSoon: (task: Task<Void, Never>, at: ContinuousClock.Instant)?
    @ObservationIgnored var groupBackgroundTask = UIBackgroundTaskIdentifier.invalid
    @ObservationIgnored private var remoteChangeHandling: Task<Void, Never>?

    @ObservationIgnored private var showTitles: [String: String] = [:]
    @ObservationIgnored private var showArtwork: [String: URL?] = [:]
    @ObservationIgnored private let refresher: FeedRefresher
    @ObservationIgnored private let maintainer = QueueMaintainer()
    @ObservationIgnored private var nowPlaying: NowPlayingCenter?
    @ObservationIgnored private var interruptionObserver: (any NSObjectProtocol)?
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var downloadRun: Task<Void, Never>?
    @ObservationIgnored private var networkWatch: NetworkWatch?
    /// On Wi-Fi (no mobile data, no Low Data Mode), so "Wi-Fi only"
    /// downloads can run. Off, they wait, and their rows say so.
    private(set) var onWiFi = true
    /// Running while episode topics are being found (AppModel+Topics.swift).
    @ObservationIgnored var topicTagging: Task<Void, Never>?
    /// How many episodes have been through it; nil until first counted.
    var topicProgress: TopicProgress?
    /// Why it's not going on for now, if it isn't.
    var topicWait: TaggingPace.Reason?
    /// A pending rebuild of the Topics and Suggestions lists.
    @ObservationIgnored var listsReload: Task<Void, Never>?
    /// "Find Topics Again" was tapped during a run: it starts over when the run ends.
    @ObservationIgnored var retagRequested = false

    init(
        library: Library? = nil,
        artwork: ArtworkStore? = nil,
        search: (any PodcastSearching)? = nil,
        previewFeeds: (any FeedSource)? = nil,
        downloadsEnabled: Bool = true,
        syncAllowed: Bool = true,
        groupSyncer: GroupSyncer? = nil
    ) {
        let library = library ?? Self.openLibrary()
        let engine = AVPlayerEngine()
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        let downloads = downloadsEnabled ? DownloadExecutor(library: library, appVersion: version) : nil
        let playbackSettings = Self.load(PlaybackSettings.self, from: Self.playbackSettingsKey) ?? PlaybackSettings()
        self.playbackSettings = playbackSettings
        self.downloadSettings = Self.load(DownloadSettings.self, from: Self.downloadSettingsKey) ?? DownloadSettings()
        self.syncSettings = Self.load(SyncSettings.self, from: Self.syncSettingsKey) ?? SyncSettings()
        self.syncAllowed = syncAllowed
        self.groupSync = (syncAllowed ? Self.load(GroupSyncState.self, from: Self.groupSyncKey) : nil) ?? GroupSyncState()
        self.groupSyncer = groupSyncer ?? GroupSyncer(library: library)
        self.searchProvider = Self.load(SearchProvider.self, from: Self.searchProviderKey) ?? .podcastIndex
        // The key is in Info.plist only in builds that were given one
        // (TestFlight, or a local Config/Secrets.xcconfig).
        self.search = search ?? PodcastSearch(
            appVersion: version,
            podcastIndex: PodcastIndexCredentials(
                key: Bundle.main.object(forInfoDictionaryKey: "PodcastIndexAPIKey") as? String,
                secret: Bundle.main.object(forInfoDictionaryKey: "PodcastIndexAPISecret") as? String
            )
        )
        self.library = library
        self.engine = engine
        self.downloads = downloads
        // A downloaded episode plays from its file; otherwise it streams.
        self.playback = PlaybackController(library: library, engine: engine, settings: playbackSettings, mediaURL: { episode in
            downloads?.localFile(for: episode.key) ?? episode.enclosureURL
        })
        let caches = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        self.artwork = artwork ?? ArtworkStore(
            directory: caches.appendingPathComponent("Artwork", isDirectory: true),
            source: ArtworkFetcher(appVersion: version)
        )
        self.refresher = FeedRefresher(source: FeedFetcher(appVersion: version))
        self.previewFeeds = previewFeeds ?? FeedFetcher(appVersion: version)

        AudioSession.configure()
        nowPlaying = NowPlayingCenter(model: self)
        interruptionObserver = AudioSession.observeInterruptions(
            onBegan: { [weak self] in self?.pause() },
            onEnded: { [weak self] shouldResume in if shouldResume { self?.resume() } }
        )
        playback.onQueueChange = { [weak self] in self?.afterPlaybackChange() }
        playback.context = {
            ListeningContext(
                route: AudioSession.currentRoute(),
                device: AppModel.deviceKind,
                timeZone: TimeZone.current.identifier
            )
        }
        downloads?.onChange = { [weak self] in
            Task { @MainActor in self?.revision += 1 }
        }
        if downloads != nil {
            networkWatch = NetworkWatch { [weak self] free in
                if self?.onWiFi != free { self?.onWiFi = free }
            }
        }
        Self.current = self
        keepOldQueueSharing()
        reloadQueue()
        tagTopics()
        restoreLastPlayed()
        startTicking()
        runDownloads()
        startSyncIfWanted()
        watchForGroupChanges()
    }

    /// Where the library database lives: Application Support, or on Apple
    /// TV the caches folder, the only storage tvOS gives apps. tvOS may
    /// clear it while the app isn't running; the app then starts empty and
    /// iCloud sync brings the library back (the sync engine's state is in
    /// the same database, so it fetches everything again).
    #if os(tvOS)
    private static let libraryDirectory = FileManager.SearchPathDirectory.cachesDirectory
    #else
    private static let libraryDirectory = FileManager.SearchPathDirectory.applicationSupportDirectory
    #endif

    /// The library database, or an empty in-memory one if it can't be
    /// opened (the problem is shown to the user).
    private static func openLibrary() -> Library {
        do {
            let folder = try FileManager.default.url(
                for: libraryDirectory, in: .userDomainMask, appropriateFor: nil, create: true
            ).appendingPathComponent("Queuecumber", isDirectory: true)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            return try Library(path: folder.appendingPathComponent("library.sqlite").path)
        } catch {
            // Only reachable if the disk is full or the file is damaged.
            return try! Library.inMemory()
        }
    }

    // MARK: Library

    func showTitle(_ podcastKey: String) -> String {
        if let title = showTitles[podcastKey] { return title }
        let title = (try? library.podcast(podcastKey)?.title) ?? nil
        showTitles[podcastKey] = title
        return title ?? ""
    }

    /// The episode's own artwork, or its show's.
    func artworkURL(for episode: Episode) -> URL? {
        if let own = episode.artworkURL { return own }
        if let cached = showArtwork[episode.podcastKey] { return cached }
        let url = (try? library.podcast(episode.podcastKey)?.artworkURL) ?? nil
        showArtwork[episode.podcastKey] = url
        return url
    }

    func reloadQueue() {
        revision += 1
        let entries = (try? library.queue()) ?? []
        queue = entries.compactMap { try? library.episode($0.episodeKey) }
        if let shares = try? library.sharesQueue(), shares != sharesQueue { sharesQueue = shares }
        reloadLists()
    }

    /// Adds a show by its feed address, fetches it and rebuilds the queue.
    func subscribe(to address: String) async -> Bool {
        do {
            let key = try library.subscribe(to: address)
            let outcome = try await refresher.refresh(key, library: library, policy: NetworkPolicy(wifiOnly: false))
            if case let .failure(error)? = outcome {
                problem = Self.describe(error)
            }
            try maintainer.rebuild(library: library)
            reloadQueue()
            return true
        } catch is FeedURLError {
            problem = String(localized: "That doesn't look like a podcast feed address.")
        } catch {
            problem = String(localized: "Couldn't add the series.")
        }
        return false
    }

    /// The feed of a series found by search, fetched to show it before
    /// subscribing. Nothing is stored.
    func previewFeed(_ feedURL: URL) async throws(FeedFetchError) -> ParsedFeed {
        let normalised: URL
        do {
            normalised = try FeedURL.normalise(feedURL.absoluteString)
        } catch {
            throw .parse(.notAFeed)
        }
        let upgraded = FeedURL.wasUpgraded(feedURL.absoluteString)
        switch try await previewFeeds.fetch(
            normalised, validators: Validators(), upgradedFromHTTP: upgraded, policy: NetworkPolicy(wifiOnly: false)
        ) {
        case let .updated(feed, _, _): return feed
        // Never sent validators, so a 304 can't come back.
        case .notModified: throw .httpStatus(304)
        }
    }

    /// Subscribes to many shows at once (an OPML import or a pasted list)
    /// and fetches just those, a few at a time, even while another refresh
    /// runs.
    /// `added` counts every show now in the library, `failed` the addresses
    /// that couldn't be added plus the shows that couldn't be fetched yet.
    func subscribeAll(_ addresses: [String]) async -> (added: Int, failed: Int) {
        var keys = Set<String>()
        var failed = 0
        for address in addresses {
            if let key = try? library.subscribe(to: address) {
                keys.insert(key)
            } else {
                failed += 1
            }
        }
        guard !keys.isEmpty else { return (0, failed) }
        do {
            let summary = try await refresher.refreshAll(
                library: library, policy: NetworkPolicy(wifiOnly: false), only: keys
            )
            failed += summary.failed.count
            try maintainer.rebuild(library: library)
            refreshEnded(.finished)
        } catch {
            refreshStopped(by: error)
        }
        showTitles = [:]
        showArtwork = [:]
        reloadQueue()
        runDownloads()
        return (keys.count, failed)
    }

    /// Checks every show for new episodes (all of them when `force`, as for
    /// pull to refresh) and rebuilds the queue.
    func refresh(force: Bool = false) async {
        guard !isRefreshing else { return }
        isRefreshing = true
        defer { isRefreshing = false }
        do {
            _ = try await refresher.refreshAll(library: library, policy: NetworkPolicy(wifiOnly: false), force: force)
            try maintainer.rebuild(library: library)
            refreshEnded(.finished)
        } catch {
            refreshStopped(by: error)
        }
        showTitles = [:]
        showArtwork = [:]
        reloadQueue()
        runDownloads()
        // Only while the app is in front, never in a background refresh.
        tagTopics()
    }

    private func refreshStopped(by error: any Error) {
        let end = RefreshEnd(error)
        if end == .failed {
            // The kind and code tell errors apart. The description stays
            // private: it could hold a private feed's address.
            let cause = error as NSError
            Self.refreshLog.error("Refresh failed: \(cause.domain, privacy: .public) \(cause.code, privacy: .public) \(cause.localizedDescription, privacy: .private)")
        }
        refreshEnded(end)
    }

    private func refreshEnded(_ end: RefreshEnd) {
        let message = end.problem(showing: problem, refreshFailed: String(localized: "Couldn't refresh your series."))
        if message != problem { problem = message }
    }

    private static let refreshLog = Logger(subsystem: "dk.queuecumber.app", category: "refresh")

    /// Re-ranks the queue now (after an unsubscribe, say) instead of at the
    /// next refresh.
    func rebuildQueue() {
        try? maintainer.rebuild(library: library)
        reloadQueue()
    }

    // MARK: iCloud sync

    private func applySyncSettings(from old: SyncSettings) {
        Self.save(syncSettings, as: Self.syncSettingsKey)
        if syncSettings.enabled != old.enabled {
            syncSettings.enabled ? startSyncIfWanted() : stopSync()
        }
    }

    /// Sharing Up Next was each device's own setting before it synced. A TV
    /// had it on without being asked, so that says nothing.
    private func keepOldQueueSharing() {
        guard syncAllowed, syncSettings.shareQueue else { return }
        #if !os(tvOS)
        guard (try? library.keepSharingQueue()) != nil else { return }
        #endif
        syncSettings.shareQueue = false
    }

    private func startSyncIfWanted() {
        guard syncAllowed, syncSettings.enabled, !groupSync.enabled, cloudSync == nil else { return }
        let sync = CloudSync(
            library: library,
            onRemoteChange: { [weak self] in
                Task { @MainActor in self?.remoteChangesArrived() }
            },
            onStop: { [weak self] _ in
                Task { @MainActor in self?.syncStoppedElsewhere() }
            }
        )
        cloudSync = sync
        sync.start()
        // Silent pushes tell the sync engine another device changed
        // something; it handles them itself.
        UIApplication.shared.registerForRemoteNotifications()
    }

    private func stopSync() {
        cloudSync?.stop()
        cloudSync = nil
    }

    /// Checks iCloud or the group now and sends what's waiting, as the app
    /// comes to the front, then picks up an episode played on another
    /// device meanwhile.
    func syncNow(restoringPlayer: Bool = true) async {
        if groupSync.enabled {
            await syncGroup()
        } else if let cloudSync {
            await cloudSync.fetchChanges()
            await cloudSync.sendChanges()
        } else {
            return
        }
        if restoringPlayer { restoreLastPlayed() }
    }

    /// Deletes the app's data in iCloud and turns sync off on every device.
    func removeICloudData() async {
        do {
            try await cloudSync?.removeICloudData()
            cloudSync = nil
            syncSettings.enabled = false
        } catch {
            problem = String(localized: "Couldn't remove the iCloud data. Check the connection and try again.")
        }
    }

    /// Another device changed something: show it, fetch shows that are new
    /// here and re-rank. Changes come in bursts, so wait a moment first.
    func remoteChangesArrived() {
        guard remoteChangeHandling == nil else { return }
        remoteChangeHandling = Task { [weak self] in
            try? await Task.sleep(for: .seconds(1))
            guard let self else { return }
            self.remoteChangeHandling = nil
            self.showTitles = [:]
            self.showArtwork = [:]
            self.rebuildQueue()
            // In the background, wait for the app to come to the front
            // (see `syncNow`), so a device playing elsewhere doesn't make
            // this one load the episode over and over.
            if UIApplication.shared.applicationState == .active {
                self.restoreLastPlayed()
            }
            await self.refresh()
        }
    }

    private func syncStoppedElsewhere() {
        cloudSync = nil
        syncSettings.enabled = false
        problem = String(localized: "iCloud sync was turned off because its data was removed from iCloud. Your library on this device is unchanged.")
    }

    // MARK: Downloads

    /// Applies the download rules to the current queue. Runs one at a time,
    /// in order, so two runs never start the same transfer.
    @discardableResult
    func runDownloads() -> Task<Void, Never>? {
        guard let downloads else { return nil }
        let queue = self.queue.map(\.key)
        let settings = downloadSettings
        let previous = downloadRun
        let run = Task {
            await previous?.value
            await downloads.run(queue: queue, settings: settings)
        }
        downloadRun = run
        return run
    }

    /// Background app refresh: check the feeds and fetch what's new.
    func backgroundRefresh() async {
        await syncNow(restoringPlayer: false)
        // refresh() starts a download run when it's done; wait for it.
        await refresh()
        await downloadRun?.value
    }

    private static func describe(_ error: FeedFetchError) -> String {
        switch error {
        case .insecureOnly: String(localized: "This series is not available securely.")
        case .httpStatus(401), .httpStatus(403): String(localized: "The feed refused access. Check the address or login.")
        case .httpStatus, .parse: String(localized: "The feed couldn't be read.")
        case .network: String(localized: "No connection. The series will be checked again later.")
        }
    }

    // MARK: Queue

    /// "Skip This Episode": out of Up Next, counting only a little against
    /// the show. It stays unplayed, in Latest and on the show's page.
    func skipEpisode(_ episodeKey: String, from source: ListeningSource = .upNext) {
        leaveQueue(episodeKey, holdAgainstShow: false, source: source)
    }

    /// "Less From This Series": out of Up Next, and the show ranks lower.
    func removeFromQueue(_ episodeKey: String) {
        leaveQueue(episodeKey, holdAgainstShow: true, source: .upNext)
    }

    private func leaveQueue(_ episodeKey: String, holdAgainstShow: Bool, source: ListeningSource) {
        // The episode playing moves on to the next one.
        if playback.current?.key == episodeKey {
            try? playback.skipToNextEpisode(holdAgainstShow: holdAgainstShow, source: source)
            afterPlaybackChange()
            return
        }
        if let episode = queue.first(where: { $0.key == episodeKey }) {
            try? playback.record(holdAgainstShow ? .removedFromQueue : .dismissed, for: episode, source: source)
        }
        try? library.removeFromQueue(episodeKey)
        reloadQueue()
        runDownloads()
    }

    // MARK: Playback

    /// What kind of device this is, for the listening history.
    static var deviceKind: DeviceKind {
        switch UIDevice.current.userInterfaceIdiom {
        case .phone: .phone
        case .pad: .pad
        case .tv: .tv
        case .mac: .mac
        case .vision: .vision
        default: .other
        }
    }

    /// Loads the episode played last, here or on another device, paused at
    /// its position, unless something is playing or was done here since.
    func restoreLastPlayed() {
        if (try? playback.restoreLastPlayed()) == true {
            nowPlaying?.update()
        }
    }

    /// Whether the car's screen is connected: it needs the series' name in
    /// another field (see `NowPlayingCenter.seriesInfo`).
    @ObservationIgnored var carPlayConnected = false {
        didSet { if carPlayConnected != oldValue { nowPlaying?.update() } }
    }

    /// Counts the times someone picked an episode to play, unlike
    /// `playback.current`, which also changes when one ends.
    private(set) var picks = 0

    func play(_ episodeKey: String, from source: ListeningSource) {
        picks += 1
        AudioSession.activate()
        do {
            try playback.play(episodeKey, source: source)
            debugStatus = "played \(episodeKey) current=\(playback.current?.key ?? "nil") playing=\(playback.isPlaying)"
        } catch {
            debugStatus = "play failed: \(error)"
            problem = String(localized: "Couldn't play the episode.")
        }
        afterPlaybackChange()
    }

    func resume(from source: ListeningSource? = nil) {
        AudioSession.activate()
        playback.resume(source: source)
        afterPlaybackChange()
    }

    func pause() {
        playback.pause()
        afterPlaybackChange()
    }

    func togglePlayPause() {
        playback.isPlaying ? pause() : resume()
    }

    func skipForward() {
        playback.skipForward()
        nowPlaying?.update()
    }

    func skipBack() {
        playback.skipBack()
        nowPlaying?.update()
    }

    func seek(to time: TimeInterval) {
        playback.seek(to: time)
        nowPlaying?.update()
    }

    func nextCommand() {
        try? playback.nextCommand(source: .remote)
        afterPlaybackChange()
    }

    func previousCommand() {
        playback.previousCommand()
        nowPlaying?.update()
    }

    func skipToNextEpisode() {
        try? playback.skipToNextEpisode(source: .player)
        afterPlaybackChange()
    }

    func setSpeed(_ speed: Double) {
        try? playback.setSpeed(speed)
        nowPlaying?.update()
    }

    func setSleepTimer(_ timer: SleepTimer?) {
        playback.setSleepTimer(timer)
    }

    private func afterPlaybackChange() {
        reloadQueue()
        nowPlaying?.update()
        runDownloads()
    }

    /// Every 5 seconds: save the position, check for "played", run the sleep
    /// timer, and keep the queue and lock screen current.
    private func startTicking() {
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(5))
                guard let self else { return }
                try? self.playback.tick()
                self.nowPlaying?.update()
            }
        }
    }
}
