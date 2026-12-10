// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Observation
import Storage

/// The part of a media player the controller needs. `AVPlayer` in the app,
/// a fake in tests. Platform-neutral, so iPhone, iPad and Apple TV share it.
@MainActor
public protocol PlayerEngine: AnyObject {
    /// Seconds into the current item.
    var currentTime: TimeInterval { get }
    /// Length of the current item, once known.
    var duration: TimeInterval? { get }
    /// Called when the current item plays to its end.
    var onFinish: (@MainActor () -> Void)? { get set }

    func load(_ url: URL, startAt: TimeInterval)
    func play(rate: Float)
    func pause()
    func seek(to time: TimeInterval)
    func unload()
}

/// User settings for playback (device-local).
public struct PlaybackSettings: Codable, Equatable, Sendable {
    /// Start the next episode in the queue when one ends. Off by default.
    public var autoplay = false
    public var skipBack: TimeInterval = 15
    public var skipForward: TimeInterval = 30
    /// Next/previous (headphones, car, lock screen) jump between episodes
    /// instead of skipping time.
    public var buttonsSkipEpisodes = false
    /// An episode counts as played within its last `completionTail`
    /// seconds, or past `completionFraction` of its length.
    public var completionTail: TimeInterval = 120
    /// The tail rule only applies to episodes longer than this; shorter
    /// ones (trailers, bonus bits) would otherwise count as played the
    /// moment they start. They use `completionFraction` alone.
    public var completionTailMinimumLength: TimeInterval = 10 * 60
    public var completionFraction: Double = 0.9

    public init() {}

    public static let speedRange: ClosedRange<Double> = 0.5...3.0
}

/// What the app knows about the moment an event happens, for the
/// listening history. Filled in by the app (audio route, device), which the
/// package can't see on every platform.
public struct ListeningContext: Equatable, Sendable {
    public var route: AudioRoute?
    public var device: DeviceKind?
    public var timeZone: String?

    public init(route: AudioRoute? = nil, device: DeviceKind? = nil, timeZone: String? = TimeZone.current.identifier) {
        self.route = route
        self.device = device
        self.timeZone = timeZone
    }
}

public enum SleepTimer: Equatable, Sendable {
    case after(TimeInterval)
    case endOfEpisode
}

/// Plays episodes from the queue and keeps the library up to date: where
/// you are, what you finished, and what you skipped. The app calls `tick()`
/// every few seconds while playing.
@MainActor
@Observable
public final class PlaybackController {
    public private(set) var current: Episode?
    public private(set) var isPlaying = false
    public private(set) var speed: Double = 1
    public private(set) var sleepTimer: SleepTimer?
    public var settings: PlaybackSettings
    /// Called whenever the controller takes an episode out of the queue or
    /// moves to another episode on its own (for example when one ends), so
    /// the app can refresh what it shows.
    @ObservationIgnored public var onQueueChange: (@MainActor () -> Void)?
    /// The context recorded with each listening event.
    @ObservationIgnored public var context: @MainActor () -> ListeningContext = { ListeningContext() }

    @ObservationIgnored private let library: Library
    @ObservationIgnored private let engine: any PlayerEngine
    @ObservationIgnored private let mediaURL: (Episode) -> URL
    @ObservationIgnored private let clock: () -> Date
    @ObservationIgnored private var sleepDeadline: Date?
    @ObservationIgnored private var completedThisPlay = false
    /// `.started` is recorded once per opened episode, not on every resume,
    /// so the ranking isn't skewed by pauses.
    @ObservationIgnored private var startedThisPlay = false
    /// Where the current episode was opened from.
    @ObservationIgnored private var openedFrom: ListeningSource?
    /// Since the current episode was opened: seconds of it played, and
    /// seconds jumped forward. Recorded with listening events.
    @ObservationIgnored private var heardThisPlay: TimeInterval = 0
    @ObservationIgnored private var skippedForwardThisPlay: TimeInterval = 0
    /// Where playback was when `heardThisPlay` was last brought up to date.
    @ObservationIgnored private var lastObservedTime: TimeInterval = 0
    /// Whether the current episode has played or been moved since it was
    /// opened. Until then its saved position stands: an episode only loaded
    /// (restored at launch, or next in line) may not have reached that
    /// position in the player yet, and saving would move it back or stamp
    /// it as played just now.
    @ObservationIgnored private var movedThisPlay = false
    /// Where the current episode was loaded.
    @ObservationIgnored private var loadedAt: TimeInterval = 0
    /// When the user last did something with the player here (opened,
    /// played, paused, moved, finished), or when the restored episode was
    /// last played. A play from another device only replaces what's loaded
    /// when it is newer.
    @ObservationIgnored private var touchedAt: Date?

