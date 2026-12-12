// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Search
import SwiftUI

/// A series found by search, shown before subscribing: its artwork,
/// description and newest episodes, read from its own feed, with a
/// Subscribe button.
///
/// The feed and artwork are fetched only when the user opens this, from the
/// publisher's own server, as subscribing would. Nothing is stored until
/// they subscribe.
struct SearchResultView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let result: SearchResult
    @State private var feed: ParsedFeed?
    @State private var loadFailed = false
    @State private var subscribing = false
    @State private var showingAllDescription = false

    /// How many of the newest episodes are listed.
    private static let recentCount = 5

    private var isSubscribed: Bool {
        guard let url = try? FeedURL.normalise(result.feedURL.absoluteString) else { return false }
        let key = Keys.podcastKey(feedURL: url)
        return model.subscriptions().contains { $0.key == key }
    }

    private var recentEpisodes: [ParsedEpisode] {
        let episodes = feed?.episodes ?? []
        let dated = episodes.sorted { ($0.publishedAt ?? .distantPast) > ($1.publishedAt ?? .distantPast) }
        return Array(dated.prefix(Self.recentCount))
    }

    var body: some View {
        NavigationStack {
            List {
                header
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))

                if let problem = model.problem {
                    Section {
                        Text(problem).foregroundStyle(.red)
                    }
                }

                if let description = feed?.description {
                    Section {
                        Text(description)
                            .lineLimit(showingAllDescription ? nil : 6)
                            .accessibilityIdentifier("searchResult.description")
                        if !showingAllDescription && description.count > 240 {
                            Button("More") { showingAllDescription = true }
                        }
                    }
                }

                if feed == nil && !loadFailed {
                    Section {
                        HStack(spacing: 12) {
                            ProgressView()
                            Text("Loading…").foregroundStyle(.secondary)
                        }
                    }
                } else if loadFailed {
                    Section {
                        Text("Couldn't load more about this series right now. You can still subscribe.")
                            .foregroundStyle(.secondary)
                    }
                }

                if let feed, !feed.episodes.isEmpty {
                    Section {
                        // By position: a feed may repeat a guid.
                        ForEach(Array(recentEpisodes.enumerated()), id: \.offset) { _, episode in
                            episodeRow(episode)
                        }
                    } header: {
                        Text("Newest Episodes")
                    } footer: {
                        Text("\(feed.episodes.count) episodes")
                    }
                }
            }
            .navigationTitle(result.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .task { await load() }
        }
    }

    private var header: some View {
        VStack(spacing: 12) {
            ArtworkView(url: feed?.artworkURL ?? result.artworkURL, cornerRadius: 12)
                .frame(maxWidth: 180)
            VStack(spacing: 4) {
                Text(feed?.title ?? result.title)
                    .font(.title3.bold())
                    .multilineTextAlignment(.center)
                if let author = feed?.author ?? result.author {
                    Text(author)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
            }
            subscribeButton
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private var subscribeButton: some View {
        if isSubscribed {
            Label("Subscribed", systemImage: "checkmark.circle.fill")
                .foregroundStyle(.tint)
                .padding(.vertical, 8)
                .accessibilityIdentifier("searchResult.subscribed")
        } else if subscribing {
            ProgressView()
                .padding(.vertical, 8)
        } else {
            Button {
                subscribe()
            } label: {
                Label("Subscribe", systemImage: "plus")
                    .frame(maxWidth: 240)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .accessibilityIdentifier("searchResult.subscribe")
        }
    }

    private func episodeRow(_ episode: ParsedEpisode) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(episode.title)
                .lineLimit(2)
            if let details = Self.details(of: episode) {
                Text(details)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    /// "12 Dec 2026 · 45 min", from what the feed gives.
    private static func details(of episode: ParsedEpisode) -> String? {
        var parts: [String] = []
        if let date = episode.publishedAt {
            parts.append(date.formatted(date: .abbreviated, time: .omitted))
        }
        if let duration = episode.duration, duration > 0 {
            parts.append(Duration.seconds(duration).formatted(.units(allowed: [.hours, .minutes], width: .abbreviated)))
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    private func load() async {
        guard feed == nil else { return }
        do {
            feed = try await model.previewFeed(result.feedURL)
        } catch {
            guard !Task.isCancelled else { return }
            loadFailed = true
        }
    }

    private func subscribe() {
        subscribing = true
        Task {
            model.problem = nil
            _ = await model.subscribe(to: result.feedURL.absoluteString)
            subscribing = false
        }
    }
}
