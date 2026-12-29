// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import Storage
import Testing
@testable import Sync

/// A group's folder in memory, with the server's rules: a file never
/// changes, and only a marker starts a group.
final class MemoryFolder: RemoteFolder, @unchecked Sendable {
    // Tests use it from one task at a time.
    var files: [(name: String, data: Data)] = []
    var lists = 0
    /// Called before each read, create and delete, and may throw instead.
    var before: (_ operation: String, _ name: String) async throws -> Void = { _, _ in }

    var names: [String] { files.map(\.name) }
    func names(_ kind: String) -> [String] { names.filter { $0.hasPrefix(kind + "-") } }

    func list() async throws -> [String] {
        lists += 1
        try await before("list", "")
        return names
    }

    func read(_ name: String) async throws -> Data {
        try await before("read", name)
        guard let file = files.first(where: { $0.name == name }) else { throw GroupSyncError.fileMissing(name) }
        return file.data
    }

    func create(_ name: String, _ data: Data) async throws {
        try await before("create", name)
        if files.isEmpty && !name.hasPrefix("k-") { throw GroupSyncError.removed }
        if let existing = files.first(where: { $0.name == name }) {
            if existing.data != data { throw GroupSyncError.server(status: 409) }
            return
        }
        files.append((name, data))
    }

    func delete(_ name: String) async throws {
        try await before("delete", name)
        files.removeAll { $0.name == name }
    }

    func deleteEverything() async throws {
        try await before("deleteEverything", "")
        files = []
    }
}

struct GroupSyncTests {
    private let folder = MemoryFolder()
    private let secret = SyncSecret.random()

    private func device(
        _ library: Library? = nil, shareQueue: Bool = true, compactAfter: Int = 100, maxFileBytes: Int = 1024 * 1024
    ) throws -> (Library, GroupSync) {
        let library = try library ?? Library.inMemory()
        // As if it was chosen long ago, so there's nothing about it to send.
        if shareQueue { _ = try library.applyRemote(.setting(SyncedSetting(id: SyncedSetting.shareQueue, isOn: true)), changedAt: .distantPast) }
        var sync = GroupSync(library: library, folder: folder, crypto: SyncCrypto(key: secret.encryptionKey))
        sync.compactAfter = compactAfter
        sync.maxFileBytes = maxFileBytes
        return (library, sync)
    }

    /// The triggers date changes by the clock in milliseconds; keep devices apart.
    private func tick() async throws { try await Task.sleep(for: .milliseconds(5)) }

    private func position(_ library: Library, _ episode: String) throws -> Double? {
        try library.playState(episode)?.position
    }

    @Test func subscriptionsPositionsAndHistoryReachTheOtherDevice() async throws {
        let (a, syncA) = try device()
        let (b, syncB) = try device()
        let show = try a.subscribe(to: "https://example.com/feed.xml", now: Date())
        try a.setPlaybackSpeed(1.5, for: show)
        try a.savePosition(120, for: "episode-1", at: Date())
        try a.record(ListeningEvent(episodeKey: "episode-1", podcastKey: show, kind: .started, at: Date(), source: .upNext))

        #expect(try await syncA.sync().sent == 3)
        #expect(folder.files.allSatisfy { !$0.name.contains("example") && $0.data.range(of: Data("example".utf8)) == nil })
        #expect(try await syncB.sync().received == 3)

        let synced = try #require(try b.podcast(show))
        #expect(synced.feedURL.absoluteString == "https://example.com/feed.xml")
        #expect(synced.playbackSpeed == 1.5)
        #expect(try position(b, "episode-1") == 120)

        // What came in isn't sent straight back, and nothing is read twice.
        #expect(try await syncB.sync() == GroupSync.Result())
        #expect(try await syncA.sync() == GroupSync.Result())
    }

