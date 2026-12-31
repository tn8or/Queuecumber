// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Foundation
import Testing
@testable import Topics

/// The shared topic rules (shared-tests/topics), which the Android tests
/// check too: which topics are kept, how names are read, and the words
/// that are never topics.
struct SharedTopicsTests {
    private static func load<T: Decodable>(_ name: String, as type: T.Type = T.self) throws -> T {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
        let data = try Data(contentsOf: root.appendingPathComponent("shared-tests/topics/\(name).json"))
        return try JSONDecoder().decode(type, from: data)
    }

    private struct TidyCase: Decodable {
        var name: String
        var topics: [String]
        var known: [String]
        var limit: Int
        var body: String
        var people: [String]
        var show: String
        var expected: [String]
    }

    @Test func tidy() throws {
        for item in try Self.load("tidy", as: [TidyCase].self) {
            let result = TopicNames.tidy(
                item.topics, known: item.known, limit: item.limit,
                names: TextNames(body: item.body, people: item.people), show: item.show
            )
            #expect(result == item.expected, "\(item.name)")
        }
    }

    private struct PromptCase: Decodable {
        var name: String
        var title: String
        var keywords: [String]
        var body: String
        var expected: String
    }

    /// The model is told about the episode and nothing else.
    @Test func prompt() throws {
        for item in try Self.load("prompt", as: [PromptCase].self) {
            let text = TopicText(title: item.title, body: item.body, keywords: item.keywords)
            #expect(text.prompt(maxBodyLength: 1_500) == item.expected, "\(item.name)")
        }
    }

    private struct ModelCase: Decodable {
        var name: String
        var model: String
        var foundWithModel: Bool
        var saysOnItsWay: Bool
    }

    /// When Profile says the device's own model is on its way.
    @Test func model() throws {
        for item in try Self.load("model", as: [ModelCase].self) {
            let model = try #require(TopicModel(rawValue: item.model))
            #expect(model.saysOnItsWay(foundWithModel: item.foundWithModel) == item.saysOnItsWay, "\(item.name)")
        }
    }

    private struct NamesCase: Decodable {
        struct Word: Decodable {
            var word: String
            var fullName: String?
            var spelling: String?
        }
        var name: String
        var body: String
        var people: [String]
        var words: [Word]
    }

    @Test func names() throws {
        for item in try Self.load("names", as: [NamesCase].self) {
            let names = TextNames(body: item.body, people: item.people)
            for word in item.words {
                #expect(names.fullName(for: word.word) == word.fullName, "\(item.name): \(word.word)")
                #expect(names.spelling(of: word.word) == word.spelling, "\(item.name): \(word.word)")
            }
        }
    }

    @Test func ids() throws {
        struct Case: Decodable {
            var topic: String
            var id: String
        }
        for item in try Self.load("ids", as: [Case].self) { #expect(Keys.topicID(item.topic) == item.id, "\(item.topic)") }
    }

    @Test func stopwords() throws {
        #expect(TopicNames.stopwords == Set(try Self.load("stopwords", as: [String].self)))
    }
}
