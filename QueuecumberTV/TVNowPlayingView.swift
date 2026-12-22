// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Playback
import Storage
import SwiftUI

extension EnvironmentValues {
    /// Opens the full-screen player.
    @Entry var showNowPlaying: () -> Void = {}
}

/// The TV's full-screen player. Audio shows the artwork; video fills the
/// screen. The Siri Remote drives it:
/// - select or play/pause: play or pause;
/// - left / right: skip back / forward;
/// - long press: speed, sleep timer, go to the series, next episode;
/// - Menu (back): close the player; audio keeps playing.
struct TVNowPlayingView: View {
    @Environment(AppModel.self) private var model
    /// Shown over a video for a few seconds after a press, or while paused.
    @State private var showsInfo = true
    @State private var hideInfo: Task<Void, Never>?
    /// The playing episode's series, opened on top of the player. Menu
    /// (back) returns to the player.
    @State private var showingSeries = false

    var body: some View {
        NavigationStack {
            player
                .navigationDestination(isPresented: $showingSeries) {
                    if let show = model.playback.current?.podcastKey {
                        TVShowView(podcastKey: show)
                    }
                }
        }
        // Picking another episode on the series' page brings the player
        // back, now playing that one.
        .onChange(of: model.playback.current?.key) { showingSeries = false }
    }

    private var player: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let episode = model.playback.current {
                if episode.isVideo {
                    VideoSurface(player: model.engine.player, showsControls: false)
                        .ignoresSafeArea()
                    if showsInfo || !model.playback.isPlaying {
                        VStack {
                            Spacer()
                            info(episode, artwork: false)
                                .padding(60)
                                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 30))
                                .padding(80)
                        }
                        .transition(.opacity)
                    }
                } else {
                    HStack(spacing: 80) {
                        ArtworkView(url: model.artworkURL(for: episode), cornerRadius: 24)
                            .frame(width: 700, height: 700)
                        info(episode, artwork: true)
                            .frame(maxWidth: 900)
                    }
                    .padding(80)
                }
            } else {
                Text("Nothing playing")
                    .foregroundStyle(.secondary)
            }
        }
        // The player is always black, so its text must be light even when
        // the Apple TV uses the light appearance (the default).
        .environment(\.colorScheme, .dark)
        .focusable()
        .onTapGesture { press { model.togglePlayPause() } }
        .onPlayPauseCommand { press { model.togglePlayPause() } }
        .onMoveCommand { direction in
            switch direction {
            case .left: press { model.skipBack() }
            case .right: press { model.skipForward() }
            default: press {}
            }
        }
        .contextMenu { menu }
        .onAppear { press {} }
    }

    private func info(_ episode: Episode, artwork: Bool) -> some View {
        VStack(alignment: .leading, spacing: 24) {
            Text(model.showTitle(episode.podcastKey))
                .font(.headline)
                .foregroundStyle(.secondary)
            Text(episode.title)
                .font(artwork ? .title2 : .title3)
                .lineLimit(3)
            TVProgress()
            HStack(spacing: 40) {
                Image(systemName: model.playback.isPlaying ? "pause.fill" : "play.fill")
                    .accessibilityLabel(model.playback.isPlaying ? "Playing" : "Paused")
                    .accessibilityIdentifier("tvNowPlaying.state")
                Text(TVShowView.speedText(model.playback.speed))
                    .monospacedDigit()
                if model.playback.sleepTimer != nil {
                    Image(systemName: "moon.zzz.fill")
                        .accessibilityLabel("Sleep timer on")
                }
                Spacer()
                Text("Hold to change speed or set a sleep timer")
                    .font(.caption)
            }
            .foregroundStyle(.secondary)
        }
    }

    @ViewBuilder private var menu: some View {
        Menu("Speed") {
            ForEach(PlaybackSpeeds.all, id: \.self) { speed in
                Button {
                    model.setSpeed(speed)
                } label: {
                    if speed == model.playback.speed {
                        Label(TVShowView.speedText(speed), systemImage: "checkmark")
                    } else {
                        Text(TVShowView.speedText(speed))
                    }
                }
            }
        }
        Menu("Sleep Timer") {
            Button("Off") { model.setSleepTimer(nil) }
            ForEach([15, 30, 45, 60], id: \.self) { minutes in
                Button("\(minutes) minutes") { model.setSleepTimer(.after(TimeInterval(minutes * 60))) }
            }
            Button("End of Episode") { model.setSleepTimer(.endOfEpisode) }
        }
        Button("Go to Series", systemImage: "square.stack") { showingSeries = true }
        Button("Next Episode", systemImage: "forward.end") { model.skipToNextEpisode() }
    }

    /// Does what the remote asked and shows the info for a few seconds.
    private func press(_ action: () -> Void) {
        action()
        withAnimation { showsInfo = true }
        hideInfo?.cancel()
        hideInfo = Task {
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled else { return }
            withAnimation { showsInfo = false }
        }
    }
}

/// Elapsed and remaining time, refreshed every second.
private struct TVProgress: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            let elapsed = model.engine.currentTime
            let duration = model.engine.duration ?? model.playback.current?.duration ?? 0
            VStack(spacing: 8) {
                ProgressView(value: min(elapsed, max(duration, 1)), total: max(duration, 1))
                HStack {
                    Text(Duration.seconds(elapsed), format: .time(pattern: .hourMinuteSecond))
                    Spacer()
                    Text("-\(Duration.seconds(max(0, duration - elapsed)).formatted(.time(pattern: .hourMinuteSecond)))")
                }
                .font(.caption.monospacedDigit())
                .foregroundStyle(.secondary)
            }
        }
    }
}
