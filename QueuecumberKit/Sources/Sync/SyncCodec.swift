// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage

/// A group's change files as JSON, before encryption. Android's app reads
/// and writes the same ones (shared-tests/sync). Unknown fields are ignored,
/// so a newer app can add some.
public enum SyncCodec {
    static let version = 1

    public struct UnknownVersion: Error {}

    public static func encode(_ records: [VersionedRecord]) throws -> Data {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .custom { date, encoder in
            var container = encoder.singleValueContainer()
            try container.encode(text(date))
        }
        return try encoder.encode(File(version: version, records: records.map { Lenient(value: Record($0)) }))
    }

    /// Throws for a file this app can't read. A record of a kind it doesn't
    /// know is skipped.
    public static func decode(_ data: Data) throws -> [VersionedRecord] {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let container = try decoder.singleValueContainer()
            guard let date = date(try container.decode(String.self)) else {
                throw DecodingError.dataCorruptedError(in: container, debugDescription: "Not a date")
            }
            return date
        }
        guard try decoder.decode(Header.self, from: data).version <= version else { throw UnknownVersion() }
        return try decoder.decode(File.self, from: data).records.compactMap { $0.value?.record }
    }

    // Android writes as many decimals as a date has (none, 3, 6 or 9), which
    // no one ISO 8601 format style reads, and the style cuts milliseconds
    // off rather than rounding them.

    static func text(_ date: Date) -> String {
        let milliseconds = Int64((date.timeIntervalSince1970 * 1000).rounded())
        let (seconds, rest) = milliseconds.quotientAndRemainder(dividingBy: 1000)
        let whole = rest < 0 ? seconds - 1 : seconds
        let fraction = String(1000 + (rest < 0 ? rest + 1000 : rest)).dropFirst()
        return Date(timeIntervalSince1970: Double(whole)).formatted(.iso8601).dropLast() + "." + fraction + "Z"
    }

    static func date(_ text: String) -> Date? {
        guard text.hasSuffix("Z") else { return nil }
        let parts = text.dropLast().split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count <= 2, let whole = try? Date(parts[0] + "Z", strategy: .iso8601) else { return nil }
        guard parts.count == 2 else { return whole }
        guard !parts[1].isEmpty, parts[1].allSatisfy({ $0.isASCII && $0.isNumber }), let fraction = Double("0." + parts[1]) else { return nil }
        return whole.addingTimeInterval(fraction)
    }

    private struct Header: Decodable {
        var version: Int
    }

    private struct File: Codable {
        var version: Int
        var records: [Lenient]
    }

    /// Nil for a record this version can't read.
    private struct Lenient: Codable {
        var value: Record?

        init(value: Record) { self.value = value }
        init(from decoder: any Decoder) { value = try? Record(from: decoder) }
        func encode(to encoder: any Encoder) throws { try value?.encode(to: encoder) }
    }

    private struct Record: Codable {
        var type: SyncRecordType
        var id: String
        var changedAt: Date
        var deleted: Bool?
        var show: Show?
        var playState: State?
        var event: Event?
        var queue: [Entry]?
        var topic: Topic?
        var setting: Setting?

        init(_ record: VersionedRecord) {
            type = record.type
            id = record.id
            changedAt = record.changedAt
            switch record.payload {
            case let .podcast(show): self.show = Show(show)
            case let .playState(state): playState = State(state)
            case let .listeningEvent(event): self.event = Event(event)
            case let .sharedQueue(entries): queue = entries.map { Entry(episodeKey: $0.episodeKey, origin: $0.origin, pinned: $0.pinned) }
            case let .confirmedTopic(topic): self.topic = Topic(name: topic.name)
            case let .setting(setting): self.setting = Setting(isOn: setting.isOn)
            case nil: deleted = true
            }
        }

        var record: VersionedRecord? {
            if deleted == true { return VersionedRecord(type: type, id: id, changedAt: changedAt, payload: nil) }
            let payload: SyncPayload? = switch type {
            case .podcast: show.map { .podcast($0.show) }
            case .playState: playState.map { .playState($0.state) }
            case .listeningEvent: event.map { .listeningEvent($0.event) }
            case .sharedQueue: queue.map { entries in
                .sharedQueue(entries.map { SyncedQueueEntry(episodeKey: $0.episodeKey, origin: $0.origin ?? .auto, pinned: $0.pinned ?? false) })
            }
            case .confirmedTopic: topic.map { .confirmedTopic(SyncedTopic(id: id, name: $0.name)) }
            case .setting: setting.map { .setting(SyncedSetting(id: id, isOn: $0.isOn)) }
            }
            guard let payload, payload.recordID == id else { return nil }
            return VersionedRecord(type: type, id: id, changedAt: changedAt, payload: payload)
        }
    }

    private struct Show: Codable {
        var key: String
        var feedURL: URL
        var title: String?
        var subscribedAt: Date
        var unsubscribedAt: Date?
        var downloadPolicy: DownloadPolicy?
        var alwaysMaxEpisodes: Int?
        var playbackSpeed: Double?

        init(_ show: SyncedShow) {
            key = show.key
            feedURL = show.feedURL
            title = show.title
            subscribedAt = show.subscribedAt
            unsubscribedAt = show.unsubscribedAt
            downloadPolicy = show.downloadPolicy
            alwaysMaxEpisodes = show.alwaysMaxEpisodes
            playbackSpeed = show.playbackSpeed
        }

        var show: SyncedShow {
            SyncedShow(
                key: key, feedURL: feedURL, title: title ?? "", subscribedAt: subscribedAt, unsubscribedAt: unsubscribedAt,
                downloadPolicy: downloadPolicy ?? .followQueue, alwaysMaxEpisodes: alwaysMaxEpisodes ?? 3, playbackSpeed: playbackSpeed ?? 1
            )
        }
    }

    private struct State: Codable {
        var episodeKey: String
        var position: Double?
        var completedAt: Date?
        var lastPlayedAt: Date?

        init(_ state: PlayState) {
            episodeKey = state.episodeKey
            position = state.position
            completedAt = state.completedAt
            lastPlayedAt = state.lastPlayedAt
        }

        var state: PlayState {
            PlayState(episodeKey: episodeKey, position: position ?? 0, completedAt: completedAt, lastPlayedAt: lastPlayedAt)
        }
    }

    private struct Event: Codable {
        var id: String
        var episodeKey: String
        var podcastKey: String
        var kind: ListeningEventKind
        var at: Date
        var position: Double?
        var duration: Double?
        /// Text, as are the route and the device: a newer app's value is left out, not the whole event.
        var source: String?
        var queuePosition: Int?
        var queueReason: String?
        var speed: Double?
        var route: String?
        var device: String?
        var timeZone: String?
        var heard: Double?
        var skippedForward: Double?

        init(_ event: ListeningEvent) {
            id = event.id
            episodeKey = event.episodeKey
            podcastKey = event.podcastKey
            kind = event.kind
            at = event.at
            position = event.position
            duration = event.duration
            source = event.source?.rawValue
            queuePosition = event.queuePosition
            queueReason = event.queueReason
            speed = event.speed
            route = event.route?.rawValue
            device = event.device?.rawValue
            timeZone = event.timeZone
            heard = event.heard
            skippedForward = event.skippedForward
        }

        var event: ListeningEvent {
            ListeningEvent(
                id: id, episodeKey: episodeKey, podcastKey: podcastKey, kind: kind, at: at, position: position, duration: duration,
                source: source.flatMap(ListeningSource.init), queuePosition: queuePosition, queueReason: queueReason, speed: speed,
                route: route.flatMap(AudioRoute.init), device: device.flatMap(DeviceKind.init), timeZone: timeZone, heard: heard,
                skippedForward: skippedForward
            )
        }
    }

    private struct Topic: Codable {
        var name: String
    }

    private struct Setting: Codable {
        var isOn: Bool
    }

    private struct Entry: Codable {
        var episodeKey: String
        var origin: QueueOrigin?
        var pinned: Bool?
    }
}
