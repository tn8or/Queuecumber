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

    struct Show {
        var title: (en: String, da: String)
        var author: String
        var art: String
        /// The feed's own keywords, English and Danish: the Topics list
        /// starts from these.
        var topics: (en: [String], da: [String])
        /// English title, Danish title, hours since it came out, minutes.
        var episodes: [(String, String, Double, Double)]
    }

    static let shows: [Show] = [
        Show(title: ("The Long Commute", "Vejen på arbejde"), author: "Ida Holm", art: "art-commute",
             topics: (["Cities", "Transport"], ["Byer", "Transport"]), episodes: [
            ("Why every city has the same traffic jam", "Hvorfor alle byer har den samme kø", 5, 47),
            ("The bridge that took forty years", "Broen, der tog fyrre år", 29, 52),
            ("Night buses, explained", "Natbusser, forklaret", 53, 44),
        ]),
        Show(title: ("Saltmarsh Stories", "Historier fra marsken"), author: "Kystlyd", art: "art-saltmarsh",
             topics: (["Nature", "Coast"], ["Natur", "Kyst"]), episodes: [
            ("The lighthouse keeper's last winter", "Fyrpasserens sidste vinter", 9, 38),
            ("Low tide at Fanø", "Lavvande på Fanø", 177, 41),
        ]),
        Show(title: ("The Quiet Engine", "Den stille motor"), author: "M. Okafor & J. Lind", art: "art-engine",
             topics: (["Technology"], ["Teknologi"]), episodes: [
            ("Meet Queuecumber, the podcast app that keeps your listening to yourself",
             "Mød Queuecumber, podcastappen der holder din lytning for dig selv", 2, 38),
            ("Who owns your listening history?", "Hvem ejer din lyttehistorik?", 4, 44),
            ("How batteries got cheap", "Sådan blev batterier billige", 14, 61),
            ("The repair café movement", "Reparationscaféerne", 182, 55),
            ("Cookies, explained", "Cookies, forklaret", 300, 41),
        ]),
        Show(title: ("Morning Ledger", "Morgenregnskabet"), author: "Morgenregnskabet", art: "art-ledger",
             topics: (["Economy", "Money"], ["Økonomi", "Penge"]), episodes: [
            ("Rates, rent and your grocery bill", "Renter, husleje og din indkøbskurv", 3, 18),
            ("What is your data worth?", "Hvad er dine data værd?", 8, 22),
            ("What a strong krone means for you", "Hvad en stærk krone betyder for dig", 27, 21),
            ("Should you pay off the mortgage early?", "Skal du betale lånet ud før tid?", 51, 19),
            ("Who profits from free apps?", "Hvem tjener på gratis apps?", 320, 24),
        ]),
        Show(title: ("Copper & Clay", "Kobber og ler"), author: "Studio Halvtag", art: "art-clay",
             topics: (["Crafts", "Design"], ["Håndværk", "Design"]), episodes: [
            ("Glazes that go wrong on purpose", "Glasurer, der går galt med vilje", 40, 33),
            ("A potter's wheel from a washing machine", "En drejeskive af en vaskemaskine", 210, 36),
        ]),
        Show(title: ("Field Notes from Nowhere", "Noter fra ingensteds"), author: "Ana Ruiz", art: "art-fieldnotes",
             topics: (["Travel", "Hiking"], ["Rejser", "Vandring"]), episodes: [
            ("Sleeping in a fire lookout", "En nat i et brandtårn", 70, 49),
            ("Lost on purpose in the Faroes", "Faret vild med vilje på Færøerne", 236, 54),
        ]),
        Show(title: ("Half-Time Talk", "Pausesnak"), author: "Klumpfod FC", art: "art-halftime",
             topics: (["Football", "Sport"], ["Fodbold", "Sport"]), episodes: [
            ("The offside rule nobody understands", "Offsidereglen, ingen forstår", 20, 58),
            ("Sunday league, ranked", "Søndagsbold, rangeret", 140, 62),
        ]),
        Show(title: ("Starlight Hour", "Stjernetimen"), author: "Planetariet på Bakken", art: "art-starlight",
             topics: (["Space", "Astronomy"], ["Rummet", "Astronomi"]), episodes: [
            ("What Saturn's rings are made of", "Hvad Saturns ringe er lavet af", 11, 42),
            ("Finding the North Star in a city", "Find Nordstjernen midt i byen", 98, 37),
        ]),
        Show(title: ("The Slow Kitchen", "Det langsomme køkken"), author: "Jonas & Mette", art: "art-kitchen",
             topics: (["Food", "Cooking"], ["Mad", "Madlavning"]), episodes: [
            ("Sourdough for the impatient", "Surdej for utålmodige", 7, 34),
            ("A week of soups", "En uge med suppe", 76, 29),
            ("Why tomatoes taste of nothing", "Hvorfor tomater ikke smager af noget", 150, 31),
        ]),
        Show(title: ("Yesterday's News", "Gårsdagens nyheder"), author: "Historiehuset", art: "art-yesterday",
             topics: (["History", "Media"], ["Historie", "Medier"]), episodes: [
            ("The first newspaper weather map", "Avisens første vejrkort", 33, 46),
            ("1953: the year TV came to Denmark", "1953: året fjernsynet kom til Danmark", 190, 51),
        ]),
        Show(title: ("Head Space", "Hjernerum"), author: "Dr. Sara Krogh", art: "art-mind",
             topics: (["Psychology", "Health"], ["Psykologi", "Sundhed"]), episodes: [
            ("Why we put things off", "Hvorfor vi udskyder ting", 17, 39),
            ("The science of a good nap", "Videnskaben bag en god lur", 122, 27),
        ]),
        Show(title: ("Spines & Stories", "Ryg og roman"), author: "Bogklubben", art: "art-books",
             topics: (["Books", "Literature"], ["Bøger", "Litteratur"]), episodes: [
            ("Ten books to read on a train", "Ti bøger til togturen", 23, 44),
            ("Translating a crime novel", "At oversætte en krimi", 260, 48),
        ]),
        Show(title: ("The Vinyl Hours", "Vinyltimerne"), author: "Radio Rille", art: "art-vinyl",
             topics: (["Music", "Jazz"], ["Musik", "Jazz"]), episodes: [
            ("Jazz records for a rainy Sunday", "Jazzplader til en regnvejrssøndag", 45, 56),
            ("How a record is pressed", "Sådan presses en plade", 168, 40),
        ]),
        Show(title: ("Run Slow", "Løb langsomt"), author: "Peter Bak", art: "art-run",
             topics: (["Running", "Fitness"], ["Løb", "Motion"]), episodes: [
            ("Your first 5 km, slowly", "Dine første 5 km, langsomt", 2, 24),
            ("Running in the dark", "Løb i mørket", 99, 26),
        ]),
        Show(title: ("Why Is the Sky?", "Hvorfor er himlen?"), author: "Lille Lab", art: "art-sky",
             topics: (["Science", "Kids"], ["Videnskab", "Børn"]), episodes: [
            ("Why is the sky blue?", "Hvorfor er himlen blå?", 60, 15),
            ("Where does the rain come from?", "Hvor kommer regnen fra?", 130, 14),
        ]),
        Show(title: ("The Garden Gate", "Havelågen"), author: "Muld & Mos", art: "art-garden",
             topics: (["Gardening", "Nature"], ["Have", "Natur"]), episodes: [
            ("Planting bulbs before the frost", "Løg i jorden før frosten", 26, 35),
            ("A meadow in a window box", "En eng i altankassen", 200, 30),
        ]),
    ]

    /// Episodes already half-heard, so Up Next shows progress: show, episode, fraction.
    static let started: [(Int, Int, Double)] = [(2, 1, 0.4), (1, 0, 0.7), (8, 0, 0.25)]

    /// Topics a single episode has besides its show's, by guid.
    static let extraTopics: [String: (en: [String], da: [String])] = [
        "engine-0": (["Privacy"], ["Privatliv"]),
        "engine-1": (["Privacy"], ["Privatliv"]),
        "engine-4": (["Privacy"], ["Privatliv"]),
        "ledger-1": (["Privacy"], ["Privatliv"]),
        "ledger-4": (["Privacy"], ["Privatliv"]),
        "mind-1": (["Science"], ["Videnskab"]),
    ]

    /// Older episodes heard to the end, so the Topics list has topics you
    /// like from two series each (privacy, nature, science): show, episode.
    static let finished: [(Int, Int)] = [(2, 4), (3, 4), (1, 1), (15, 1), (14, 1), (10, 1)]

    /// An episode's feed keywords: its show's, plus any of its own.
    static func topics(_ show: Show, guid: String) -> [String] {
        let extra = extraTopics[guid]
        return danish ? show.topics.da + (extra?.da ?? []) : show.topics.en + (extra?.en ?? [])
    }

    static func makeModel() -> AppModel {
        let library = try! Library.inMemory()
        let now = Date()
        let audio = Bundle.main.url(forResource: "screenshot-episode", withExtension: "m4a")!
        let tagger = TopicTagger.bestExtractor()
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
                for (finishedShow, finishedEpisode) in finished
                where finishedShow == showIndex && episode.guid == "\(slug)-\(finishedEpisode)" {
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
