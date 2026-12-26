// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CryptoKit
import Foundation

/// What a group of devices shares, and all it takes to be in it: 32 random
/// bytes, made by the first device and shown to the others as a QR code or a
/// code to type. The key and the access token both come from it (HKDF, see
/// sync-server/README.md), so the server can be shown the token without
/// learning the key.
public struct SyncSecret: Equatable, Sendable, CustomStringConvertible {
    static let byteCount = 32
    private static let qrPrefix = "QCSYNC1:"

    public let bytes: Data

    public init?(bytes: Data) {
        guard bytes.count == Self.byteCount else { return nil }
        self.bytes = Data(bytes)
    }

    public static func random() -> SyncSecret {
        SyncSecret(bytes: SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) })!
    }

    /// The secret in a typed or scanned code, or nil when it isn't a whole,
    /// correct one. Spaces, dashes and case don't matter.
    public init?(code: String) {
        var text = code.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.hasPrefix(Self.qrPrefix) { text.removeFirst(Self.qrPrefix.count) }
        guard let secret = CheckedCode.decode(text, byteCount: Self.byteCount) else { return nil }
        self.init(bytes: secret)
    }

    /// For `SyncCrypto`. Never leaves the device.
    public var encryptionKey: SymmetricKey { derive("queuecumber-sync/1/encryption") }

    /// What the server asks for: 64 hex digits.
    public var accessToken: String {
        derive("queuecumber-sync/1/access").withUnsafeBytes { $0.map { String(format: "%02x", $0) }.joined() }
    }

    /// The secret as a code to type, in groups of five. Two check bytes at
    /// the end catch a typo.
    public var code: String { Self.inGroups(CheckedCode.encode(bytes)) }

    /// A code as far as it's typed, in groups like `code`. A dash only comes
    /// once the next group has begun, so delete always takes a character away.
    public static func grouped(_ typed: String) -> String {
        var text = typed.uppercased().filter { !$0.isWhitespace && $0 != "-" }
        if text.hasPrefix(qrPrefix) { text.removeFirst(qrPrefix.count) }
        return inGroups(text)
    }

    /// What a code in a text field becomes when `typed` replaces `range`, and
    /// where the cursor goes: after the character it was after. In UTF-16, like UIKit.
    public static func edited(_ shown: String, replacing range: NSRange, with typed: String) -> (text: String, cursor: Int) {
        let old = shown as NSString
        var range = range
        // Deleting just a dash would put it straight back, so take the character before it.
        if typed.isEmpty, range.location > 0, old.substring(with: range) == "-" {
            range = NSRange(location: range.location - 1, length: 2)
        }
        return (grouped(old.replacingCharacters(in: range, with: typed)), grouped(old.substring(to: range.location) + typed).utf16.count)
    }

    private static func inGroups(_ code: String) -> String {
        let text = Array(code)
        return stride(from: 0, to: text.count, by: 5).map { String(text[$0..<min($0 + 5, text.count)]) }.joined(separator: "-")
    }

    /// For a QR code. Plain text, not a link, so the Camera app doesn't send it to a website.
    public var qrText: String { Self.qrPrefix + CheckedCode.encode(bytes) }

    /// Keeps the secret out of logs.
    public var description: String { "SyncSecret" }

    private func derive(_ info: String) -> SymmetricKey {
        HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: bytes), info: Data(info.utf8), outputByteCount: 32)
    }
}

/// Encrypts what goes to the sync server on the device, with AES-256-GCM, so
/// the server only ever stores data it can't read. A sealed file is a random
/// 12-byte nonce followed by the ciphertext and its tag. The file's name is
/// bound to it, so the server can't pass one file off as another.
public struct SyncCrypto: Sendable {
    /// How much bigger a sealed file is than its contents.
    static let overhead = 12 + 16

    private let key: SymmetricKey

    public init(key: SymmetricKey) {
        self.key = key
    }

    public func seal(_ plain: Data, name: String) throws -> Data {
        // Never nil with the standard 12-byte nonce.
        try AES.GCM.seal(plain, using: key, authenticating: Data(name.utf8)).combined!
    }

    /// Throws for another key, a changed file or another file's name.
    public func open(_ sealed: Data, name: String) throws -> Data {
        try AES.GCM.open(AES.GCM.SealedBox(combined: sealed), using: key, authenticating: Data(name.utf8))
    }
}
