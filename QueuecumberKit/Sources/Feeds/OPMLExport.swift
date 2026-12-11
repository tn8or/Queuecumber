// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Writes subscriptions as an OPML 2.0 file, the format other podcast apps
/// import. `FeedListImport` reads it back.
public enum OPMLExport {
    public struct Show: Equatable, Sendable {
        public var title: String
        public var feedURL: URL

        public init(title: String, feedURL: URL) {
            self.title = title
            self.feedURL = feedURL
        }
    }

    /// The OPML document for `shows`, in their order, as UTF-8.
    public static func document(for shows: [Show], created: Date = Date()) -> Data {
        var lines = [
            #"<?xml version="1.0" encoding="UTF-8"?>"#,
            #"<opml version="2.0">"#,
            "  <head>",
            "    <title>Queuecumber Subscriptions</title>",
            "    <dateCreated>\(rfc822(created))</dateCreated>",
            "  </head>",
            "  <body>",
        ]
        for show in shows {
            let title = escape(show.title)
            let url = escape(show.feedURL.absoluteString)
            lines.append(#"    <outline type="rss" text="\#(title)" title="\#(title)" xmlUrl="\#(url)"/>"#)
        }
        lines.append("  </body>")
        lines.append("</opml>")
        return Data((lines.joined(separator: "\n") + "\n").utf8)
    }

    /// The file name to share the export under, such as
    /// `Queuecumber 2026-12-11.opml`.
    public static func fileName(on date: Date = Date()) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        return "Queuecumber \(formatter.string(from: date)).opml"
    }

    /// Text safe inside a double-quoted XML attribute. Control characters
    /// XML 1.0 doesn't allow are dropped; new lines and tabs become spaces.
    static func escape(_ text: String) -> String {
        var result = ""
        result.reserveCapacity(text.count)
        for scalar in text.unicodeScalars {
            switch scalar {
            case "&": result += "&amp;"
            case "<": result += "&lt;"
            case ">": result += "&gt;"
            case "\"": result += "&quot;"
            case "'": result += "&apos;"
            case "\n", "\r", "\t": result += " "
            default:
                if scalar.value < 0x20 || scalar.value == 0xFFFE || scalar.value == 0xFFFF { continue }
                result.unicodeScalars.append(scalar)
            }
        }
        return result
    }

    private static func rfc822(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        return formatter.string(from: date)
    }
}
