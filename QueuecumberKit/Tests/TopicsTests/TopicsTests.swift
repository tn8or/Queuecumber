// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import Storage
import Testing
@testable import Topics

struct TopicTextTests {
    @Test func cleanTakesOutHTMLLinksAndBoilerplate() {
        let html = """
            <p>We talk about the &quot;Mars&quot; mission &amp; NASA&#39;s plans.</p>
            <p>This episode is sponsored by Example. Use code PICKLE for 20% off.</p>
            <ul><li>Follow us on Instagram</li><li>https://example.com/show</li></ul>
            <p>00:12:30</p>
            """
        #expect(TopicText.clean(html) == "We talk about the \"Mars\" mission & NASA's plans.")
    }

    @Test func cleanHandlesDanish() {
        let html = "<p>Vi taler om sk&aelig;rgårdens &#248;er.</p><p>Støt podcasten på Patreon</p>"
        #expect(TopicText.clean(html) == "Vi taler om skærgårdens øer.")
    }

    @Test func usesTheLongerOfShowNotesAndDescription() {
        let episode = Episode(
            key: "e", podcastKey: "p", guid: "g", title: " Brine ",
            enclosureURL: URL(string: "https://example.com/e.mp3")!,
            summary: "<p>Short.</p>", firstSeenAt: Date(),
            showNotes: "<p>A much longer text about brine.</p>", keywords: ["dill"]
        )
        let text = TopicText(episode: episode)
        #expect(text.title == "Brine")
        #expect(text.body == "A much longer text about brine.")
        #expect(text.keywords == ["dill"])
    }

    @Test func hashFollowsTheText() {
        let a = TopicText(title: "A", body: "Body")
        #expect(a.hash == TopicText(title: "A", body: "Body").hash)
        #expect(a.hash != TopicText(title: "A", body: "Body!").hash)
        #expect(a.hash != TopicText(title: "A", body: "Body", keywords: ["k"]).hash)
    }
}

struct TopicNamesTests {
    @Test func tidyTrimsDropsRepeatsAndUsesKnownSpelling() {
        let tidy = TopicNames.tidy(["#AI ", "ai", "", "Space travel.", "Football"], known: ["AI", "space travel"], limit: 2)
        #expect(tidy == ["AI", "space travel"])
    }
}

struct LanguageTopicExtractorTests {
    @Test func findsNamesAndRecurringNounsButNoFiller() async throws {
        let text = TopicText(
            title: "NASA and the race to Mars",
            body: """
                In this episode we look at how NASA plans to send astronauts to Mars. \
                The rockets, the astronauts and the budget: why the rockets keep getting more expensive, \
                and what the astronauts will do on Mars.
                """
        )
        let found = try await LanguageTopicExtractor().topics(for: text, known: [])
        let keys = found.topics.map { $0.lowercased() }
        #expect(found.source == .language)
        #expect(!found.topics.isEmpty && found.topics.count <= 5)
        #expect(keys.contains("mars"))
        #expect(!keys.contains("episode"))
    }

    @Test func looseWordsOfTheTitleAreNoTopics() async throws {
        let text = TopicText(
            title: "Opening another heavy door",
            body: "A lighthouse keeper explains the lighthouse, and why every lighthouse needs a lighthouse keeper and paint."
        )
        let keys = try await LanguageTopicExtractor().topics(for: text, known: []).topics.map { $0.lowercased() }
        #expect(keys.contains("lighthouse"))
        for word in ["opening", "another", "heavy", "door", "paint"] { #expect(!keys.contains(word), "\(word)") }
    }

    @Test func danishNamesAreWholeAndLooseWordsLeftOut() async throws {
        let text = TopicText(
            title: "Endelig sommer med Holm",
            body: "I denne uge taler vi med Peter Holm om at bygge både. Bagefter fortæller Peter Holm om havet."
        )
        let topics = try await LanguageTopicExtractor().topics(for: text, known: []).topics
        #expect(topics.contains("Peter Holm"))
        let keys = topics.map { $0.lowercased() }
        for word in ["holm", "peter", "endelig", "denne", "fortæller"] { #expect(!keys.contains(word), "\(word)") }
    }

    @Test func feedKeywordsCount() async throws {
        let text = TopicText(title: "Untitled", body: "", keywords: ["Fermentation", "Dill"])
        let found = try await LanguageTopicExtractor().topics(for: text, known: ["dill"])
        #expect(found.topics.contains("Fermentation"))
        #expect(found.topics.contains("dill"))
    }
}

/// Returns fixed topics, or fails, and counts its calls.
private final class FakeExtractor: TopicExtractor, @unchecked Sendable {
    let name: String
    let fails: Bool
    private let lock = NSLock()
    private var _calls = 0
    var calls: Int { lock.withLock { _calls } }

    init(name: String = "fake-1", fails: Bool = false) {
        self.name = name
        self.fails = fails
    }

    func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        lock.withLock { _calls += 1 }
        if fails { throw CancellationError() }
        return ExtractedTopics(topics: ["Topic of \(text.title)"], source: .model)
    }
}

struct TopicTaggerTests {
    private let now = Date(timeIntervalSince1970: 1_796_191_200)

