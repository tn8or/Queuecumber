// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Queue
import Storage
import SwiftUI

/// The three lists of the Up Next tab. Shows is the queue itself, which
/// downloads, autoplay and CarPlay follow; Topics and Suggestions are lists
/// to pick from (see "Topics and Suggestions" in ARCHITECTURE.md).
enum UpNextMode: String, CaseIterable, Identifiable {
    case shows, topics, suggestions

    var id: Self { self }

    var title: LocalizedStringKey {
        switch self {
        case .shows: "Series"
        case .topics: "Topics"
        case .suggestions: "Suggestions"
        }
    }
}

/// Up Next: the queue, or the Topics or Suggestions list.
struct UpNextView: View {
    @Environment(AppModel.self) private var model
    @AppStorage("upNextMode") private var mode = UpNextMode.shows
    @State private var addingShow = false

    var body: some View {
        Group {
            switch mode {
            case .shows:
                QueueListView()
            case .topics:
                PickListView(
                    picks: model.topicPicks,
                    emptyTitle: "No topics yet",
                    emptyImage: "tag",
                    emptyText: "Episodes about topics you like show up here, once you've finished episodes about them from at least two series."
                )
            case .suggestions:
                PickListView(
                    picks: model.suggestionPicks,
                    emptyTitle: "No suggestions",
                    emptyImage: "sparkles",
                    emptyText: "You've heard all your series lately."
                )
            }
        }
        .safeAreaInset(edge: .top) {
            VStack(spacing: 8) {
                Picker("List", selection: $mode) {
                    ForEach(UpNextMode.allCases) { mode in
                        Text(mode.title).tag(mode)
                    }
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("up-next-mode")
                if let problem = model.problem {
                    Text(problem)
                        .font(.footnote)
                        .padding(8)
                        .frame(maxWidth: .infinity)
                        .background(.red.opacity(0.15), in: RoundedRectangle(cornerRadius: 8))
                        .accessibilityIdentifier("problem")
                        .onTapGesture { model.problem = nil }
                }
            }
            .padding(.horizontal)
            .padding(.bottom, 4)
        }
        .refreshable { await model.refresh(force: true) }
        .navigationTitle("Up Next")
        .toolbar {
            Button("Add Series", systemImage: "plus") { addingShow = true }
        }
        .sheet(isPresented: $addingShow) { AddShowView() }
    }
}

/// The queue: tap to play, swipe or long press for more, pull to refresh.
private struct QueueListView: View {
    @AppStorage(AccentChoice.storageKey) private var accent = AccentChoice.cucumber
    @Environment(AppModel.self) private var model

    var body: some View {
        let downloads = model.downloadStates(model.queue)
        let topics = model.topics(for: model.queue)
        List {
            ForEach(model.queue, id: \.key) { episode in
                let download = downloads[episode.key]?.state
                Button {
                    model.play(episode.key, from: .upNext)
                } label: {
                    EpisodeRow(
                        episode: episode,
                        show: model.showTitle(episode.podcastKey),
                        artwork: model.artworkURL(for: episode),
                        isCurrent: model.playback.current?.key == episode.key,
                        download: download,
                        waitingForWiFi: model.waitsForWiFi(downloads[episode.key]),
                        topics: topics[episode.key] ?? []
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("episode-\(episode.guid)")
                // Full swipe skips just this episode; the show isn't held against.
                .swipeActions(edge: .trailing) {
                    Button("Skip", systemImage: "forward") {
                        model.skipEpisode(episode.key)
                    }
                    .tint(.gray)
                    Button("Less", systemImage: "hand.thumbsdown", role: .destructive) {
                        model.removeFromQueue(episode.key)
                    }
                }
                .swipeActions(edge: .leading) {
                    Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") {
                        model.addToQueue(episode.key, .next)
                    }
                    .tint(accent.color)
                }
                // A long press opens the menu; it never starts playback.
                .contextMenu {
                    UpNextMenu(episode: episode, download: download)
                }
            }
        }
        .overlay {
            if model.queue.isEmpty {
                ContentUnavailableView(
                    "Nothing queued",
                    systemImage: "list.bullet",
                    description: Text("Add a series, then pull down to check for episodes.")
                )
            }
        }
    }
}

/// The Topics or Suggestions list: tap to play (it counts as picking the
/// episode yourself), swipe or long press to queue it.
private struct PickListView: View {
    @AppStorage(AccentChoice.storageKey) private var accent = AccentChoice.cucumber
    @Environment(AppModel.self) private var model
    let picks: [ListPick]
    let emptyTitle: LocalizedStringKey
    let emptyImage: String
    let emptyText: LocalizedStringKey

