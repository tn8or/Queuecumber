// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// The TV app's tabs: Up Next, Latest, Library, Search and Profile
/// (topics you've heard, and the settings).
/// Bigger jobs (imports, feed addresses) are done on the phone and arrive
/// through iCloud.
struct TVRootView: View {
    @Environment(AppModel.self) private var model
    @State private var showingPlayer = false

    var body: some View {
        @Bindable var model = model
        TabView {
            Tab("Up Next", systemImage: "list.bullet") {
                NavigationStack { TVUpNextView() }
            }
            Tab("Latest", systemImage: "clock") {
                NavigationStack { TVLatestView() }
            }
            Tab("Library", systemImage: "square.stack") {
                NavigationStack { TVLibraryView() }
            }
            Tab("Search", systemImage: "magnifyingglass") {
                NavigationStack { TVSearchView() }
            }
            Tab("Profile", systemImage: "person.crop.circle") {
                NavigationStack { TVProfileView() }
            }
        }
        .environment(\.showNowPlaying) { showingPlayer = true }
        .fullScreenCover(isPresented: $showingPlayer) {
            TVNowPlayingView()
                .environment(model)
        }
        .alert(
            "Something went wrong",
            isPresented: Binding(get: { model.problem != nil }, set: { if !$0 { model.problem = nil } })
        ) {
            Button("OK") { model.problem = nil }
        } message: {
            Text(model.problem ?? "")
        }
    }
}