    /// - Parameter mediaURL: where to play an episode from: its downloaded
    ///   file when there is one, otherwise its enclosure URL.
    public init(
        library: Library,
        engine: any PlayerEngine,
        settings: PlaybackSettings = PlaybackSettings(),
        mediaURL: @escaping (Episode) -> URL = { $0.enclosureURL },
        clock: @escaping () -> Date = Date.init
    ) {
        self.library = library
        self.engine = engine
        self.settings = settings
        self.mediaURL = mediaURL
        self.clock = clock
        engine.onFinish = { [weak self] in self?.handleFinish() }
    }

    // MARK: Starting and stopping

    /// Plays an episode from where it was left (from the start if it was
    /// finished).
    public func play(_ episodeKey: String, source: ListeningSource = .other) throws {
        if current?.key == episodeKey {
            resume(source: source)
            return
        }
        try open(episodeKey, playing: true, source: source)
    }

    /// Puts the episode played most recently back in the player, paused at
    /// its saved position: at launch, and when another device played
    /// something newer. Does nothing while playing, or when that episode is
    /// already loaded at that position. Records nothing and saves nothing
    /// for the episode it replaces: while paused, pausing and seeking have
    /// already saved where it is, and the library holds the newest of that
    /// and what other devices sent.
    /// - Returns: whether it loaded an episode.
    @discardableResult
    public func restoreLastPlayed() throws -> Bool {
        guard !isPlaying, let state = try library.lastPlayedEpisode() else { return false }
        // Nothing older than what was last done here.
        if let touchedAt, (state.lastPlayedAt ?? .distantPast) <= touchedAt { return false }
        if current?.key == state.episodeKey {
            // Only loaded, the player may not be at its start yet: compare
            // with where it was loaded.
            let here = playerTime
            guard abs(here - state.position) > 1 else { return false }
            // Same episode: move there, without loading it again.
            engine.seek(to: state.position)
            loadedAt = state.position
            lastObservedTime = state.position
            movedThisPlay = false
            touchedAt = state.lastPlayedAt
            return true
        }
        try open(state.episodeKey, playing: false, source: .other, leaving: false)
        guard current?.key == state.episodeKey else { return false }
        touchedAt = state.lastPlayedAt
        return true
    }

    /// Makes `episodeKey` the current episode, playing or paused. Leaving a
    /// started, unfinished episode for another one records `switched`: it
    /// stays in the queue and doesn't count for or against the show.
    /// - Parameter leaving: whether to save and record leaving the current
    ///   episode.
    private func open(_ episodeKey: String, playing: Bool, source: ListeningSource, leaving recordLeaving: Bool = true) throws {
        if recordLeaving { try saveCurrentPosition() }
        guard let episode = try library.episode(episodeKey) else { return }
        if recordLeaving, let leaving = current, leaving.key != episodeKey, startedThisPlay, !completedThisPlay {
            try library.record(event(.switched, for: leaving, source: source))
        }
        openedFrom = source
        let state = try library.playState(episodeKey)
        let start = state?.completedAt == nil ? (state?.position ?? 0) : 0
        speed = try library.podcast(episode.podcastKey)?.playbackSpeed ?? 1

        current = episode
        completedThisPlay = false
        startedThisPlay = false
        movedThisPlay = false
        isPlaying = false
        heardThisPlay = 0
        skippedForwardThisPlay = 0
        lastObservedTime = start
        loadedAt = start
        touchedAt = clock()
        engine.load(mediaURL(episode), startAt: start)
        if playing { resume() }
    }

