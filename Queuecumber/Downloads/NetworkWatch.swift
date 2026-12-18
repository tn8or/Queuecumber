// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Network

/// Tells whether the device is on a network that "Wi-Fi only" downloads
/// may use: connected, not expensive (cellular, a hotspot) and not in Low
/// Data Mode. The same test the system applies to such transfers.
final class NetworkWatch: @unchecked Sendable {
    private let monitor = NWPathMonitor()

    /// Called on the main queue with the new answer, and once at the start.
    init(onChange: @escaping @MainActor @Sendable (Bool) -> Void) {
        monitor.pathUpdateHandler = { path in
            let free = Self.allowsWiFiOnlyTransfers(path)
            Task { @MainActor in onChange(free) }
        }
        monitor.start(queue: DispatchQueue(label: "dk.queuecumber.network"))
    }

    deinit { monitor.cancel() }

    static func allowsWiFiOnlyTransfers(_ path: NWPath) -> Bool {
        path.status == .satisfied && !path.isExpensive && !path.isConstrained
    }
}
