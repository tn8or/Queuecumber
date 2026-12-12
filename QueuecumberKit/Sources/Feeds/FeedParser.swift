// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

public enum FeedParseError: Error, Equatable, Sendable {
    /// The document isn't well-formed XML.
    case malformed(line: Int)
    /// Well-formed, but not an RSS feed (an HTML page, an Atom feed, ...).
    case notAFeed
}

/// Parses RSS 2.0 podcast feeds, including the iTunes and Podcasting 2.0
/// namespaces. Items without a playable enclosure are left out.
public enum FeedParser {
    public static func parse(_ data: Data) throws -> ParsedFeed {
        let parser = XMLParser(data: data)
        parser.shouldProcessNamespaces = true
        parser.shouldResolveExternalEntities = false
        let delegate = RSSDelegate()
        parser.delegate = delegate
        guard parser.parse() else {
            throw FeedParseError.malformed(line: parser.lineNumber)
        }
        guard delegate.sawChannel, let feed = delegate.feed() else {
            throw FeedParseError.notAFeed
        }
        return feed
    }
}

private enum Namespace {
    static let itunes = "http://www.itunes.com/dtds/podcast-1.0.dtd"
    static let podcast = "https://podcastindex.org/namespace/1.0"
    static let content = "http://purl.org/rss/1.0/modules/content/"
}

private final class RSSDelegate: NSObject, XMLParserDelegate {
    private(set) var sawChannel = false

    private var path: [String] = []
    private var text = ""

    private var title: String?
    private var author: String?
    private var artworkURL: URL?
    private var imageURLFromRSS: URL?
    private var podcastGUID: String?
    private var websiteURL: URL?
    private var channelDescription: String?
    private var channelSummary: String?
    private var episodes: [ParsedEpisode] = []

    private var item: ItemBuilder?
    private let dates = RFC822DateParser()

    private struct ItemBuilder {
        var guid: String?
        var title: String?
        var pubDate: String?
        var duration: String?
        var enclosure: Enclosure?
        var description: String?
        var itunesSummary: String?
        var showNotes: String?
        var keywords: [String] = []
        var artworkURL: URL?
        var link: URL?
    }

    func feed() -> ParsedFeed? {
        guard let title else { return nil }
        return ParsedFeed(
            title: title,
            author: author,
            artworkURL: artworkURL ?? imageURLFromRSS,
            podcastGUID: podcastGUID,
            episodes: episodes,
            websiteURL: websiteURL,
            description: (channelDescription ?? channelSummary).map(PlainText.from).flatMap(\.nilIfEmpty)
        )
    }

    private func key(_ name: String, _ namespace: String?) -> String {
        switch namespace {
        case Namespace.itunes: "itunes:\(name)"
        case Namespace.podcast: "podcast:\(name)"
        case Namespace.content: "content:\(name)"
        case nil, "": name
        default: "other:\(name)"
        }
    }

    func parser(
        _ parser: XMLParser,
        didStartElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?,
        attributes: [String: String] = [:]
    ) {
        let name = key(elementName, namespaceURI)
        path.append(name)
        text = ""

        switch name {
        case "channel":
            sawChannel = true
        case "item":
            item = ItemBuilder()
        case "enclosure" where item != nil:
            if let raw = attributes["url"], let url = URL(string: raw.trimmingCharacters(in: .whitespaces)) {
                item?.enclosure = Enclosure(
                    url: url,
                    length: attributes["length"].flatMap { Int64($0) }.flatMap { $0 > 0 ? $0 : nil },
                    mimeType: attributes["type"]
                )
            }
        case "itunes:image":
            let url = attributes["href"].flatMap { URL(string: $0.trimmingCharacters(in: .whitespaces)) }
            if item != nil {
                item?.artworkURL = url
            } else if let url {
                artworkURL = url
            }
        default:
            break
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        text += string
    }

    func parser(_ parser: XMLParser, foundCDATA CDATABlock: Data) {
        text += String(decoding: CDATABlock, as: UTF8.self)
    }

    func parser(
        _ parser: XMLParser,
        didEndElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?
    ) {
        let name = key(elementName, namespaceURI)
        let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
        defer {
            path.removeLast()
            text = ""
        }
        let parent = path.dropLast().last

        if item != nil {
            switch name {
            case "item":
                finishItem()
            case "guid": item?.guid = value.nilIfEmpty
            case "title" where parent == "item": item?.title = value.nilIfEmpty
            case "pubDate": item?.pubDate = value.nilIfEmpty
            case "itunes:duration": item?.duration = value.nilIfEmpty
            case "description": item?.description = value.nilIfEmpty
            case "itunes:summary": item?.itunesSummary = value.nilIfEmpty
            case "content:encoded": item?.showNotes = value.nilIfEmpty
            case "itunes:keywords":
                item?.keywords += value.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
            case "category" where parent == "item":
                item?.keywords.append(value)
            case "link" where parent == "item": item?.link = webURL(value)
            default: break
            }
            return
        }

        switch (name, parent) {
        case ("title", "channel"):
            title = value.nilIfEmpty
        case ("itunes:author", "channel"):
            author = value.nilIfEmpty
        case ("url", "image"):
            imageURLFromRSS = URL(string: value)
        case ("podcast:guid", "channel"):
            podcastGUID = value.nilIfEmpty
        case ("link", "channel"):
            websiteURL = webURL(value)
        case ("description", "channel"):
            channelDescription = value.nilIfEmpty
        case ("itunes:summary", "channel"):
            channelSummary = value.nilIfEmpty
        default:
            break
        }
    }

    private func finishItem() {
        defer { item = nil }
        guard let built = item, let enclosure = built.enclosure else { return }
        episodes.append(
            ParsedEpisode(
                guid: built.guid ?? enclosure.url.absoluteString,
                title: built.title ?? "Untitled episode",
                publishedAt: built.pubDate.flatMap(dates.parse),
                duration: built.duration.flatMap(ITunesDuration.parse),
                enclosure: enclosure,
                summary: built.description ?? built.itunesSummary,
                artworkURL: built.artworkURL,
                showNotes: built.showNotes,
                keywords: Self.unique(built.keywords),
                link: built.link
            )
        )
    }

    /// A web page address, or nil when it isn't an http(s) URL with a host.
    private func webURL(_ value: String) -> URL? {
        guard let url = URL(string: value),
              let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http",
              url.host() != nil
        else { return nil }
        return url
    }
}

extension RSSDelegate {
    /// Non-empty, in order, without repeats (ignoring case).
    static func unique(_ keywords: [String]) -> [String] {
        var seen = Set<String>()
        return keywords.filter { !$0.isEmpty && seen.insert($0.lowercased()).inserted }
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}
