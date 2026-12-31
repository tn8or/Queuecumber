// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import os
import Queue
import Refresh
import Storage
import Topics
import UIKit

/// Episode topics and the Topics and Suggestions lists beside Up Next
/// (see "Episode topics" in ARCHITECTURE.md). Topics are found on this
/// device, while the app is open or the device charges, from text the feeds
/// already gave.
extension AppModel {
    /// Episodes tagged per run of the tagger, between list updates.
    private static let taggingBatch = 40
    /// At most this many batches each time the app comes to the front.
    private static let taggingBatches = 10

    private static let topicsLog = Logger(subsystem: "dk.queuecumber.app", category: "topics")

    /// Finds topics for episodes that have none yet (or whose show notes
    /// changed), in batches, while the app is in front. In the background it
    /// takes `whileCharging`: no churning through text while the phone is in
    /// a pocket.
    func tagTopics(whileCharging: Bool = false) {
        guard topicTagging == nil, whileCharging || UIApplication.shared.applicationState == .active else { return }
        let library = library
        let tagger = TopicTagger(library: library)
        if !tagger.usesModel, let reason = TopicModel.current.reason {
            Self.topicsLog.info("Apple Intelligence not used: \(reason, privacy: .public)")
        }
        let batch = Self.taggingBatch, batches = Self.taggingBatches
        topicTagging = Task { [weak self] in
            let start = await Task.detached(priority: .utility) { try? tagger.progress() }.value
            self?.topicProgress = start
            for _ in 0..<batches {
                // Off the main thread: the model takes a moment per episode.
                // A detached task doesn't inherit cancellation, so pass it on.
                let work = Task.detached(priority: .utility) {
                    let tagged = (try? await tagger.run(limit: batch)) ?? 0
                    let progress = try? tagger.progress()
                    // What recurs is known, and synced, without waiting for the rest.
                    if progress?.playedAreTagged == true { try? library.updateConfirmedTopics() }
                    return (tagged, progress)
                }
                let (tagged, progress) = await withTaskCancellationHandler {
                    await work.value
                } onCancel: {
                    work.cancel()
                }
                self?.topicProgress = progress
                if let progress, progress.tagged < progress.total, case let .waiting(reason) = TaggingPace.current {
                    self?.topicWait = reason
                } else {
                    self?.topicWait = nil
                }
                guard let self, !Task.isCancelled else { break }
                if tagged > 0 { self.reloadLists() }
                if tagged < batch { break }
            }
            // Only now, so a new run never overlaps one that's still saving.
            let cancelled = Task.isCancelled
            guard let self else { return }
            self.topicTagging = nil
            if self.retagRequested {
                self.retagRequested = false
                self.forgetTopics()
            }
            // Cancelled for going to the background or a retag: start again
            // if the app is (back) in front (tagTopics checks that). A run
            // that simply finished doesn't restart.
            if cancelled { self.tagTopics() }
        }
    }

    /// Stops tagging, as the app leaves the front. The run ends after the
    /// episode it's on.
    func stopTaggingTopics() {
        topicTagging?.cancel()
    }

    /// One run of the tagger while iOS lets the app work in the background
    /// (`BackgroundTopics`), then a sync, so other devices get what it
    /// confirmed. Returns whether every episode has its topics.
    func tagTopicsInBackground() async -> Bool {
        tagTopics(whileCharging: true)
        await withTaskCancellationHandler {
            await topicTagging?.value
        } onCancel: {
            Task { @MainActor in self.stopTaggingTopics() }
        }
        guard !Task.isCancelled else { return false }
        await syncNow(restoringPlayer: false)
        return topicsAreFound
    }

    /// Whether every episode had its topics when the tagger last ran.
    var topicsAreFound: Bool {
        guard let progress = topicProgress else { return false }
        return progress.tagged >= progress.total
    }

    /// Forgets every episode's topics and finds them again, once a run in
    /// progress has stopped (so it can't save stale topics afterwards).
    func retagTopics() {
        if let running = topicTagging {
            // The run clears the topics as it ends, then starts over.
            retagRequested = true
            running.cancel()
        } else {
            forgetTopics()
            tagTopics()
        }
    }

    private func forgetTopics() {
        try? library.deleteAllTopics()
        reloadLists()
    }

    /// Rebuilds the Topics and Suggestions lists off the main thread, a
    /// moment after the last change, so a burst of changes (play, pause,
    /// a refresh) costs one rebuild. Nothing is stored.
    func reloadLists() {
        listsReload?.cancel()
        let library = library
        listsReload = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            let lists = await Task.detached(priority: .userInitiated) {
                try? QueueMaintainer().lists(library: library)
            }.value
            guard let self, !Task.isCancelled else { return }
            self.topicPicks = lists?.topics ?? []
            self.suggestionPicks = lists?.suggestions ?? []
            self.revision += 1
        }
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

    /// Whether Settings says Apple Intelligence is on its way.
    var topicModelIsOnItsWay: Bool {
        TopicModel.current.model.saysOnItsWay(foundWithModel: TopicTagger(library: library).usesModel)
    }

    /// Topics of episodes you've played, most recently heard first, then
    /// those only your other devices know, for the Profile tab.
    func heardTopics() -> [HeardTopic] {
        _ = revision
        return (try? library.heardTopics()) ?? []
    }

    /// Episodes of your shows about a topic (or with it in their title),
    /// newest first. Searches only this device.
    func episodes(matchingTopic topic: String) -> [Episode] {
        _ = revision
        return (try? library.episodes(matchingTopic: topic)) ?? []
    }

    /// How many episodes have been through the tagger, for Settings:
    /// "312 of 1197" until it's all of them.
    var topicProgressText: String {
        guard let progress = topicProgress else { return "–" }
        return progress.tagged < progress.total
            ? String(localized: "\(progress.tagged) of \(progress.total)")
            : "\(progress.total)"
    }
}

/// An entry of the Topics or Suggestions list, with its episode.
struct ListRow: Identifiable {
    let episode: Episode
    let pick: ListPick
    var id: String { episode.key }
}
