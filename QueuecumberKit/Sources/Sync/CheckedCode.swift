// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CryptoKit
import Foundation

/// Bytes as a code to type or scan: Crockford's base32, with two check
/// bytes at the end that catch a typo.
enum CheckedCode {
    private static let checkBytes = 2
    /// No I, L, O or U to mix up.
    private static let alphabet = Array("0123456789ABCDEFGHJKMNPQRSTVWXYZ")

    static func encode(_ data: Data) -> String {
        var out = ""
        var buffer = 0
        var bits = 0
        for byte in data + check(data) {
            buffer = (buffer << 8 | Int(byte)) & 0xfff
            bits += 8
            while bits >= 5 {
                out.append(alphabet[(buffer >> (bits - 5)) & 31])
                bits -= 5
            }
        }
        if bits > 0 { out.append(alphabet[(buffer << (5 - bits)) & 31]) }
        return out
    }

    /// The bytes in a code, or nil when it isn't a whole, correct one.
    /// Spaces, dashes and case don't matter.
    static func decode(_ code: String, byteCount: Int) -> Data? {
        guard let decoded = bytes(code), decoded.count == byteCount + checkBytes else { return nil }
        let data = Data(decoded.prefix(byteCount))
        return check(data) == Data(decoded.suffix(checkBytes)) ? data : nil
    }

    private static func check(_ data: Data) -> Data { Data(SHA256.hash(data: data).prefix(checkBytes)) }

    private static func bytes(_ code: String) -> [UInt8]? {
        var out: [UInt8] = []
        var buffer = 0
        var bits = 0
        for character in code.uppercased() where !character.isWhitespace && character != "-" {
            let value: Int
            switch character {
            case "O": value = 0
            case "I", "L": value = 1
            default:
                guard let index = alphabet.firstIndex(of: character) else { return nil }
                value = index
            }
            buffer = (buffer << 5 | value) & 0xfff
            bits += 5
            if bits >= 8 {
                out.append(UInt8((buffer >> (bits - 8)) & 0xff))
                bits -= 8
            }
        }
        return out
    }
}
