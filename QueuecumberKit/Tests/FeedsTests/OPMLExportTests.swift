// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Testing
@testable import Feeds

struct OPMLExportTests {
    private let shows = [
        OPMLExport.Show(title: "Pickled", feedURL: URL(string: "https://example.com/pickled.xml")!),
        OPMLExport.Show(title: "Brine & \"Co\" <live>", feedURL: URL(string: "https://example.org/feed?a=1&b=2")!),
        OPMLExport.Show(title: "Private", feedURL: URL(string: "https://user:secret@private.example.com/feed?token=x")!),
    ]

    @Test func importReadsTheExportBack() {
        let data = OPMLExport.document(for: shows)
        #expect(FeedListImport.addresses(in: data) == [
            "https://example.com/pickled.xml",
            "https://example.org/feed?a=1&b=2",
            "https://user:secret@private.example.com/feed?token=x",
        ])
    }

    @Test func escapesTitlesAndAddresses() throws {
        let text = try #require(String(data: OPMLExport.document(for: shows), encoding: .utf8))
        #expect(text.hasPrefix(#"<?xml version="1.0" encoding="UTF-8"?>"#))
        #expect(text.contains(#"text="Brine &amp; &quot;Co&quot; &lt;live&gt;""#))
        #expect(text.contains(#"xmlUrl="https://example.org/feed?a=1&amp;b=2""#))
    }

    @Test func dropsCharactersXMLDoesNotAllow() {
        #expect(OPMLExport.escape("A\u{0}B\u{1F}\nC\tD") == "AB C D")
    }

    @Test func emptyLibraryIsAValidFile() {
        let data = OPMLExport.document(for: [])
        let parser = XMLParser(data: data)
        #expect(parser.parse())
        #expect(FeedListImport.addresses(in: data).isEmpty)
    }

    @Test func fileNameCarriesTheDate() {
        let date = Date(timeIntervalSince1970: 1_796_000_000) // 2026-11-30 00:53 UTC, still the 29th west of UTC
        #expect(OPMLExport.fileName(on: date).hasPrefix("Queuecumber 2026-11-"))
        #expect(OPMLExport.fileName(on: date).hasSuffix(".opml"))
    }
}