    @Test func confirmedTopicsReachTheOtherDevice() async throws {
        let (a, syncA) = try device(shareQueue: false)
        let (b, syncB) = try device(shareQueue: false)
        let topic = SyncedTopic(id: Feeds.Keys.topicID("Lighthouses"), name: "Lighthouses")
        _ = try a.applyRemote(.confirmedTopic(topic), changedAt: Date())
        try a.queueEverythingForSync()
        #expect(try await syncA.sync().sent == 1)
        #expect(try await syncB.sync().received == 1)
        #expect(try b.confirmedTopicNames() == ["Lighthouses"])
        #expect(try b.heardTopics().map(\.isConfirmed) == [true])
    }

    @Test func theLaterChangeWins() async throws {
        let (a, syncA) = try device()
        let (b, syncB) = try device()
        try a.savePosition(10, for: "e", at: Date())
        _ = try await syncA.sync()
        _ = try await syncB.sync()
        try await tick()
        try a.savePosition(20, for: "e", at: Date())
        try await tick()
        try b.savePosition(30, for: "e", at: Date())
        // A sends first, but B's change is later: B keeps it and sends it on.
        _ = try await syncA.sync()
        _ = try await syncB.sync()
        _ = try await syncA.sync()
        #expect(try position(a, "e") == 30)
        #expect(try position(b, "e") == 30)
    }

    @Test func anOlderCopyReadLaterDoesNotUndoANewerOne() throws {
        let library = try Library.inMemory()
        let newer = Date(timeIntervalSince1970: 1_797_336_000.123)
        func apply(_ position: Double?, at date: Date) throws -> Bool {
            try library.applyIfNewer(.playState, "e", changedAt: date, payload: position.map { .playState(PlayState(episodeKey: "e", position: $0)) })
        }
        #expect(try apply(50, at: newer))
        #expect(try !apply(5, at: newer.addingTimeInterval(-60)))
        #expect(try !apply(6, at: newer))
        #expect(try position(library, "e") == 50)
        // A deletion is a version too.
        #expect(try apply(nil, at: newer.addingTimeInterval(1)))
        #expect(try position(library, "e") == nil)
        #expect(try !apply(50, at: newer))
    }

    private struct ShareCases: Decodable {
        struct Case: Decodable {
            var name: String
            var compactAfter: Int?
            var steps: [Step]
        }
        struct Step: Decodable {
            var on: String
            var `do`: String
            var episodes: [String]?
            var value: Bool?
            var shares: Bool?
            var upNext: [String]?
        }
        var cases: [Case]
    }

