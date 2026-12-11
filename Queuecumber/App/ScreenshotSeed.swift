// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Artwork
import Feeds
import Foundation
import Refresh
import Search
import Storage

/// A made-up library for the App Store screenshots: launched with
/// `-ScreenshotSeed`, the app shows invented shows with original artwork
/// (Resources/Screenshots, made by design/screenshot-art.py), never a real
/// subscription list. Every episode plays the same silent 47-minute file.
@MainActor
enum ScreenshotSeed {
    static var isActive: Bool {
        ProcessInfo.processInfo.arguments.contains("-ScreenshotSeed")
    }

    struct Show {
        var title: String
        var author: String
        var art: String
        /// Title, hours since it came out, length in minutes.
        var episodes: [(String, Double, Double)]
    }

    static let shows: [Show] = [
        Show(title: "The Long Commute", author: "Ida Holm", art: "art-commute", episodes: [
            ("Why every city has the same traffic jam", 5, 47),
            ("The bridge that took forty years", 29, 52),
            ("Night buses, explained", 53, 44),
        ]),
        Show(title: "Saltmarsh Stories", author: "Coastline Audio", art: "art-saltmarsh", episodes: [
            ("The lighthouse keeper's last winter", 9, 38),
            ("Low tide at Fanø", 177, 41),
        ]),
        Show(title: "The Quiet Engine", author: "M. Okafor & J. Lind", art: "art-engine", episodes: [
            ("How batteries got cheap", 14, 61),
            ("The repair café movement", 182, 55),
        ]),
        Show(title: "Morning Ledger", author: "Morning Ledger", art: "art-ledger", episodes: [
            ("Rates, rent and your grocery bill", 3, 18),
            ("What a strong krone means for you", 27, 21),
        ]),
        Show(title: "Copper & Clay", author: "Studio Halvtag", art: "art-clay", episodes: [
            ("Glazes that go wrong on purpose", 40, 33),
            ("A potter's wheel from a washing machine", 210, 36),
        ]),
        Show(title: "Field Notes from Nowhere", author: "Ana Ruiz", art: "art-fieldnotes", episodes: [
            ("Sleeping in a fire lookout", 70, 49),
        ]),
        Show(title: "Half-Time Talk", author: "Two Left Feet FC", art: "art-halftime", episodes: [
            ("The offside rule nobody understands", 20, 58),
            ("Sunday league, ranked", 140, 62),
        ]),
    ]

    /// Episodes already half-heard, so Up Next shows progress.
    static let started: [String: Double] = [
        "How batteries got cheap": 0.4,
        "The lighthouse keeper's last winter": 0.7,
    ]

    static func makeModel() -> AppModel {
        let library = try! Library.inMemory()
        let now = Date()
        let audio = Bundle.main.url(forResource: "screenshot-episode", withExtension: "m4a")!
        for show in shows {
            let slug = show.art.replacingOccurrences(of: "art-", with: "")
            let key = try! library.subscribe(to: "https://screenshots.queuecumber.dk/\(slug).xml", now: now)
            let episodes = show.episodes.map { title, hoursAgo, minutes in
                ParsedEpisode(
                    guid: "\(slug)-\(title)",
                    title: title,
                    publishedAt: now.addingTimeInterval(-hoursAgo * 3600),
                    duration: minutes * 60,
                    enclosure: Enclosure(url: audio, length: nil, mimeType: "audio/mp4"),
                    summary: nil
                )
            }
            let feed = ParsedFeed(
                title: show.title,
                author: show.author,
                artworkURL: URL(string: "https://screenshots.queuecumber.dk/\(show.art).png"),
                podcastGUID: nil,
                episodes: episodes
            )
            try! library.apply(.updated(feed, Validators(), movedTo: nil), to: key, now: now)
            for episode in try! library.allEpisodes() where episode.podcastKey == key {
                if let fraction = started[episode.title], let duration = episode.duration {
                    try! library.savePosition(duration * fraction, for: episode.key, at: now.addingTimeInterval(-7200))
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
        [
            ("Gardening After Dark", "Moss & Mulch"),
            ("The Garden Shed Hour", "Allotment Radio"),
            ("Small Gardens, Big Ideas", "Kirsten Vang"),
            ("Weeds of the World", "The Botany Club"),
        ].enumerated().map { index, show in
            SearchResult(
                title: show.0,
                author: show.1,
                feedURL: URL(string: "https://screenshots.queuecumber.dk/search-\(index).xml")!
            )
        }
    }
}
