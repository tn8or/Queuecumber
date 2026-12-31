// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AppIntents
import MediaIntents
import Playback
import Storage

// The new Siri's (iOS 27, with Apple Intelligence) way of finding and playing
// audio. It understands the request itself, asks `VoiceItemQuery` what fits,
// and plays the answer with `PlayAudioIntent`. Other iPhones, and countries
// and languages without the new Siri, use `PlayMediaHandler`. Which episode
// is played is the same either way (`VoiceRequest`), and asking for the
// episode that's already playing does nothing, so a request that came both
// ways would still play once.

/// What Siri can be given to play: a series when one was named, else the
/// first episode in Up Next.
@available(iOS 27.0, *)
@UnionValue
enum VoiceItem {
    case podcastShow(PodcastShowEntity)
    case podcastEpisode(PodcastEpisodeEntity)
}

@available(iOS 27.0, *)
struct VoiceItemQuery: IntentValueQuery {
    @MainActor
    func values(for search: AudioSearch) async throws -> [VoiceItem] {
        guard let model = await AppModel.whenReady() else { return [] }
        return model.itemsForVoice(search.criteria)
    }
}

@available(iOS 27.0, *)
@AppIntent(schema: .audio.playAudio)
struct PlayAudioIntent: AudioPlaybackIntent {
    var audioEntity: VoiceItem
    /// Shuffle and repeat, which Up Next doesn't have.
    var playbackAttributes: Set<VoicePlaybackAttributes>
    /// Never made: episodes start fast enough without.
    var warmupAudioQueueResult: VoiceWarmupResult?
    var queueLocation: VoiceQueueLocation?

    @MainActor
    func perform() async throws -> some IntentResult {
        guard let model = await AppModel.whenReady(),
              model.playByVoice(audioEntity, at: queueLocation)
        else { throw PlayAudioError.cannotPlay }
        return .result()
    }
}

enum PlayAudioError: Error, CustomLocalizedStringResourceConvertible {
    case cannotPlay

    var localizedStringResource: LocalizedStringResource {
        "Couldn't play the episode."
    }
}

@available(iOS 27.0, *)
extension AppModel {
    func itemsForVoice(_ criteria: AudioSearch.Criteria) -> [VoiceItem] {
        let query: String?
        switch criteria {
        case .searchQuery(let said): query = said
        case .unspecified: query = nil
        // Addresses of audio elsewhere: the app plays the user's own series.
        case .url: return []
        @unknown default: return []
        }
        guard let episode = episodeForVoice(query) else { return [] }
        if case .series(let key)? = try? library.voiceRequest(query) {
            return [.podcastShow(PodcastShowEntity(key: key, title: showTitle(key)))]
        }
        return [.podcastEpisode(PodcastEpisodeEntity(episode, show: showTitle(episode.podcastKey)))]
    }

    /// Plays what Siri picked, or puts it in Up Next if it was asked to.
    /// - Returns: whether it plays, or was added.
    func playByVoice(_ item: VoiceItem, at location: VoiceQueueLocation?) -> Bool {
        let key: String? = switch item {
        case .podcastShow(let show): try? library.episode(for: .series(show.id))
        case .podcastEpisode(let episode): episode.id
        }
        guard let key else { return false }
        switch location {
        case .next: addToQueue(key, .next)
        case .tail: addToQueue(key, .last)
        case nil: return playByVoice(key)
        }
        return true
    }
}

// MARK: Apple's schemas

/// One of the user's series. Siri gets its title only.
@available(iOS 27.0, *)
@AppEntity(schema: .audio.podcastShow)
struct PodcastShowEntity {
    static let defaultQuery = PodcastShowEntityQuery()

    let id: String
    var title: String
    var showDescription: String?

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(title)")
    }

    init(key: String, title: String) {
        id = key
        self.title = title
        showDescription = nil
    }

    struct PodcastShowEntityQuery: EntityStringQuery {
        @MainActor
        func entities(for identifiers: [PodcastShowEntity.ID]) async throws -> [PodcastShowEntity] {
            guard let model = await AppModel.whenReady() else { return [] }
            return identifiers.compactMap { model.podcast($0) }.map { PodcastShowEntity(key: $0.key, title: $0.title) }
        }

        @MainActor
        func entities(matching string: String) async throws -> [PodcastShowEntity] {
            guard let model = await AppModel.whenReady() else { return [] }
            return model.itemsForVoice(.searchQuery(string)).compactMap {
                if case .podcastShow(let show) = $0 { show } else { nil }
            }
        }

        /// The series to choose from in Shortcuts.
        @MainActor
        func suggestedEntities() async throws -> [PodcastShowEntity] {
            guard let model = await AppModel.whenReady() else { return [] }
            return model.subscriptions().map { PodcastShowEntity(key: $0.key, title: $0.title) }
        }
    }
}

/// An episode. Siri gets its title and its series' title only.
@available(iOS 27.0, *)
@AppEntity(schema: .audio.podcastEpisode)
struct PodcastEpisodeEntity {
    static let defaultQuery = PodcastEpisodeEntityQuery()

    let id: String
    var title: String
    var showName: String?
    var show: PodcastShowEntity?
    var releaseDate: Date?
    var duration: Double?

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(title)", subtitle: "\(showName ?? "")")
    }

    init(_ episode: Episode, show: String) {
        id = episode.key
        title = episode.title
        showName = show
        self.show = PodcastShowEntity(key: episode.podcastKey, title: show)
        releaseDate = nil
        duration = nil
    }

    struct PodcastEpisodeEntityQuery: EntityStringQuery {
        @MainActor
        func entities(for identifiers: [PodcastEpisodeEntity.ID]) async throws -> [PodcastEpisodeEntity] {
            guard let model = await AppModel.whenReady() else { return [] }
            return identifiers.compactMap { (try? model.library.episode($0)) ?? nil }
                .map { PodcastEpisodeEntity($0, show: model.showTitle($0.podcastKey)) }
        }

        /// The episode that would play: the first in Up Next, or the one of
        /// the series that was named.
        @MainActor
        func entities(matching string: String) async throws -> [PodcastEpisodeEntity] {
            guard let model = await AppModel.whenReady(), let episode = model.episodeForVoice(string) else { return [] }
            return [PodcastEpisodeEntity(episode, show: model.showTitle(episode.podcastKey))]
        }
    }
}

@available(iOS 27.0, *)
@AppEnum(schema: .audio.playbackAttributes)
enum VoicePlaybackAttributes: String {
    case shuffle
    case `repeat`

    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .shuffle: "Shuffle",
        .repeat: "Repeat",
    ]
}

@available(iOS 27.0, *)
@AppEnum(schema: .audio.queueInsertionLocation)
enum VoiceQueueLocation: String {
    case next
    case tail

    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .next: "Play Next",
        .tail: "Play Last",
    ]
}

/// Part of the schema; the app never makes one.
@available(iOS 27.0, *)
@AppEntity(schema: .audio.warmupAudioQueueResult)
struct VoiceWarmupResult {
    static let defaultQuery = VoiceWarmupResultQuery()

    let id: String

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(id)")
    }

    /// The schema requires a search by name, though there's nothing to find.
    struct VoiceWarmupResultQuery: EntityStringQuery {
        func entities(for identifiers: [VoiceWarmupResult.ID]) async throws -> [VoiceWarmupResult] { [] }
        func entities(matching string: String) async throws -> [VoiceWarmupResult] { [] }
    }
}
