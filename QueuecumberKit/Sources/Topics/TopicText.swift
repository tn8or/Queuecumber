// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// The text topics are found in: the episode's title, its show notes with
/// the HTML, links and usual boilerplate (sponsors, "follow us", codes)
/// taken out, and the feed's own keywords. Only what the feed already
/// gave this device; nothing is fetched for it.
public struct TopicText: Equatable, Sendable {
    public var title: String
    public var body: String
    public var keywords: [String]
    /// The show's name, which is never a topic of its episodes.
    public var show: String

    public init(title: String, body: String, keywords: [String] = [], show: String = "") {
        self.title = title
        self.body = body
        self.keywords = keywords
        self.show = show
    }

    /// The longer of the cleaned show notes and description, cut at about
    /// `maxBodyLength` characters.
    public init(episode: Episode, show: String = "", maxBodyLength: Int = 2_000) {
        let notes = episode.showNotes.map(Self.clean) ?? ""
        let summary = episode.summary.map(Self.clean) ?? ""
        let body = notes.count >= summary.count ? notes : summary
        self.init(
            title: episode.title.trimmingCharacters(in: .whitespacesAndNewlines),
            body: String(body.prefix(maxBodyLength)),
            keywords: episode.keywords,
            show: show
        )
    }

    /// Changes when the text does, so changed show notes are tagged again.
    /// FNV-1a: stable across launches, unlike `hashValue`.
    public var hash: String {
        var value: UInt64 = 0xcbf2_9ce4_8422_2325
        let joined = ([title, body] + keywords).joined(separator: "\u{1F}")
        for byte in joined.utf8 {
            value ^= UInt64(byte)
            value = value &* 0x0000_0100_0000_01B3
        }
        return String(value, radix: 16)
    }

    public var isEmpty: Bool { title.isEmpty && body.isEmpty && keywords.isEmpty }

    /// What a model is told about the episode: only its own text. Topics of
    /// other episodes must stay out, as the model answers with them: every
    /// episode then gets the same few, which makes them more common still.
    /// `TopicNames.tidy` gives a known topic its spelling afterwards.
    func prompt(maxBodyLength: Int) -> String {
        var prompt = "Title: \(title)\n"
        if !keywords.isEmpty { prompt += "Feed keywords: \(keywords.prefix(10).joined(separator: ", "))\n" }
        if !body.isEmpty { prompt += "Show notes:\n\(body.prefix(maxBodyLength))\n" }
        return prompt
    }

    // MARK: Cleaning

    /// Lines with any of these are ads, calls to action or credits, not
    /// what the episode is about. Lower case; Danish and English.
    static let boilerplate = [
        "sponsor", "annonce", "reklame", "promo code", "promokode", "rabatkode", "discount code",
        "use code", "brug koden", "patreon", "support the show", "support us", "støt podcasten", "støt os",
        "follow us", "følg os", "subscribe", "abonnér", "abonner på", "rate and review", "rate us",
        "giv os en anmeldelse", "ad choices", "privacy policy", "privatlivspolitik", "acast", "podtrac",
        "omny", "megaphone", "simplecast", "libsyn", "hosted on", "hosted by", "learn more about",
        "instagram", "facebook", "twitter", "tiktok", "youtube", "linkedin", "newsletter", "nyhedsbrev",
        "produced by", "produceret af", "redigeret af", "edited by", "music by", "musik:", "copyright",
        "©", "all rights reserved", "transcript", "timestamps", "chapters:", "kapitler:",
    ]

    /// Plain text from show notes: HTML and links out, entities decoded,
    /// boilerplate lines dropped.
    static func clean(_ html: String) -> String {
        var text = html
        // Block elements become line breaks, so boilerplate stays on its own line.
        text = text.replacingOccurrences(
            of: "<\\s*(br|/p|p|/li|li|/div|div|/h[1-6]|h[1-6]|/tr|hr)\\b[^>]*>",
            with: "\n", options: [.regularExpression, .caseInsensitive]
        )
        text = text.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
        text = decodeEntities(text)
        text = text.replacingOccurrences(of: "(https?://|www\\.)\\S+", with: " ", options: [.regularExpression, .caseInsensitive])
        text = text.replacingOccurrences(of: "\\S+@\\S+\\.\\S+", with: " ", options: .regularExpression)

        let lines = text.components(separatedBy: .newlines).compactMap { line -> String? in
            let collapsed = line
                .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespaces)
            guard !collapsed.isEmpty else { return nil }
            let lower = collapsed.lowercased()
            if boilerplate.contains(where: { lower.contains($0) }) { return nil }
            // Lines of only punctuation, numbers or a timestamp.
            guard collapsed.contains(where: \.isLetter) else { return nil }
            return collapsed
        }
        return lines.joined(separator: "\n")
    }

    static func decodeEntities(_ text: String) -> String {
        guard text.contains("&") else { return text }
        let named = [
            "&amp;": "&", "&lt;": "<", "&gt;": ">", "&quot;": "\"", "&apos;": "'", "&#39;": "'",
            "&nbsp;": " ", "&aelig;": "æ", "&oslash;": "ø", "&aring;": "å", "&AElig;": "Æ",
            "&Oslash;": "Ø", "&Aring;": "Å", "&hellip;": "…", "&ndash;": "–", "&mdash;": "—",
            "&rsquo;": "’", "&lsquo;": "‘", "&rdquo;": "”", "&ldquo;": "“",
        ]
        var result = text
        for (entity, value) in named where entity != "&amp;" {
            result = result.replacingOccurrences(of: entity, with: value)
        }
        // Numeric entities: &#228; and &#xE4;
        if let regex = try? NSRegularExpression(pattern: "&#(x?)([0-9a-fA-F]+);") {
            let source = result as NSString
            var output = ""
            var last = 0
            for match in regex.matches(in: result, range: NSRange(location: 0, length: source.length)) {
                output += source.substring(with: NSRange(location: last, length: match.range.location - last))
                let hex = source.substring(with: match.range(at: 1)) == "x"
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
