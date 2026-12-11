// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage
import SwiftUI

/// A first, plain screen: what's playing and Up Next. The real TV screens
/// (Up Next, Latest, Library, search) and Now Playing come later.
struct TVRootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        NavigationStack {
            List {
                if let current = model.playback.current {
                    Section("Now Playing") {
                        Button {
                            model.togglePlayPause()
                        } label: {
                            Label {
                                episodeLabel(current)
                            } icon: {
                                Image(systemName: model.playback.isPlaying ? "pause.fill" : "play.fill")
                            }
                        }
                    }
                }
                Section("Up Next") {
                    if model.queue.isEmpty {
                        Text("Nothing in Up Next yet.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(model.queue, id: \.key) { episode in
                        Button {
                            model.play(episode.key, from: .upNext)
                        } label: {
                            episodeLabel(episode)
                        }
                    }
                }
            }
            .navigationTitle("Queuecumber")
        }
    }

    private func episodeLabel(_ episode: Episode) -> some View {
        VStack(alignment: .leading) {
            Text(episode.title)
            Text(model.showTitle(episode.podcastKey))
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }
}
