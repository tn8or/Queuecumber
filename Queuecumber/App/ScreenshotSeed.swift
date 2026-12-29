// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Artwork
import Feeds
import Foundation
import Refresh
import Search
import Storage
import Topics

/// A made-up library for the App Store screenshots: launched with
/// `-ScreenshotSeed`, the app shows 16 invented series with original artwork
/// (Resources/Screenshots, made by design/screenshot-art.py), never a real
/// subscription list. Every episode plays the same silent 47-minute file.
@MainActor
enum ScreenshotSeed {
    static var isActive: Bool {
        ProcessInfo.processInfo.arguments.contains("-ScreenshotSeed")
    }

    /// The Danish store page gets Danish shows, the others English ones.
    nonisolated static var danish: Bool { Locale.preferredLanguages.first?.hasPrefix("da") == true }

    /// The made-up library, shared with the Android screenshots:
    /// shared-tests/ui/screenshots.json, bundled with the app.
    struct Seed: Decodable, Sendable {
        struct Text: Decodable, Sendable {
            var en: String
            var da: String
        }
        struct Words: Decodable, Sendable {
            var en: [String]
            var da: [String]
        }
        struct Episode: Decodable, Sendable {
            var title: Text
            var hoursAgo: Double
            var minutes: Double
        }
        struct Show: Decodable, Sendable {
            var slug: String
            var title: Text
            var author: String
            var art: String
            /// The feed's own keywords: the Topics list starts from these.
            var topics: Words
            var episodes: [Episode]
        }
        /// Episodes already half-heard, so Up Next shows progress.
        struct Started: Decodable, Sendable {
            var show: Int
            var episode: Int
            var fraction: Double
        }
        /// Older episodes heard to the end, so the Topics list has topics
        /// you like from two series each (privacy, nature, science).
        struct Finished: Decodable, Sendable {
            var show: Int
            var episode: Int
        }
        struct Found: Decodable, Sendable {
            var title: String
            var author: String
        }
        struct Search: Decodable, Sendable {
            var en: [Found]
            var da: [Found]
        }
        var shows: [Show]
        var started: [Started]
        var finished: [Finished]
        /// Topics a single episode has besides its show's, by guid.
        var extraTopics: [String: Words]
        /// What every search finds.
        var search: Search
    }

    nonisolated static let seed: Seed = {
        let url = Bundle.main.url(forResource: "screenshots", withExtension: "json")!
        return try! JSONDecoder().decode(Seed.self, from: Data(contentsOf: url))
    }()

    /// An episode's feed keywords: its show's, plus any of its own.
    static func topics(_ show: Seed.Show, guid: String) -> [String] {
        let extra = seed.extraTopics[guid]
        return danish ? show.topics.da + (extra?.da ?? []) : show.topics.en + (extra?.en ?? [])
    }

    static func makeModel() -> AppModel {
        let library = try! Library.inMemory()
        let now = Date()
        let audio = Bundle.main.url(forResource: "screenshot-episode", withExtension: "m4a")!
        let tagger = TopicTagger.bestExtractor()
        for (showIndex, show) in Self.seed.shows.enumerated() {
            let slug = show.slug
            let key = try! library.subscribe(to: "https://screenshots.queuecumber.dk/\(slug).xml", now: now)
            let episodes = show.episodes.enumerated().map { index, episode in
                ParsedEpisode(
                    guid: "\(slug)-\(index)",
                    title: danish ? episode.title.da : episode.title.en,
                    publishedAt: now.addingTimeInterval(-episode.hoursAgo * 3600),
                    duration: episode.minutes * 60,
                    enclosure: Enclosure(url: audio, length: nil, mimeType: "audio/mp4"),
                    summary: nil,
                    keywords: topics(show, guid: "\(slug)-\(index)")
                )
            }
            let feed = ParsedFeed(
                title: danish ? show.title.da : show.title.en,
                author: show.author,
                artworkURL: URL(string: "https://screenshots.queuecumber.dk/\(show.art).png"),
                podcastGUID: nil,
                episodes: episodes
            )
            try! library.apply(.updated(feed, Validators(), movedTo: nil), to: key, now: now)
            for episode in try! library.allEpisodes() where episode.podcastKey == key {
                // Topics up front, as the tagger would find them from the
                // keywords, so the Topics list is there the moment the app opens.
                try! library.saveTopics(EpisodeTopics(
                    episodeKey: episode.key, topics: topics(show, guid: episode.guid), source: .language,
                    tagger: tagger.name, textHash: TopicText(episode: episode).hash, taggedAt: now
                ))
                for finished in Self.seed.finished
                where finished.show == showIndex && episode.guid == "\(slug)-\(finished.episode)" {
                    let at = (episode.publishedAt ?? now).addingTimeInterval(3 * 3600)
                    let duration = episode.duration ?? 1800
                    try! library.record(ListeningEvent(
                        episodeKey: episode.key, podcastKey: key, kind: .started, at: at.addingTimeInterval(-duration)
                    ))
                    try! library.record(ListeningEvent(
                        episodeKey: episode.key, podcastKey: key, kind: .finished, at: at,
                        position: duration, duration: duration, heard: duration
                    ))
                    try! library.markCompleted(episode.key, at: at)
                }
                for started in Self.seed.started
                where started.show == showIndex && episode.guid == "\(slug)-\(started.episode)" {
                    if let duration = episode.duration {
                        try! library.savePosition(duration * started.fraction, for: episode.key, at: now.addingTimeInterval(-7200))
                    }
                }
            }
        }
        try! QueueMaintainer().rebuild(library: library, now: now)
        let artworkCache = FileManager.default.temporaryDirectory
            .appendingPathComponent("screenshot-artwork-\(UUID().uuidString)", isDirectory: true)
        return AppModel(
            library: library,
            artwork: ArtworkStore(directory: artworkCache, source: BundledArtwork()),
            search: ScreenshotSearch(),
            downloadsEnabled: false,
            syncAllowed: false
        )
    }
}

/// Answers every search with a few made-up shows.
struct ScreenshotSearch: PodcastSearching {
    func supports(_ provider: SearchProvider) -> Bool { true }

    func search(_ term: String, with provider: SearchProvider) async throws(SearchError) -> [SearchResult] {
        let found = ScreenshotSeed.danish ? ScreenshotSeed.seed.search.da : ScreenshotSeed.seed.search.en
        return found.enumerated().map { index, show in
            SearchResult(
                title: show.title,
                author: show.author,
                feedURL: URL(string: "https://screenshots.queuecumber.dk/search-\(index).xml")!
            )
        }
    }
}
