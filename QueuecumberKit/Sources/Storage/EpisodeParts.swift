// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation

/// Episodes published in parts ("Harbours pt1", "Harbours pt2"). The rules
/// are the same on Android; both check them against
/// `shared-tests/topics/parts.json`.
public enum EpisodeParts {
    /// True for a topic that only says which part or episode it is, such as
    /// "pt1", "Del 2" or "Episode 12".
    public static func isMarker(_ topic: String) -> Bool {
        let marker = /(pt|part|del|ep|eps|episode|afsnit|kapitel|chapter|season|sæson)[ .:#-]*[0-9]+( *(\/|of|af) *[0-9]+)?/
        return topic.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().wholeMatch(of: marker) != nil
    }

    /// A topic without the part at its end: "Harbours pt1" is "Harbours".
    public static func withoutPart(_ topic: String) -> String {
        let part = /[^\p{L}\p{N}]+(pt|part|del)[ .:#-]*[0-9]+( *(\/|of|af) *[0-9]+)?[^\p{L}\p{N}]*$/.ignoresCase()
        return topic.replacing(part, with: "")
    }

    /// The title without its part, in lower case and without punctuation:
    /// the same for every part of one episode. A title that is nothing but
    /// its part is kept, so "Part 1" and "Part 2" stay apart.
    public static func title(_ title: String) -> String {
        let lower = title.lowercased()
        let part = /(^|[^\p{L}\p{N}])((pt|part|del)[ .:#-]*[0-9]+( *(\/|of|af) *[0-9]+)?|[0-9]+ *\/ *[0-9]+)(?![\p{L}\p{N}])/
        let whole = words(lower.replacing(part, with: " "))
        return whole.isEmpty ? words(lower) : whole
    }

    private static func words(_ text: String) -> String {
        text.split { !$0.isLetter && !$0.isNumber }.joined(separator: " ")
    }
}
