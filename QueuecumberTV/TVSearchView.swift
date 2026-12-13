// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Search
import Storage
import SwiftUI

/// Finds a show to add. As on the phone, a search is sent only when the
/// user submits it, and only the search words go to the chosen provider.
struct TVSearchView: View {
    @Environment(AppModel.self) private var model
    /// Words to search for at once (a topic from the Profile tab).
    var initialQuery: String?
    @State private var startedInitialQuery = false
    @State private var query = ""
    @State private var results: [SearchResult]?
    @State private var searching = false
    @State private var message: String?
    @State private var searchTask: Task<Void, Never>?
    @State private var subscribing: Set<String> = []

    var body: some View {
        let subscribed = Set(model.subscriptions().map(\.key))
        List {
            Section {
                TextField("Search for series", text: $query)
                    .onSubmit(runSearch)
            } footer: {
                Text("Only your search words are sent, to \(model.searchProvider.name). You can change where on the Profile tab.")
            }
            Section {
                if searching {
                    ProgressView()
                } else if let message {
                    Text(message).foregroundStyle(.secondary)
                } else if results?.isEmpty == true {
                    Text("No series found.").foregroundStyle(.secondary)
                }
                if !searching {
                    ForEach(results ?? []) { found in
                        row(found, subscribed: subscribed.contains(Self.podcastKey(of: found)))
                    }
                }
            }
        }
        .navigationTitle("Search")
        .task {
            guard let initialQuery, !startedInitialQuery else { return }
            startedInitialQuery = true
            query = initialQuery
            runSearch()
        }
    }

    private func row(_ found: SearchResult, subscribed: Bool) -> some View {
        Button {
            if !subscribed { subscribe(found) }
        } label: {
            HStack(spacing: 30) {
                ArtworkView(url: found.artworkURL, cornerRadius: 12)
                    .frame(width: 120, height: 120)
                VStack(alignment: .leading) {
                    Text(found.title)
                    if let author = found.author {
                        Text(author).font(.caption).foregroundStyle(.secondary)
                    }
                }
                Spacer()
                if subscribed {
                    Label("Subscribed", systemImage: "checkmark.circle.fill")
                } else if subscribing.contains(found.id) {
                    ProgressView()
                } else {
                    Label("Subscribe", systemImage: "plus.circle")
                }
            }
        }
    }

    /// The key the show would get in the library, to tell if it's already there.
    private static func podcastKey(of found: SearchResult) -> String {
        guard let url = try? FeedURL.normalise(found.feedURL.absoluteString) else { return "" }
        return Keys.podcastKey(feedURL: url)
    }

    private func runSearch() {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return }
        let provider = model.searchProvider
        searchTask?.cancel()
        guard model.search.supports(provider) else {
            results = nil
            searching = false
            message = String(localized: "Searching \(provider.name) isn't available in this build. Choose another provider on the Profile tab.")
            return
        }
        message = nil
        searching = true
        searchTask = Task {
            do {
                let found = try await model.search.search(term, with: provider)
                guard !Task.isCancelled else { return }
                results = found
            } catch {
                guard !Task.isCancelled else { return }
                results = nil
                message = String(localized: "Couldn't search \(provider.name) right now. Try again in a moment.")
            }
            searching = false
        }
    }

    private func subscribe(_ found: SearchResult) {
        subscribing.insert(found.id)
        Task {
            model.problem = nil
            _ = await model.subscribe(to: found.feedURL.absoluteString)
            subscribing.remove(found.id)
        }
    }
}
