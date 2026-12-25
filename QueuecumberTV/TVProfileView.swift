// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage
import SwiftUI

/// The TV's Profile tab: topics of episodes you've played, then the
/// settings. As on the phone, both stay on this device.
struct TVProfileView: View {
    @Environment(AppModel.self) private var model

    /// Topics of several episodes shown on the TV; the rest are a scroll too far with a remote.
    static let shownTopics = 12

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
                    NavigationLink {
                        TVTopicView(topic: topic.topic)
                    } label: {
                        // tvOS has no list badges: the count goes at the end.
                        HStack {
                            Text(topic.topic)
                            Spacer()
                            if topic.episodeCount > 0 {
                                Text(topic.episodeCount, format: .number)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            } header: {
                Text("Your Topics")
            } footer: {
                Text("Found on this device from what you've played. Tap one to find episodes and series about it.")
            }

            TVSettingsSections()
        }
        .navigationTitle("Profile")
    }
}

/// One topic: your shows' episodes about it, and a search for shows.
private struct TVTopicView: View {
    @Environment(AppModel.self) private var model
    let topic: String

    var body: some View {
        let episodes = model.episodes(matchingTopic: topic)
        List {
            Section {
                NavigationLink {
                    TVSearchView(initialQuery: topic)
                } label: {
                    Label("Search for Series About “\(topic)”", systemImage: "magnifyingglass")
                }
            } footer: {
                Text("Sends “\(topic)” to \(model.searchProvider.name), and nothing else.")
            }
            Section("Episodes of Your Series") {
                if episodes.isEmpty {
                    Text("None of your series' episodes are about this.")
                        .foregroundStyle(.secondary)
                }
                ForEach(episodes, id: \.key) { episode in
                    TVEpisodeRow(episode: episode, source: .latest) {
                        TVQueueActions(episode: episode)
                    }
                }
            }
        }
        .navigationTitle(topic)
    }
}
