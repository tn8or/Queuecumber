// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// Up Next on the TV. Select an episode to play it; long press to skip it
/// or hear less of its show.
struct TVUpNextView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        List {
            ForEach(model.queue, id: \.key) { episode in
                TVEpisodeRow(episode: episode, source: .upNext) {
                    Button("Skip This Episode", systemImage: "forward") { model.skipEpisode(episode.key) }
                    Button("Less From This Show", systemImage: "hand.thumbsdown") {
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
                    description: Text("Turn on iCloud sync in Settings to bring your shows from your iPhone, or search for a show to add.")
                )
            }
        }
        .navigationTitle("Up Next")
    }
}
