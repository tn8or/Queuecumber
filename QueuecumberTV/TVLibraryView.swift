// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage
import SwiftUI

/// The shows you follow, as a grid of artwork. Select one for its episodes.
struct TVLibraryView: View {
    @Environment(AppModel.self) private var model

    private let columns = [GridItem(.adaptive(minimum: 300, maximum: 360), spacing: 60)]

    var body: some View {
        let shows = model.subscriptions()
        ScrollView {
            LazyVGrid(columns: columns, spacing: 60) {
                ForEach(shows, id: \.key) { show in
                    NavigationLink(value: show.key) {
                        VStack(alignment: .leading) {
                            ArtworkView(url: show.artworkURL, cornerRadius: 12)
                            Text(show.title)
                                .font(.caption)
                                .lineLimit(2)
                                .padding(.horizontal, 12)
                                .padding(.bottom, 12)
                        }
                    }
                    .buttonStyle(.card)
                }
            }
            .padding(60)
        }
        .overlay {
            if shows.isEmpty {
                ContentUnavailableView(
                    "No series yet",
                    systemImage: "square.stack",
                    description: Text("Search for a series, or turn on iCloud sync to bring your series from your iPhone.")
                )
            }
        }
        .navigationTitle("Library")
        .navigationDestination(for: String.self) { key in
            TVShowView(podcastKey: key)
        }
    }
}

/// A show's page: its episodes, its speed, and unsubscribing.
struct TVShowView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let podcastKey: String
    @State private var confirmingUnsubscribe = false

    var body: some View {
        let show = model.podcast(podcastKey)
        let episodes = model.episodes(of: podcastKey)
        List {
            Section {
                HStack(alignment: .top, spacing: 40) {
                    ArtworkView(url: show?.artworkURL, cornerRadius: 16)
                        .frame(width: 300, height: 300)
                    VStack(alignment: .leading, spacing: 20) {
                        Text(show?.title ?? "")
                            .font(.title2)
                        if let author = show?.author {
                            Text(author).foregroundStyle(.secondary)
                        }
                        HStack(spacing: 30) {
                            Menu {
                                ForEach(PlaybackSpeeds.all, id: \.self) { speed in
                                    Button {
                                        model.setSpeed(speed, for: podcastKey)
                                    } label: {
                                        if speed == show?.playbackSpeed {
                                            Label(Self.speedText(speed), systemImage: "checkmark")
                                        } else {
                                            Text(Self.speedText(speed))
                                        }
                                    }
                                }
                            } label: {
                                Label("Speed \(Self.speedText(show?.playbackSpeed ?? 1))", systemImage: "gauge.with.dots.needle.50percent")
                            }
                            Button("Unsubscribe", systemImage: "minus.circle", role: .destructive) {
                                confirmingUnsubscribe = true
                            }
                        }
                    }
                }
            }
            .listRowBackground(Color.clear)

            Section("Episodes") {
                ForEach(episodes, id: \.key) { episode in
                    TVEpisodeRow(episode: episode, source: .show, showsShow: false) {
                        TVQueueActions(episode: episode)
                    }
                }
            }
        }
        .confirmationDialog(
            "Unsubscribe from \(show?.title ?? "")?",
            isPresented: $confirmingUnsubscribe,
            titleVisibility: .visible
        ) {
            Button("Unsubscribe", role: .destructive) {
                model.unsubscribe(podcastKey)
                dismiss()
            }
        }
    }

    static func speedText(_ speed: Double) -> String {
        speed.formatted(.number.precision(.fractionLength(0...2))) + "×"
    }
}
