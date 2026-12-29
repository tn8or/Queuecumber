// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage
import SwiftUI

/// The Profile tab: the topics of episodes you've played, to find more
/// about them, and every setting. Both stay on this device.
struct ProfileView: View {
    @Environment(AppModel.self) private var model
    @AppStorage(AccentChoice.storageKey) private var accent = AccentChoice.cucumber

    /// Topics shown before "All Topics".
    static let shownTopics = 8

    var body: some View {
        let heard = model.heardTopics()
        let confirmed = heard.filter(\.isConfirmed)
        Form {
            Section {
                if heard.isEmpty {
                    Text("Topics of the episodes you play show up here.")
                        .foregroundStyle(.secondary)
                } else if confirmed.isEmpty {
                    Text("Topics that come up in at least two episodes you've played show up here.")
                        .foregroundStyle(.secondary)
                }
                ForEach(confirmed.prefix(Self.shownTopics), id: \.self) { topic in
                    HeardTopicLink(heard: topic)
                }
                if heard.count > min(confirmed.count, Self.shownTopics) {
                    NavigationLink {
                        AllTopicsView()
                    } label: {
                        LabeledContent("All Topics", value: heard.count, format: .number)
                    }
                    .accessibilityIdentifier("profile.allTopics")
                }
            } header: {
                Text("Your Topics")
            } footer: {
                Text("Found on this device from what you've played. Tap one to find episodes and series about it.")
            }

            SettingsSections()
        }
        .tint(accent.color)
        .navigationTitle("Profile")
    }
}

/// Every topic you've heard: those of several episodes, then those only one
/// episode had, each most recent first.
private struct AllTopicsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let heard = model.heardTopics()
        let confirmed = heard.filter(\.isConfirmed)
        let once = heard.filter { !$0.isConfirmed }
        List {
            if !confirmed.isEmpty {
                Section("In Several Episodes") {
                    ForEach(confirmed, id: \.self) { HeardTopicLink(heard: $0) }
                }
            }
            if !once.isEmpty {
                Section("In One Episode") {
                    ForEach(once, id: \.self) { HeardTopicLink(heard: $0) }
                }
            }
        }
        .navigationTitle("Your Topics")
    }
}

/// A heard topic, with how often and when; opens what's about it.
private struct HeardTopicLink: View {
    let heard: HeardTopic

    var body: some View {
        NavigationLink {
            TopicView(topic: heard.topic)
        } label: {
            // Not a badge: that showed to the right of the chevron.
            LabeledContent {
                // How many episodes you've played with it.
                if heard.episodeCount > 0 { Text(heard.episodeCount, format: .number) }
            } label: {
                Text(heard.topic)
                Text(heard.lastHeard.map(Self.lastHeard) ?? String(localized: "From your other devices"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .accessibilityIdentifier("topic-\(heard.topic)")
    }

    static func lastHeard(_ date: Date) -> String {
        let ago = RelativeDateTimeFormatter().localizedString(for: date, relativeTo: Date())
        return String(localized: "Last heard \(ago)")
    }
}

/// One topic: the episodes of your shows about it, found on this device,
/// and a search for shows about it, sent only when you tap it.
struct TopicView: View {
    @Environment(AppModel.self) private var model
    let topic: String
    @State private var searchingShows = false

    var body: some View {
        let episodes = model.episodes(matchingTopic: topic)
        let downloads = model.downloadStates(episodes)
        let topics = model.topics(for: episodes)
        List {
            Section {
                Button {
                    searchingShows = true
                } label: {
                    Label("Search for Series About “\(topic)”", systemImage: "magnifyingglass")
                }
                .accessibilityIdentifier("topic.searchShows")
            } footer: {
                Text("Sends “\(topic)” to \(model.searchProvider.name), and nothing else.")
            }

            Section("Episodes of Your Series") {
                if episodes.isEmpty {
                    Text("None of your series' episodes are about this.")
                        .foregroundStyle(.secondary)
                }
                ForEach(episodes, id: \.key) { episode in
                    let download = downloads[episode.key]?.state
                    let played = model.isPlayed(episode.key)
                    Button {
                        // Like the Topics list: picking it over the queue.
                        model.play(episode.key, from: .latest)
                    } label: {
                        EpisodeRow(
                            episode: episode,
                            show: model.showTitle(episode.podcastKey),
                            artwork: model.artworkURL(for: episode),
                            isCurrent: model.playback.current?.key == episode.key,
                            download: download,
                            waitingForWiFi: model.waitsForWiFi(downloads[episode.key]),
                            played: played,
                            topics: topics[episode.key] ?? []
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("topicEpisode-\(episode.guid)")
                    .episodeActions(episode, download: download, played: played, source: .latest)
                }
            }
        }
        .navigationTitle(topic)
        .sheet(isPresented: $searchingShows) { AddShowView(initialSearch: topic) }
    }
}
