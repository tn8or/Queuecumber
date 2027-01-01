// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AVKit
import Playback
import Storage
import SwiftUI

/// The full player: progress, skip buttons, speed and sleep timer.
struct NowPlayingView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    /// Wider than tall. Not the size class: on iPhone Duo unfolded both
    /// size classes stay regular when it turns sideways.
    @State private var isLandscape = false
    /// The series opened on top of the player. Its key, so the page stays
    /// on it when the episode ends and one from another series is next.
    @State private var series: String?

    static let speeds = PlaybackSpeeds.all

    private var showsVideo: Bool { model.playback.current?.isVideo == true }

    var body: some View {
        Group {
            if showsVideo && isLandscape && OrientationLock.isPhone {
                // Phone turned sideways: just the picture, edge to edge. An
                // iPad keeps the player: its screen has room for both.
                VideoSurface(player: model.engine.player)
                    .overlay { SeekingIndicator() }
                    .ignoresSafeArea()
                    .background(.black)
                    .statusBarHidden()
                    .accessibilityIdentifier("nowPlaying.fullScreenVideo")
            } else {
                player
            }
        }
        .onGeometryChange(for: Bool.self) { $0.size.width > $0.size.height } action: { isLandscape = $0 }
        .onAppear { OrientationLock.allowLandscape(showsVideo) }
        .onChange(of: showsVideo) { _, video in OrientationLock.allowLandscape(video) }
        .onDisappear { OrientationLock.allowLandscape(false) }
    }

    private var player: some View {
        NavigationStack {
            GeometryReader { geometry in
                content(fold: Fold.across(geometry))
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "chevron.down") { dismiss() }
                        .accessibilityIdentifier("nowPlaying.close")
                }
            }
            .navigationDestination(item: $series) { ShowView(podcastKey: $0) }
            // Picking an episode on the series' page brings the player
            // back, now playing that one.
            .onChange(of: model.picks) { series = nil }
        }
    }

    /// One column, top to bottom. With a fold across it, the picture gets
    /// the half above and everything else the half below.
    private func content(fold: CGRect?) -> some View {
        VStack(spacing: fold == nil ? 24 : 0) {
            if let episode = model.playback.current {
                picture(of: episode, folded: fold != nil)
                    .padding(fold == nil ? 0 : 16)
                    .frame(height: fold?.minY)
                if let fold {
                    Color.clear.frame(height: fold.height)
                    // Half the screen is too little for a very large text
                    // size: then it scrolls.
                    ScrollView { details(of: episode).padding(16) }
                        .scrollBounceBehavior(.basedOnSize)
                        .defaultScrollAnchor(.center, for: .alignment)
                } else {
                    details(of: episode)
                }
            } else {
                ContentUnavailableView("Not Playing", systemImage: "play.slash")
            }
            if fold == nil {
                Spacer(minLength: 0)
            }
        }
        .padding(fold == nil ? 16 : 0)
    }

    @ViewBuilder
    private func picture(of episode: Episode, folded: Bool) -> some View {
        if episode.isVideo {
            VideoSurface(player: model.engine.player)
                .aspectRatio(16 / 9, contentMode: .fit)
                .overlay { SeekingIndicator() }
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("nowPlaying.picture")
        } else {
            ArtworkView(url: model.artworkURL(for: episode), cornerRadius: 16)
                .frame(maxWidth: folded ? .infinity : 320)
                .frame(maxWidth: .infinity)
                .shadow(radius: 8, y: 4)
        }
    }

    private func details(of episode: Episode) -> some View {
        VStack(spacing: 24) {
            VStack(spacing: 0) {
                Text(episode.title).font(.title3.weight(.semibold)).multilineTextAlignment(.center)
                    .accessibilityIdentifier("nowPlaying.title")
                Button { series = episode.podcastKey } label: {
                    Text(model.showTitle(episode.podcastKey))
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        // More to hit than the line of text.
                        .padding(.vertical, 6)
                        .padding(.horizontal, 12)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityHint("Go to Series")
                .accessibilityIdentifier("nowPlaying.seriesName")
            }

            ProgressSection()

            HStack(spacing: 40) {
                Button { model.skipBack() } label: { Image(systemName: "gobackward.\(Int(model.playbackSettings.skipBack))") }
                    .accessibilityLabel("Back \(Int(model.playbackSettings.skipBack)) seconds")
                Button { model.togglePlayPause() } label: {
                    Image(systemName: model.playback.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                        .font(.system(size: 64))
                }
                .accessibilityLabel(model.playback.isPlaying ? "Pause" : "Play")
                .accessibilityIdentifier("nowPlaying.playPause")
                Button { model.skipForward() } label: { Image(systemName: "goforward.\(Int(model.playbackSettings.skipForward))") }
                    .accessibilityLabel("Forward \(Int(model.playbackSettings.skipForward)) seconds")
                    .accessibilityIdentifier("nowPlaying.skipForward")
            }
            .font(.title)

            HStack {
                speedMenu
                Spacer()
                sleepMenu
                Spacer()
                ShareEpisodeButton(episode: episode)
                    .labelStyle(.iconOnly)
                Spacer()
                Button("Go to Series", systemImage: "square.stack") { series = episode.podcastKey }
                    .labelStyle(.iconOnly)
                    .accessibilityIdentifier("nowPlaying.series")
                Spacer()
                Button("Next Episode", systemImage: "forward.end") { model.skipToNextEpisode() }
                    .labelStyle(.iconOnly)
            }
            .font(.body)
        }
    }

    private var speedMenu: some View {
        Menu {
            ForEach(Self.speeds, id: \.self) { speed in
                Button {
                    model.setSpeed(speed)
                } label: {
                    if speed == model.playback.speed {
                        Label(Self.format(speed), systemImage: "checkmark")
                    } else {
                        Text(Self.format(speed))
                    }
                }
            }
        } label: {
            Text(Self.format(model.playback.speed)).monospacedDigit()
        }
        .accessibilityLabel("Playback speed")
        .accessibilityValue(Self.format(model.playback.speed))
        .accessibilityIdentifier("nowPlaying.speed")
    }

    private var sleepMenu: some View {
        Menu {
            Button("Off") { model.setSleepTimer(nil) }
            ForEach([15, 30, 45, 60], id: \.self) { minutes in
                Button("\(minutes) minutes") { model.setSleepTimer(.after(TimeInterval(minutes * 60))) }
            }
            Button("End of Episode") { model.setSleepTimer(.endOfEpisode) }
        } label: {
            Image(systemName: model.playback.sleepTimer == nil ? "moon.zzz" : "moon.zzz.fill")
        }
        .accessibilityLabel("Sleep timer")
    }

    static func format(_ speed: Double) -> String {
        speed.formatted(.number.precision(.fractionLength(0...2))) + "×"
    }
}

/// A spinner over the video while the player fetches a new position.
private struct SeekingIndicator: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.engine.isSeeking {
            ProgressView()
                .controlSize(.large)
                .tint(.white)
                .padding(12)
                .background(.black.opacity(0.4), in: Circle())
                .accessibilityIdentifier("nowPlaying.seeking")
        }
    }
}

