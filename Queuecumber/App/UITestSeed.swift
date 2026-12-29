// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Artwork
import Feeds
import Foundation
import Refresh
import Search
import Storage
import Sync
import Synchronization
import Topics

/// A fixed library for UI tests: launched with `-UITestSeed`, the app uses
/// an in-memory library with one show and three short local clips, so the
/// tests need no network and no real feeds.
@MainActor
enum UITestSeed {
    static var isActive: Bool {
        ProcessInfo.processInfo.arguments.contains("-UITestSeed")
    }

    static let showTitle = "Test Show"
    static let episodeTitles = ["First Episode", "Second Episode", "Third Episode"]
    /// With `-UITestVideo` as well, the show has one 20-second video episode
    /// instead.
    static var videoOnly: Bool { ProcessInfo.processInfo.arguments.contains("-UITestVideo") }

    /// With `-UITestInGroup` as well, the device is in a group of devices from the start.
    static var inGroup: Bool { ProcessInfo.processInfo.arguments.contains("-UITestInGroup") }

    static func makeModel() -> AppModel {
        let library = try! Library.inMemory()
        let now = Date()
        let key = try! library.subscribe(to: "https://uitest.queuecumber.dk/feed.xml", now: now)
        let clip = Bundle.main.url(forResource: "clip", withExtension: "m4a")!
        let video = Bundle.main.url(forResource: "clip-video", withExtension: "mp4")!
        let audioEpisodes = episodeTitles.enumerated().map { index, title in
            ParsedEpisode(
                guid: "uitest-\(index)",
                title: title,
                // First Episode is the newest, so it ranks first.
                publishedAt: now.addingTimeInterval(-Double(index + 1) * 3600),
                duration: 20,
                enclosure: Enclosure(url: clip, length: nil, mimeType: "audio/mp4"),
                summary: nil,
                // The second episode has its own artwork; the others use the show's.
                artworkURL: index == 1 ? URL(string: "https://uitest.queuecumber.dk/episode-art.png") : nil,
                link: URL(string: "https://uitest.queuecumber.dk/episodes/\(index)")
            )
        }
        let videoEpisode = ParsedEpisode(
            guid: "uitest-video",
            title: "Video Episode",
            publishedAt: now.addingTimeInterval(-3600),
            duration: 20,
            enclosure: Enclosure(url: video, length: nil, mimeType: "video/mp4"),
            summary: nil
        )
        let feed = ParsedFeed(
            title: showTitle,
            author: "Queuecumber",
            artworkURL: URL(string: "https://uitest.queuecumber.dk/show-art.png"),
            podcastGUID: nil,
            episodes: videoOnly ? [videoEpisode] : audioEpisodes,
            websiteURL: URL(string: "https://uitest.queuecumber.dk/")
        )
        try! library.apply(.updated(feed, Validators(), movedTo: nil), to: key, now: now)
        // Fixed topics, stored as the tagger on this device would store
        // them, so it leaves them be: tests can count on a topic being there.
        let tagger = TopicTagger.bestExtractor().name
        for episode in try! library.episodes(of: key) where !videoOnly {
            try! library.saveTopics(EpisodeTopics(
                episodeKey: episode.key, topics: ["Cucumbers", "Gardening"], source: .language,
                tagger: tagger, textHash: TopicText(episode: episode).hash, taggedAt: now
            ))
        }
        try! QueueMaintainer().rebuild(library: library, now: now)
        let artworkCache = FileManager.default.temporaryDirectory
            .appendingPathComponent("uitest-artwork-\(UUID().uuidString)", isDirectory: true)
        let secrets = StubSecretStore()
        let model = AppModel(
            library: library,
            artwork: ArtworkStore(directory: artworkCache, source: BundledArtwork()),
            search: StubSearch(),
            previewFeeds: StubPreviewFeeds(),
            downloadsEnabled: false,
            syncAllowed: false,
            groupSyncer: GroupSyncer(library: library, secrets: secrets, pairings: StubPairings()) { [folder = StubSyncFolder()] _ in folder }
        )
        if inGroup {
            // As if it had been in one since an earlier launch. It doesn't
            // follow changes, so only opening the app can start a sync.
            try! library.resetSync()
            secrets.save(.random())
            model.groupSync = GroupSyncState(enabled: true)
        }
        return model
    }
}

/// The sync server's part, in memory.
actor StubSyncFolder: RemoteFolder {
    private var files: [(name: String, data: Data)] = []

    func list() -> [String] { files.map(\.name) }

    func read(_ name: String) throws -> Data {
        guard let file = files.first(where: { $0.name == name }) else { throw GroupSyncError.fileMissing(name) }
        return file.data
    }

    func create(_ name: String, _ data: Data) { files.append((name, data)) }
    func delete(_ name: String) { files.removeAll { $0.name == name } }
    func deleteEverything() { files = [] }
}

/// Where nobody ever answers a waiting Apple TV.
struct StubPairings: PairingServer {
    func leave(_ message: Data, for id: String) {}
    func message(for id: String) -> Data? { nil }
}

/// Keeps the group's secret in memory, away from the simulator's keychain.
final class StubSecretStore: SecretStore {
    private let secret = Mutex<SyncSecret?>(nil)

    func load() -> SyncSecret? { secret.withLock { $0 } }
    func save(_ secret: SyncSecret) { self.secret.withLock { $0 = secret } }
    func delete() { secret.withLock { $0 = nil } }
}

/// Serves the test artwork from the app bundle instead of the network.
struct BundledArtwork: ArtworkSource {
    func data(for url: URL, limit: Int) async throws -> Data {
        let name = url.deletingPathExtension().lastPathComponent
        guard let file = Bundle.main.url(forResource: name, withExtension: url.pathExtension) else {
            throw ArtworkError.badResponse
        }
        return try Data(contentsOf: file)
    }
}

/// Answers every search with one made-up show, without the network.
struct StubSearch: PodcastSearching {
    static let resultTitle = "Test Search Result"

    func supports(_ provider: SearchProvider) -> Bool { true }

    func search(_ term: String, with provider: SearchProvider) async throws(SearchError) -> [SearchResult] {
        [SearchResult(
            title: Self.resultTitle,
            author: "Queuecumber",
            feedURL: URL(string: "https://uitest.queuecumber.dk/search.xml")!
        )]
    }
}

/// The feed of the made-up search result, without the network.
struct StubPreviewFeeds: FeedSource {
    static let episodeTitle = "Test Preview Episode"

    func fetch(
        _ feedURL: URL,
        validators: Validators,
        upgradedFromHTTP: Bool,
        policy: NetworkPolicy
    ) async throws(FeedFetchError) -> FetchResult {
        let clip = Bundle.main.url(forResource: "clip", withExtension: "m4a")!
        let feed = ParsedFeed(
            title: StubSearch.resultTitle,
            author: "Queuecumber",
            artworkURL: URL(string: "https://uitest.queuecumber.dk/show-art.png"),
            podcastGUID: nil,
            episodes: [ParsedEpisode(
                guid: "uitest-preview",
                title: Self.episodeTitle,
                publishedAt: Date().addingTimeInterval(-86_400),
                duration: 1_800,
                enclosure: Enclosure(url: clip, length: nil, mimeType: "audio/mp4"),
                summary: nil
            )],
            description: "A made-up series for UI tests."
        )
        return .updated(feed, Validators(), movedTo: nil)
    }
}