    private func library(notes: String = "<p>Notes</p>") throws -> (Library, String) {
        let library = try Library.inMemory()
        let show = try library.subscribe(to: "https://show.example.com/feed", now: now)
        let feed = ParsedFeed(
            title: "Show", author: nil, artworkURL: nil, podcastGUID: nil,
            episodes: [
                ParsedEpisode(
                    guid: "one", title: "One", publishedAt: now.addingTimeInterval(-86_400), duration: 600,
                    enclosure: Enclosure(url: URL(string: "https://cdn.example.com/1.mp3")!, length: nil, mimeType: nil),
                    summary: nil, showNotes: notes
                ),
            ]
        )
        try library.apply(.updated(feed, Validators(), movedTo: nil), to: show, now: now)
        return (library, show)
    }

    @Test func tagsOnceAndAgainWhenTheTextChanges() async throws {
        let (library, show) = try library()
        let fake = FakeExtractor()
        let tagger = testTagger(library, extractor: fake)

        #expect(try await tagger.run(now: now) == 1)
        let key = try #require(try library.episodes(of: show).first?.key)
        let stored = try #require(try library.episodeTopics(keys: [key])[key])
        #expect(stored.topics == ["Topic of One"])
        #expect(stored.source == .model)
        #expect(stored.tagger == "fake-1")

        #expect(try await tagger.run(now: now) == 0)
        #expect(fake.calls == 1)

        // New show notes from the feed: tagged again.
        let feed = ParsedFeed(
            title: "Show", author: nil, artworkURL: nil, podcastGUID: nil,
            episodes: [
                ParsedEpisode(
                    guid: "one", title: "One", publishedAt: now.addingTimeInterval(-86_400), duration: 600,
                    enclosure: Enclosure(url: URL(string: "https://cdn.example.com/1.mp3")!, length: nil, mimeType: nil),
                    summary: nil, showNotes: "<p>Changed notes</p>"
                ),
            ]
        )
        try library.apply(.updated(feed, Validators(), movedTo: nil), to: show, now: now)
        #expect(try await tagger.run(now: now) == 1)
        #expect(fake.calls == 2)
    }

    @Test func anotherExtractorTagsAgain() async throws {
        let (library, _) = try library()
        try await testTagger(library, extractor: FakeExtractor(name: "fake-1")).run(now: now)
        #expect(try await testTagger(library, extractor: FakeExtractor(name: "fake-2")).run(now: now) == 1)
    }

    @Test func fallsBackWhenTheMainExtractorFails() async throws {
        let (library, show) = try library()
        let tagger = testTagger(library, extractor: FakeExtractor(fails: true), fallback: FakeFallback())
        #expect(try await tagger.run(now: now) == 1)
        let key = try #require(try library.episodes(of: show).first?.key)
        let stored = try #require(try library.episodeTopics(keys: [key])[key])
        #expect(stored.source == .language)
        // Not on every run, but the main extractor gets one more try a day later.
        #expect(try await tagger.run(now: now) == 0)
        let later = now.addingTimeInterval(TopicTagger.retryAfter)
        #expect(try await tagger.run(now: later) == 1)
        #expect(try library.episodeTopics(keys: [key])[key]?.tagger == "fake-1")
        #expect(try await tagger.run(now: later.addingTimeInterval(TopicTagger.retryAfter)) == 0)
    }

    @Test func theSecondTryUsesTheMainExtractorAgain() async throws {
        let (library, show) = try library()
        try await testTagger(library, extractor: FakeExtractor(fails: true), fallback: FakeFallback()).run(now: now)
        let later = now.addingTimeInterval(TopicTagger.retryAfter)
        #expect(try await testTagger(library, extractor: FakeExtractor()).run(now: later) == 1)
        let key = try #require(try library.episodes(of: show).first?.key)
        #expect(try library.episodeTopics(keys: [key])[key]?.source == .model)
    }

