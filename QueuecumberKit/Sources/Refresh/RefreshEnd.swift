// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

/// How a refresh run ended, and what that does to the message on screen.
/// Shared cases: shared-tests/refresh/problem.json (Android: RefreshEnd.kt).
public enum RefreshEnd: String, Sendable {
    /// It got through. Single feeds may have failed: those are noted on
    /// their shows, not here.
    case finished
    /// Stopped before it was done, for example by iOS cutting a background
    /// refresh short. Not an error: the next refresh picks up the rest.
    case interrupted
    /// It couldn't go on, for example because of a database error.
    case failed

    public init(_ error: any Error) {
        self = error is CancellationError ? .interrupted : .failed
    }

    /// The message to show after this refresh: `refreshFailed` after a real
    /// failure, no longer `refreshFailed` after a success, and otherwise
    /// what is `showing` already.
    public func problem<Message: Equatable>(showing: Message?, refreshFailed: Message) -> Message? {
        switch self {
        case .finished: showing == refreshFailed ? nil : showing
        case .interrupted: showing
        case .failed: refreshFailed
        }
    }
}
