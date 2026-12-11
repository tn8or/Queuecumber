// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Queue
import Refresh
import Storage
import Topics
import UIKit

/// Episode topics and the Topics and Suggestions lists beside Up Next
/// (see "Episode topics" in ARCHITECTURE.md). Topics are found on this
/// device, only while the app is open, from text the feeds already gave.
extension AppModel {
    /// Episodes tagged per run of the tagger, between list updates.
    private static let taggingBatch = 40
    /// At most this many batches each time the app comes to the front.
    private static let taggingBatches = 10

    /// Finds topics for episodes that have none yet (or whose show notes
    /// changed), in batches, while the app is in front. Does nothing in the
    /// background: no churning through text while the phone is in a pocket.
    func tagTopics() {
        guard topicTagging == nil, UIApplication.shared.applicationState == .active else { return }
        let tagger = TopicTagger(library: library)
        let batch = Self.taggingBatch, batches = Self.taggingBatches
        topicTagging = Task { [weak self] in
            for _ in 0..<batches {
                // Off the main thread: the model takes a moment per episode.
                let tagged = await Task.detached(priority: .utility) {
                    (try? await tagger.run(limit: batch)) ?? 0
                }.value
                guard let self, !Task.isCancelled else { return }
                if tagged > 0 { self.reloadLists() }
                if tagged < batch { break }
            }
            self?.topicTagging = nil
        }
    }

    /// Stops tagging, as the app leaves the front.
    func stopTaggingTopics() {
        topicTagging?.cancel()
        topicTagging = nil
    }

    /// Forgets every episode's topics and finds them again.
    func retagTopics() {
        stopTaggingTopics()
        try? library.deleteAllTopics()
        reloadLists()
        tagTopics()
    }

    /// Rebuilds the Topics and Suggestions lists. Cheap; nothing is stored.
    func reloadLists() {
        revision += 1
        let lists = try? QueueMaintainer().lists(library: library)
        topicPicks = lists?.topics ?? []
        suggestionPicks = lists?.suggestions ?? []
    }

    /// Picks of one list with their episodes, in order.
    func rows(for picks: [ListPick]) -> [ListRow] {
        _ = revision
        let episodes = (try? library.episodes(keys: picks.map(\.episodeKey))) ?? []
        let byKey = Dictionary(episodes.map { ($0.key, $0) }, uniquingKeysWith: { first, _ in first })
        return picks.compactMap { pick in byKey[pick.episodeKey].map { ListRow(episode: $0, pick: pick) } }
    }

    /// Each episode's topics, for the line under it.
    func topics(for episodes: [Episode]) -> [String: [String]] {
        _ = revision
        return ((try? library.episodeTopics(keys: episodes.map(\.key))) ?? [:]).mapValues(\.topics)
    }

    /// How topics are found on this device, for Settings.
    var topicsMethod: String {
        TopicTagger(library: library).usesModel
            ? String(localized: "Apple Intelligence")
            : String(localized: "Language analysis")
    }

    /// How many episodes have topics, for Settings.
    func taggedEpisodeCount() -> Int {
        _ = revision
        return (try? library.allEpisodeTopics().count) ?? 0
    }
}

/// An entry of the Topics or Suggestions list, with its episode.
struct ListRow: Identifiable {
    let episode: Episode
    let pick: ListPick
    var id: String { episode.key }
}