    /// Plays the first episode in the queue.
    public func playQueue(source: ListeningSource = .other) throws {
        if let first = try library.queue().first {
            try play(first.episodeKey, source: source)
        }
    }

    /// - Parameter source: where the user pressed play; when nil, where the
    ///   episode was opened from.
    public func resume(source: ListeningSource? = nil) {
        guard let episode = current, !isPlaying else { return }
        engine.play(rate: Float(speed))
        isPlaying = true
        movedThisPlay = true
        touchedAt = clock()
        if !startedThisPlay {
            startedThisPlay = true
            try? library.record(event(.started, for: episode, source: source ?? openedFrom))
        }
    }

    public func pause() {
        guard isPlaying else { return }
        observeProgress()
        engine.pause()
        isPlaying = false
        touchedAt = clock()
        try? saveCurrentPosition()
    }

    public func togglePlayPause() {
        isPlaying ? pause() : resume()
    }

    // MARK: Moving around

    public func skipForward() {
        seek(by: settings.skipForward)
    }

    public func skipBack() {
        seek(by: -settings.skipBack)
    }

    public func seek(to time: TimeInterval) {
        guard current != nil else { return }
        let upper = engine.duration ?? .greatestFiniteMagnitude
        let target = min(max(0, time), upper)
        observeProgress()
        skippedForwardThisPlay += max(0, target - playerTime)
        movedThisPlay = true
        touchedAt = clock()
        engine.seek(to: target)
        lastObservedTime = target
        try? saveCurrentPosition()
    }

    private func seek(by delta: TimeInterval) {
        seek(to: playerTime + delta)
    }

    /// The "next" button on headphones, in the car or on the lock screen.
    public func nextCommand(source: ListeningSource = .remote) throws {
        if settings.buttonsSkipEpisodes {
            try skipToNextEpisode(source: source)
        } else {
            skipForward()
        }
    }

    /// The "previous" button: back in time, or to the start of the episode.
    public func previousCommand() {
        if settings.buttonsSkipEpisodes {
            seek(to: 0)
        } else {
            skipBack()
        }
    }

    /// Leaves the current episode for the next one in the queue. An
    /// unfinished episode leaves the queue and counts as skipped, which
    /// lowers the show's ranking (unless most of it was heard), or, when
    /// `holdAgainstShow` is false ("Skip this episode"), as dismissed, which
    /// lowers it only a little.
    public func skipToNextEpisode(holdAgainstShow: Bool = true, source: ListeningSource = .player) throws {
        guard let episode = current else { return try playQueue(source: source) }
        if !completedThisPlay, try library.playState(episode.key)?.completedAt == nil {
            try saveCurrentPosition()
            try library.record(event(holdAgainstShow ? .skipped : .dismissed, for: episode, source: source))
        }
        try library.removeFromQueue(episode.key)
        try advance(autoplay: true)
        onQueueChange?()
    }

    /// Records what the user did with an episode that isn't playing (taken
    /// out of Up Next, say), with the same context as playback events.
    public func record(_ kind: ListeningEventKind, for episode: Episode, source: ListeningSource) throws {
        if episode.key == current?.key {
            try library.record(event(kind, for: episode, source: source))
            return
        }
        let state = try library.playState(episode.key)
        let position = state?.completedAt == nil ? (state?.position ?? 0) : 0
        let speed = try library.podcast(episode.podcastKey)?.playbackSpeed ?? 1
        try library.record(event(kind, for: episode, source: source, position: position, duration: episode.duration, speed: speed))
    }

    // MARK: Speed and sleep

    /// Sets the playback speed for the current episode's show.
    public func setSpeed(_ newSpeed: Double) throws {
        let clamped = min(max(newSpeed, PlaybackSettings.speedRange.lowerBound), PlaybackSettings.speedRange.upperBound)
        speed = clamped
        if isPlaying { engine.play(rate: Float(clamped)) }
        if let show = current?.podcastKey {
            try library.setPlaybackSpeed(clamped, for: show)
        }
    }

    public func setSleepTimer(_ timer: SleepTimer?) {
        sleepTimer = timer
        if case let .after(seconds) = timer {
            sleepDeadline = clock().addingTimeInterval(seconds)
        } else {
            sleepDeadline = nil
        }
    }

