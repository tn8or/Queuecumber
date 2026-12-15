// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Testing
@testable import Feeds

/// The test data the iOS and Android apps share (shared-tests/ at the
/// repository root). The Android tests check the same files, so the two
/// implementations can't drift apart: change a rule on one side and the
/// other side's tests fail until it's changed there too.
enum Shared {
    static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent() // FeedsTests
        .deletingLastPathComponent() // Tests
        .deletingLastPathComponent() // QueuecumberKit
        .deletingLastPathComponent() // repository
        .appendingPathComponent("shared-tests")

    static func data(_ path: String) throws -> Data {
        try Data(contentsOf: directory.appendingPathComponent(path))
    }

    static func json(_ path: String) throws -> Any {
        try JSONSerialization.jsonObject(with: data(path), options: [.fragmentsAllowed])
    }

    static func cases(_ path: String, _ key: String) throws -> [[String: Any]] {
        let root = try #require(json(path) as? [String: Any])
        return try #require(root[key] as? [[String: Any]])
    }

    static func pairs(_ path: String, _ key: String) throws -> [[Any]] {
        let root = try #require(json(path) as? [String: Any])
        return try #require(root[key] as? [[Any]])
    }
}

/// A JSON value as a String, or nil for null or a missing key.
func sharedText(_ value: Any?) -> String? { value as? String }
func sharedNumber(_ value: Any?) -> Double? { (value as? NSNumber)?.doubleValue }
func orNull(_ value: Any?) -> Any { value ?? NSNull() }
/// A URL from the test data. One #require can't hold another, so this does the unwrapping inside.
func sharedURL(_ value: Any?) -> URL? { sharedText(value).flatMap { URL(string: $0) } }

struct SharedFeedTests {
    @Test func normalisesFeedAddresses() throws {
        for item in try Shared.cases("feeds/urls.json", "normalise") {
            let input = try #require(sharedText(item["input"]))
            if let error = sharedText(item["error"]) {
                do {
                    _ = try FeedURL.normalise(input)
                    Issue.record("expected \(error) for '\(input)'")
                } catch let failure as FeedURLError {
                    let name = switch failure {
                    case .invalid: "invalid"
                    case .unsupportedScheme(let scheme): "unsupportedScheme:\(scheme)"
                    }
                    #expect(name == error, "\(input)")
                }
                continue
            }
            let url = try FeedURL.normalise(input)
            #expect(url.absoluteString == sharedText(item["normalised"]), "\(input)")
            #expect(FeedURL.wasUpgraded(input) == (item["upgraded"] as? Bool), "\(input)")
            #expect(Keys.podcastKey(feedURL: url) == sharedText(item["podcastKey"]), "\(input)")
        }
    }

