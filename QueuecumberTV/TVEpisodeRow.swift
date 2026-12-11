// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage
import SwiftUI

/// An episode in a TV list: artwork, title, show and length. Selecting it
/// plays it and opens the player; a long press opens `actions`.
struct TVEpisodeRow<Actions: View>: View {
    @Environment(AppModel.self) private var model
    @Environment(\.showNowPlaying) private var showNowPlaying
    let episode: Episode
    let source: ListeningSource
    var showsShow = true
    @ViewBuilder var actions: () -> Actions

    var body: some View {
        let isCurrent = model.playback.current?.key == episode.key
        let played = model.isPlayed(episode.key)
        Button {
            if !isCurrent {
                model.play(episode.key, from: source)
            } else if !model.playback.isPlaying {
                model.resume()
            }
            showNowPlaying()
        } label: {
            HStack(spacing: 30) {
                ArtworkView(url: model.artworkURL(for: episode), cornerRadius: 12)
                    .frame(width: 120, height: 120)
                VStack(alignment: .leading, spacing: 6) {
                    Text(episode.title)
                        .lineLimit(2)
                    HStack {
                        if showsShow {
                            Text(model.showTitle(episode.podcastKey))
                        }
                        if let duration = episode.duration {
                            Text(Duration.seconds(duration), format: .units(allowed: [.hours, .minutes], width: .abbreviated))
                        }
                        if played {
                            Image(systemName: "checkmark.circle")
                                .accessibilityLabel("Played")
                        }
                    }
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }
                Spacer()
                if isCurrent {
                    Image(systemName: model.playback.isPlaying ? "speaker.wave.2.fill" : "pause.fill")
                        .accessibilityLabel(model.playback.isPlaying ? "Playing" : "Paused")
                }
            }
        }
        .accessibilityIdentifier("episode-\(episode.guid)")
        .contextMenu {
            Button("Play", systemImage: "play") {
                model.play(episode.key, from: source)
                showNowPlaying()
            }
            actions()
            if played {
                Button("Mark as Unplayed", systemImage: "circle") { model.markPlayed(episode.key, false) }
            } else {
                Button("Mark as Played", systemImage: "checkmark.circle") { model.markPlayed(episode.key, true) }
            }
        }
    }
}

/// Queue actions for an episode outside Up Next.
struct TVQueueActions: View {
    @Environment(AppModel.self) private var model
    @Environment(\.showNowPlaying) private var showNowPlaying
    let episode: Episode

    var body: some View {
        Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") {
            model.addToQueue(episode.key, .next)
        }
        Button("Play Last", systemImage: "text.line.last.and.arrowtriangle.forward") {
            model.addToQueue(episode.key, .last)
        }
    }
}
