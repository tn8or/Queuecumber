// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import Playback
import Storage
import Testing

/// Putting the last episode back in the player at launch, and following a
/// newer play from another device.
@MainActor
struct RestoreTests {
    private let start = Date(timeIntervalSince1970: 1_796_191_200)
    let library: Library
    let engine = FakeEngine()
    let keys: [String]
    let showKey: String
    /// The controller's clock; tests move it on.
    final class Clock { var now: Date; init(_ now: Date) { self.now = now } }
    let clock: Clock

    init() throws {
        clock = Clock(start)
        library = try Library.inMemory()
        showKey = try library.subscribe(to: "https://example.com/feed", now: start)
        let feed = ParsedFeed(
            title: "Show",
            author: nil,
            artworkURL: nil,
            podcastGUID: nil,
            episodes: (0..<3).map { index in
                ParsedEpisode(
                    guid: "g\(index)",
                    title: "Episode \(index)",
                    publishedAt: Date(timeIntervalSince1970: 1_796_000_000 + Double(index) * 86_400),
                    duration: 3600,
                    enclosure: Enclosure(url: URL(string: "https://cdn.example.com/\(index).mp3")!, length: nil, mimeType: "audio/mpeg"),
                    summary: nil
                )
            }
        )
        try library.apply(.updated(feed, Validators(), movedTo: nil), to: showKey, now: start)
        keys = try library.episodes(of: showKey).map(\.key).reversed() // oldest first
        try library.setQueue(keys)
    }

    private func controller() -> PlaybackController {
        let clock = self.clock
        return PlaybackController(library: library, engine: engine, clock: { clock.now })
    }

    private func at(_ seconds: TimeInterval) -> Date { start.addingTimeInterval(seconds) }

    @Test func nothingToRestoreInANewLibrary() throws {
        let player = controller()
        #expect(try !player.restoreLastPlayed())
        #expect(player.current == nil)
    }

    @Test func restoresTheLastPlayedEpisodePausedAtItsPosition() throws {
        try library.savePosition(300, for: keys[0], at: at(-200))
        try library.savePosition(900, for: keys[1], at: at(-100))
        let player = controller()
        #expect(try player.restoreLastPlayed())
        #expect(player.current?.key == keys[1])
        #expect(!player.isPlaying)
        #expect(!engine.playing)
        #expect(engine.loadedAt == 900)
        // Loading records nothing and doesn't touch the saved play.
        #expect(try library.listeningEvents().isEmpty)
        #expect(try library.playState(keys[1])?.lastPlayedAt == at(-100))
    }

    @Test func playingTheRestoredEpisodeContinuesIt() throws {
        try library.savePosition(900, for: keys[1], at: at(-100))
        let player = controller()
        try player.restoreLastPlayed()
        player.resume(source: .remote)
        #expect(engine.playing)
        #expect(try library.listeningEvents().map(\.kind) == [.started])
    }

    @Test func leavingARestoredEpisodeUnplayedKeepsItsPosition() throws {
        try library.savePosition(900, for: keys[1], at: at(-100))
        let player = controller()
        try player.restoreLastPlayed()
        // The real player can still be at 0 while it seeks to the position.
        engine.currentTime = 0
        try player.play(keys[0])
        #expect(try library.playState(keys[1])?.position == 900)
        #expect(try library.playState(keys[1])?.lastPlayedAt == at(-100))
        #expect(try !library.listeningEvents().map(\.kind).contains(.switched))
    }

    @Test func skippingRightAfterARestoreStartsFromTheSavedPosition() throws {
        try library.savePosition(900, for: keys[1], at: at(-100))
        let player = controller()
        try player.restoreLastPlayed()
        // The real player can still be at 0 while it seeks to the position.
        engine.currentTime = 0
        player.skipForward()
        #expect(engine.currentTime == 930)
        #expect(try library.playState(keys[1])?.position == 930)
    }

    @Test func skipsFinishedSkippedAndUnfollowedEpisodes() throws {
        try library.savePosition(300, for: keys[0], at: at(-300))
        try library.savePosition(600, for: keys[1], at: at(-200))
        try library.record(ListeningEvent(episodeKey: keys[1], podcastKey: showKey, kind: .skipped, at: at(-200)))
        try library.markCompleted(keys[2], at: at(-100))
        #expect(try library.lastPlayedEpisode()?.episodeKey == keys[0])

        try library.unsubscribe(showKey, now: start)
        #expect(try library.lastPlayedEpisode() == nil)
    }

    @Test func followsANewerPlayFromAnotherDevice() throws {
        try library.savePosition(300, for: keys[0], at: at(-100))
        let player = controller()
        try player.restoreLastPlayed()
        // Another device played a different episode later.
        try library.savePosition(1200, for: keys[2], at: at(60))
        #expect(try player.restoreLastPlayed())
        #expect(player.current?.key == keys[2])
        #expect(engine.loadedAt == 1200)
        // And then moved on in it: the player moves there.
        try library.savePosition(1500, for: keys[2], at: at(120))
        #expect(try player.restoreLastPlayed())
        #expect(engine.loadedAt == 1200)
        #expect(engine.currentTime == 1500)
        // Nothing newer: stays put.
        #expect(try !player.restoreLastPlayed())
    }

    @Test func doesNotReplaceWhatIsPlayingOrWasDoneHereSince() throws {
        let player = controller()
        try player.play(keys[0])
        try library.savePosition(1200, for: keys[2], at: at(-60))
        #expect(try !player.restoreLastPlayed())
        player.pause()
        // Older than the pause here.
        #expect(try !player.restoreLastPlayed())
        #expect(player.current?.key == keys[0])
        // Newer than anything done here.
        try library.savePosition(1300, for: keys[2], at: at(60))
        #expect(try player.restoreLastPlayed())
        #expect(player.current?.key == keys[2])
    }

    @Test func pausedHereThenContinuedElsewhereMovesToTheNewPosition() throws {
        let player = controller()
        try player.play(keys[0])
        engine.currentTime = 600
        player.pause()
        #expect(try library.playState(keys[0])?.position == 600)
        try library.savePosition(1800, for: keys[0], at: at(60))
        #expect(try player.restoreLastPlayed())
        #expect(player.current?.key == keys[0])
        #expect(engine.currentTime == 1800)
        // Pressing play here goes on from there; catching up isn't heard.
        player.resume()
        #expect(engine.playing)
    }
}
