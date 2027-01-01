// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// The fold of an iPhone Duo standing half folded, like a small laptop.
enum Fold {
    /// With less than this on either side of the fold, half the view is no
    /// use (as on Android, Fold.kt).
    static let smallestHalf: CGFloat = 240

    /// Where the fold crosses the view, with one half of the view above it
    /// and one below; otherwise nil. Half folded like a book, the halves are
    /// side by side, and that counts as unfolded.
    ///
    /// The system reports the fold only while the phone is partly folded,
    /// and asks again whenever that changes.
    static func across(_ geometry: GeometryProxy) -> CGRect? {
        // Older systems don't run on a phone that folds.
        guard #available(iOS 27.1, *) else { return nil }
        return across(geometry.reservedRegions(kind: .division).map(\.frame), in: geometry.size)
    }

    static func across(_ divisions: [CGRect], in size: CGSize) -> CGRect? {
        divisions.first {
            $0.width > $0.height && $0.minY >= smallestHalf && size.height - $0.maxY >= smallestHalf
        }
    }
}
