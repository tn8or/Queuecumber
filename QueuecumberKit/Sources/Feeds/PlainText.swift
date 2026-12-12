// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Readable text from the HTML that feeds put in descriptions.
public enum PlainText {
    /// Tags out (paragraphs and line breaks become new lines), common
    /// entities decoded, runs of spaces and blank lines collapsed.
    public static func from(_ html: String) -> String {
        var text = html.replacingOccurrences(of: "\r\n", with: "\n")
        text = text.replacingOccurrences(
            of: "<\\s*(br|/p|/li|/div|/h[1-6])\\b[^>]*>",
            with: "\n", options: [.regularExpression, .caseInsensitive]
        )
        text = text.replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
        text = decodeEntities(text)
        let lines = text.components(separatedBy: .newlines).map {
            $0.replacingOccurrences(of: "[ \\t\\u{00A0}]+", with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespaces)
        }
        // At most one empty line between paragraphs.
        var result: [String] = []
        for line in lines where !(line.isEmpty && (result.last?.isEmpty ?? true)) {
            result.append(line)
        }
        while result.last?.isEmpty == true { result.removeLast() }
        return result.joined(separator: "\n")
    }

    static func decodeEntities(_ text: String) -> String {
        guard text.contains("&") else { return text }
        let named = [
            "&lt;": "<", "&gt;": ">", "&quot;": "\"", "&apos;": "'", "&nbsp;": " ",
            "&aelig;": "æ", "&oslash;": "ø", "&aring;": "å", "&AElig;": "Æ", "&Oslash;": "Ø", "&Aring;": "Å",
            "&hellip;": "…", "&ndash;": "–", "&mdash;": "—",
            "&rsquo;": "’", "&lsquo;": "‘", "&rdquo;": "”", "&ldquo;": "“",
        ]
        var result = text
        for (entity, value) in named {
            result = result.replacingOccurrences(of: entity, with: value)
        }
        // Numeric entities: &#228; and &#xE4;
        if let regex = try? NSRegularExpression(pattern: "&#([xX]?)([0-9a-fA-F]+);") {
            let source = result as NSString
            var output = ""
            var last = 0
            for match in regex.matches(in: result, range: NSRange(location: 0, length: source.length)) {
                output += source.substring(with: NSRange(location: last, length: match.range.location - last))
                let hex = !source.substring(with: match.range(at: 1)).isEmpty
                let digits = source.substring(with: match.range(at: 2))
                if let code = UInt32(digits, radix: hex ? 16 : 10), let scalar = Unicode.Scalar(code) {
                    output += String(Character(scalar))
                } else {
                    output += source.substring(with: match.range)
                }
                last = match.range.location + match.range.length
            }
            output += source.substring(from: last)
            result = output
        }
        // Last, so "&amp;lt;" stays "&lt;" as written.
        return result.replacingOccurrences(of: "&amp;", with: "&")
    }
}
