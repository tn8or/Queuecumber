// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// New episodes from every show, newest first.
struct TVLatestView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let episodes = model.latestEpisodes()
        List {
            ForEach(episodes, id: \.key) { episode in
                TVEpisodeRow(episode: episode, source: .latest) {
                    TVQueueActions(episode: episode)
                }
            }
        }
        .overlay {
            if episodes.isEmpty {
                ContentUnavailableView(
                    "No episodes yet",
                    systemImage: "clock",
                    description: Text("New episodes from your series show up here.")
                )
            }
        }
        .navigationTitle("Latest")
    }
}
