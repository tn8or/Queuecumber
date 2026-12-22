// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// Decides, on the device, when someone has listened enough to be asked to
/// rate the app. Whether the system then shows its prompt is up to the App
/// Store, which allows three a year.
public enum ReviewPrompt {
    /// How far back listening counts.
    static let window: TimeInterval = 30 * 86_400
    /// Different episodes heard to the end.
    static let episodes = 5
    /// Different days they were finished on, so one binge isn't enough.
    static let days = 3
    /// At least this long between two asks.
    static let pause: TimeInterval = 120 * 86_400

    /// - Parameter history: listening events; ones older than the window
    ///   are ignored.
    public static func isDue(
        history: [ListeningEvent], lastAsked: Date?, now: Date = Date(), calendar: Calendar = .autoupdatingCurrent
    ) -> Bool {
        if let lastAsked, now.timeIntervalSince(lastAsked) < pause { return false }
        let finished = history.filter { $0.kind == .finished && $0.at >= now.addingTimeInterval(-window) }
        return Set(finished.map(\.episodeKey)).count >= episodes
            && Set(finished.map { calendar.startOfDay(for: $0.at) }).count >= days
    }

    /// `isDue`, read from the library.
    public static func isDue(in library: Library, lastAsked: Date?, now: Date = Date()) throws -> Bool {
        try isDue(
            history: library.listeningEvents(since: now.addingTimeInterval(-window)), lastAsked: lastAsked, now: now
        )
    }
}
