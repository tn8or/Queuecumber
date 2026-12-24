// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Search
import SwiftUI

/// The app's top-level tabs.
enum RootTab: String, CaseIterable, Identifiable {
    case upNext
    case latest
    case library
    case profile

    var id: String { rawValue }

    var title: LocalizedStringKey {
        switch self {
        case .upNext: "Up Next"
        case .latest: "Latest"
        case .library: "Library"
        case .profile: "Profile"
        }
    }

    var systemImage: String {
        switch self {
        case .upNext: "list.bullet"
        case .latest: "clock"
        case .library: "square.stack"
        case .profile: "person.crop.circle"
        }
    }
}

struct RootView: View {
    @State private var selection: RootTab = .upNext
    @State private var shortcutImport = ShortcutImport.shared
    /// A series someone shared, opened from its queuecumber.dk/share link.
    @State private var opened: SearchResult?

    /// Shows handed over by the Apple Podcasts Shortcut, unless an open
    /// Add Shows sheet takes them.
    private var pendingImport: PendingImport? {
        guard shortcutImport.openAddSheets == 0 else { return nil }
        return shortcutImport.pending.map(PendingImport.init)
    }

    var body: some View {
        _ = pendingImport // Read here, so the sheet follows changes.
        return TabView(selection: $selection) {
            ForEach(RootTab.allCases) { tab in
                Tab(tab.title, systemImage: tab.systemImage, value: tab) {
                    NavigationStack {
                        switch tab {
                        case .upNext:
                            UpNextView()
                        case .latest:
                            LatestView()
                        case .library:
                            LibraryView()
                        case .profile:
                            ProfileView()
                        }
                    }
                }
            }
        }
        .tabViewBottomAccessory {
            MiniPlayer()
        }
        .sheet(item: Binding(
            get: { pendingImport },
            set: { if $0 == nil { shortcutImport.pending = nil } }
        )) { pending in
            AddShowView(initialImport: pending.addresses)
        }
        // A share page link (queuecumber.dk/share/#…) opens here when the
        // app is installed: the series, ready to follow.
        .onOpenURL { url in
            guard let shared = ShareLinks.shared(from: url) else { return }
            opened = SearchResult(title: shared.title, feedURL: shared.feed)
        }
        .sheet(item: $opened) { found in
            SearchResultView(result: found)
        }
        .asksForReview()
    }
}

private struct PendingImport: Identifiable {
    var addresses: [String]
    var id: [String] { addresses }
}

#Preview {
    RootView()
        .environment(UITestSeed.makeModel())
}
