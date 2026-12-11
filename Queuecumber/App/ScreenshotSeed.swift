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

    /// The Danish store page gets Danish shows, the others English ones.
    nonisolated static var danish: Bool { Locale.preferredLanguages.first?.hasPrefix("da") == true }

    struct Show {
        var title: (en: String, da: String)
        var author: String
        var art: String
        /// English title, Danish title, hours since it came out, minutes.
        var episodes: [(String, String, Double, Double)]
    }

    static let shows: [Show] = [
        Show(title: ("The Long Commute", "Vejen på arbejde"), author: "Ida Holm", art: "art-commute", episodes: [
            ("Why every city has the same traffic jam", "Hvorfor alle byer har den samme kø", 5, 47),
            ("The bridge that took forty years", "Broen, der tog fyrre år", 29, 52),
            ("Night buses, explained", "Natbusser, forklaret", 53, 44),
        ]),
        Show(title: ("Saltmarsh Stories", "Historier fra marsken"), author: "Kystlyd", art: "art-saltmarsh", episodes: [
            ("The lighthouse keeper's last winter", "Fyrpasserens sidste vinter", 9, 38),
            ("Low tide at Fanø", "Lavvande på Fanø", 177, 41),
        ]),
        Show(title: ("The Quiet Engine", "Den stille motor"), author: "M. Okafor & J. Lind", art: "art-engine", episodes: [
            ("How batteries got cheap", "Sådan blev batterier billige", 14, 61),
            ("The repair café movement", "Reparationscaféerne", 182, 55),
        ]),
        Show(title: ("Morning Ledger", "Morgenregnskabet"), author: "Morgenregnskabet", art: "art-ledger", episodes: [
            ("Rates, rent and your grocery bill", "Renter, husleje og din indkøbskurv", 3, 18),
            ("What a strong krone means for you", "Hvad en stærk krone betyder for dig", 27, 21),
        ]),
        Show(title: ("Copper & Clay", "Kobber og ler"), author: "Studio Halvtag", art: "art-clay", episodes: [
            ("Glazes that go wrong on purpose", "Glasurer, der går galt med vilje", 40, 33),
            ("A potter's wheel from a washing machine", "En drejeskive af en vaskemaskine", 210, 36),
        ]),
        Show(title: ("Field Notes from Nowhere", "Noter fra ingensteds"), author: "Ana Ruiz", art: "art-fieldnotes", episodes: [
            ("Sleeping in a fire lookout", "En nat i et brandtårn", 70, 49),
        ]),
        Show(title: ("Half-Time Talk", "Pausesnak"), author: "Klumpfod FC", art: "art-halftime", episodes: [
            ("The offside rule nobody understands", "Offsidereglen, ingen forstår", 20, 58),
            ("Sunday league, ranked", "Søndagsbold, rangeret", 140, 62),
        ]),
    ]

    /// Episodes already half-heard, so Up Next shows progress: show, episode, fraction.
    static let started: [(Int, Int, Double)] = [(2, 0, 0.4), (1, 0, 0.7)]

    static func makeModel() -> AppModel {
        let library = try! Library.inMemory()
        let now = Date()
        let audio = Bundle.main.url(forResource: "screenshot-episode", withExtension: "m4a")!
        for (showIndex, show) in shows.enumerated() {
            let slug = show.art.replacingOccurrences(of: "art-", with: "")
            let key = try! library.subscribe(to: "https://screenshots.queuecumber.dk/\(slug).xml", now: now)
            let episodes = show.episodes.enumerated().map { index, episode in
                ParsedEpisode(
                    guid: "\(slug)-\(index)",
                    title: danish ? episode.1 : episode.0,
                    publishedAt: now.addingTimeInterval(-episode.2 * 3600),
                    duration: episode.3 * 60,
                    enclosure: Enclosure(url: audio, length: nil, mimeType: "audio/mp4"),
                    summary: nil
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
                for (startedShow, startedEpisode, fraction) in started
                where startedShow == showIndex && episode.guid == "\(slug)-\(startedEpisode)" {
                    if let duration = episode.duration {
                        try! library.savePosition(duration * fraction, for: episode.key, at: now.addingTimeInterval(-7200))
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
        (ScreenshotSeed.danish ? [
            ("Haven efter mørke", "Muld & Mos"),
            ("Timen i redskabsskuret", "Kolonihaveradioen"),
            ("Små haver, store idéer", "Kirsten Vang"),
            ("Verdens ukrudt", "Botanikklubben"),
        ] : [
            ("Gardening After Dark", "Moss & Mulch"),
            ("The Garden Shed Hour", "Allotment Radio"),
            ("Small Gardens, Big Ideas", "Kirsten Vang"),
            ("Weeds of the World", "The Botany Club"),
        ]).enumerated().map { index, show in
            SearchResult(
                title: show.0,
                author: show.1,
                feedURL: URL(string: "https://screenshots.queuecumber.dk/search-\(index).xml")!
            )
        }
    }
}
