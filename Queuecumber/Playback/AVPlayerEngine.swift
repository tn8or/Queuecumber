// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AVFoundation
import Playback

/// `PlayerEngine` on top of `AVPlayer`.
@MainActor
final class AVPlayerEngine: PlayerEngine {
    let player = AVPlayer()
    var onFinish: (@MainActor () -> Void)?

    private var endObserver: (any NSObjectProtocol)?

    /// Where the last seek is going, until it lands. `AVPlayer` keeps
    /// reporting the old time while it seeks (longer for video, which has
    /// to decode up to the exact frame), so without this the scrubber
    /// jumps back after a release and a position saved right after a seek
    /// is the old one.
    private var pendingSeek: TimeInterval?
    /// Counts seeks, so only the latest one clears `pendingSeek`.
    private var seekGeneration = 0

    var currentTime: TimeInterval {
        if let pendingSeek { return pendingSeek }
        let seconds = player.currentTime().seconds
        return seconds.isFinite ? seconds : 0
    }

    var duration: TimeInterval? {
        guard let seconds = player.currentItem?.duration.seconds, seconds.isFinite, seconds > 0 else { return nil }
        return seconds
    }

    func load(_ url: URL, startAt: TimeInterval) {
        let item = AVPlayerItem(url: url)
        // Keeps voices natural at higher speeds.
        item.audioTimePitchAlgorithm = .timeDomain
        pendingSeek = nil
        player.replaceCurrentItem(with: item)
        if startAt > 0 {
            seekExactly(to: startAt)
        }
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
        endObserver = NotificationCenter.default.addObserver(
            forName: AVPlayerItem.didPlayToEndTimeNotification,
            object: item,
            queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.onFinish?() }
        }
    }

    func play(rate: Float) {
        player.defaultRate = rate
        player.play()
    }

    func pause() {
        player.pause()
    }

    func seek(to time: TimeInterval) {
        seekExactly(to: time)
    }

    func unload() {
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
        endObserver = nil
        pendingSeek = nil
        player.replaceCurrentItem(with: nil)
    }

    /// Seeks to the exact time asked for. The default tolerance lets a
    /// video land on the nearest keyframe, which can be many seconds off
    /// and doesn't match the time shown. A newer seek cancels an older one
    /// still in flight.
    private func seekExactly(to time: TimeInterval) {
        seekGeneration += 1
        let generation = seekGeneration
        pendingSeek = time
        player.seek(
            to: CMTime(seconds: time, preferredTimescale: 600),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.seekGeneration == generation else { return }
                self.pendingSeek = nil
            }
        }
    }
}
