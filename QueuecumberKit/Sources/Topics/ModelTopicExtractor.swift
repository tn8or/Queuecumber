// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

#if canImport(FoundationModels) && !os(tvOS)
import Foundation
import FoundationModels

/// What the on-device model is asked to return.
@Generable
struct GeneratedTopics {
    @Guide(
        description: "Up to 5 short topics the episode is about: nouns or names of 1 to 3 words, in the episode's own language",
        .maximumCount(5)
    )
    var topics: [String]

    @Guide(description: "One short sentence, in the episode's own language, saying what the episode is about")
    var summary: String
}

/// Topics with Apple Intelligence (Foundation Models), on devices that have
/// it switched on and support the device's language. Runs entirely on the
/// device; nothing is sent anywhere.
public struct ModelTopicExtractor: TopicExtractor {
    public let name = "model-2"
    public var maxTopics = 5
    /// How much of the show notes the model reads; its context is small.
    public var maxBodyLength = 1_500

    public init() {}

    /// True when Apple Intelligence is on and ready on this device.
    public static var isAvailable: Bool {
        SystemLanguageModel.default.isAvailable
    }

    static let instructions = """
        You tag podcast episodes so a listener can find the topics they like. \
        From the title and show notes, give up to 5 topics: short nouns or names (1 to 3 words), \
        in the language of the episode, without hashtags. \
        Each topic must make sense on its own, without the episode's title: \
        no verbs, adjectives or everyday words, and people by their full name. \
        Prefer what this episode is specifically about over broad categories like "news" or "society". \
        Give fewer topics rather than vague ones. \
        Ignore ads, sponsors, discount codes, links and requests to follow, rate or subscribe. \
        When one of the listener's known topics means the same, use it exactly as written, \
        even if it is in another language.
        """

    public func topics(for text: TopicText, known: [String]) async throws -> ExtractedTopics {
        var prompt = ""
        if !known.isEmpty {
            prompt += "Known topics: \(known.prefix(40).joined(separator: ", "))\n\n"
        }
        prompt += "Title: \(text.title)\n"
        if !text.keywords.isEmpty {
            prompt += "Feed keywords: \(text.keywords.prefix(10).joined(separator: ", "))\n"
        }
        if !text.body.isEmpty {
            prompt += "Show notes:\n\(text.body.prefix(maxBodyLength))\n"
        }
        // A fresh session per episode, so one episode doesn't colour the next.
        let session = LanguageModelSession(instructions: Self.instructions)
        let response = try await session.respond(to: prompt, generating: GeneratedTopics.self)
        let summary = response.content.summary.trimmingCharacters(in: .whitespacesAndNewlines)
        let people = LanguageTopicExtractor.taggedNames(in: text.body).filter(\.isPerson).map(\.name)
        return ExtractedTopics(
            topics: TopicNames.tidy(
                response.content.topics, known: known, limit: maxTopics,
                names: TextNames(body: text.body, people: people), show: text.show
            ),
            summary: summary.isEmpty ? nil : summary,
            source: .model
        )
    }
}
#endif