    @Test func derivesEpisodeKeys() throws {
        for item in try Shared.cases("feeds/urls.json", "episodeKeys") {
            let key = Keys.episodeKey(podcastKey: try #require(sharedText(item["podcastKey"])), guid: try #require(sharedText(item["guid"])))
            #expect(key == sharedText(item["episodeKey"]))
        }
    }

    @Test func handlesLoginsInAddresses() throws {
        for item in try Shared.cases("feeds/urls.json", "credentials") {
            let url = try #require(sharedURL(item["url"]))
            let credentials = FeedURL.credentials(of: url)
            #expect(credentials?.user == sharedText(item["user"]), "\(url)")
            #expect(credentials?.password == sharedText(item["password"]), "\(url)")
            #expect(FeedURL.withoutCredentials(url).absoluteString == sharedText(item["withoutCredentials"]), "\(url)")
            #expect(FeedURL.redacted(url) == sharedText(item["redacted"]), "\(url)")
        }
    }

    @Test func keepsRedirectsSecure() throws {
        for item in try Shared.cases("feeds/urls.json", "redirects") {
            let target = try #require(sharedText(item["target"]))
            var request = URLRequest(url: try #require(URL(string: target)))
            request.setValue("Basic dXNlcjpwYXNz", forHTTPHeaderField: "Authorization")
            let secure = FeedURL.secureRedirect(request, credentialHost: sharedText(item["credentialHost"]))
            #expect(secure?.url?.absoluteString == sharedText(item["url"]), "\(target)")
            if let secure, let keeps = item["keepsAuthorization"] as? Bool {
                #expect((secure.value(forHTTPHeaderField: "Authorization") != nil) == keeps, "\(target)")
            }
        }
    }

    @Test func parsesValues() throws {
        for pair in try Shared.pairs("feeds/values.json", "durations") {
            let input = try #require(sharedText(pair[0]))
            #expect(ITunesDuration.parse(input) == sharedNumber(pair[1]), "\(input)")
        }
        let dates = RFC822DateParser()
        for pair in try Shared.pairs("feeds/values.json", "dates") {
            let input = try #require(sharedText(pair[0]))
            #expect(dates.parse(input)?.timeIntervalSince1970 == sharedNumber(pair[1]), "\(input)")
        }
        for pair in try Shared.pairs("feeds/values.json", "plainText") {
            let input = try #require(sharedText(pair[0]))
            #expect(PlainText.from(input) == sharedText(pair[1]), "\(input)")
        }
    }

    @Test func parsesFeeds() throws {
        let folder = Shared.directory.appendingPathComponent("feeds/parse")
        let names = try FileManager.default.contentsOfDirectory(atPath: folder.path)
            .filter { $0.hasSuffix(".xml") }
            .map { String($0.dropLast(4)) }
            .sorted()
        #expect(!names.isEmpty)
        for name in names {
            let expected = try #require(Shared.json("feeds/parse/\(name).expected.json") as? NSDictionary)
            let actual: [String: Any]
            do {
                actual = Self.json(try FeedParser.parse(Shared.data("feeds/parse/\(name).xml")))
            } catch FeedParseError.notAFeed {
                actual = ["error": "notAFeed"]
            } catch FeedParseError.malformed(_) {
                actual = ["error": "malformed"]
            }
            #expect(NSDictionary(dictionary: actual).isEqual(expected), "\(name): \(Self.describe(actual))")
        }
    }

    @Test func importsFeedLists() throws {
        for item in try Shared.cases("feeds/import.json", "text") {
            let input = try #require(sharedText(item["text"]))
            #expect(FeedListImport.addresses(in: input) == (item["addresses"] as? [String]), "\(input)")
        }
        for item in try Shared.cases("feeds/import.json", "files") {
            let file = try #require(sharedText(item["file"]))
            #expect(FeedListImport.addresses(in: try Shared.data("feeds/\(file)")) == (item["addresses"] as? [String]), "\(file)")
        }
    }

    @Test func exportsOPML() throws {
        let export = try #require(Shared.json("feeds/opml-export.json") as? [String: Any])
        let shows = try #require(export["shows"] as? [[String: Any]]).map {
            OPMLExport.Show(title: sharedText($0["title"]) ?? "", feedURL: URL(string: sharedText($0["feedUrl"]) ?? "")!)
        }
        let created = Date(timeIntervalSince1970: try #require(sharedNumber(export["created"])))
        let document = OPMLExport.document(for: shows, created: created)
        #expect(String(decoding: document, as: UTF8.self) == sharedText(export["document"]))
    }

    @Test func choosesShareLinks() throws {
        for item in try Shared.cases("feeds/share-links.json", "show") {
            let website = sharedText(item["website"]).flatMap { URL(string: $0) }
            let feed = try #require(sharedURL(item["feed"]))
            #expect(ShareLinks.show(website: website, feed: feed)?.absoluteString == sharedText(item["link"]), "\(item)")
            #expect(ShareLinks.feedToMention(website: website, feed: feed)?.absoluteString == sharedText(item["feedToMention"]), "\(item)")
        }
        for item in try Shared.cases("feeds/share-links.json", "episode") {
            let page = sharedText(item["page"]).flatMap { URL(string: $0) }
            let enclosure = try #require(sharedURL(item["enclosure"]))
            let feed = try #require(sharedURL(item["feed"]))
            #expect(ShareLinks.episode(page: page, enclosure: enclosure, feed: feed)?.absoluteString == sharedText(item["link"]), "\(item)")
        }
        for pair in try Shared.pairs("feeds/share-links.json", "isPrivate") {
            let url = try #require(sharedURL(pair[0]))
            #expect(ShareLinks.isPrivate(url) == (pair[1] as? Bool), "\(url)")
        }
    }

    static func json(_ feed: ParsedFeed) -> [String: Any] {
        [
            "title": feed.title,
            "author": orNull(feed.author),
            "artworkUrl": orNull(feed.artworkURL?.absoluteString),
            "podcastGuid": orNull(feed.podcastGUID),
            "websiteUrl": orNull(feed.websiteURL?.absoluteString),
            "description": orNull(feed.description),
            "episodes": feed.episodes.map { episode -> [String: Any] in
                [
                    "guid": episode.guid,
                    "title": episode.title,
                    "publishedAt": orNull(episode.publishedAt?.timeIntervalSince1970),
                    "duration": orNull(episode.duration),
                    "enclosure": [
                        "url": episode.enclosure.url.absoluteString,
                        "length": orNull(episode.enclosure.length),
                        "mimeType": orNull(episode.enclosure.mimeType),
                    ] as [String: Any],
                    "summary": orNull(episode.summary),
                    "artworkUrl": orNull(episode.artworkURL?.absoluteString),
                    "showNotes": orNull(episode.showNotes),
                    "keywords": episode.keywords,
                    "link": orNull(episode.link?.absoluteString),
                ]
            },
        ]
    }

    static func describe(_ value: [String: Any]) -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: value, options: [.sortedKeys, .prettyPrinted]) else { return "\(value)" }
        return String(decoding: data, as: UTF8.self)
    }
}
