// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

#if canImport(FoundationModels) && !os(tvOS)
import FoundationModels
#endif

/// Whether the device's own model (Apple Intelligence, Gemini Nano on
/// Android) can find topics. The same on Android, tested against
/// shared-tests/topics/model.json.
public enum TopicModel: String, Sendable {
    case ready
    /// The device supports it and is getting it ready.
    case onItsWay
    /// Not on this device, or switched off.
    case unavailable

    /// Whether Profile says the model is on its way, beside what topics are found with.
    public func saysOnItsWay(foundWithModel: Bool) -> Bool {
        self == .onItsWay && !foundWithModel
    }

    /// Apple Intelligence on this device now, and why it can't be used, for the log.
    public static var current: (model: TopicModel, reason: String?) {
        #if canImport(FoundationModels) && !os(tvOS)
        switch SystemLanguageModel.default.availability {
        case .available: return (.ready, nil)
        case .unavailable(.modelNotReady): return (.onItsWay, "modelNotReady")
        case let .unavailable(reason): return (.unavailable, String(describing: reason))
        }
        #else
        return (.unavailable, "not on this platform")
        #endif
    }
}