    // MARK: Periodic work

    /// Saves the position, marks the episode played once it's past the
    /// completion point, and runs the sleep timer.
    public func tick() throws {
        guard let episode = current else { return }
        observeProgress()
        if isPlaying { try saveCurrentPosition() }
        if !completedThisPlay, isPastCompletionPoint() {
            try complete(episode)
        }
        if let deadline = sleepDeadline, clock() >= deadline {
            pause()
            setSleepTimer(nil)
        }
    }

    // MARK: Internals

    /// Counts playback moving forward since the last look as heard. Jumps
    /// the user asks for go through `seek(to:)`, which counts them as
    /// skipped instead. A player that reports an earlier time on its own
    /// (still at 0 just after loading at a saved position, say) is ignored,
    /// so catching up to that position isn't counted as heard.
    private func observeProgress() {
        guard current != nil else { return }
        let time = engine.currentTime
        guard time > lastObservedTime else { return }
        heardThisPlay += time - lastObservedTime
        lastObservedTime = time
    }

    private func isPastCompletionPoint() -> Bool {
        guard let duration = engine.duration, duration > 0 else { return false }
        let time = engine.currentTime
        let inTail = duration > settings.completionTailMinimumLength && duration - time <= settings.completionTail
        return inTail || time / duration >= settings.completionFraction
    }

    /// Marks the episode played and takes it out of the queue, once per play.
    private func complete(_ episode: Episode) throws {
        completedThisPlay = true
        touchedAt = clock()
        try library.markCompleted(episode.key, at: clock())
        try library.record(event(.finished, for: episode, source: openedFrom))
        try library.removeFromQueue(episode.key)
        onQueueChange?()
    }

    private func handleFinish() {
        guard let episode = current else { return }
        if !completedThisPlay { try? complete(episode) }
        let stopHere = sleepTimer == .endOfEpisode
        if stopHere { setSleepTimer(nil) }
        try? advance(autoplay: settings.autoplay && !stopHere)
        onQueueChange?()
    }

    /// Moves on from the current episode: the next in the queue, playing or
    /// paused, or nothing when the queue is empty.
    private func advance(autoplay: Bool) throws {
        let leaving = current
        current = nil
        isPlaying = false
        let next = try library.queue().first { $0.episodeKey != leaving?.key }
        guard let next else {
            engine.unload()
            return
        }
        try open(next.episodeKey, playing: autoplay, source: .automatic)
    }

    /// A listening event for `episode` now, with its place in the queue and
    /// the app's context. Position, length and speed default to the
    /// player's, for the current episode.
    private func event(
        _ kind: ListeningEventKind, for episode: Episode, source: ListeningSource?,
        position: TimeInterval? = nil, duration: TimeInterval? = nil, speed: Double? = nil
    ) throws -> ListeningEvent {
        let entry = try library.queueEntry(episode.key)
        let context = self.context()
        let isCurrent = episode.key == current?.key && kind != .started
        if isCurrent { observeProgress() }
        return ListeningEvent(
            episodeKey: episode.key, podcastKey: episode.podcastKey, kind: kind, at: clock(),
            position: position ?? engine.currentTime,
            duration: duration ?? engine.duration ?? episode.duration,
            source: source,
            queuePosition: entry?.position,
            queueReason: entry?.origin == .manual ? "manual" : entry?.reason,
            speed: speed ?? self.speed,
            route: context.route,
            device: context.device,
            timeZone: context.timeZone,
            heard: isCurrent ? heardThisPlay : nil,
            skippedForward: isCurrent ? skippedForwardThisPlay : nil
        )
    }

    /// Where playback is: until the episode has played or moved, where it
    /// was loaded, since the player may still report 0 while it seeks there.
    private var playerTime: TimeInterval {
        movedThisPlay ? engine.currentTime : loadedAt
    }

    private func saveCurrentPosition() throws {
        guard let episode = current else { return }
        // A finished episode is left at the start for next time.
        if completedThisPlay || !movedThisPlay { return }
        try library.savePosition(engine.currentTime, for: episode.key, at: clock())
    }
}