    @Test func stoppedHalfwayStoresNothing() async throws {
        let (library, _) = try library()
        let tagger = testTagger(library, extractor: CancellingExtractor(), fallback: FakeFallback())
        let now = now
        #expect(try await Task { try await tagger.run(now: now) }.value == 0)
        #expect(try library.allEpisodeTopics().isEmpty)
    }

    @Test func knownTopicsAreConfirmedOnesByUseThenTheRest() {
        let known = TopicTagger.knownTopics(
            confirmed: ["From elsewhere", "Rare", "COMMON", "Older from elsewhere"], common: ["Common", "Once", "rare", "Twice"]
        )
        #expect(known == ["COMMON", "Rare", "From elsewhere", "Older from elsewhere", "Once", "Twice"])
    }

    @Test func otherDevicesTopicsAreKnown() async throws {
        let (library, show) = try library()
        _ = try library.applyRemote(.confirmedTopic(SyncedTopic(id: "t", name: "TOPIC of one")), changedAt: now)
        try await testTagger(library, extractor: KnownExtractor()).run(now: now)
        let key = try #require(try library.episodes(of: show).first?.key)
        #expect(try library.episodeTopics(keys: [key])[key]?.topics == ["TOPIC of one"])
    }

    @Test func progressCountsWhatThisTaggerHasDone() async throws {
        let (library, show) = try library()
        let episodes = try library.episodes(of: show)
        let old = try #require(episodes.last)
        try library.record(ListeningEvent(episodeKey: old.key, podcastKey: show, kind: .started, at: now))
        try library.saveTopics(EpisodeTopics(
            episodeKey: old.key, topics: ["noise"], source: .language, tagger: "older-1",
            textHash: TopicText(episode: old).hash, taggedAt: now
        ))
        let tagger = testTagger(library, extractor: FakeExtractor())
        #expect(try tagger.progress(now: now) == TopicProgress(tagged: 0, total: episodes.count, playedAreTagged: false))
        // What was played comes first, so it's done before the rest.
        try await tagger.run(limit: 1, now: now)
        #expect(try tagger.progress(now: now) == TopicProgress(tagged: 1, total: episodes.count, playedAreTagged: true))
        try await tagger.run(now: now)
        #expect(try tagger.progress(now: now).tagged == episodes.count)
    }

    @Test func waitsWhileTheDeviceNeedsARest() async throws {
        let (library, _) = try library()
        let fake = FakeExtractor()
        #expect(try await testTagger(library, extractor: fake, pace: { .waiting(.warm) }).run(now: now) == 0)
        #expect(fake.calls == 0)
        #expect(try await testTagger(library, extractor: fake, pace: { .eased }).run(now: now) == 1)
    }

    @Test func aBusyExtractorIsNoFailure() async throws {
        let (library, _) = try library()
        let tagger = testTagger(library, extractor: BusyExtractor(), fallback: FakeFallback())
        #expect(try await tagger.run(now: now) == 0)
        #expect(try library.allEpisodeTopics().isEmpty)
    }

    @Test func stopsAtTheLimit() async throws {
        let (library, _) = try library()
        #expect(try await testTagger(library, extractor: FakeExtractor()).run(limit: 0, now: now) == 0)
    }
}

/// Answers with the known topics.
private struct KnownExtractor: TopicExtractor {
    let name = "fake-1"
    func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        ExtractedTopics(topics: known, source: .model)
    }
}

/// Cancels the run while it works, as leaving the app does.
private struct CancellingExtractor: TopicExtractor {
    let name = "fake-1"
    func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        withUnsafeCurrentTask { $0?.cancel() }
        throw CancellationError()
    }
}

/// Held back by the system.
private struct BusyExtractor: TopicExtractor {
    let name = "fake-1"
    func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics { throw TopicExtractorBusy() }
}

private struct FakeFallback: TopicExtractor {
    let name = "fallback-1"
    func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        ExtractedTopics(topics: ["fallback"], source: .language)
    }
}

/// A tagger that doesn't mind how warm the machine running the tests is.
private func testTagger(
    _ library: Library, extractor: any TopicExtractor, fallback: (any TopicExtractor)? = nil,
    pace: @escaping @Sendable () -> TaggingPace = { .full }
) -> TopicTagger {
    TopicTagger(library: library, extractor: extractor, fallback: fallback, pace: pace)
}
