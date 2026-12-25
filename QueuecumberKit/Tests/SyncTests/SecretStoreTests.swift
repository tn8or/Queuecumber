// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Security
import Sync
import Testing

struct SecretStoreTests {
    private static let store = KeychainSecretStore(service: "dk.queuecumber.tests")

    /// The keychain only takes secrets from a signed app. Package tests
    /// usually run outside one, and then every write is refused with this.
    private static let keychainIsOpen: Bool = {
        do {
            try store.save(.random())
        } catch let failure as KeychainSecretStore.Failure where failure.status == errSecMissingEntitlement {
            return false
        } catch {}
        return true
    }()

    @Test(.enabled(if: keychainIsOpen, "No keychain outside a signed app"))
    func keepsTheSecretUntilItsDeleted() throws {
        for secret in [SyncSecret.random(), SyncSecret.random()] {
            try Self.store.save(secret)
            #expect(try Self.store.load() == secret)
        }
        try Self.store.delete()
        #expect(try Self.store.load() == nil)
    }
}