    var body: some View {
        let rows = model.rows(for: picks)
        let episodes = rows.map(\.episode)
        let downloads = model.downloadStates(episodes)
        let topics = model.topics(for: episodes)
        List {
            ForEach(rows) { row in
                let episode = row.episode
                let download = downloads[episode.key]?.state
                Button {
                    model.play(episode.key, from: .latest)
                } label: {
                    EpisodeRow(
                        episode: episode,
                        show: model.showTitle(episode.podcastKey),
                        artwork: model.artworkURL(for: episode),
                        isCurrent: model.playback.current?.key == episode.key,
                        download: download,
                        waitingForWiFi: model.waitsForWiFi(downloads[episode.key]),
                        topics: topics[episode.key] ?? [],
                        note: Self.note(for: row.pick)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("pick-\(episode.guid)")
                .swipeActions(edge: .leading) {
                    Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") {
                        model.addToQueue(episode.key, .next)
                    }
                    .tint(accent.color)
                }
                .contextMenu {
                    Button("Play", systemImage: "play") { model.play(episode.key, from: .latest) }
                    Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") {
                        model.addToQueue(episode.key, .next)
                    }
                    Button("Play Last", systemImage: "text.line.last.and.arrowtriangle.forward") {
                        model.addToQueue(episode.key, .last)
                    }
                    if download != .done && download != .queued && download != .downloading {
                        Button("Download", systemImage: "arrow.down.circle") { model.download(episode.key) }
                    }
                }
            }
        }
        .overlay {
            if rows.isEmpty {
                ContentUnavailableView(emptyTitle, systemImage: emptyImage, description: Text(emptyText))
            }
        }
    }

    /// Why the episode is in the list.
    static func note(for pick: ListPick) -> String? {
        switch pick.kind {
        case .topic:
            return pick.topic.map { String(localized: "A topic you like: \($0)") }
        case .newShow:
            return String(localized: "A series you haven't started yet")
        case .notHeardLately:
            guard let date = pick.lastHeard else { return nil }
            let ago = RelativeDateTimeFormatter().localizedString(for: date, relativeTo: Date())
            return String(localized: "Last heard \(ago)")
        }
    }
}

struct EpisodeRow: View {
    let episode: Episode
    let show: String
    let artwork: URL?
    var isCurrent = false
    var download: DownloadState?
    /// The download waits for Wi-Fi (`AppModel.waitsForWiFi`).
    var waitingForWiFi = false
    var played = false
    /// Topics found in the episode's title and show notes.
    var topics: [String] = []
    /// Why it's in a list, under the title.
    var note: String?

    var body: some View {
        HStack(spacing: 12) {
            ArtworkView(url: artwork, cornerRadius: 6)
                .frame(width: 56, height: 56)
            details
            if let download {
                DownloadBadge(state: download, waitingForWiFi: waitingForWiFi)
            }
        }
        .opacity(played ? 0.5 : 1)
        .padding(.vertical, 2)
        // The whole row is tappable, not just the text.
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
    }

    private var details: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(show)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(episode.title)
                .font(.body.weight(isCurrent ? .semibold : .regular))
                .lineLimit(2)
            HStack(spacing: 8) {
                if let published = episode.publishedAt {
                    Text(published, format: .relative(presentation: .named))
                }
                if let duration = episode.duration {
                    Text(Duration.seconds(duration), format: .units(allowed: [.hours, .minutes, .seconds], width: .abbreviated, maximumUnitCount: 2))
                }
            }
            .font(.caption)
            .foregroundStyle(.secondary)
            if let note {
                Text(note)
                    .font(.caption)
                    .foregroundStyle(.tint)
                    .lineLimit(1)
            }
            if !topics.isEmpty {
                Text(topics.joined(separator: " · "))
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .accessibilityLabel(Text("Topics: \(topics.joined(separator: ", "))"))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A small icon for an episode's download state.
struct DownloadBadge: View {
    let state: DownloadState
    var waitingForWiFi = false

    var body: some View {
        switch state {
        case .done:
            Image(systemName: "arrow.down.circle.fill")
                .foregroundStyle(.tint)
                .accessibilityLabel("Downloaded")
        case .queued, .downloading:
            if waitingForWiFi {
                Image(systemName: "wifi")
                    .foregroundStyle(.secondary)
                    .imageScale(.small)
                    .accessibilityLabel("Waiting for Wi-Fi")
            } else {
                ProgressView()
                    .controlSize(.small)
                    .accessibilityLabel("Downloading")
            }
        case .failed:
            Image(systemName: "exclamationmark.circle")
                .foregroundStyle(.orange)
                .accessibilityLabel("Download failed")
        case .expired:
            EmptyView()
        }
    }
}

/// The long-press menu of an episode in Up Next.
private struct UpNextMenu: View {
    @Environment(AppModel.self) private var model
    let episode: Episode
    let download: DownloadState?

    var body: some View {
        Button("Play", systemImage: "play") { model.play(episode.key, from: .upNext) }
        Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") {
            model.addToQueue(episode.key, .next)
        }
        Button("Play Last", systemImage: "text.line.last.and.arrowtriangle.forward") {
            model.addToQueue(episode.key, .last)
        }
        Divider()
        if download == .done || download == .queued || download == .downloading {
            Button("Remove Download", systemImage: "trash") { model.deleteDownload(episode.key) }
        } else {
            Button("Download", systemImage: "arrow.down.circle") { model.download(episode.key) }
        }
        Button("Mark as Played", systemImage: "checkmark.circle") { model.markPlayed(episode.key, true) }
        ShareEpisodeButton(episode: episode)
        Divider()
        Button("Skip This Episode", systemImage: "forward") { model.skipEpisode(episode.key) }
        Button("Less From This Series", systemImage: "hand.thumbsdown", role: .destructive) {
            model.removeFromQueue(episode.key)
        }
    }
}
