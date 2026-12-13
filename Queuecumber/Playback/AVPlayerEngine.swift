// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AVFoundation
import Observation
import Playback

/// `PlayerEngine` on top of `AVPlayer`.
///
/// A seek pauses the player until it has landed, then plays on if it was
/// playing. Without that, a streamed episode (video above all) keeps
/// playing from where it was while it fetches the new position, so what's
/// heard and seen doesn't match the time shown.
@Observable
@MainActor
final class AVPlayerEngine: PlayerEngine {
    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored var onFinish: (@MainActor () -> Void)?

    @ObservationIgnored private var endObserver: (any NSObjectProtocol)?

    /// Where the last seek is going, until it lands. `AVPlayer` reports the
    /// old time while it seeks, so without this the scrubber jumps back
    /// after a release and a position saved right after a seek is the old
    /// one.
    private(set) var pendingSeek: TimeInterval?
    /// Counts seeks, so only the latest one ends the wait.
    @ObservationIgnored private var seekGeneration = 0
    /// Play once the pending seek has landed: it was playing when the seek
    /// began, or play was pressed during it.
    @ObservationIgnored private var resumeAfterSeek = false

    /// How long to wait for a seek before playing on anyway, so a seek that
    /// never finishes (a stalled stream) can't leave the player stuck.
    static let seekTimeout: Duration = .seconds(15)

    /// Fetching a new position; the player is held paused meanwhile.
    var isSeeking: Bool { pendingSeek != nil }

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
        // Starts paused: the controller plays it when it should.
        endSeek()
        player.pause()
        player.replaceCurrentItem(with: item)
        if startAt > 0 {
            seekExactly(to: startAt)
        }
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
        // Only while this item is still the one playing. A notification
        // already queued for the main queue is delivered even after the
        // observer is removed: an episode that ends (a skip past its end,
        // say) could otherwise also finish the next one, loaded meanwhile.
        let loaded = ObjectIdentifier(item)
        endObserver = NotificationCenter.default.addObserver(
            forName: AVPlayerItem.didPlayToEndTimeNotification,
            object: item,
            queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, let current = self.player.currentItem,
                      ObjectIdentifier(current) == loaded else { return }
                self.onFinish?()
            }
        }
    }

    func play(rate: Float) {
        player.defaultRate = rate
        if isSeeking {
            // Starts once the new position is there.
            resumeAfterSeek = true
        } else {
            player.play()
        }
    }

    func pause() {
        resumeAfterSeek = false
        player.pause()
    }

    func seek(to time: TimeInterval) {
        seekExactly(to: time)
    }

    func unload() {
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
        endObserver = nil
        endSeek()
        player.replaceCurrentItem(with: nil)
    }

    /// Pauses, seeks to the exact time asked for, and plays on once it has
    /// landed if it was playing. The default tolerance lets a video land on
    /// the nearest keyframe, which can be many seconds off. A newer seek
    /// replaces one still in flight.
    private func seekExactly(to time: TimeInterval) {
        if player.timeControlStatus != .paused {
            resumeAfterSeek = true
            player.pause()
        }
        seekGeneration += 1
        let generation = seekGeneration
        pendingSeek = time
        player.seek(
            to: CMTime(seconds: time, preferredTimescale: 600),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        ) { [weak self] _ in
            Task { @MainActor in self?.seekLanded(generation) }
        }
        Task { [weak self] in
            try? await Task.sleep(for: Self.seekTimeout)
            self?.seekLanded(generation)
        }
    }

    private func seekLanded(_ generation: Int) {
        guard generation == seekGeneration, isSeeking else { return }
        let resume = resumeAfterSeek
        endSeek()
        if resume { player.play() }
    }

    private func endSeek() {
        pendingSeek = nil
        resumeAfterSeek = false
    }
}
