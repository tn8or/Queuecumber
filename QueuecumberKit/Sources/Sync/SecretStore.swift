// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Security

/// Where this device keeps its group's secret.
public protocol SecretStore: Sendable {
    /// The secret, or nil when this device has none.
    func load() throws -> SyncSecret?
    func save(_ secret: SyncSecret) throws
    func delete() throws
}

/// The secret in the keychain, on this device only: never in iCloud
/// Keychain, and a new device restored from a backup has to be connected
/// again. Readable while locked, for the background refresh.
public struct KeychainSecretStore: SecretStore {
    public struct Failure: Error {
        public let status: OSStatus
    }

    private let service: String

    public init(service: String = "dk.queuecumber.sync-secret") {
        self.service = service
    }

    private var item: [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: service, kSecAttrAccount: "group", kSecUseDataProtectionKeychain: true]
    }

    public func load() throws -> SyncSecret? {
        var found: CFTypeRef?
        let query = item.merging([kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]) { $1 }
        switch SecItemCopyMatching(query as CFDictionary, &found) {
        case errSecSuccess: return (found as? Data).flatMap(SyncSecret.init(bytes:))
        case errSecItemNotFound: return nil
        case let status: throw Failure(status: status)
        }
    }

    public func save(_ secret: SyncSecret) throws {
        try delete()
        let new = item.merging([kSecValueData: secret.bytes, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]) { $1 }
        let status = SecItemAdd(new as CFDictionary, nil)
        guard status == errSecSuccess else { throw Failure(status: status) }
    }

    public func delete() throws {
        let status = SecItemDelete(item as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure(status: status) }
    }
}
