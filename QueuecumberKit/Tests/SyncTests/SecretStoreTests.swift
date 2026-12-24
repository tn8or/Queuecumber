// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Sync
import Testing

// The keychain needs an app around the tests, which the simulators' package
// tests haven't got: there it answers errSecMissingEntitlement (-34018).
struct SecretStoreTests {
    @Test func keepsTheSecretUntilItsDeleted() throws {
        let store = KeychainSecretStore(service: "dk.queuecumber.tests")
        do {
            _ = try store.load()
        } catch let failure as KeychainSecretStore.Failure where failure.status == -34018 {
            return
        }
        for secret in [SyncSecret.random(), SyncSecret.random()] {
            try store.save(secret)
            #expect(try store.load() == secret)
        }
        try store.delete()
        #expect(try store.load() == nil)
    }
}