/// Elapsed and remaining time with a scrubber, refreshed every second.
private struct ProgressSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            // Until the player has loaded the item (say, a position synced
            // from another device, not yet played here), use the length
            // the feed gives, so the scrubber isn't drawn as full.
            ProgressScrubber(
                playerTime: model.engine.currentTime,
                duration: model.engine.duration ?? model.playback.current?.duration ?? 0,
                seek: { model.seek(to: $0) }
            )
        }
    }
}

/// The scrubber and its labels. While a finger is on it, the labels follow
/// the finger, not the player, and the player isn't moved until it's let
/// go. Its own view, so the drag state is read in its own `body` and the
/// labels redraw on every move, not just on the timeline's tick.
private struct ProgressScrubber: View {
    let playerTime: TimeInterval
    let duration: TimeInterval
    let seek: (TimeInterval) -> Void

    @State private var scrubbing: Double?

    var body: some View {
        let elapsed = scrubbing ?? playerTime
        VStack(spacing: 4) {
            Slider(
                value: Binding(get: { elapsed }, set: { scrubbing = $0 }),
                in: 0...max(duration, 1),
                onEditingChanged: { editing in
                    if editing {
                        // Hold the thumb where it was touched, so a tick of
                        // the timeline can't pull it back mid-drag.
                        if scrubbing == nil { scrubbing = elapsed }
                    } else if let target = scrubbing {
                        seek(target)
                        scrubbing = nil
                    }
                }
            )
            .disabled(duration == 0)
            .accessibilityIdentifier("nowPlaying.scrubber")
            HStack {
                Text(Duration.seconds(elapsed), format: .time(pattern: .hourMinuteSecond))
                    .accessibilityIdentifier("nowPlaying.elapsed")
                Spacer()
                Text("-\(Duration.seconds(max(0, duration - elapsed)).formatted(.time(pattern: .hourMinuteSecond)))")
                    .accessibilityIdentifier("nowPlaying.remaining")
            }
            .font(.caption.monospacedDigit())
            .foregroundStyle(.secondary)
        }
    }
}
