// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// Up Next on the TV. Select an episode to play it; long press to skip it
/// or hear less of its show.
struct TVUpNextView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.showNowPlaying) private var showNowPlaying

    var body: some View {
        List {
            if let current = model.playback.current, !model.queue.contains(where: { $0.key == current.key }) {
                Section("Now Playing") {
                    Button {
                        showNowPlaying()
                    } label: {
                        Label(current.title, systemImage: model.playback.isPlaying ? "speaker.wave.2.fill" : "pause.fill")
                    }
                }
            }
            ForEach(model.queue, id: \.key) { episode in
                TVEpisodeRow(episode: episode, source: .upNext) {
                    Button("Skip This Episode", systemImage: "forward") { model.skipEpisode(episode.key) }
                    Button("Less From This Series", systemImage: "hand.thumbsdown") {
                        model.removeFromQueue(episode.key)
                    }
                }
            }
        }
        .overlay {
            if model.queue.isEmpty {
                ContentUnavailableView(
                    "Nothing in Up Next",
                    systemImage: "list.bullet",
                    description: Text("Turn on iCloud sync on the Profile tab to bring your series from your iPhone, or search for a series to add.")
                )
            }
        }
        .navigationTitle("Up Next")
    }
}