    /// The shared cases (shared-tests/sync), which Android's tests run too.
    @Test func sharingUpNextIsOneSettingForAllDevices() async throws {
        let data = try Data(contentsOf: SharedSyncTests.directory.appendingPathComponent("share-queue.json"))
        for one in try JSONDecoder().decode(ShareCases.self, from: data).cases {
            folder.files = []
            var devices: [String: (Library, GroupSync)] = [:]
            for (number, step) in one.steps.enumerated() {
                let (library, sync) = try devices[step.on] ?? device(shareQueue: false, compactAfter: one.compactAfter ?? 100)
                devices[step.on] = (library, sync)
                try await tick()
                switch step.do {
                case "queue": try library.setQueue(try #require(step.episodes))
                case "share": try library.setSharesQueue(try #require(step.value))
                case "hadItOn": try library.keepSharingQueue()
                case "join": try library.resetSyncToJoin()
                case "sync": _ = try await sync.sync()
                case "expect":
                    #expect(try library.sharesQueue() == step.shares, "\(one.name), step \(number + 1)")
                    #expect(try library.queue().map(\.episodeKey) == step.upNext, "\(one.name), step \(number + 1)")
                default: Issue.record("Unknown step \(step.do)")
                }
            }
        }
    }

    @Test func aNewDeviceReadsTheCopyOnceOldFilesAreGone() async throws {
        let (a, syncA) = try device(compactAfter: 2)
        for round in 0..<5 {
            try a.savePosition(Double(round + 1), for: "e\(round)", at: Date())
            _ = try await syncA.sync()
        }
        #expect(!folder.names("s").isEmpty)
        #expect(folder.names("c").count <= 2)
        let (b, syncB) = try device()
        _ = try await syncB.sync()
        for round in 0..<5 { #expect(try position(b, "e\(round)") == Double(round + 1)) }
    }

    @Test func aDeviceStopsWhenTheDataWasDeletedElsewhere() async throws {
        let (a, syncA) = try device()
        let (b, syncB) = try device()
        try a.savePosition(1, for: "e", at: Date())
        _ = try await syncA.sync()
        _ = try await syncB.sync()
        try await folder.deleteEverything()
        try b.savePosition(2, for: "e", at: Date())
        await #expect(throws: GroupSyncError.removed) { try await syncB.sync() }
        #expect(folder.files.isEmpty)
    }

    @Test func aStartWhoseAnswerWasLostIsPickedUp() async throws {
        let (a, syncA) = try device()
        try a.savePosition(1, for: "e", at: Date())
        #expect(try await !syncA.groupExists())
        folder.before = { [folder] operation, name in
            guard operation == "create" else { return }
            folder.files.append((name, try SyncCrypto(key: secret.encryptionKey).seal(Data("queuecumber-sync".utf8), name: name)))
            throw URLError(.networkConnectionLost)
        }
        await #expect(throws: URLError.self) { try await syncA.sync() }
        folder.before = { _, _ in }
        _ = try await syncA.sync()
        #expect(folder.names("k").count == 1)
        #expect(folder.names("c").count == 1)
        #expect(try await syncA.groupExists())
    }

    @Test func nothingIsBiggerThanTheServerTakes() async throws {
        let (a, syncA) = try device(shareQueue: false, compactAfter: 3, maxFileBytes: 2000)
        for number in 0..<60 { try a.savePosition(Double(number + 1), for: "episode-\(number)", at: Date()) }
        _ = try await syncA.sync()
        #expect(folder.names("s").count > 1)
        #expect(folder.names("c").isEmpty)
        #expect(folder.files.allSatisfy { $0.data.count <= 2000 })
        let (b, syncB) = try device(shareQueue: false)
        #expect(try await syncB.sync().received == 60)
        #expect(try position(b, "episode-59") == 60)
    }

    @Test func aCopyThatIsntWholeIsLeftAloneAndWrittenAgain() async throws {
        let (a, syncA) = try device(shareQueue: false, compactAfter: 3, maxFileBytes: 2000)
        for number in 0..<60 { try a.savePosition(Double(number + 1), for: "episode-\(number)", at: Date()) }
        folder.before = { [folder] operation, name in
            if operation == "create", name.hasPrefix("s-"), !folder.names("s").isEmpty { throw URLError(.networkConnectionLost) }
        }
        await #expect(throws: URLError.self) { try await syncA.sync() }
        folder.before = { _, _ in }
        #expect(folder.names("s").count == 1)
        #expect(try await device(shareQueue: false).1.sync().received == 60)

        _ = try await syncA.sync()
        #expect(folder.names("c").isEmpty)
        #expect(try await device(shareQueue: false).1.sync().received == 60)
    }

    @Test func aCompactionThatFailedHalfWayLosesNothing() async throws {
        let (a, syncA) = try device()
        let (b, syncB) = try device()
        try a.savePosition(1, for: "e1", at: Date())
        _ = try await syncA.sync()
        _ = try await syncB.sync()
        for round in 2...6 {
            try a.savePosition(Double(round), for: "e\(round)", at: Date())
            _ = try await syncA.sync()
        }
        // A writes its copy, but the server refuses the deletes...
        folder.before = { operation, _ in if operation == "delete" { throw URLError(.timedOut) } }
        _ = try await device(a, compactAfter: 0).1.sync()
        folder.before = { _, _ in }
        #expect(!folder.names("s").isEmpty)
        // ...except one in the middle, which went through.
        try await folder.delete(folder.names("c").sorted()[2])
        _ = try await syncB.sync()
        for round in 1...6 { #expect(try position(b, "e\(round)") == Double(round)) }
        // The next time the deletes go through, with no second copy.
        _ = try await device(a, compactAfter: 0).1.sync()
        #expect(folder.names.map { $0.prefix(1) }.sorted() == ["k", "s"])
    }

    @Test func aFileTidiedAwayMeanwhileIsLookedForAgain() async throws {
        let (a, syncA) = try device()
        for number in 0..<3 {
            try a.savePosition(Double(number + 1), for: "e\(number)", at: Date())
            _ = try await syncA.sync()
        }
        let tidying = try device(a, compactAfter: 0).1
        folder.before = { [folder] operation, name in
            guard operation == "read", name.hasPrefix("c-") else { return }
            folder.before = { _, _ in }
            _ = try await tidying.sync()
        }
        let (b, syncB) = try device()
        _ = try await syncB.sync()
        #expect(folder.names("c").isEmpty)
        #expect(try position(b, "e2") == 3)
    }

    @Test func aSyncAsksForTheListOnce() async throws {
        let (a, syncA) = try device(compactAfter: 0)
        try a.savePosition(1, for: "e", at: Date())
        _ = try await syncA.sync()
        #expect(folder.lists == 1)
        #expect(!folder.names("s").isEmpty)
    }

    @Test func aRestoredLibraryTakesANewIdAndReadsWhatItLost() async throws {
        let (a, syncA) = try device()
        _ = try await syncA.sync()
        try a.savePosition(1, for: "before", at: Date())
        _ = try await syncA.sync()
        let device = try #require(try a.syncValue("group.device"))
        // Written after the backup that comes back.
        try a.savePosition(2, for: "after", at: Date())
        _ = try await syncA.sync()
        _ = try a.applyRemoteDeletion(.playState, "after")
        try a.setSyncValue(Data("1".utf8), for: "group.seq")

        try a.savePosition(3, for: "new", at: Date())
        _ = try await syncA.sync()
        #expect(try a.syncValue("group.device") != device)
        #expect(try position(a, "after") == 2)
        let (b, syncB) = try self.device()
        _ = try await syncB.sync()
        #expect(try position(b, "new") == 3)
    }

    @Test func aFileUnderAnothersNameIsRefused() async throws {
        let (a, syncA) = try device()
        try a.savePosition(1, for: "e", at: Date())
        _ = try await syncA.sync()
        let file = try #require(folder.files.first { $0.name.hasPrefix("c-") })
        let copied = file.name.replacing("000000000001", with: "000000000002")
        folder.files.append((copied, file.data))
        await #expect(throws: GroupSyncError.unreadable(copied)) { try await device().1.sync() }
    }

    @Test func anotherKeyStopsTheSync() async throws {
        _ = try await device().1.sync()
        let other = GroupSync(
            library: try Library.inMemory(), folder: folder, crypto: SyncCrypto(key: SyncSecret.random().encryptionKey)
        )
        await #expect(throws: GroupSyncError.self) { try await other.sync() }
    }
}

/// The shared data (shared-tests/sync), which the Android tests check too.
struct SharedSyncTests {
    static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("shared-tests/sync")

    private struct Keys: Decodable {
        struct Key: Decodable {
            struct File: Decodable { var name, plain, sealed: String }
            var secret, encryptionKey, accessToken, code, qr: String
            var file: File
        }
        var keys: [Key]
    }

    private func data(hex: String) -> Data {
        Data(stride(from: 0, to: hex.count, by: 2).map { offset in
            let start = hex.index(hex.startIndex, offsetBy: offset)
            return UInt8(hex[start..<hex.index(start, offsetBy: 2)], radix: 16)!
        })
    }

    @Test func everyPlatformDerivesTheSameKeys() throws {
        let keys = try JSONDecoder().decode(Keys.self, from: Data(contentsOf: Self.directory.appendingPathComponent("keys.json"))).keys
        #expect(!keys.isEmpty)
        for key in keys {
            let secret = try #require(SyncSecret(bytes: data(hex: key.secret)))
            #expect(secret.encryptionKey.withUnsafeBytes { Data($0) } == data(hex: key.encryptionKey))
            #expect(secret.accessToken == key.accessToken)
            #expect(secret.code == key.code)
            #expect(secret.qrText == key.qr)
            let opened = try SyncCrypto(key: secret.encryptionKey).open(data(hex: key.file.sealed), name: key.file.name)
            #expect(String(decoding: opened, as: UTF8.self) == key.file.plain)
        }
    }

    @Test func aCodeLooksTheSameWhileTypedOnEveryPlatform() throws {
        struct Typing: Decodable {
            struct Case: Decodable { var typed, shown: String }
            var cases: [Case]
            struct Delete: Decodable { var from, to: String }
            var deletes: [Delete]
        }
        let typing = try JSONDecoder().decode(Typing.self, from: Data(contentsOf: Self.directory.appendingPathComponent("typing.json")))
        let cases = typing.cases
        #expect(!cases.isEmpty)
        for one in cases {
            let typed = one.typed.replacingOccurrences(of: "|", with: "")
            let cursor = try #require(one.typed.firstIndex(of: "|"))
            var shown = SyncSecret.grouped(typed)
            // The cursor stays after the character it was after.
            let offset = SyncSecret.grouped(String(one.typed[..<cursor])).count
            shown.insert("|", at: shown.index(shown.startIndex, offsetBy: offset))
            #expect(shown == one.shown)
            #expect(SyncSecret.grouped(SyncSecret.grouped(typed)) == SyncSecret.grouped(typed))
        }
        #expect(!typing.deletes.isEmpty)
        for one in typing.deletes {
            let cursor = (one.from as NSString).range(of: "|").location
            let after = SyncSecret.edited(one.from.replacingOccurrences(of: "|", with: ""), replacing: NSRange(location: cursor - 1, length: 1), with: "")
            #expect((after.text as NSString).replacingCharacters(in: NSRange(location: after.cursor, length: 0), with: "|") == one.to)
        }
    }

    @Test func aChangeFileReadsTheSameOnEveryPlatform() throws {
        func date(_ text: String) throws -> Date { try #require(SyncCodec.date(text)) }
        let expected: [VersionedRecord] = [
            VersionedRecord(type: .podcast, id: "p1", changedAt: try date("2026-12-15T10:15:30.123Z"), payload: .podcast(SyncedShow(
                key: "p1", feedURL: URL(string: "https://example.com/feed.xml")!, title: "Æble & pære",
                subscribedAt: try date("2026-12-01T08:00:00Z"), unsubscribedAt: try date("2026-12-14T09:30:00.500Z"),
                downloadPolicy: .always, alwaysMaxEpisodes: 5, playbackSpeed: 1.25
            ))),
            VersionedRecord(type: .playState, id: "e1", changedAt: try date("2026-12-15T10:16:00Z"), payload: .playState(PlayState(
                episodeKey: "e1", position: 12.5, completedAt: try date("2026-12-15T10:15:59.999Z"), lastPlayedAt: try date("2026-12-15T10:16:00Z")
            ))),
            VersionedRecord(type: .listeningEvent, id: "A1", changedAt: try date("2026-12-15T10:17:00.007Z"), payload: .listeningEvent(ListeningEvent(
                id: "A1", episodeKey: "e1", podcastKey: "p1", kind: .finished, at: try date("2026-12-15T10:17:00.007Z"), position: 3000,
                duration: 3100, source: .upNext, queuePosition: 2, queueReason: "explore", speed: 1.5, route: .bluetooth, device: .phone,
                timeZone: "Europe/Copenhagen", heard: 2900.5, skippedForward: 30
            ))),
            VersionedRecord(type: .sharedQueue, id: "queue", changedAt: try date("2026-12-15T10:18:00Z"), payload: .sharedQueue([
                SyncedQueueEntry(episodeKey: "e2", origin: .manual, pinned: true), SyncedQueueEntry(episodeKey: "e3"),
            ])),
            VersionedRecord(
                type: .confirmedTopic, id: Feeds.Keys.topicID("Lighthouses"), changedAt: try date("2026-12-15T10:18:30Z"),
                payload: .confirmedTopic(SyncedTopic(id: Feeds.Keys.topicID("Lighthouses"), name: "Lighthouses"))
            ),
            VersionedRecord(
                type: .setting, id: "shareQueue", changedAt: try date("2026-12-15T10:18:45Z"),
                payload: .setting(SyncedSetting(id: "shareQueue", isOn: true))
            ),
            VersionedRecord(type: .playState, id: "gone", changedAt: try date("2026-12-15T10:19:00Z"), payload: nil),
        ]
        let records = try SyncCodec.decode(Data(contentsOf: Self.directory.appendingPathComponent("changes.json")))
        #expect(records == expected)
        #expect(try SyncCodec.decode(SyncCodec.encode(records)) == expected)
    }

    @Test func aCodeTypedOrScannedGivesBackTheSecret() {
        let secret = SyncSecret.random()
        #expect(SyncSecret(code: secret.code) == secret)
        #expect(SyncSecret(code: secret.qrText) == secret)
        // Typed sloppily: lower case, spaces, O for 0 and l for 1.
        let sloppy = secret.code.lowercased().replacing("-", with: " ").replacing("0", with: "o").replacing("1", with: "l")
        #expect(SyncSecret(code: sloppy) == secret)
    }

    @Test func anythingElseIsNoCode() {
        let code = SyncSecret.random().code
        #expect(SyncSecret(code: (code.first == "A" ? "B" : "A") + code.dropFirst()) == nil)
        #expect(SyncSecret(code: String(code.dropLast(3))) == nil)
        #expect(SyncSecret(code: "https://example.com/") == nil)
        #expect(SyncSecret(code: "QCSYNC2:" + code) == nil, "a later version")
    }

    @Test func theSecretStaysOutOfLogs() {
        let secret = SyncSecret.random()
        #expect(!"\(secret)".contains(secret.code.prefix(5)))
    }

    @Test func datesOfAnyPrecisionAreRead() throws {
        let whole = try #require(SyncCodec.date("2026-12-15T10:15:30Z"))
        #expect(SyncCodec.date("2026-12-15T10:15:30.123456Z")?.timeIntervalSince(whole).rounded(.down) == 0)
        #expect(SyncCodec.text(whole.addingTimeInterval(0.123)) == "2026-12-15T10:15:30.123Z")
        #expect(SyncCodec.text(whole.addingTimeInterval(0.9996)) == "2026-12-15T10:15:31.000Z")
        #expect(SyncCodec.date("yesterday") == nil)
    }

    @Test func recordsFromANewerAppAreSkippedAndNewerFilesRefused() throws {
        let unknown = #"{"version":1,"records":[{"type":"somethingNew","id":"x","changedAt":"2026-12-15T10:00:00Z"},{"type":"playState","id":"e","changedAt":"2026-12-15T10:00:00Z","playState":{"episodeKey":"e","position":4,"mood":"good"}}]}"#
        #expect(try SyncCodec.decode(Data(unknown.utf8)).map(\.id) == ["e"])
        #expect(throws: SyncCodec.UnknownVersion.self) { try SyncCodec.decode(Data(#"{"version":99,"records":{}}"#.utf8)) }
    }
}

final class MemorySecretStore: SecretStore, @unchecked Sendable {
    var secret: SyncSecret?
    func load() throws -> SyncSecret? { secret }
    func save(_ secret: SyncSecret) throws { self.secret = secret }
    func delete() throws { secret = nil }
}

struct GroupSyncerTests {
    private let folder = MemoryFolder()
    private let secrets = MemorySecretStore()

    private func syncer(_ library: Library, _ secrets: MemorySecretStore) -> GroupSyncer {
        GroupSyncer(library: library, secrets: secrets) { [folder] _ in folder }
    }

    @Test func aSecondDeviceJoinsWithTheCode() async throws {
        let a = try Library.inMemory()
        try a.savePosition(75, for: "e", at: Date())
        try await syncer(a, secrets).start()
        let code = try #require(secrets.secret).code

        let b = try Library.inMemory()
        let theirs = MemorySecretStore()
        let joining = syncer(b, theirs)
        await #expect(throws: JoinProblem.badCode) { try await joining.join("ABCDE") }
        #expect(theirs.secret == nil)
        try await joining.join(code.lowercased())
        #expect(await joining.sync() == .synced(received: 1))
        #expect(try b.playState("e")?.position == 75)
        #expect(theirs.secret == secrets.secret)
    }

    @Test func aCodeNobodySyncsWithIsToldApart() async throws {
        let syncer = syncer(try Library.inMemory(), secrets)
        await #expect(throws: JoinProblem.noGroup) { try await syncer.join(SyncSecret.random().code) }
        #expect(secrets.secret == nil)
    }

    @Test func aStartWithoutConnectionLeavesNothingBehind() async throws {
        folder.before = { _, _ in throw URLError(.notConnectedToInternet) }
        let syncer = syncer(try Library.inMemory(), secrets)
        await #expect(throws: URLError.self) { try await syncer.start() }
        #expect(secrets.secret == nil)
        folder.before = { _, _ in }
        try await syncer.start()
        #expect(!folder.files.isEmpty)
    }

    @Test func problemsAreToldApart() async throws {
        let syncer = syncer(try Library.inMemory(), secrets)
        #expect(await syncer.sync() == .problem(.disconnected))
        try await syncer.start()
        for (error, problem) in [
            (URLError(.timedOut) as any Error, GroupSyncProblem.offline), (GroupSyncError.server(status: 503), .offline),
            (GroupSyncError.full, .full), (GroupSyncError.unreadable("c"), .failed),
        ] {
            folder.before = { _, _ in throw error }
            #expect(await syncer.sync() == .problem(problem))
            #expect(secrets.secret != nil)
        }
        folder.before = { _, _ in }
        #expect(await syncer.sync() == .synced(received: 0))
    }

    @Test func aDeletedGroupIsLeft() async throws {
        let syncer = syncer(try Library.inMemory(), secrets)
        try await syncer.start()
        try await folder.deleteEverything()
        #expect(await syncer.sync() == .problem(.removed))
        #expect(secrets.secret == nil)
    }

    @Test func leavingKeepsTheGroupAndForgetsWhoThisWas() async throws {
        let library = try Library.inMemory()
        let syncer = syncer(library, secrets)
        try await syncer.start()
        await syncer.leave()
        #expect(secrets.secret == nil)
        #expect(!folder.files.isEmpty)
        #expect(try library.syncValue("group.device") == nil)
    }

    @Test func deletingTheDataEmptiesTheFolder() async throws {
        let syncer = syncer(try Library.inMemory(), secrets)
        try await syncer.start()
        try await syncer.removeEverything()
        #expect(folder.files.isEmpty)
        #expect(secrets.secret == nil)
    }

    @Test func syncsAskedForAtOnceRunOneAtATime() async throws {
        let library = try Library.inMemory()
        let syncer = syncer(library, secrets)
        try await syncer.start()
        for number in 0..<5 { try library.savePosition(Double(number + 1), for: "e\(number)", at: Date()) }
        let before = folder.names("c").count
        await withTaskGroup(of: Void.self) { group in
            for _ in 0..<5 { group.addTask { _ = await syncer.sync() } }
        }
        #expect(folder.names("c").count == before + 1)
    }
}
