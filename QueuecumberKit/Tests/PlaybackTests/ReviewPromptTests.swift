// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Playback
import Storage
import Testing

/// When a happy listener is asked to rate the app.
struct ReviewPromptTests {
    private static let day: TimeInterval = 86_400
    private let now = Date(timeIntervalSince1970: 1_796_191_200)
    private var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Copenhagen")!
        return calendar
    }

    private func event(_ episode: Int, _ kind: ListeningEventKind = .finished, daysAgo: Double) -> ListeningEvent {
        ListeningEvent(
            episodeKey: "e\(episode)", podcastKey: "p", kind: kind,
            at: now.addingTimeInterval(-daysAgo * Self.day)
        )
    }

    private func isDue(_ history: [ListeningEvent], lastAsked: Date? = nil) -> Bool {
        ReviewPrompt.isDue(history: history, lastAsked: lastAsked, now: now, calendar: calendar)
    }

    /// Five episodes finished over three days.
    private var happy: [ListeningEvent] {
        [event(1, daysAgo: 3), event(2, daysAgo: 3), event(3, daysAgo: 2), event(4, daysAgo: 1), event(5, daysAgo: 1)]
    }

    @Test func asksAfterFiveEpisodesOverThreeDays() {
        #expect(isDue(happy))
    }

    @Test func waitsForTheFifthEpisode() {
        #expect(!isDue(Array(happy.dropLast())))
    }

    @Test func aBingeOnTwoDaysIsNotEnough() {
        #expect(!isDue((1...8).map { event($0, daysAgo: $0 <= 4 ? 2 : 1) }))
    }

    @Test func theSameEpisodeCountsOnce() {
        #expect(!isDue((1...6).map { event(1, daysAgo: Double($0)) }))
    }

    @Test func onlyFinishedEpisodesCount() {
        #expect(!isDue((1...6).map { event($0, .started, daysAgo: Double($0)) }))
        #expect(!isDue((1...6).map { event($0, .skipped, daysAgo: Double($0)) }))
    }

    @Test func oldListeningDoesNotCount() {
        #expect(!isDue((1...6).map { event($0, daysAgo: 30 + Double($0)) }))
    }

    @Test func asksAgainOnlyAfterFourMonths() {
        #expect(!isDue(happy, lastAsked: now.addingTimeInterval(-119 * Self.day)))
        #expect(isDue(happy, lastAsked: now.addingTimeInterval(-120 * Self.day)))
    }

    @Test func readsTheLibrary() throws {
        let library = try Library.inMemory()
        #expect(try !ReviewPrompt.isDue(in: library, lastAsked: nil, now: now))
        for event in happy { try library.record(event) }
        #expect(try ReviewPrompt.isDue(in: library, lastAsked: nil, now: now))
    }
}
