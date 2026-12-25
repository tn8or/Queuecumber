// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage
import Synchronization
import Testing
@testable import Sync

/// Where messages wait for a TV, in memory.
final class MemoryPairings: PairingServer {
    private let messages = Mutex<[String: Data]>([:])
    func leave(_ message: Data, for id: String) async throws { messages.withLock { $0[id] = message } }
    func message(for id: String) async throws -> Data? { messages.withLock { $0[id] } }
}

struct DevicePairingTests {
    private struct Pairings: Decodable {
        struct Pairing: Decodable { var privateKey, publicKey, qr, id, secret, message: String }
        var pairings: [Pairing]
    }

    private func data(hex: String) -> Data {
        Data(stride(from: 0, to: hex.count, by: 2).map { offset in
            let start = hex.index(hex.startIndex, offsetBy: offset)
            return UInt8(hex[start..<hex.index(start, offsetBy: 2)], radix: 16)!
        })
    }

    @Test func pairingWorksTheSameOnEveryPlatform() throws {
        let file = SharedSyncTests.directory.appendingPathComponent("pairing.json")
        let pairings = try JSONDecoder().decode(Pairings.self, from: Data(contentsOf: file)).pairings
        #expect(!pairings.isEmpty)
        for pairing in pairings {
            let waiting = try WaitingDevice(privateKey: data(hex: pairing.privateKey))
            #expect(waiting.qrText == pairing.qr)
            #expect(waiting.id == pairing.id)
            #expect(waiting.open(data(hex: pairing.message))?.bytes == data(hex: pairing.secret))
            #expect(DeviceInvitation(code: pairing.qr)?.id == pairing.id)
        }
    }

    @Test func onlyTheDeviceThatShowedTheCodeCanOpenTheSecret() throws {
        let waiting = WaitingDevice()
        let secret = SyncSecret.random()
        let invitation = try #require(DeviceInvitation(code: waiting.qrText))
        let message = try invitation.seal(secret)
        #expect(waiting.open(message) == secret)
        #expect(WaitingDevice().open(message) == nil)
        #expect(try invitation.seal(secret) != message, "a key of its own each time")

        var changed = message
        changed[changed.endIndex - 1] ^= 1
        #expect(waiting.open(changed) == nil)
        #expect(waiting.open(Data()) == nil)
        #expect(waiting.open(Data(count: message.count)) == nil)
    }

    @Test func theTwoKindsOfCodeArentMixedUp() {
        let code = WaitingDevice().qrText
        #expect(SyncSecret(code: code) == nil)
        #expect(DeviceInvitation(code: SyncSecret.random().qrText) == nil)
        #expect(DeviceInvitation(code: String(code.dropLast(2))) == nil)
        #expect(DeviceInvitation(code: "https://example.com/") == nil)
    }

    @Test func aTVJoinsWhenAPhoneScansItsCode() async throws {
        let folder = MemoryFolder()
        let pairings = MemoryPairings()
        func syncer(_ library: Library) -> GroupSyncer {
            GroupSyncer(library: library, secrets: MemorySecretStore(), pairings: pairings) { _ in folder }
        }
        let phoneLibrary = try Library.inMemory()
        try phoneLibrary.savePosition(75, for: "e", at: Date())
        let phone = syncer(phoneLibrary)
        let tvLibrary = try Library.inMemory()
        let tv = syncer(tvLibrary)

        let waiting = WaitingDevice()
        #expect(try await tv.invitation(for: waiting) == nil)
        let scanned = try #require(DeviceInvitation(code: waiting.qrText))
        await #expect(throws: GroupSyncError.self, "not in a group itself") { try await phone.invite(scanned) }

        try await phone.start(shareQueue: false)
        try await phone.invite(scanned)
        let secret = try #require(try await tv.invitation(for: waiting))
        try await tv.join(secret.code)
        #expect(await tv.sync(shareQueue: false) == .synced(received: 1))
        #expect(try tvLibrary.playState("e")?.position == 75)
    }
}
