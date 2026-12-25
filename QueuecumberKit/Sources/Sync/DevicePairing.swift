// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CryptoKit
import Foundation

/// A device without a camera (Apple TV) waiting to be let into a group. It
/// shows a one-time public key as a QR code, and a phone in the group leaves
/// the group's secret on the server, sealed to that key (sync-server/README.md).
/// So the secret itself is never on the TV's screen.
public struct WaitingDevice: Sendable {
    private let key: P256.KeyAgreement.PrivateKey

    public init() { key = P256.KeyAgreement.PrivateKey() }

    init(privateKey: Data) throws { key = try P256.KeyAgreement.PrivateKey(rawRepresentation: privateKey) }

    /// For the QR code. Plain text, not a link, like a group's own.
    public var qrText: String { PairingKeys.qrPrefix + CheckedCode.encode(key.publicKey.rawRepresentation) }

    /// Where the message is left. Only who saw the code can work it out.
    var id: String { PairingKeys.id(of: key.publicKey) }

    /// The secret in a message, or nil when it wasn't sealed for this device.
    func open(_ message: Data) -> SyncSecret? {
        let message = Data(message)
        guard message.count > PairingKeys.publicKeyBytes,
              let sender = try? P256.KeyAgreement.PublicKey(rawRepresentation: message.prefix(PairingKeys.publicKeyBytes)),
              let shared = try? key.sharedSecretFromKeyAgreement(with: sender),
              let box = try? AES.GCM.SealedBox(combined: message.dropFirst(PairingKeys.publicKeyBytes)),
              let secret = try? AES.GCM.open(box, using: PairingKeys.sealing(shared, to: key.publicKey, from: sender))
        else { return nil }
        return SyncSecret(bytes: secret)
    }
}

/// The scanned code of a waiting device.
public struct DeviceInvitation: Sendable {
    private let device: P256.KeyAgreement.PublicKey

    /// Nil when it isn't the code of a waiting device.
    public init?(code: String) {
        let text = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.hasPrefix(PairingKeys.qrPrefix),
              let raw = CheckedCode.decode(String(text.dropFirst(PairingKeys.qrPrefix.count)), byteCount: PairingKeys.publicKeyBytes),
              let device = try? P256.KeyAgreement.PublicKey(rawRepresentation: raw) else { return nil }
        self.device = device
    }

    var id: String { PairingKeys.id(of: device) }

    /// The group's secret, for the waiting device alone.
    func seal(_ secret: SyncSecret) throws -> Data {
        let sender = P256.KeyAgreement.PrivateKey()
        let shared = try sender.sharedSecretFromKeyAgreement(with: device)
        let key = PairingKeys.sealing(shared, to: device, from: sender.publicKey)
        // Never nil with the standard 12-byte nonce.
        return try sender.publicKey.rawRepresentation + AES.GCM.seal(secret.bytes, using: key).combined!
    }
}

private enum PairingKeys {
    static let qrPrefix = "QCPAIR1:"
    /// x and y, 32 bytes each.
    static let publicKeyBytes = 64

    static func id(of device: P256.KeyAgreement.PublicKey) -> String {
        HKDF<SHA256>.deriveKey(
            inputKeyMaterial: SymmetricKey(data: device.rawRepresentation), info: Data("queuecumber-sync/1/pairing/id".utf8), outputByteCount: 32
        ).withUnsafeBytes { $0.map { String(format: "%02x", $0) }.joined() }
    }

    static func sealing(
        _ shared: SharedSecret, to device: P256.KeyAgreement.PublicKey, from sender: P256.KeyAgreement.PublicKey
    ) -> SymmetricKey {
        shared.hkdfDerivedSymmetricKey(
            using: SHA256.self, salt: device.rawRepresentation + sender.rawRepresentation,
            sharedInfo: Data("queuecumber-sync/1/pairing/key".utf8), outputByteCount: 32
        )
    }
}

/// Where a phone leaves a message for a waiting device.
public protocol PairingServer: Sendable {
    func leave(_ message: Data, for id: String) async throws
    /// The message, or nil when there is none yet.
    func message(for id: String) async throws -> Data?
}

/// The sync server's pairings. It's shown neither the group's token nor the
/// waiting device's key.
public struct SyncServerPairings: PairingServer {
    private let pairings: URL
    private let session: URLSession

    public init() { self.init(address: ServerFolder.address, session: ServerFolder.session) }

    init(address: URL, session: URLSession) {
        pairings = address.appending(path: "v1/pairings")
        self.session = session
    }

    public func leave(_ message: Data, for id: String) async throws {
        _ = try await session.syncServerCall("PUT", pairings.appending(path: id), body: message)
    }

    public func message(for id: String) async throws -> Data? {
        do {
            return try await session.syncServerCall("GET", pairings.appending(path: id))
        } catch GroupSyncError.server(status: 404) {
            return nil
        }
    }
}
